package com.example.mqtt

import android.util.Base64
import com.example.model.CameraLensOption
import com.example.model.CommandStatus
import com.example.model.MirroredNotification
import com.example.model.MotionAlertEvent
import com.example.model.NetworkTransport
import com.example.model.RemoteAction
import com.example.model.RemoteAudioChunk
import com.example.model.RemoteCapturedPhoto
import com.example.model.RemoteLocationFix
import com.example.model.RemoteStreamStatus
import com.example.model.RemoteVideoFrame
import com.example.model.RingerModeOption
import com.example.model.StreamAudioState
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import com.example.model.TargetTelemetrySnapshot
import org.json.JSONObject

object PulseTopics {
    private const val PREFIX = "pulselink/v1"

    fun presence(deviceId: String): String = "$PREFIX/$deviceId/presence"
    fun command(deviceId: String): String = "$PREFIX/$deviceId/cmd"
    fun ack(deviceId: String): String = "$PREFIX/$deviceId/ack"
    fun telemetry(deviceId: String): String = "$PREFIX/$deviceId/telemetry"
    fun media(deviceId: String): String = "$PREFIX/$deviceId/media"
    fun intercom(deviceId: String): String = "$PREFIX/$deviceId/intercom"

    data class ParsedPresence(
        val deviceId: String,
        val status: String,
        val source: String,
        val timestampMs: Long
    )

    fun buildSignedPresenceJson(
        deviceId: String,
        status: String,
        source: String,
        secretPin: String,
        timestampMs: Long = System.currentTimeMillis()
    ): String {
        val cleanStatus = status.trim().uppercase()
        val cleanSource = source.trim()
        val sig = CryptoAuth.signBody(secretPin, "$deviceId|$cleanStatus|$cleanSource|$timestampMs")
        return JSONObject().apply {
            put("deviceId", deviceId)
            put("status", cleanStatus)
            put("source", cleanSource)
            put("ts", timestampMs)
            put("sig", sig)
        }.toString()
    }

    internal fun verifyPresenceFields(
        secretPin: String,
        expectedDeviceId: String?,
        deviceId: String,
        status: String,
        source: String,
        ts: Long,
        sig: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (deviceId.isBlank() || status.isBlank() || source.isBlank() || ts <= 0L) return false
        if (expectedDeviceId != null && deviceId != expectedDeviceId) return false
        if (!source.equals("LWT", ignoreCase = true) && !CryptoAuth.isTimestampFresh(ts, nowMs = nowMs)) {
            return false
        }
        val cleanStatus = status.trim().uppercase()
        return CryptoAuth.verifyBody(secretPin, "$deviceId|$cleanStatus|$source|$ts", sig)
    }

    fun parseSignedPresence(
        jsonRaw: String,
        secretPin: String,
        expectedDeviceId: String? = null
    ): ParsedPresence? {
        val obj = runCatching { JSONObject(jsonRaw) }.getOrNull() ?: return null
        val deviceId = obj.optString("deviceId").trim()
        val status = obj.optString("status", "OFFLINE").trim().uppercase()
        val source = obj.optString("source", "LWT").trim()
        val ts = obj.optLong("ts", 0L)
        val sig = obj.optString("sig", "")
        if (!verifyPresenceFields(
                secretPin = secretPin,
                expectedDeviceId = expectedDeviceId,
                deviceId = deviceId,
                status = status,
                source = source,
                ts = ts,
                sig = sig
            )
        ) {
            return null
        }
        return ParsedPresence(
            deviceId = deviceId,
            status = status,
            source = source,
            timestampMs = ts
        )
    }

    fun buildSignedCommandJson(
        commandId: String,
        action: RemoteAction,
        payload: String?,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val safePayload = payload.orEmpty()
        val sig = CryptoAuth.signCommand(
            secretPin = secretPin,
            commandId = commandId,
            action = action.name,
            payload = safePayload,
            timestampMs = ts
        )
        return JSONObject().apply {
            put("id", commandId)
            put("action", action.name)
            put("payload", safePayload)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedAckJson(
        commandId: String,
        action: RemoteAction,
        status: CommandStatus,
        message: String,
        secretPin: String,
        extra: String = ""
    ): String {
        val ts = System.currentTimeMillis()
        val canonical = "$commandId|${action.name}|${status.name}|$message|$ts"
        val sig = CryptoAuth.signBody(secretPin, canonical)
        return JSONObject().apply {
            put("id", commandId)
            put("action", action.name)
            put("status", status.name)
            put("message", message)
            if (extra.isNotEmpty()) put("extra", extra)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedPhotoMediaJson(
        commandId: String,
        lens: String,
        base64Jpeg: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$commandId|PHOTO|$ts")
        return JSONObject().apply {
            put("id", commandId)
            put("kind", "PHOTO")
            put("lens", lens)
            put("base64", base64Jpeg)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedShellMediaJson(
        commandId: String,
        output: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$commandId|SHELL|$ts")
        return JSONObject().apply {
            put("id", commandId)
            put("kind", "SHELL")
            put("output", output)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedLocationMediaJson(
        commandId: String,
        location: RemoteLocationFix,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$commandId|LOCATION|$ts")
        return JSONObject().apply {
            put("id", commandId)
            put("kind", "LOCATION")
            put("lat", location.latitude)
            put("lon", location.longitude)
            put("acc", location.accuracyMeters.toDouble())
            put("provider", location.provider)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedVideoFrameJson(
        frameId: String,
        seq: Long,
        lens: CameraLensOption,
        quality: StreamQuality,
        base64Jpeg: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$frameId|VIDEO_FRAME|$ts")
        return JSONObject().apply {
            put("id", frameId)
            put("kind", "VIDEO_FRAME")
            put("seq", seq)
            put("lens", lens.name)
            put("quality", quality.name)
            put("w", quality.width)
            put("h", quality.height)
            put("base64", base64Jpeg)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedAudioChunkJson(
        chunkId: String,
        seq: Long,
        sampleRateHz: Int,
        base64Ulaw: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$chunkId|AUDIO_CHUNK|$ts")
        return JSONObject().apply {
            put("id", chunkId)
            put("kind", "AUDIO_CHUNK")
            put("seq", seq)
            put("codec", "ULAW8")
            put("sampleRate", sampleRateHz)
            put("channels", 1)
            put("base64", base64Ulaw)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedStreamStatusJson(
        statusId: String,
        status: RemoteStreamStatus,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$statusId|STREAM_STATUS|$ts")
        return JSONObject().apply {
            put("id", statusId)
            put("kind", "STREAM_STATUS")
            put("videoState", status.videoState.name)
            put("audioState", status.audioState.name)
            put("lens", status.lens.name)
            put("quality", status.quality.name)
            put("autoStopMin", status.autoStopMin)
            put("zoom", status.zoomRatio.toDouble())
            put("message", status.message.take(200))
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedIntercomChunkJson(
        chunkId: String,
        seq: Long,
        sampleRateHz: Int,
        base64Ulaw: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$chunkId|INTERCOM_CHUNK|$ts")
        return JSONObject().apply {
            put("id", chunkId)
            put("kind", "INTERCOM_CHUNK")
            put("seq", seq)
            put("codec", "ULAW8")
            put("sampleRate", sampleRateHz)
            put("channels", 1)
            put("base64", base64Ulaw)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedNotificationMediaJson(
        notifId: String,
        key: String,
        packageName: String,
        appName: String,
        title: String,
        text: String,
        postedAtMs: Long,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$notifId|NOTIFICATION_EVENT|$ts")
        return JSONObject().apply {
            put("id", notifId)
            put("kind", "NOTIFICATION_EVENT")
            put("key", key.take(180))
            put("pkg", packageName.take(120))
            put("app", appName.take(48))
            put("title", title.take(120))
            put("text", text.take(260))
            put("postedAt", postedAtMs)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedMotionAlertJson(
        alertId: String,
        scorePct: Int,
        lens: CameraLensOption,
        base64Jpeg: String?,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$alertId|MOTION_ALERT|$ts")
        return JSONObject().apply {
            put("id", alertId)
            put("kind", "MOTION_ALERT")
            put("score", scorePct.coerceIn(0, 100))
            put("lens", lens.name)
            if (!base64Jpeg.isNullOrBlank()) put("base64", base64Jpeg)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedGuardStatusJson(
        statusId: String,
        armed: Boolean,
        lens: CameraLensOption,
        message: String,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val sig = CryptoAuth.signBody(secretPin, "$statusId|GUARD_STATUS|$ts")
        return JSONObject().apply {
            put("id", statusId)
            put("kind", "GUARD_STATUS")
            put("armed", armed)
            put("lens", lens.name)
            put("message", message.take(200))
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    fun buildSignedTelemetryJson(
        deviceId: String,
        displayName: String,
        snapshot: TargetTelemetrySnapshot,
        secretPin: String
    ): String {
        val ts = System.currentTimeMillis()
        val canonical = "$deviceId|$displayName|${snapshot.batteryPct}|${snapshot.charging}|${snapshot.networkTransport.name}|${snapshot.torchOn}|${snapshot.volumePct}|${snapshot.ringing}|${snapshot.ringerMode.name}|${snapshot.accessibilityEnabled}|${snapshot.storageFreeMb}|${snapshot.ramFreePct}|${snapshot.batteryTempTenthsC}|$ts"
        val sig = CryptoAuth.signBody(secretPin, canonical)
        return JSONObject().apply {
            put("deviceId", deviceId)
            put("displayName", displayName)
            put("batteryPct", snapshot.batteryPct)
            put("charging", snapshot.charging)
            put("network", snapshot.networkTransport.name)
            put("torchOn", snapshot.torchOn)
            put("volumePct", snapshot.volumePct)
            put("ringing", snapshot.ringing)
            put("ringerMode", snapshot.ringerMode.name)
            put("accessibilityEnabled", snapshot.accessibilityEnabled)
            put("storageFreeMb", snapshot.storageFreeMb)
            put("ramFreePct", snapshot.ramFreePct)
            put("batteryTempTenthsC", snapshot.batteryTempTenthsC)
            put("ts", ts)
            put("sig", sig)
        }.toString()
    }

    internal fun verifyTelemetryFields(
        secretPin: String,
        expectedDeviceId: String?,
        deviceId: String,
        displayName: String,
        batteryPct: Int,
        charging: Boolean,
        network: String,
        torchOn: Boolean,
        volumePct: Int,
        ringing: Boolean,
        ringerModeRaw: String,
        accessibilityEnabled: Boolean,
        storageFreeMb: Int = 0,
        ramFreePct: Int = 0,
        batteryTempTenthsC: Int = 0,
        ts: Long,
        sig: String
    ): Boolean {
        if (expectedDeviceId != null && deviceId != expectedDeviceId) return false
        val canonical = "$deviceId|$displayName|$batteryPct|$charging|$network|$torchOn|$volumePct|$ringing|$ringerModeRaw|$accessibilityEnabled|$storageFreeMb|$ramFreePct|$batteryTempTenthsC|$ts"
        return CryptoAuth.verifyBody(secretPin, canonical, sig)
    }

    fun parseTelemetry(
        jsonRaw: String,
        secretPin: String,
        expectedDeviceId: String? = null
    ): Pair<String?, TargetTelemetrySnapshot>? {
        val obj = runCatching { JSONObject(jsonRaw) }.getOrNull() ?: return null
        val deviceId = obj.optString("deviceId")
        val displayName = obj.optString("displayName")
        val batteryPct = obj.optInt("batteryPct", 100)
        val charging = obj.optBoolean("charging", false)
        val network = obj.optString("network", NetworkTransport.WIFI.name)
        val torchOn = obj.optBoolean("torchOn", false)
        val volumePct = obj.optInt("volumePct", 50)
        val ringing = obj.optBoolean("ringing", false)
        val ringerModeRaw = obj.optString("ringerMode", RingerModeOption.NORMAL.name)
        val a11y = obj.optBoolean("accessibilityEnabled", false)
        val storageFreeMb = obj.optInt("storageFreeMb", 0)
        val ramFreePct = obj.optInt("ramFreePct", 0)
        val batteryTempTenthsC = obj.optInt("batteryTempTenthsC", 0)
        val ts = obj.optLong("ts", 0L)
        val sig = obj.optString("sig", "")

        if (!verifyTelemetryFields(
                secretPin = secretPin,
                expectedDeviceId = expectedDeviceId,
                deviceId = deviceId,
                displayName = displayName,
                batteryPct = batteryPct,
                charging = charging,
                network = network,
                torchOn = torchOn,
                volumePct = volumePct,
                ringing = ringing,
                ringerModeRaw = ringerModeRaw,
                accessibilityEnabled = a11y,
                storageFreeMb = storageFreeMb,
                ramFreePct = ramFreePct,
                batteryTempTenthsC = batteryTempTenthsC,
                ts = ts,
                sig = sig
            )
        ) {
            return null
        }
        val safeDisplayName = displayName.takeIf { it.isNotBlank() }
        return safeDisplayName to TargetTelemetrySnapshot(
            batteryPct = batteryPct.coerceIn(0, 100),
            charging = charging,
            networkTransport = NetworkTransport.fromRaw(network),
            torchOn = torchOn,
            volumePct = volumePct.coerceIn(0, 100),
            ringing = ringing,
            accessibilityEnabled = a11y,
            ringerMode = RingerModeOption.fromRaw(ringerModeRaw),
            clipboardText = "",
            updatedAtMs = ts,
            storageFreeMb = storageFreeMb.coerceAtLeast(0),
            ramFreePct = ramFreePct.coerceIn(0, 100),
            batteryTempTenthsC = batteryTempTenthsC.coerceIn(0, 1200)
        )
    }

    sealed class ParsedMedia {
        data class Photo(val photo: RemoteCapturedPhoto) : ParsedMedia()
        data class Shell(val commandId: String, val output: String) : ParsedMedia()
        data class Location(val fix: RemoteLocationFix) : ParsedMedia()
        data class VideoFrame(val frame: RemoteVideoFrame) : ParsedMedia()
        data class AudioChunk(val chunk: RemoteAudioChunk) : ParsedMedia()
        data class StreamStatus(val status: RemoteStreamStatus) : ParsedMedia()
        data class Notification(val notification: MirroredNotification) : ParsedMedia()
        data class MotionAlert(val alert: MotionAlertEvent) : ParsedMedia()
        data class GuardStatus(
            val armed: Boolean,
            val lens: CameraLensOption,
            val message: String
        ) : ParsedMedia()
    }

    fun parseIntercomChunk(jsonRaw: String, secretPin: String): Pair<String, RemoteAudioChunk>? {
        val obj = runCatching { JSONObject(jsonRaw) }.getOrNull() ?: return null
        val id = obj.optString("id").trim()
        val kind = obj.optString("kind")
        val ts = obj.optLong("ts", 0L)
        val sig = obj.optString("sig", "")
        if (id.isBlank() || kind != "INTERCOM_CHUNK") return null
        if (!CryptoAuth.isTimestampFresh(ts)) return null
        if (!CryptoAuth.verifyBody(secretPin, "$id|INTERCOM_CHUNK|$ts", sig)) return null
        if (obj.optString("codec", "ULAW8") != "ULAW8") return null
        val rate = obj.optInt("sampleRate", 8000).coerceIn(8000, 16000)
        val b64 = obj.optString("base64")
        if (b64.isBlank() || b64.length > 64_000) return null
        val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
        return id to RemoteAudioChunk(
            seq = obj.optLong("seq", 0L),
            sampleRateHz = rate,
            ulawBytes = bytes,
            capturedAtMs = ts
        )
    }

    fun extractOtpCode(text: String): String? {
        val lower = text.lowercase()
        val hasOtpHint = listOf("code", "otp", "pin", "verify", "verification", "passcode", "token")
            .any { lower.contains(it) }
        if (!hasOtpHint) return null
        val match = Regex("\\b(\\d{4,8})\\b").find(text) ?: return null
        return match.groupValues[1]
    }

    fun parseMedia(jsonRaw: String, secretPin: String): ParsedMedia? {
        val obj = runCatching { JSONObject(jsonRaw) }.getOrNull() ?: return null
        val id = obj.optString("id")
        val kind = obj.optString("kind")
        val ts = obj.optLong("ts", 0L)
        val sig = obj.optString("sig", "")
        if (!CryptoAuth.isTimestampFresh(ts)) return null
        if (!CryptoAuth.verifyBody(secretPin, "$id|$kind|$ts", sig)) return null

        return when (kind) {
            "PHOTO" -> {
                val b64 = obj.optString("base64")
                if (b64.isBlank()) return null
                val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
                ParsedMedia.Photo(
                    RemoteCapturedPhoto(
                        commandId = id,
                        lens = obj.optString("lens", "BACK"),
                        jpegBytes = bytes,
                        capturedAtMs = ts
                    )
                )
            }
            "SHELL" -> ParsedMedia.Shell(
                commandId = id,
                output = obj.optString("output", "")
            )
            "LOCATION" -> {
                val lat = obj.optDouble("lat", Double.NaN)
                val lon = obj.optDouble("lon", Double.NaN)
                val acc = obj.optDouble("acc", 0.0)
                if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                    return null
                }
                val safeAcc = if (acc.isFinite() && acc >= 0.0) acc.toFloat() else 0f
                ParsedMedia.Location(
                    RemoteLocationFix(
                        latitude = lat,
                        longitude = lon,
                        accuracyMeters = safeAcc,
                        provider = obj.optString("provider", "network").take(24),
                        capturedAtMs = ts
                    )
                )
            }
            "VIDEO_FRAME" -> {
                val b64 = obj.optString("base64")
                if (b64.isBlank() || b64.length > 600_000) return null
                val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
                ParsedMedia.VideoFrame(
                    RemoteVideoFrame(
                        seq = obj.optLong("seq", 0L),
                        lens = CameraLensOption.fromRaw(obj.optString("lens", "BACK")),
                        quality = StreamQuality.fromRaw(obj.optString("quality", "LOW")),
                        jpegBytes = bytes,
                        capturedAtMs = ts
                    )
                )
            }
            "AUDIO_CHUNK" -> {
                if (obj.optString("codec", "ULAW8") != "ULAW8") return null
                val rate = obj.optInt("sampleRate", 8000).coerceIn(8000, 16000)
                val b64 = obj.optString("base64")
                if (b64.isBlank() || b64.length > 64_000) return null
                val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull() ?: return null
                ParsedMedia.AudioChunk(
                    RemoteAudioChunk(
                        seq = obj.optLong("seq", 0L),
                        sampleRateHz = rate,
                        ulawBytes = bytes,
                        capturedAtMs = ts
                    )
                )
            }
            "STREAM_STATUS" -> ParsedMedia.StreamStatus(
                RemoteStreamStatus(
                    videoState = StreamVideoState.fromRaw(obj.optString("videoState")),
                    audioState = StreamAudioState.fromRaw(obj.optString("audioState")),
                    lens = CameraLensOption.fromRaw(obj.optString("lens", "BACK")),
                    quality = StreamQuality.fromRaw(obj.optString("quality", "LOW")),
                    message = obj.optString("message", "").take(200),
                    updatedAtMs = ts,
                    autoStopMin = obj.optInt("autoStopMin", 5).coerceIn(0, 60),
                    zoomRatio = obj.optDouble("zoom", 1.0).toFloat().coerceIn(1.0f, 3.0f)
                )
            )
            "NOTIFICATION_EVENT" -> {
                val title = obj.optString("title", "").take(120)
                val text = obj.optString("text", "").take(260)
                val app = obj.optString("app", obj.optString("pkg", "App")).take(48)
                val key = obj.optString("key", id).take(180)
                val combined = "$title $text"
                ParsedMedia.Notification(
                    MirroredNotification(
                        id = id,
                        key = key,
                        packageName = obj.optString("pkg", "").take(120),
                        appName = app,
                        title = title,
                        text = text,
                        otpCode = extractOtpCode(combined),
                        postedAtMs = obj.optLong("postedAt", ts)
                    )
                )
            }
            "MOTION_ALERT" -> {
                val b64 = obj.optString("base64")
                val bytes = if (b64.isNotBlank() && b64.length <= 600_000) {
                    runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
                } else null
                ParsedMedia.MotionAlert(
                    MotionAlertEvent(
                        id = id,
                        scorePct = obj.optInt("score", 0).coerceIn(0, 100),
                        lens = CameraLensOption.fromRaw(obj.optString("lens", "BACK")),
                        jpegBytes = bytes,
                        capturedAtMs = ts
                    )
                )
            }
            "GUARD_STATUS" -> ParsedMedia.GuardStatus(
                armed = obj.optBoolean("armed", false),
                lens = CameraLensOption.fromRaw(obj.optString("lens", "BACK")),
                message = obj.optString("message", "").take(200)
            )
            else -> null
        }
    }
}
