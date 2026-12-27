package com.example.system

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ImageReader
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.util.Base64
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import com.example.data.BackupCrypto
import com.example.model.CameraLensOption
import com.example.model.DisplayKioskState
import com.example.model.DndFilterMode
import com.example.model.EncryptedDropEntry
import com.example.model.GuardSensitivity
import com.example.model.IntruderWatchConfig
import com.example.model.LanEndpointInfo
import com.example.model.RemoteAction
import com.example.model.RemoteAppInfo
import com.example.model.RemoteFileItem
import com.example.model.RemoteKeyboardKey
import com.example.model.RemoteLocationFix
import com.example.model.RemoteStreamStatus
import com.example.model.RingerModeOption
import com.example.model.SmartAutomationRule
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import com.example.mqtt.PulseTopics
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

interface LiveStreamController {
    fun isStreaming(): Boolean
    fun startStream(
        lens: CameraLensOption,
        quality: StreamQuality,
        includeAudio: Boolean,
        autoStopMin: Int = 5,
        initialTorch: Boolean = false,
        initialZoom: Float = 1.0f,
        noiseCancellation: Boolean = true
    ): RemoteStreamStatus
    fun stopStream(reason: String): RemoteStreamStatus
    fun setStreamTorch(enabled: Boolean): Boolean
    fun setStreamZoom(zoomRatio: Float): Pair<Boolean, String>
    fun setStreamNoiseCancellation(enabled: Boolean): Pair<Boolean, String>
}

interface MotionGuardController {
    fun isArmed(): Boolean
    fun startGuard(
        lens: CameraLensOption,
        sensitivity: GuardSensitivity = GuardSensitivity.MEDIUM,
        sirenEnabled: Boolean = false,
        nightFlash: Boolean = false
    ): Pair<Boolean, String>
    fun stopGuard(reason: String): Pair<Boolean, String>
    fun setGuardTorch(enabled: Boolean): Boolean
}

interface IntruderWatchController {
    fun getConfig(): IntruderWatchConfig
    fun armWatch(config: IntruderWatchConfig): Pair<Boolean, String>
    fun disarmWatch(reason: String): Pair<Boolean, String>
}

interface ScreenCastController {
    fun isCasting(): Boolean
    fun startMirror(quality: StreamQuality): Pair<Boolean, String>
    fun stopMirror(reason: String): Pair<Boolean, String>
}

interface SmartRulesController {
    fun getRules(): List<SmartAutomationRule>
    fun syncRules(rules: List<SmartAutomationRule>): Pair<Boolean, String>
}

interface SoundGuardController {
    fun isArmed(): Boolean
    fun startGuard(thresholdDb: Int): Pair<Boolean, String>
    fun stopGuard(reason: String): Pair<Boolean, String>
}

data class CommandExecutionResult(
    val success: Boolean,
    val message: String,
    val torchOn: Boolean,
    val ringing: Boolean,
    val volumePct: Int,
    val extra: String = "",
    val mediaPhotoLens: String? = null,
    val mediaPhotoBase64: String? = null,
    val mediaShellOutput: String? = null,
    val mediaLocationFix: RemoteLocationFix? = null,
    val mediaAppList: List<RemoteAppInfo>? = null,
    val receivedDrop: EncryptedDropEntry? = null,
    val rotatedNewPin: String? = null,
    val mediaDisplayState: DisplayKioskState? = null,
    val mediaFileList: Triple<String, List<RemoteFileItem>, LanEndpointInfo?>? = null,
    val mediaFilePull: Triple<String, String, ByteArray>? = null
)

class TargetCommandExecutor(
    private val context: Context,
    private val inspector: TargetDeviceInspector,
    private val liveStreamController: LiveStreamController? = null,
    private val motionGuardController: MotionGuardController? = null,
    private val intruderWatchController: IntruderWatchController? = null,
    private val screenCastController: ScreenCastController? = null,
    private val smartRulesController: SmartRulesController? = null,
    private val lanFileManager: LanFileTransferManager? = null,
    private val sharedFolderUriProvider: () -> String = { "" },
    private val soundGuardController: SoundGuardController? = null
) {
    @Volatile
    var torchOn: Boolean = false
        private set

    @Volatile
    var ringing: Boolean = false
        private set

    private var keepAwakeLock: PowerManager.WakeLock? = null

    val isKeepAwakeActive: Boolean
        get() = keepAwakeLock?.isHeld == true

    private var activeRingtone: Ringtone? = null
    private var previousAlarmVolume: Int? = null
    private var textToSpeech: TextToSpeech? = null
    @Volatile
    private var ttsReady: Boolean = false

    private fun ensureTts() {
        if (textToSpeech != null) return
        textToSpeech = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                textToSpeech?.language = Locale.getDefault()
                ttsReady = true
            }
        }
    }

    suspend fun execute(
        action: RemoteAction,
        payload: String?,
        activeSecretPin: String = ""
    ): CommandExecutionResult {
        var extra = ""
        var photoLens: String? = null
        var photoB64: String? = null
        var shellOut: String? = null
        var locationFix: RemoteLocationFix? = null
        var appList: List<RemoteAppInfo>? = null
        var receivedDrop: EncryptedDropEntry? = null
        var rotatedNewPin: String? = null
        var mediaDisplayState: DisplayKioskState? = null
        var mediaFileList: Triple<String, List<RemoteFileItem>, LanEndpointInfo?>? = null
        var mediaFilePull: Triple<String, String, ByteArray>? = null

        val resultPair: Pair<Boolean, String> = when (action) {
            RemoteAction.CAMERA_SNAP -> {
                if (liveStreamController?.isStreaming() == true) {
                    liveStreamController.stopStream("Live stream stopped for snapshot")
                    torchOn = false
                    delay(180L)
                } else if (motionGuardController?.isArmed() == true) {
                    motionGuardController.stopGuard("Motion Guard paused for snapshot")
                    delay(180L)
                }
                val lens = if (payload?.trim().equals("FRONT", ignoreCase = true)) "FRONT" else "BACK"
                val (ok, msg, b64) = captureCameraSnapshot(lens)
                if (ok && b64 != null) {
                    photoLens = lens
                    photoB64 = b64
                }
                ok to msg
            }
            RemoteAction.STREAM_START -> {
                val controller = liveStreamController
                if (controller == null) {
                    false to "Live streaming controller unavailable"
                } else {
                    if (motionGuardController?.isArmed() == true) {
                        motionGuardController.stopGuard("Motion Guard stopped for live stream")
                        delay(180L)
                    }
                    val raw = payload?.trim().orEmpty()
                    val obj = if (raw.startsWith("{")) runCatching { JSONObject(raw) }.getOrNull() else null
                    val lens = if (obj != null) {
                        CameraLensOption.fromRaw(obj.optString("lens", "BACK"))
                    } else {
                        CameraLensOption.fromRaw(raw)
                    }
                    val quality = if (obj != null) {
                        StreamQuality.fromRaw(obj.optString("quality", "LOW"))
                    } else {
                        StreamQuality.LOW
                    }
                    val includeAudio = obj?.optBoolean("audio", true) ?: true
                    val autoStopMin = obj?.optInt("autoStopMin", 5)?.coerceIn(0, 60) ?: 5
                    val initialZoom = obj?.optDouble("zoom", 1.0)?.toFloat()?.coerceIn(1.0f, 3.0f) ?: 1.0f
                    val noiseCancellation = obj?.optBoolean("nc", true) ?: true
                    val status = controller.startStream(
                        lens = lens,
                        quality = quality,
                        includeAudio = includeAudio,
                        autoStopMin = autoStopMin,
                        initialTorch = torchOn && lens == CameraLensOption.BACK,
                        initialZoom = initialZoom,
                        noiseCancellation = noiseCancellation
                    )
                    if (status.videoState == StreamVideoState.ERROR) {
                        torchOn = false
                    }
                    (status.videoState != StreamVideoState.ERROR) to status.message
                }
            }
            RemoteAction.STREAM_STOP -> {
                val status = liveStreamController?.stopStream("Live stream stopped by controller")
                torchOn = false
                true to (status?.message ?: "Live stream stopped")
            }
            RemoteAction.STREAM_NC -> {
                val controller = liveStreamController
                if (controller == null) {
                    false to "Live streaming controller unavailable"
                } else {
                    val raw = payload?.trim()?.uppercase(Locale.US).orEmpty()
                    val enabled = when (raw) {
                        "OFF", "FALSE", "0", "DISABLE", "DISABLED" -> false
                        else -> true
                    }
                    controller.setStreamNoiseCancellation(enabled)
                }
            }
            RemoteAction.STREAM_ZOOM -> {
                val controller = liveStreamController
                if (controller == null || !controller.isStreaming()) {
                    false to "Start live stream before adjusting zoom"
                } else {
                    val raw = payload?.trim().orEmpty()
                    val obj = if (raw.startsWith("{")) runCatching { JSONObject(raw) }.getOrNull() else null
                    val zoom = (obj?.optDouble("zoom", 1.0)?.toFloat() ?: raw.toFloatOrNull() ?: 1.0f)
                        .coerceIn(1.0f, 3.0f)
                    controller.setStreamZoom(zoom)
                }
            }
            RemoteAction.GUARD_MODE -> {
                val guard = motionGuardController
                if (guard == null) {
                    false to "Motion Guard unavailable"
                } else {
                    val raw = payload?.trim().orEmpty()
                    val obj = if (raw.startsWith("{")) runCatching { JSONObject(raw) }.getOrNull() else null
                    val enabled = obj?.optBoolean("enabled", !guard.isArmed())
                        ?: when {
                            raw.equals("ON", ignoreCase = true) || raw.equals("TRUE", ignoreCase = true) -> true
                            raw.equals("OFF", ignoreCase = true) || raw.equals("FALSE", ignoreCase = true) -> false
                            else -> !guard.isArmed()
                        }
                    val lens = if (obj != null) {
                        CameraLensOption.fromRaw(obj.optString("lens", "BACK"))
                    } else {
                        CameraLensOption.BACK
                    }
                    val sensitivity = GuardSensitivity.fromRaw(obj?.optString("sensitivity"))
                    val siren = obj?.optBoolean("siren", false) ?: false
                    val nightFlash = obj?.optBoolean("nightFlash", false) ?: false
                    if (enabled) {
                        if (liveStreamController?.isStreaming() == true) {
                            liveStreamController.stopStream("Live stream stopped for Motion Guard")
                            torchOn = false
                            delay(180L)
                        }
                        guard.startGuard(lens, sensitivity, siren, nightFlash)
                    } else {
                        guard.stopGuard("Motion Guard disarmed by controller")
                    }
                }
            }
            RemoteAction.SOUND_GUARD -> {
                val guard = soundGuardController
                if (guard == null) {
                    false to "Sound Guard controller unavailable"
                } else {
                    val obj = payload?.let { runCatching { JSONObject(it) }.getOrNull() }
                    val enabled = obj?.optBoolean("enabled", false) ?: payload.equals("ON", ignoreCase = true)
                    val threshold = obj?.optInt("thresholdDb", TargetSoundGuard.DEFAULT_THRESHOLD_DB)
                        ?: TargetSoundGuard.DEFAULT_THRESHOLD_DB
                    if (enabled) {
                        guard.startGuard(threshold)
                    } else {
                        guard.stopGuard("Sound Guard disarmed by controller")
                    }
                }
            }
            RemoteAction.NOTIF_DISMISS -> {
                PulseNotificationListenerService.dismissByKey(payload.orEmpty())
            }
            RemoteAction.NOTIF_REPLY -> {
                val obj = payload?.let { runCatching { JSONObject(it) }.getOrNull() }
                val key = obj?.optString("key", "").orEmpty()
                val text = obj?.optString("text", "").orEmpty()
                PulseNotificationListenerService.sendReplyByKey(key, text)
            }
            RemoteAction.NOTIF_ACTION -> {
                val obj = payload?.let { runCatching { JSONObject(it) }.getOrNull() }
                val key = obj?.optString("key", "").orEmpty()
                val label = obj?.optString("label", "").orEmpty()
                PulseNotificationListenerService.triggerQuickActionByKey(key, label)
            }
            RemoteAction.SHELL_EXEC -> {
                val (ok, summary, fullOut) = executeSafeDiagnostic(payload)
                extra = fullOut.take(1000)
                shellOut = fullOut
                ok to summary
            }
            RemoteAction.LOCATE_PING -> {
                val (ok, msg, fix) = captureCoarseLocation()
                locationFix = fix
                ok to msg
            }
            RemoteAction.APP_LIST -> {
                val (ok, msg, apps) = queryInstalledLaunchableApps()
                appList = apps
                ok to msg
            }
            RemoteAction.APP_LAUNCH -> withContext(Dispatchers.Main.immediate) {
                launchInstalledApp(payload)
            }
            RemoteAction.FILE_DROP -> {
                val (ok, msg, entry) = receiveEncryptedDrop(payload, activeSecretPin)
                receivedDrop = entry
                ok to msg
            }
            RemoteAction.INTRUDER_WATCH -> {
                val controller = intruderWatchController
                if (controller == null) {
                    false to "Anti-Theft Watch controller unavailable"
                } else {
                    val cur = controller.getConfig()
                    val raw = payload?.trim().orEmpty()
                    val obj = if (raw.startsWith("{")) runCatching { JSONObject(raw) }.getOrNull() else null
                    val armed = obj?.optBoolean("armed", !cur.armed)
                        ?: when {
                            raw.equals("ON", ignoreCase = true) || raw.equals("TRUE", ignoreCase = true) -> true
                            raw.equals("OFF", ignoreCase = true) || raw.equals("FALSE", ignoreCase = true) -> false
                            else -> !cur.armed
                        }
                    if (armed) {
                        val next = IntruderWatchConfig(
                            armed = true,
                            watchCharger = obj?.optBoolean("charger", cur.watchCharger) ?: cur.watchCharger,
                            watchPickup = obj?.optBoolean("pickup", cur.watchPickup) ?: cur.watchPickup,
                            captureFrontSnap = obj?.optBoolean("snap", cur.captureFrontSnap) ?: cur.captureFrontSnap,
                            soundAlarm = obj?.optBoolean("alarm", cur.soundAlarm) ?: cur.soundAlarm
                        )
                        controller.armWatch(next)
                    } else {
                        controller.disarmWatch("Anti-Theft Watch disarmed by controller")
                    }
                }
            }
            RemoteAction.PIN_ROTATE -> {
                val raw = payload?.trim().orEmpty()
                val obj = if (raw.startsWith("{")) runCatching { JSONObject(raw) }.getOrNull() else null
                val candidate = (obj?.optString("newPin") ?: raw).trim()
                if (candidate.length < 8 || candidate.length > 64 || candidate.any { it.isISOControl() }) {
                    false to "Rotated PIN must be 8–64 valid characters"
                } else {
                    rotatedNewPin = candidate
                    true to "Secret PIN rotated cleanly"
                }
            }
            RemoteAction.SCREEN_START -> {
                val controller = screenCastController
                if (controller == null) {
                    false to "Display mirror controller unavailable"
                } else {
                    val raw = payload?.trim().orEmpty()
                    val obj = if (raw.startsWith("{")) runCatching { JSONObject(raw) }.getOrNull() else null
                    val quality = StreamQuality.fromRaw(obj?.optString("quality") ?: raw)
                    controller.startMirror(quality)
                }
            }
            RemoteAction.SCREEN_STOP -> {
                val controller = screenCastController
                controller?.stopMirror("Display mirror stopped by controller")
                    ?: (true to "Display mirror stopped")
            }
            RemoteAction.SCREEN_TOUCH -> withContext(Dispatchers.Main.immediate) {
                val acc = PulseAccessibilityService.instance
                if (acc == null) {
                    false to "Enable PulseLink Accessibility in Target Settings for remote touch"
                } else {
                    val obj = runCatching { JSONObject(payload.orEmpty()) }.getOrNull()
                    val nx = obj?.optDouble("x", Double.NaN)?.toFloat() ?: Float.NaN
                    val ny = obj?.optDouble("y", Double.NaN)?.toFloat() ?: Float.NaN
                    val longPress = obj?.optBoolean("longPress", false) ?: false
                    acc.dispatchNormalizedTap(nx, ny, longPress)
                }
            }
            RemoteAction.SCREEN_SWIPE -> withContext(Dispatchers.Main.immediate) {
                val acc = PulseAccessibilityService.instance
                if (acc == null) {
                    false to "Enable PulseLink Accessibility in Target Settings for remote swipe"
                } else {
                    val obj = runCatching { JSONObject(payload.orEmpty()) }.getOrNull()
                    val nx1 = obj?.optDouble("x1", Double.NaN)?.toFloat() ?: Float.NaN
                    val ny1 = obj?.optDouble("y1", Double.NaN)?.toFloat() ?: Float.NaN
                    val nx2 = obj?.optDouble("x2", Double.NaN)?.toFloat() ?: Float.NaN
                    val ny2 = obj?.optDouble("y2", Double.NaN)?.toFloat() ?: Float.NaN
                    val durationMs = obj?.optLong("durationMs", 280L) ?: 280L
                    acc.dispatchNormalizedSwipe(nx1, ny1, nx2, ny2, durationMs)
                }
            }
            RemoteAction.SCREEN_TYPE -> withContext(Dispatchers.Main.immediate) {
                val acc = PulseAccessibilityService.instance
                if (acc == null) {
                    false to "Enable PulseLink Accessibility in Target Settings for remote typing"
                } else {
                    val raw = payload.orEmpty()
                    val obj = if (raw.trim().startsWith("{")) runCatching { JSONObject(raw) }.getOrNull() else null
                    val text = (obj?.optString("text") ?: raw).take(1000)
                    val append = obj?.optBoolean("append", false) ?: false
                    acc.typeTextIntoFocusedField(text, append)
                }
            }
            RemoteAction.SCREEN_KEY -> withContext(Dispatchers.Main.immediate) {
                val acc = PulseAccessibilityService.instance
                if (acc == null) {
                    false to "Enable PulseLink Accessibility in Target Settings for keyboard keys"
                } else {
                    val raw = payload.orEmpty().trim()
                    val obj = if (raw.startsWith("{")) runCatching { JSONObject(raw) }.getOrNull() else null
                    val key = RemoteKeyboardKey.fromRaw(obj?.optString("key") ?: raw)
                    acc.performInputKey(key)
                }
            }
            RemoteAction.RULES_SYNC -> {
                val controller = smartRulesController
                if (controller == null) {
                    false to "Smart Rules controller unavailable"
                } else {
                    val parsed = PulseTopics.parseRulesSyncPayload(payload)
                    if (parsed == null) {
                        false to "Invalid Smart Rules payload"
                    } else {
                        controller.syncRules(parsed)
                    }
                }
            }
            RemoteAction.DISPLAY_STATUS -> {
                val state = inspector.readDisplayKioskState(isKeepAwakeActive)
                mediaDisplayState = state
                true to "Display ${state.brightnessPct}% • DND ${state.dndMode.label} • Awake=${state.keepAwake}"
            }
            RemoteAction.DISPLAY_BRIGHTNESS -> {
                val res = applyDisplayBrightness(payload)
                mediaDisplayState = inspector.readDisplayKioskState(isKeepAwakeActive)
                res
            }
            RemoteAction.DND_MODE -> {
                val res = applyDndFilterMode(payload)
                mediaDisplayState = inspector.readDisplayKioskState(isKeepAwakeActive)
                res
            }
            RemoteAction.KEEP_AWAKE -> {
                val res = applyKeepAwake(payload)
                mediaDisplayState = inspector.readDisplayKioskState(isKeepAwakeActive)
                res
            }
            RemoteAction.BROWSE_FILES -> withContext(Dispatchers.IO) {
                val mgr = lanFileManager
                if (mgr == null) {
                    false to "File manager unavailable"
                } else {
                    val treeUri = sharedFolderUriProvider()
                    val (label, files) = mgr.listSharedFiles(treeUri)
                    val lanInfo = mgr.ensureLanServer(activeSecretPin, treeUri)
                    mediaFileList = Triple(label, files, lanInfo)
                    val lanNote = if (lanInfo != null) " • LAN ${lanInfo.host}:${lanInfo.port}" else ""
                    true to "Listed ${files.size} file(s) in $label$lanNote"
                }
            }
            RemoteAction.FILE_PULL -> withContext(Dispatchers.IO) {
                val mgr = lanFileManager
                val fileId = payload?.trim().orEmpty()
                if (mgr == null || fileId.isBlank()) {
                    false to "Missing file ID for pull"
                } else {
                    val fileTriple = mgr.readFileBytes(fileId, sharedFolderUriProvider())
                    if (fileTriple == null) {
                        false to "File not found or exceeds 12 MB limit"
                    } else {
                        mediaFilePull = fileTriple
                        true to "Sending ${fileTriple.first} (${(fileTriple.third.size / 1024).coerceAtLeast(1)} KB)"
                    }
                }
            }
            else -> withContext(Dispatchers.Main.immediate) {
                when (action) {
                    RemoteAction.MEDIA_PLAY_PAUSE -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "Media play/pause toggled")
                    RemoteAction.MEDIA_NEXT -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "Skipped to next track")
                    RemoteAction.MEDIA_PREV -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Skipped to previous track")
                    RemoteAction.VOLUME_UP -> adjustVolume(AudioManager.ADJUST_RAISE, "Volume raised")
                    RemoteAction.VOLUME_DOWN -> adjustVolume(AudioManager.ADJUST_LOWER, "Volume lowered")
                    RemoteAction.VOLUME_SET -> setVolumePct(payload?.toIntOrNull())
                    RemoteAction.TORCH_ON -> setTorch(true)
                    RemoteAction.TORCH_OFF -> setTorch(false)
                    RemoteAction.FIND_RING_START -> startFindRing()
                    RemoteAction.FIND_RING_STOP -> stopFindRing()
                    RemoteAction.RINGER_MODE -> setRingerMode(RingerModeOption.fromRaw(payload))
                    RemoteAction.VIBRATE_PATTERN -> triggerCustomVibration(payload)
                    RemoteAction.TTS_SPEAK -> speakText(payload)
                    RemoteAction.CLIPBOARD_PUSH -> pushClipboard(payload)
                    RemoteAction.CLIPBOARD_PULL -> {
                        val clip = inspector.readClipboardText()
                        extra = clip
                        true to (clip.take(180).ifBlank { "(Target clipboard is empty)" })
                    }
                    RemoteAction.OPEN_URL -> openHttpsUrl(payload)
                    RemoteAction.CALL_DIAL -> triggerDialIntent(payload)
                    RemoteAction.SMS_COMPOSE -> triggerSmsIntent(payload)
                    RemoteAction.NAV_BACK,
                    RemoteAction.NAV_HOME,
                    RemoteAction.NAV_RECENTS,
                    RemoteAction.NAV_NOTIFICATIONS,
                    RemoteAction.NAV_LOCK -> executeAccessibilityNav(action)
                    RemoteAction.WAKE_SCREEN -> wakeScreenAndTryUnlock()
                    RemoteAction.PING -> true to "Pong • ${inspector.readNetworkTransport().name} link active"
                    RemoteAction.CAMERA_SNAP,
                    RemoteAction.STREAM_START,
                    RemoteAction.STREAM_STOP,
                    RemoteAction.STREAM_ZOOM,
                    RemoteAction.STREAM_NC,
                    RemoteAction.GUARD_MODE,
                    RemoteAction.SOUND_GUARD,
                    RemoteAction.NOTIF_DISMISS,
                    RemoteAction.NOTIF_REPLY,
                    RemoteAction.NOTIF_ACTION,
                    RemoteAction.SHELL_EXEC,
                    RemoteAction.LOCATE_PING,
                    RemoteAction.APP_LIST,
                    RemoteAction.APP_LAUNCH,
                    RemoteAction.FILE_DROP,
                    RemoteAction.INTRUDER_WATCH,
                    RemoteAction.PIN_ROTATE,
                    RemoteAction.SCREEN_START,
                    RemoteAction.SCREEN_STOP,
                    RemoteAction.SCREEN_TOUCH,
                    RemoteAction.SCREEN_SWIPE,
                    RemoteAction.SCREEN_TYPE,
                    RemoteAction.SCREEN_KEY,
                    RemoteAction.RULES_SYNC,
                    RemoteAction.DISPLAY_STATUS,
                    RemoteAction.DISPLAY_BRIGHTNESS,
                    RemoteAction.DND_MODE,
                    RemoteAction.KEEP_AWAKE,
                    RemoteAction.BROWSE_FILES,
                    RemoteAction.FILE_PULL -> false to "Handled out-of-band"
                }
            }
        }

        return CommandExecutionResult(
            success = resultPair.first,
            message = resultPair.second,
            torchOn = torchOn,
            ringing = ringing,
            volumePct = inspector.readMediaVolumePct(),
            extra = extra,
            mediaPhotoLens = photoLens,
            mediaPhotoBase64 = photoB64,
            mediaShellOutput = shellOut,
            mediaLocationFix = locationFix,
            mediaAppList = appList,
            receivedDrop = receivedDrop,
            rotatedNewPin = rotatedNewPin,
            mediaDisplayState = mediaDisplayState,
            mediaFileList = mediaFileList,
            mediaFilePull = mediaFilePull
        )
    }

    fun release() {
        runCatching {
            liveStreamController?.stopStream("Target service released")
            motionGuardController?.stopGuard("Target service released")
            torchOn = false
            activeRingtone?.stop()
            activeRingtone = null
            ringing = false
            runCatching {
                if (keepAwakeLock?.isHeld == true) keepAwakeLock?.release()
            }
            keepAwakeLock = null
            cancelVibration()
            textToSpeech?.stop()
            textToSpeech?.shutdown()
            textToSpeech = null
        }
    }

    private fun dispatchMediaKey(keyCode: Int, successMsg: String): Pair<Boolean, String> {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return false to "AudioManager unavailable"
        val now = SystemClock.uptimeMillis()
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        audioManager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
        return true to successMsg
    }

    private fun adjustVolume(direction: Int, label: String): Pair<Boolean, String> {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return false to "AudioManager unavailable"
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            direction,
            AudioManager.FLAG_SHOW_UI
        )
        return true to "$label (${inspector.readMediaVolumePct()}%)"
    }

    private fun setVolumePct(targetPct: Int?): Pair<Boolean, String> {
        val pct = targetPct?.coerceIn(0, 100) ?: return false to "Invalid volume percentage"
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return false to "AudioManager unavailable"
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val index = ((pct / 100f) * max).roundToInt().coerceIn(0, max)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, index, AudioManager.FLAG_SHOW_UI)
        return true to "Media volume set to ${inspector.readMediaVolumePct()}%"
    }

    private fun setRingerMode(option: RingerModeOption): Pair<Boolean, String> {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            ?: return false to "AudioManager unavailable"
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (option == RingerModeOption.SILENT && nm != null && !nm.isNotificationPolicyAccessGranted) {
            return false to "Grant Do Not Disturb Access in Target Settings to enable Silent mode"
        }
        return try {
            audioManager.ringerMode = when (option) {
                RingerModeOption.NORMAL -> AudioManager.RINGER_MODE_NORMAL
                RingerModeOption.VIBRATE -> AudioManager.RINGER_MODE_VIBRATE
                RingerModeOption.SILENT -> AudioManager.RINGER_MODE_SILENT
            }
            true to "Ringer set to ${option.label}"
        } catch (se: SecurityException) {
            false to "Grant Do Not Disturb Access on Target phone to change ringer mode"
        }
    }

    private fun triggerCustomVibration(rawPattern: String?): Pair<Boolean, String> {
        val vibrator = getVibrator() ?: return false to "Vibrator unavailable"
        val numbers = rawPattern.orEmpty()
            .split(",")
            .mapNotNull { it.trim().toLongOrNull() }
            .take(12)
            .map { it.coerceIn(50L, 4000L) }
        val durations = if (numbers.isEmpty()) listOf(500L) else numbers
        val pattern = LongArray(durations.size + 1)
        pattern[0] = 0L
        durations.forEachIndexed { idx, value -> pattern[idx + 1] = value }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pattern, -1)
        }
        return true to "Vibrated (${durations.joinToString(",")}ms)"
    }

    private fun speakText(raw: String?): Pair<Boolean, String> {
        val text = raw?.trim().orEmpty().take(400)
        if (text.isBlank()) return false to "TTS text is empty"
        ensureTts()
        if (!ttsReady) {
            Handler(context.mainLooper).postDelayed({
                if (ttsReady) {
                    runCatching {
                        textToSpeech?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "pl_tts_${System.currentTimeMillis()}")
                    }
                }
            }, 650L)
            return true to "Initializing speech engine for \"${text.take(28)}\""
        }
        val status = textToSpeech?.speak(
            text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            "pl_tts_${System.currentTimeMillis()}"
        )
        return if (status == TextToSpeech.SUCCESS) {
            true to "Speaking aloud: \"${text.take(36)}\""
        } else {
            false to "Text-to-Speech unavailable on this device"
        }
    }

    private fun setTorch(enable: Boolean): Pair<Boolean, String> {
        if (liveStreamController?.isStreaming() == true) {
            val updated = liveStreamController.setStreamTorch(enable)
            return if (updated) {
                torchOn = enable
                true to if (enable) "Live stream flashlight turned ON" else "Live stream flashlight turned OFF"
            } else {
                false to "Unable to toggle flashlight during active live stream"
            }
        }
        if (motionGuardController?.isArmed() == true) {
            val updated = motionGuardController.setGuardTorch(enable)
            return if (updated) {
                torchOn = enable
                true to if (enable) "Motion Guard flashlight turned ON" else "Motion Guard flashlight turned OFF"
            } else {
                false to "Unable to toggle flashlight while Motion Guard is armed"
            }
        }
        return try {
            val camManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return false to "CameraManager unavailable"
            val flashCamId = camManager.cameraIdList.firstOrNull { id ->
                val chars = camManager.getCameraCharacteristics(id)
                chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return false to "No flashlight hardware available on this device"
            camManager.setTorchMode(flashCamId, enable)
            torchOn = enable
            true to if (enable) "Flashlight turned ON" else "Flashlight turned OFF"
        } catch (e: Exception) {
            false to (e.localizedMessage ?: "Unable to toggle flashlight")
        }
    }

    private fun startFindRing(): Pair<Boolean, String> {
        return try {
            activeRingtone?.stop()
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audioManager != null) {
                previousAlarmVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
                val maxAlarm = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
                val targetVol = (maxAlarm * 0.9f).roundToInt().coerceAtLeast(1)
                runCatching {
                    audioManager.setStreamVolume(AudioManager.STREAM_ALARM, targetVol, 0)
                }
            }
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val tone = RingtoneManager.getRingtone(context, uri)
            if (tone != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    tone.isLooping = true
                }
                tone.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                tone.play()
                activeRingtone = tone
            }
            vibratePulse()
            ringing = true
            true to "Loud Find-My-Phone alarm sounding (overrides silent)"
        } catch (e: Exception) {
            false to (e.localizedMessage ?: "Failed to ring Target phone")
        }
    }

    private fun stopFindRing(): Pair<Boolean, String> {
        return try {
            activeRingtone?.stop()
            activeRingtone = null
            cancelVibration()
            previousAlarmVolume?.let { prev ->
                val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                runCatching { audioManager?.setStreamVolume(AudioManager.STREAM_ALARM, prev, 0) }
                previousAlarmVolume = null
            }
            ringing = false
            true to "Target alarm silenced"
        } catch (e: Exception) {
            false to (e.localizedMessage ?: "Failed to silence alarm")
        }
    }

    private fun vibratePulse() {
        val vibrator = getVibrator() ?: return
        val pattern = longArrayOf(0L, 450L, 250L, 450L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pattern, 0)
        }
    }

    private fun cancelVibration() {
        getVibrator()?.cancel()
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun pushClipboard(payload: String?): Pair<Boolean, String> {
        val text = payload?.trim().orEmpty()
        if (text.isBlank()) return false to "Clipboard text is empty"
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false to "ClipboardManager unavailable"
        clipboard.setPrimaryClip(ClipData.newPlainText("PulseLink", text))
        return true to "Copied ${text.length} chars to Target clipboard"
    }

    private fun openHttpsUrl(payload: String?): Pair<Boolean, String> {
        val raw = payload?.trim().orEmpty()
        if (raw.isEmpty() || raw.any { it.isWhitespace() || it.isISOControl() }) {
            return false to "URL cannot contain whitespace or control characters"
        }
        val parsed = runCatching { Uri.parse(raw) }.getOrNull()
        if (parsed == null ||
            parsed.scheme?.lowercase() != "https" ||
            parsed.host.isNullOrBlank() ||
            !parsed.userInfo.isNullOrEmpty()
        ) {
            return false to "Only valid https:// URLs can be opened remotely"
        }
        return try {
            val intent = Intent(Intent.ACTION_VIEW, parsed).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true to "Opened ${parsed.host} on Target"
        } catch (e: Exception) {
            false to (e.localizedMessage ?: "No browser available to open URL")
        }
    }

    private fun triggerDialIntent(payload: String?): Pair<Boolean, String> {
        val raw = payload?.trim().orEmpty()
        if (!raw.matches(PHONE_REGEX)) {
            return false to "Invalid phone number format"
        }
        return try {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(raw)}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true to "Opened Phone Dialer for $raw"
        } catch (e: Exception) {
            false to (e.localizedMessage ?: "No dialer app available")
        }
    }

    private fun triggerSmsIntent(payload: String?): Pair<Boolean, String> {
        val obj = runCatching { JSONObject(payload.orEmpty()) }.getOrNull()
            ?: return false to "Invalid SMS payload"
        val to = obj.optString("to").trim()
        val body = obj.optString("body").trim()
        if (!to.matches(PHONE_REGEX) || body.isBlank()) {
            return false to "SMS requires a valid number and message"
        }
        return try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(to)}")).apply {
                putExtra("sms_body", body)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true to "Opened SMS composer for $to"
        } catch (e: Exception) {
            false to (e.localizedMessage ?: "No messaging app available")
        }
    }

    private fun executeAccessibilityNav(action: RemoteAction): Pair<Boolean, String> {
        val service = PulseAccessibilityService.instance
            ?: return false to "Enable PulseLink Accessibility in Target Settings for system navigation"
        val ok = service.executeNavigationAction(action)
        return if (ok) true to "Executed ${action.title}"
        else false to "Action ${action.title} unsupported on this Android version"
    }

    @SuppressLint("WakelockTimeout")
    private fun wakeScreenAndTryUnlock(): Pair<Boolean, String> {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false to "PowerManager unavailable"
        val woken = runCatching {
            @Suppress("DEPRECATION")
            val flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                PowerManager.ACQUIRE_CAUSES_WAKEUP or
                PowerManager.ON_AFTER_RELEASE
            val wl = powerManager.newWakeLock(flags, "PulseLink:WakeScreen")
            wl.acquire(4_000L)
            true
        }.getOrDefault(false)

        if (!woken) {
            return false to "Unable to acquire wake lock"
        }

        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            ?: return true to "Screen woken"
        if (!km.isKeyguardLocked) {
            return true to "Screen woken (already unlocked)"
        }
        if (km.isKeyguardSecure) {
            return true to "Screen woken • Device PIN/biometric lock requires manual unlock"
        }

        val unlockIntent = Intent(context, WakeUnlockActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            )
        }
        val launched = runCatching {
            val accService = PulseAccessibilityService.instance
            if (accService != null) {
                accService.startActivity(unlockIntent)
            } else {
                context.startActivity(unlockIntent)
            }
            true
        }.getOrDefault(false)

        return if (launched) {
            true to "Screen woken & swipe lock dismiss triggered"
        } else {
            true to "Screen woken (enable Accessibility to dismiss swipe lock from background)"
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun captureCameraSnapshot(lens: String): Triple<Boolean, String, String?> =
        withContext(Dispatchers.IO) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return@withContext Triple(
                    false,
                    "Grant Camera permission on Target Listener screen first",
                    null
                )
            }
            val camManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return@withContext Triple(false, "CameraManager unavailable", null)
            val desiredFacing = if (lens == "FRONT") {
                CameraCharacteristics.LENS_FACING_FRONT
            } else {
                CameraCharacteristics.LENS_FACING_BACK
            }
            val camId = camManager.cameraIdList.firstOrNull { id ->
                camManager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == desiredFacing
            } ?: camManager.cameraIdList.firstOrNull()
                ?: return@withContext Triple(false, "No camera hardware available", null)

            val thread = HandlerThread("PulseCamSnap").apply { start() }
            val handler = Handler(thread.looper)
            val reader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 2)
            val jpegDeferred = CompletableDeferred<ByteArray?>()
            var openedCamera: CameraDevice? = null

            try {
                reader.setOnImageAvailableListener({ r ->
                    val image = runCatching { r.acquireLatestImage() }.getOrNull()
                    if (image != null) {
                        try {
                            val buf = image.planes[0].buffer
                            val bytes = ByteArray(buf.remaining())
                            buf.get(bytes)
                            if (!jpegDeferred.isCompleted) jpegDeferred.complete(bytes)
                        } finally {
                            image.close()
                        }
                    }
                }, handler)

                val cameraOpened = CompletableDeferred<CameraDevice?>()
                camManager.openCamera(camId, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        openedCamera = camera
                        if (!cameraOpened.isCompleted) cameraOpened.complete(camera)
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        if (!cameraOpened.isCompleted) cameraOpened.complete(null)
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        if (!cameraOpened.isCompleted) cameraOpened.complete(null)
                    }
                }, handler)

                val device = withTimeoutOrNull(5000L) { cameraOpened.await() }
                    ?: return@withContext Triple(false, "Timed out opening $lens camera", null)

                val sensorOrientation = runCatching {
                    camManager.getCameraCharacteristics(camId).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
                }.getOrDefault(0)

                @Suppress("DEPRECATION")
                device.createCaptureSession(
                    listOf(reader.surface),
                    object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(session: CameraCaptureSession) {
                            runCatching {
                                val req = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                    addTarget(reader.surface)
                                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                    set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                                    set(CaptureRequest.JPEG_ORIENTATION, sensorOrientation)
                                }.build()
                                session.capture(req, null, handler)
                            }.onFailure {
                                if (!jpegDeferred.isCompleted) jpegDeferred.complete(null)
                            }
                        }

                        override fun onConfigureFailed(session: CameraCaptureSession) {
                            if (!jpegDeferred.isCompleted) jpegDeferred.complete(null)
                        }
                    },
                    handler
                )

                val rawBytes = withTimeoutOrNull(7000L) { jpegDeferred.await() }
                    ?: return@withContext Triple(false, "Camera capture timed out", null)

                val compressed = downscaleJpeg(rawBytes)
                val b64 = Base64.encodeToString(compressed, Base64.NO_WRAP)
                Triple(true, "Captured $lens photo (${compressed.size / 1024} KB)", b64)
            } catch (e: Exception) {
                Triple(false, e.localizedMessage ?: "Camera capture error", null)
            } finally {
                runCatching { openedCamera?.close() }
                runCatching { reader.close() }
                thread.quitSafely()
            }
        }

    private fun downscaleJpeg(rawBytes: ByteArray): ByteArray {
        val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return rawBytes
        var scaled: Bitmap? = null
        return try {
            val maxDim = 640
            val scale = minOf(1f, maxDim.toFloat() / maxOf(bmp.width, bmp.height).coerceAtLeast(1))
            val target = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * scale).roundToInt().coerceAtLeast(1),
                    (bmp.height * scale).roundToInt().coerceAtLeast(1),
                    true
                ).also { scaled = it }
            } else bmp
            ByteArrayOutputStream().use { out ->
                target.compress(Bitmap.CompressFormat.JPEG, 70, out)
                out.toByteArray()
            }
        } finally {
            if (scaled != null && scaled !== bmp) scaled.recycle()
            bmp.recycle()
        }
    }

    private suspend fun executeSafeDiagnostic(rawCommand: String?): Triple<Boolean, String, String> =
        withContext(Dispatchers.IO) {
            val cmd = rawCommand?.trim().orEmpty()
            val argv: List<String> = when (cmd.lowercase()) {
                "uname -a", "uname" -> listOf("uname", "-a")
                "uptime" -> listOf("uptime")
                "id" -> listOf("id")
                "df -h", "df" -> listOf("df", "-h")
                "getprop model", "getprop ro.product.model" -> listOf("getprop", "ro.product.model")
                "getprop android", "getprop ro.build.version.release" -> listOf("getprop", "ro.build.version.release")
                "ip", "ip addr" -> listOf("ip", "addr")
                "termux-battery-status", "battery" -> {
                    val snap = inspector.captureTelemetry(torchOn, ringing)
                    val json = JSONObject().apply {
                        put("percentage", snap.batteryPct)
                        put("charging", snap.charging)
                        put("network", snap.networkTransport.name)
                        put("volumePct", snap.volumePct)
                        put("ringerMode", snap.ringerMode.name)
                    }.toString(2)
                    return@withContext Triple(true, "Device battery & link JSON", "$ battery\n$json")
                }
                else -> {
                    return@withContext Triple(
                        false,
                        "Full shell commands require Termux agent.py (Native APK allows safe diagnostics: uname -a, uptime, df -h, id, ip addr, battery)",
                        "$ $cmd\n[Native APK Safe Diagnostics Mode]\nSupported commands: uname -a | uptime | df -h | id | ip addr | battery\nTip: Run Termux agent.py for unrestricted Termux shell execution."
                    )
                }
            }

            runCatching {
                val proc = ProcessBuilder(argv)
                    .redirectErrorStream(true)
                    .start()
                val output = proc.inputStream.bufferedReader().readText().trim().take(8000)
                val code = proc.waitFor()
                Triple(code == 0, "Exit $code", "$ $cmd\n${output.ifBlank { "(no output)" }}")
            }.getOrElse { err ->
                Triple(false, err.localizedMessage ?: "Command failed", "$ $cmd\n${err.localizedMessage}")
            }
        }

    @SuppressLint("MissingPermission")
    private suspend fun captureCoarseLocation(): Triple<Boolean, String, RemoteLocationFix?> =
        withContext(Dispatchers.IO) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return@withContext Triple(
                    false,
                    "Grant Location permission on Target Listener screen for Locate Ping",
                    null
                )
            }
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                ?: return@withContext Triple(false, "LocationManager unavailable", null)

            val provider = when {
                lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                else -> LocationManager.PASSIVE_PROVIDER
            }

            val deferred = CompletableDeferred<Location?>()
            val cancelSignal = CancellationSignal()
            var legacyListener: LocationListener? = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    lm.getCurrentLocation(
                        provider,
                        cancelSignal,
                        ContextCompat.getMainExecutor(context)
                    ) { loc ->
                        if (!deferred.isCompleted) deferred.complete(loc)
                    }
                }.onFailure {
                    if (!deferred.isCompleted) deferred.complete(null)
                }
            } else {
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (!deferred.isCompleted) deferred.complete(location)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                    override fun onProviderEnabled(provider: String) = Unit
                    override fun onProviderDisabled(provider: String) = Unit
                }
                legacyListener = listener
                @Suppress("DEPRECATION")
                runCatching {
                    lm.requestSingleUpdate(provider, listener, context.mainLooper)
                }.onFailure {
                    if (!deferred.isCompleted) deferred.complete(null)
                }
            }

            val fresh = withTimeoutOrNull(4500L) { deferred.await() }
            if (fresh == null) {
                cancelSignal.cancel()
                legacyListener?.let { l -> runCatching { lm.removeUpdates(l) } }
            }

            val resolved = fresh
                ?: runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
                ?: runCatching { lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER) }.getOrNull()

            if (resolved == null) {
                return@withContext Triple(false, "No coarse location fix available yet", null)
            }

            val fix = RemoteLocationFix(
                latitude = resolved.latitude,
                longitude = resolved.longitude,
                accuracyMeters = resolved.accuracy,
                provider = resolved.provider ?: provider
            )
            val summary = String.format(
                Locale.US,
                "Fix: %.4f, %.4f (±%.0fm)",
                fix.latitude,
                fix.longitude,
                fix.accuracyMeters
            )
            Triple(true, summary, fix)
        }

    suspend fun captureFrontSnapBase64(): String? {
        val (ok, _, b64) = captureCameraSnapshot("FRONT")
        return if (ok) b64 else null
    }

    suspend fun captureFrontBurstJpegs(count: Int = 4, delayMs: Long = 380L): List<ByteArray> {
        val frames = mutableListOf<ByteArray>()
        repeat(count.coerceIn(1, 5)) { idx ->
            val (ok, _, b64) = captureCameraSnapshot("FRONT")
            if (ok && !b64.isNullOrBlank()) {
                runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()?.let { frames.add(it) }
            }
            if (idx < count - 1) delay(delayMs)
        }
        return frames
    }

    private fun applyDisplayBrightness(rawPayload: String?): Pair<Boolean, String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
            return false to "Grant 'Modify System Settings' permission on Target Listener screen first"
        }
        val raw = rawPayload?.trim().orEmpty()
        val obj = if (raw.startsWith("{")) runCatching { JSONObject(raw) }.getOrNull() else null
        val autoMode = obj?.optBoolean("auto", false) ?: raw.equals("AUTO", ignoreCase = true)
        return runCatching {
            val resolver = context.contentResolver
            if (autoMode) {
                Settings.System.putInt(
                    resolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                )
                true to "Adaptive brightness enabled"
            } else {
                val pct = (obj?.optInt("pct", 50) ?: raw.toIntOrNull() ?: 50).coerceIn(5, 100)
                val value = ((pct / 100f) * 255f).roundToInt().coerceIn(5, 255)
                Settings.System.putInt(
                    resolver,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
                Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, value)
                true to "Screen brightness set to $pct%"
            }
        }.getOrElse { err ->
            false to (err.localizedMessage ?: "Failed to update brightness")
        }
    }

    private fun applyDndFilterMode(rawPayload: String?): Pair<Boolean, String> {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return false to "NotificationManager unavailable"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !nm.isNotificationPolicyAccessGranted) {
            return false to "Grant Do Not Disturb Access on Target Listener screen first"
        }
        val mode = DndFilterMode.fromRaw(rawPayload)
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                nm.setInterruptionFilter(mode.interruptionFilter)
            }
            true to "DND set to ${mode.label}"
        }.getOrElse { err ->
            false to (err.localizedMessage ?: "Failed to update DND mode")
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun applyKeepAwake(rawPayload: String?): Pair<Boolean, String> {
        val raw = rawPayload?.trim().orEmpty()
        val enable = when {
            raw.equals("ON", ignoreCase = true) || raw.equals("TRUE", ignoreCase = true) -> true
            raw.equals("OFF", ignoreCase = true) || raw.equals("FALSE", ignoreCase = true) -> false
            else -> !isKeepAwakeActive
        }
        return if (enable) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                ?: return false to "PowerManager unavailable"
            runCatching {
                if (keepAwakeLock?.isHeld == true) keepAwakeLock?.release()
                @Suppress("DEPRECATION")
                val wl = pm.newWakeLock(
                    PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "PulseLink:KioskKeepAwake"
                )
                wl.setReferenceCounted(false)
                wl.acquire(60 * 60_000L)
                keepAwakeLock = wl
                true to "Keep-Awake active (1h auto-safety timeout)"
            }.getOrElse { err ->
                false to (err.localizedMessage ?: "Failed to acquire keep-awake lock")
            }
        } else {
            runCatching {
                if (keepAwakeLock?.isHeld == true) keepAwakeLock?.release()
                keepAwakeLock = null
            }
            true to "Keep-Awake released"
        }
    }

    private suspend fun queryInstalledLaunchableApps(): Triple<Boolean, String, List<RemoteAppInfo>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                val queryIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val resolveList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(queryIntent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(queryIntent, 0)
                }
                val seen = LinkedHashMap<String, RemoteAppInfo>()
                for (ri in resolveList) {
                    val pkg = ri.activityInfo?.packageName?.trim().orEmpty()
                    if (pkg.isBlank() || pkg == context.packageName || !PulseTopics.isValidPackageName(pkg)) continue
                    if (!seen.containsKey(pkg)) {
                        val label = runCatching { ri.loadLabel(pm).toString().trim() }
                            .getOrDefault(pkg)
                            .take(48)
                            .ifBlank { pkg }
                        seen[pkg] = RemoteAppInfo(label = label, packageName = pkg)
                    }
                }
                val sorted = seen.values.sortedBy { it.label.lowercase(Locale.US) }.take(80)
                Triple(true, "Loaded ${sorted.size} launchable apps", sorted)
            }.getOrElse { err ->
                Triple(false, err.localizedMessage ?: "Failed to query apps", emptyList())
            }
        }

    private fun launchInstalledApp(rawPayload: String?): Pair<Boolean, String> {
        val raw = rawPayload?.trim().orEmpty()
        val obj = if (raw.startsWith("{")) runCatching { JSONObject(raw) }.getOrNull() else null
        val pkg = (obj?.optString("pkg") ?: raw).trim()
        if (!PulseTopics.isValidPackageName(pkg)) {
            return false to "Invalid package name"
        }
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        } ?: return false to "App $pkg is not installed or has no launcher activity"
        return try {
            val accService = PulseAccessibilityService.instance
            if (accService != null) {
                accService.startActivity(launchIntent)
            } else {
                context.startActivity(launchIntent)
            }
            true to "Launched $pkg"
        } catch (e: Exception) {
            false to (e.localizedMessage ?: "Unable to launch $pkg")
        }
    }

    private suspend fun receiveEncryptedDrop(
        rawPayload: String?,
        secretPin: String
    ): Triple<Boolean, String, EncryptedDropEntry?> = withContext(Dispatchers.IO) {
        val raw = rawPayload?.trim().orEmpty()
        if (!raw.startsWith("{")) {
            return@withContext Triple(false, "Invalid drop payload", null)
        }
        val obj = runCatching { JSONObject(raw) }.getOrNull()
            ?: return@withContext Triple(false, "Malformed JSON drop payload", null)
        val safeName = PulseTopics.sanitizeDropFileName(obj.optString("name", "drop.bin"))
        val mime = PulseTopics.sanitizeDropMimeType(obj.optString("mime", "application/octet-stream"))
        val isNote = obj.optBoolean("isNote", false)
        val envelope = obj.optString("envelope", "").trim()
        val decrypted = BackupCrypto.decryptPinGcm(envelope, secretPin)
            .getOrElse { return@withContext Triple(false, it.localizedMessage ?: "Drop decryption failed", null) }

        if (decrypted.size > MAX_DROP_BYTES) {
            return@withContext Triple(false, "Drop exceeds 220 KB limit", null)
        }
        val dropsDir = File(context.filesDir, "drops").apply { mkdirs() }
        val uniqueFileName = "${System.currentTimeMillis()}_$safeName"
        val outFile = File(dropsDir, uniqueFileName)
        val dirCanonical = dropsDir.canonicalPath + File.separator
        if (!outFile.canonicalPath.startsWith(dirCanonical)) {
            return@withContext Triple(false, "Unsafe drop file path rejected", null)
        }
        outFile.writeBytes(decrypted)
        val noteText = if (isNote) String(decrypted, StandardCharsets.UTF_8).take(8000) else null
        val entry = EncryptedDropEntry(
            id = "drop_${UUID.randomUUID().toString().take(8)}",
            name = safeName,
            mimeType = mime,
            isNote = isNote,
            textContent = noteText,
            sizeBytes = decrypted.size,
            direction = "INBOUND",
            savedLocalPath = outFile.absolutePath
        )
        val label = if (isNote) "Encrypted note received (${decrypted.size} B)" else "Saved $safeName (${(decrypted.size / 1024).coerceAtLeast(1)} KB)"
        Triple(true, label, entry)
    }

    private companion object {
        val PHONE_REGEX = Regex("^[+0-9#*()][+0-9#*\\-() ]{2,19}$")
        const val MAX_DROP_BYTES = 225_000
    }
}
