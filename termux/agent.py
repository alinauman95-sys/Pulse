#!/usr/bin/env python3
"""PulseLink Termux Target Agent over MQTT WSS (broker.hivemq.com:8884).

Features:
- Persistent config.json with unique Device_ID & Secret_PIN
- Persistent MQTT session (clean_session=False) + LWT OFFLINE + 5s telemetry heartbeat
- Hardware controls (torch, loud alarm, volume, ringer mode, custom vibration)
- TTS speak, two-way clipboard sync, https URL launch, telephony call/SMS
- Remote Front/Back camera capture (Base64 JPEG) & custom shell executor
- Exponential backoff auto-reconnect loop + Termux:Boot wake-lock support
"""

from collections import deque
import base64
import hashlib
import hmac
import json
import os
import re
import secrets
import shutil
import ssl
import struct
import subprocess
import tempfile
import threading
import time
from urllib.parse import urlparse

import paho.mqtt.client as mqtt

CONFIG_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), "config.json")
BROKER_HOST = "broker.hivemq.com"
BROKER_PORT = 8884
HEARTBEAT_SECONDS = 5
REPLAY_WINDOW_MS = 300_000
MAX_REPLAY_CACHE = 500
MAX_CMD_BYTES = 65_536
PHONE_RE = re.compile(r"^[+0-9#*()][+0-9#*\-() ]{2,19}$")


def sanitize_device_id(raw: str) -> str:
    return re.sub(r"[^A-Za-z0-9_\-]", "", str(raw or "").strip())[:48]


def load_or_create_config():
    if os.path.exists(CONFIG_PATH):
        try:
            os.chmod(CONFIG_PATH, 0o600)
        except Exception:
            pass
        with open(CONFIG_PATH, "r", encoding="utf-8") as f:
            cfg = json.load(f)
        clean_id = sanitize_device_id(cfg.get("device_id", ""))
        if len(clean_id) < 4:
            raise ValueError("Invalid device_id in config.json (must match [A-Za-z0-9_-]{4,48})")
        cfg["device_id"] = clean_id
        if "allow_shell" not in cfg:
            cfg["allow_shell"] = True
        return cfg
    alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    device_id = "PL-" + "".join(secrets.choice(alphabet) for _ in range(8))
    secret_pin = "".join(secrets.choice(alphabet) for _ in range(12))
    cfg = {
        "device_id": device_id,
        "secret_pin": secret_pin,
        "display_name": "Termux Target",
        "broker_host": BROKER_HOST,
        "broker_port": BROKER_PORT,
        "clean_session": False,
        "allow_shell": True,
    }
    fd = os.open(CONFIG_PATH, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        json.dump(cfg, f, indent=2)
    try:
        os.chmod(CONFIG_PATH, 0o600)
    except Exception:
        pass
    print(f"[PulseLink] Saved persistent config.json -> Device_ID={device_id} (Secret_PIN written to chmod 600 config.json)")
    return cfg


def hmac_hex(secret: str, body: str) -> str:
    return hmac.new(secret.encode("utf-8"), body.encode("utf-8"), hashlib.sha256).hexdigest()


def run_termux(cmd_list, timeout=10):
    try:
        res = subprocess.run(cmd_list, capture_output=True, text=True, timeout=timeout)
        return res.returncode == 0, (res.stdout or res.stderr).strip()
    except Exception as exc:
        return False, str(exc)


SEG_END = (0xFF, 0x1FF, 0x3FF, 0x7FF, 0xFFF, 0x1FFF, 0x3FFF, 0x7FFF)


def pcm16_bytes_to_ulaw(pcm_bytes: bytes) -> bytes:
    """Encode little-endian 16-bit signed mono PCM bytes into G.711 mu-law (ULAW8)."""
    out = bytearray(len(pcm_bytes) // 2)
    for idx, (sample,) in enumerate(struct.iter_unpack("<h", pcm_bytes[: len(out) * 2])):
        if sample < 0:
            sample = -sample
            mask = 0x7F
        else:
            mask = 0xFF
        if sample > 32635:
            sample = 32635
        sample += 0x84
        seg = 0
        while seg < 8 and sample > SEG_END[seg]:
            seg += 1
        if seg >= 8:
            out[idx] = 0x7F ^ mask
        else:
            uval = (seg << 4) | ((sample >> (seg + 3)) & 0x0F)
            out[idx] = uval ^ mask
    return bytes(out)


class TargetState:
    def __init__(self):
        self.torch_on = False
        self.ringing = False
        self.ringer_mode = "NORMAL"
        self.ring_stop_event = threading.Event()
        self.stream_lock = threading.Lock()
        self.stream_stop_event = threading.Event()
        self.stream_threads = []
        self.stream_active = False
        self.stream_lens = "BACK"
        self.stream_quality = "LOW"


def read_battery_status():
    ok, out = run_termux(["termux-battery-status"], timeout=4)
    if ok and out.startswith("{"):
        try:
            data = json.loads(out)
            pct = int(data.get("percentage", 100))
            status = str(data.get("status", "")).upper()
            return pct, status in ("CHARGING", "FULL")
        except Exception:
            pass
    return 100, False


def read_volume_pct():
    ok, out = run_termux(["termux-volume"], timeout=4)
    if ok and out.startswith("["):
        try:
            streams = json.loads(out)
            for s in streams:
                if s.get("stream") == "music":
                    max_v = max(1, int(s.get("max_volume", 15)))
                    cur_v = int(s.get("volume", 7))
                    return max(0, min(100, round(cur_v * 100 / max_v)))
        except Exception:
            pass
    return 50


def read_network_type():
    ok, out = run_termux(["termux-wifi-connectioninfo"], timeout=4)
    if ok and out.startswith("{"):
        try:
            data = json.loads(out)
            if data.get("supplicant_state") == "COMPLETED":
                return "WIFI"
        except Exception:
            pass
    return "CELLULAR"


def start_alarm_loop(state: TargetState):
    state.ring_stop_event.clear()
    state.ringing = True
    # Boost alarm stream to max before alerting
    run_termux(["termux-volume", "alarm", "15"], timeout=3)

    def _loop():
        while not state.ring_stop_event.is_set():
            run_termux(["termux-vibrate", "-f", "-d", "900"], timeout=3)
            run_termux([
                "termux-notification",
                "--id", "pulselink_find",
                "-t", "PulseLink Find Phone",
                "-c", "Target alert triggered! Use Controller to stop.",
                "--priority", "max",
                "--sound",
            ], timeout=4)
            if state.ring_stop_event.wait(2.2):
                break
        run_termux(["termux-notification-remove", "pulselink_find"], timeout=3)

    threading.Thread(target=_loop, daemon=True).start()


def capture_camera_frame_bytes(lens: str, size=(640, 640), quality=68):
    cam_id = "1" if lens.upper() == "FRONT" else "0"
    fd, tmp_path = tempfile.mkstemp(prefix="pulselink_snap_", suffix=".jpg")
    os.close(fd)
    try:
        ok, err = run_termux(["termux-camera-photo", "-c", cam_id, tmp_path], timeout=18)
        if not ok or not os.path.exists(tmp_path):
            return False, f"Camera failed ({err or 'grant Camera permission to Termux:API'})", ""
        try:
            from PIL import Image
            import io
            with Image.open(tmp_path) as im:
                im.thumbnail(size)
                buf = io.BytesIO()
                im.convert("RGB").save(buf, format="JPEG", quality=quality)
                raw = buf.getvalue()
        except Exception:
            with open(tmp_path, "rb") as f:
                raw = f.read()
        if len(raw) > 550_000:
            return False, "Captured image exceeded MQTT transport limit; install pillow in Termux", ""
        return True, f"Captured {lens} photo ({len(raw) // 1024} KB)", base64.b64encode(raw).decode("ascii")
    finally:
        if os.path.exists(tmp_path):
            try:
                os.remove(tmp_path)
            except Exception:
                pass


def capture_camera_base64(lens: str):
    return capture_camera_frame_bytes(lens, size=(640, 640), quality=68)


def publish_media_packet(client, cfg, media_body: dict, qos: int = 1):
    device_id = cfg["device_id"]
    secret_pin = cfg["secret_pin"]
    m_ts = int(time.time() * 1000)
    pkt_id = media_body.get("id") or f"m_{secrets.token_hex(4)}"
    kind = media_body["kind"]
    sig = hmac_hex(secret_pin, f"{pkt_id}|{kind}|{m_ts}")
    payload = json.dumps({**media_body, "id": pkt_id, "ts": m_ts, "sig": sig})
    client.publish(f"pulselink/v1/{device_id}/media", payload, qos=qos, retain=False)


def stop_live_stream(client, cfg, state: TargetState, reason: str = "Live stream stopped"):
    with state.stream_lock:
        was_active = state.stream_active
        state.stream_stop_event.set()
        threads = list(state.stream_threads)
        state.stream_threads = []
        state.stream_active = False
        lens = state.stream_lens
        quality = state.stream_quality
    for t in threads:
        t.join(timeout=1.5)
    run_termux(["termux-microphone-record", "-q"], timeout=3)
    if was_active and client is not None:
        publish_media_packet(
            client,
            cfg,
            {
                "kind": "STREAM_STATUS",
                "videoState": "STOPPED",
                "audioState": "STOPPED",
                "lens": lens,
                "quality": quality,
                "message": reason,
            },
            qos=1,
        )
    return True, reason


def start_live_stream(client, cfg, state: TargetState, raw_payload: str):
    stop_live_stream(client, cfg, state, reason="Restarting live stream")

    lens = "BACK"
    quality = "LOW"
    include_audio = True
    raw = (raw_payload or "").strip()
    if raw.startswith("{"):
        try:
            obj = json.loads(raw)
            lens = "FRONT" if str(obj.get("lens", "")).upper() == "FRONT" else "BACK"
            quality = "MEDIUM" if str(obj.get("quality", "")).upper() == "MEDIUM" else "LOW"
            include_audio = bool(obj.get("audio", True))
        except Exception:
            pass
    elif raw.upper() == "FRONT":
        lens = "FRONT"

    if not shutil.which("termux-camera-photo"):
        msg = "termux-camera-photo unavailable (install Termux:API)"
        publish_media_packet(
            client,
            cfg,
            {
                "kind": "STREAM_STATUS",
                "videoState": "ERROR",
                "audioState": "STOPPED",
                "lens": lens,
                "quality": quality,
                "message": msg,
            },
            qos=1,
        )
        return False, msg

    has_mic = bool(shutil.which("termux-microphone-record") and shutil.which("ffmpeg"))
    if not include_audio:
        audio_state = "MUTED"
    elif has_mic:
        audio_state = "STREAMING"
    else:
        audio_state = "UNAVAILABLE"

    with state.stream_lock:
        state.stream_stop_event.clear()
        state.stream_active = True
        state.stream_lens = lens
        state.stream_quality = quality

    size = (640, 480) if quality == "MEDIUM" else (320, 240)
    jpeg_q = 62 if quality == "MEDIUM" else 46
    interval_s = 0.25 if quality == "MEDIUM" else 0.45

    audio_note = (
        "video + Termux audio"
        if audio_state == "STREAMING"
        else ("video only (muted)" if audio_state == "MUTED" else "video only (install termux-api + ffmpeg for mic audio)")
    )
    status_msg = f"Termux live {lens} ({quality}) • {audio_note}"
    publish_media_packet(
        client,
        cfg,
        {
            "kind": "STREAM_STATUS",
            "videoState": "STREAMING",
            "audioState": audio_state,
            "lens": lens,
            "quality": quality,
            "message": status_msg,
        },
        qos=1,
    )

    def _video_loop():
        seq = 0
        while not state.stream_stop_event.is_set():
            started = time.time()
            ok, err, b64 = capture_camera_frame_bytes(lens, size=size, quality=jpeg_q)
            if ok and b64 and not state.stream_stop_event.is_set():
                seq += 1
                publish_media_packet(
                    client,
                    cfg,
                    {
                        "id": f"vf_{seq}_{int(time.time() * 1000)}",
                        "kind": "VIDEO_FRAME",
                        "seq": seq,
                        "lens": lens,
                        "quality": quality,
                        "w": size[0],
                        "h": size[1],
                        "base64": b64,
                    },
                    qos=0,
                )
            elif not ok and not state.stream_stop_event.is_set():
                publish_media_packet(
                    client,
                    cfg,
                    {
                        "kind": "STREAM_STATUS",
                        "videoState": "ERROR",
                        "audioState": "STOPPED",
                        "lens": lens,
                        "quality": quality,
                        "message": err[:180],
                    },
                    qos=1,
                )
                state.stream_stop_event.set()
                break
            elapsed = time.time() - started
            if elapsed < interval_s and state.stream_stop_event.wait(interval_s - elapsed):
                break

    def _audio_loop():
        seq = 0
        while not state.stream_stop_event.is_set():
            fd, rec_path = tempfile.mkstemp(prefix="pulselink_mic_", suffix=".m4a")
            os.close(fd)
            try:
                ok_rec, err_rec = run_termux(
                    ["termux-microphone-record", "-f", rec_path, "-l", "1", "-e", "aac"],
                    timeout=5,
                )
                interrupted = state.stream_stop_event.wait(1.05)
                if ok_rec:
                    run_termux(["termux-microphone-record", "-q"], timeout=3)
                if interrupted:
                    break
                if not ok_rec or not os.path.exists(rec_path) or os.path.getsize(rec_path) == 0:
                    publish_media_packet(
                        client,
                        cfg,
                        {
                            "kind": "STREAM_STATUS",
                            "videoState": "STREAMING",
                            "audioState": "DENIED",
                            "lens": lens,
                            "quality": quality,
                            "message": f"Termux video live (mic unavailable: {err_rec[:80]})",
                        },
                        qos=1,
                    )
                    break
                ff = subprocess.run(
                    ["ffmpeg", "-y", "-i", rec_path, "-ar", "8000", "-ac", "1", "-f", "s16le", "-"],
                    capture_output=True,
                    timeout=5,
                )
                if ff.returncode == 0 and ff.stdout and not state.stream_stop_event.is_set():
                    ulaw = pcm16_bytes_to_ulaw(ff.stdout)
                    if ulaw:
                        seq += 1
                        publish_media_packet(
                            client,
                            cfg,
                            {
                                "id": f"ac_{seq}_{int(time.time() * 1000)}",
                                "kind": "AUDIO_CHUNK",
                                "seq": seq,
                                "codec": "ULAW8",
                                "sampleRate": 8000,
                                "channels": 1,
                                "base64": base64.b64encode(ulaw).decode("ascii"),
                            },
                            qos=0,
                        )
            except Exception:
                break
            finally:
                if os.path.exists(rec_path):
                    try:
                        os.remove(rec_path)
                    except Exception:
                        pass

    threads = [threading.Thread(target=_video_loop, daemon=True)]
    if audio_state == "STREAMING":
        threads.append(threading.Thread(target=_audio_loop, daemon=True))
    with state.stream_lock:
        state.stream_threads = threads
    for t in threads:
        t.start()
    return True, status_msg


def execute_action(action: str, payload: str, state: TargetState, cfg: dict, client=None):
    extra = ""
    media_event = None
    norm = action.strip().upper()

    if norm == "TORCH_ON":
        ok, _ = run_termux(["termux-torch", "on"])
        if ok:
            state.torch_on = True
        return ok, "Flashlight turned ON" if ok else "termux-torch unavailable", extra, media_event

    if norm == "TORCH_OFF":
        ok, _ = run_termux(["termux-torch", "off"])
        if ok:
            state.torch_on = False
        return ok, "Flashlight turned OFF" if ok else "termux-torch unavailable", extra, media_event

    if norm == "FIND_RING_START":
        start_alarm_loop(state)
        return True, "Loud Find-My-Phone alarm started", extra, media_event

    if norm == "FIND_RING_STOP":
        state.ring_stop_event.set()
        state.ringing = False
        return True, "Target alarm silenced", extra, media_event

    if norm == "VOLUME_SET":
        try:
            pct = max(0, min(100, int((payload or "50").strip())))
        except ValueError:
            return False, "Invalid volume percentage", extra, media_event
        vol = round(pct * 15 / 100)
        ok, _ = run_termux(["termux-volume", "music", str(vol)])
        return ok, f"Media volume set to {pct}%" if ok else "termux-volume unavailable", extra, media_event

    if norm in ("VOLUME_UP", "VOLUME_DOWN"):
        cur = read_volume_pct()
        nxt = max(0, min(100, cur + (10 if norm == "VOLUME_UP" else -10)))
        vol = round(nxt * 15 / 100)
        ok, _ = run_termux(["termux-volume", "music", str(vol)])
        return ok, f"Volume adjusted to {nxt}%" if ok else "termux-volume unavailable", extra, media_event

    if norm == "RINGER_MODE":
        mode = (payload or "NORMAL").strip().upper()
        state.ringer_mode = mode if mode in ("NORMAL", "VIBRATE", "SILENT") else "NORMAL"
        if mode == "SILENT":
            run_termux(["termux-volume", "ring", "0"])
        elif mode == "VIBRATE":
            run_termux(["termux-volume", "ring", "0"])
            run_termux(["termux-vibrate", "-f", "-d", "250"])
        else:
            run_termux(["termux-volume", "ring", "7"])
        return True, f"Ringer mode updated to {state.ringer_mode}", extra, media_event

    if norm == "VIBRATE_PATTERN":
        parts = [max(50, min(5000, int(p.strip()))) for p in (payload or "500").split(",") if p.strip().isdigit()]
        total_ms = sum(parts[:8]) if parts else 500
        ok, _ = run_termux(["termux-vibrate", "-f", "-d", str(min(5000, total_ms))])
        return ok, f"Vibrated ({total_ms}ms)", extra, media_event

    if norm == "TTS_SPEAK":
        txt = (payload or "").strip()[:400]
        if not txt:
            return False, "TTS text is empty", extra, media_event
        ok, _ = run_termux(["termux-tts-speak", txt], timeout=20)
        return ok, "Spoke text aloud" if ok else "termux-tts-speak unavailable", extra, media_event

    if norm == "CLIPBOARD_PUSH":
        clip_text = (payload or "")[:8000]
        ok, _ = run_termux(["termux-clipboard-set", clip_text])
        return ok, f"Copied {len(clip_text)} chars to clipboard" if ok else "Clipboard failed", extra, media_event

    if norm == "CLIPBOARD_PULL":
        ok, out = run_termux(["termux-clipboard-get"])
        extra = out[:1000] if ok else ""
        return ok, (out[:180] if ok and out else "(Clipboard empty)"), extra, media_event

    if norm == "OPEN_URL":
        cleaned = (payload or "").strip()
        if not cleaned or any(ch.isspace() or ord(ch) < 32 for ch in cleaned):
            return False, "URL cannot contain whitespace or control characters", extra, media_event
        parsed = urlparse(cleaned)
        if parsed.scheme.lower() == "https" and parsed.netloc and not parsed.username and not parsed.password:
            ok, _ = run_termux(["termux-open-url", cleaned])
            return ok, f"Opened {parsed.netloc}" if ok else "termux-open-url failed", extra, media_event
        return False, "Only valid https:// URLs can be opened remotely", extra, media_event

    if norm == "CALL_DIAL":
        num = (payload or "").strip()
        if not PHONE_RE.fullmatch(num):
            return False, "Invalid phone number format", extra, media_event
        ok, err = run_termux(["termux-telephony-call", num])
        return ok, f"Dialed {num}" if ok else f"Call failed: {err}", extra, media_event

    if norm == "SMS_COMPOSE":
        try:
            obj = json.loads(payload or "{}")
            to = str(obj.get("to", "")).strip()
            body = str(obj.get("body", "")).strip()
            if not PHONE_RE.fullmatch(to) or not body:
                return False, "SMS requires a valid number and body", extra, media_event
            ok, err = run_termux(["termux-sms-send", "-n", to, body])
            return ok, f"SMS sent to {to}" if ok else f"SMS failed: {err}", extra, media_event
        except Exception as exc:
            return False, f"Invalid SMS payload: {exc}", extra, media_event

    if norm == "CAMERA_SNAP":
        stop_live_stream(client, cfg, state, reason="Stopped live stream for snapshot")
        lens = "FRONT" if (payload or "").strip().upper() == "FRONT" else "BACK"
        ok, msg, b64 = capture_camera_base64(lens)
        if ok and b64:
            media_event = {"kind": "PHOTO", "lens": lens, "base64": b64}
        return ok, msg, extra, media_event

    if norm in ("STREAM_START", "START_LIVE_STREAM"):
        ok, msg = start_live_stream(client, cfg, state, payload)
        return ok, msg, extra, media_event

    if norm in ("STREAM_STOP", "STOP_LIVE_STREAM"):
        ok, msg = stop_live_stream(client, cfg, state, reason="Live stream stopped")
        return ok, msg, extra, media_event

    if norm == "SHELL_EXEC":
        if not cfg.get("allow_shell", True):
            return False, "Shell execution disabled in config.json", extra, media_event
        cmd_str = (payload or "").strip()
        if not cmd_str:
            return False, "Shell command is empty", extra, media_event
        try:
            res = subprocess.run(cmd_str, shell=True, capture_output=True, text=True, timeout=15)
            combined = ((res.stdout or "") + ("\n" + res.stderr if res.stderr else "")).strip()
            truncated = (combined or f"(exit {res.returncode})")[:12000]
            media_event = {"kind": "SHELL", "output": f"$ {cmd_str}\n{truncated}"}
            return res.returncode == 0, f"Exit {res.returncode}", truncated[:1000], media_event
        except subprocess.TimeoutExpired:
            return False, "Command timed out after 15s", "Timeout after 15s", media_event
        except Exception as exc:
            return False, str(exc), str(exc), media_event

    if norm == "MEDIA_PLAY_PAUSE":
        ok, _ = run_termux(["termux-media-player", "play"])
        return ok, "Toggled media playback" if ok else "termux-media-player unavailable", extra, media_event

    if norm == "PING":
        return True, "Pong from Termux persistent agent", extra, media_event

    return False, f"Action {action} requires native Android APK mode", extra, media_event


def publish_telemetry(client, cfg, state: TargetState):
    device_id = cfg["device_id"]
    secret_pin = cfg["secret_pin"]
    display_name = cfg.get("display_name", "Termux Target")
    battery_pct, charging = read_battery_status()
    network = read_network_type()
    vol_pct = read_volume_pct()
    ts = int(time.time() * 1000)
    canonical = (
        f"{device_id}|{display_name}|{battery_pct}|{str(charging).lower()}|{network}|"
        f"{str(state.torch_on).lower()}|{vol_pct}|{str(state.ringing).lower()}|{state.ringer_mode}|false|{ts}"
    )
    sig = hmac_hex(secret_pin, canonical)
    payload = json.dumps({
        "deviceId": device_id,
        "displayName": display_name,
        "batteryPct": battery_pct,
        "charging": charging,
        "network": network,
        "torchOn": state.torch_on,
        "volumePct": vol_pct,
        "ringing": state.ringing,
        "ringerMode": state.ringer_mode,
        "accessibilityEnabled": False,
        "ts": ts,
        "sig": sig,
    })
    client.publish(f"pulselink/v1/{device_id}/telemetry", payload, qos=1, retain=True)


def main():
    cfg = load_or_create_config()
    device_id = cfg["device_id"]
    secret_pin = cfg["secret_pin"]
    prefix = f"pulselink/v1/{device_id}"
    state = TargetState()
    seen_ids = set()
    seen_order = deque()

    client = mqtt.Client(
        client_id=f"pl_tgt_{device_id}",
        clean_session=False,
        transport="websockets",
    )
    client.tls_set(cert_reqs=ssl.CERT_REQUIRED)
    client.will_set(
        f"{prefix}/presence",
        json.dumps({"deviceId": device_id, "status": "OFFLINE", "source": "LWT"}),
        qos=1,
        retain=True,
    )
    client.reconnect_delay_set(min_delay=3, max_delay=30)

    def on_connect(c, _userdata, _flags, rc):
        if rc == 0:
            c.subscribe(f"{prefix}/cmd", qos=1)
            c.publish(
                f"{prefix}/presence",
                json.dumps({"deviceId": device_id, "status": "ONLINE", "source": "TERMUX"}),
                qos=1,
                retain=True,
            )
            publish_telemetry(c, cfg, state)

    def on_message(c, _userdata, msg):
        if not msg.payload or len(msg.payload) > MAX_CMD_BYTES:
            return
        try:
            data = json.loads(msg.payload.decode("utf-8"))
        except Exception:
            return
        cmd_id = str(data.get("id", "")).strip()
        if not cmd_id:
            return

        action = str(data.get("action", ""))
        payload = str(data.get("payload", ""))
        ts = data.get("ts", 0)
        sig = str(data.get("sig", ""))
        expected = hmac_hex(secret_pin, f"{cmd_id}|{action}|{payload}|{ts}")
        if not hmac.compare_digest(expected.lower(), sig.lower()):
            return
        if not isinstance(ts, (int, float)) or abs(time.time() * 1000 - float(ts)) > REPLAY_WINDOW_MS:
            return
        if cmd_id in seen_ids:
            return
        seen_ids.add(cmd_id)
        seen_order.append(cmd_id)
        if len(seen_order) > MAX_REPLAY_CACHE:
            oldest = seen_order.popleft()
            seen_ids.discard(oldest)

        ok, message, extra, media_event = execute_action(action, payload, state, cfg, client=c)
        status = "ACKED" if ok else "FAILED"
        ack_ts = int(time.time() * 1000)
        ack_sig = hmac_hex(secret_pin, f"{cmd_id}|{action}|{status}|{message}|{ack_ts}")
        c.publish(
            f"{prefix}/ack",
            json.dumps({
                "id": cmd_id,
                "action": action,
                "status": status,
                "message": message,
                "extra": extra,
                "ts": ack_ts,
                "sig": ack_sig,
            }),
            qos=1,
            retain=False,
        )
        if media_event:
            m_ts = int(time.time() * 1000)
            m_sig = hmac_hex(secret_pin, f"{cmd_id}|{media_event['kind']}|{m_ts}")
            c.publish(
                f"{prefix}/media",
                json.dumps({**media_event, "id": cmd_id, "ts": m_ts, "sig": m_sig}),
                qos=1,
                retain=False,
            )
        publish_telemetry(c, cfg, state)

    client.on_connect = on_connect
    client.on_message = on_message

    def heartbeat_worker():
        while True:
            time.sleep(HEARTBEAT_SECONDS)
            if client.is_connected():
                try:
                    publish_telemetry(client, cfg, state)
                except Exception:
                    pass

    threading.Thread(target=heartbeat_worker, daemon=True).start()

    backoff = 3
    try:
        while True:
            try:
                client.connect(BROKER_HOST, BROKER_PORT, keepalive=30)
                backoff = 3
                client.loop_forever(retry_first_connection=True)
            except KeyboardInterrupt:
                raise
            except Exception as exc:
                print(f"[PulseLink] Reconnecting in {backoff}s: {exc}")
                time.sleep(backoff)
                backoff = min(30, backoff * 2)
    except KeyboardInterrupt:
        print("\n[PulseLink] Stopping agent cleanly...")
    finally:
        stop_live_stream(client, cfg, state, reason="Termux agent stopped")
        try:
            if client.is_connected():
                client.publish(
                    f"{prefix}/presence",
                    json.dumps({"deviceId": device_id, "status": "OFFLINE", "source": "STOPPED"}),
                    qos=1,
                    retain=True,
                )
            client.disconnect()
        except Exception:
            pass


if __name__ == "__main__":
    main()
