package com.example.model

enum class DeviceRole {
    UNSET,
    CONTROLLER,
    TARGET;

    companion object {
        fun fromRaw(raw: String?): DeviceRole =
            entries.firstOrNull { it.name == raw } ?: UNSET
    }
}

enum class NetworkTransport {
    WIFI,
    CELLULAR,
    ETHERNET,
    OFFLINE;

    companion object {
        fun fromRaw(raw: String?): NetworkTransport =
            entries.firstOrNull { it.name == raw } ?: OFFLINE
    }
}

enum class RingerModeOption(val label: String) {
    NORMAL("Ring"),
    VIBRATE("Vibrate"),
    SILENT("Silent");

    companion object {
        fun fromRaw(raw: String?): RingerModeOption =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NORMAL
    }
}

enum class MqttConnectionPhase {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING
}

data class MqttLinkStatus(
    val phase: MqttConnectionPhase = MqttConnectionPhase.DISCONNECTED,
    val sessionPresent: Boolean = false,
    val reconnectAttempt: Int = 0,
    val nextRetrySeconds: Int = 0,
    val totalReconnects: Int = 0,
    val statusDetail: String = "Idle"
)

enum class CommandStatus {
    PENDING,
    EXECUTING,
    ACKED,
    FAILED;

    companion object {
        fun fromRaw(raw: String?): CommandStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class ConnectionEventType(val label: String) {
    PAIRED("One-Time Pairing Saved"),
    RECONNECTED("Auto-Reconnected"),
    LWT_OFFLINE("LWT Offline Detected"),
    TARGET_ONLINE("Target Online"),
    NETWORK_DROP("Network Interrupted"),
    NETWORK_RESTORED("Network Restored"),
    BOOT_RECOVERY("Boot Auto-Recovery"),
    SERVICE_STARTED("Foreground Listener Armed"),
    COMMAND_EXECUTED("Command Executed"),
    COMMAND_FAILED("Command Failed"),
    MOTION_DETECTED("Motion Guard Alert");

    companion object {
        fun fromRaw(raw: String?): ConnectionEventType =
            entries.firstOrNull { it.name == raw } ?: RECONNECTED
    }
}

enum class RemoteAction(val title: String) {
    MEDIA_PLAY_PAUSE("Play / Pause"),
    MEDIA_NEXT("Next Track"),
    MEDIA_PREV("Previous Track"),
    VOLUME_UP("Volume Up"),
    VOLUME_DOWN("Volume Down"),
    VOLUME_SET("Set Volume"),
    TORCH_ON("Flashlight On"),
    TORCH_OFF("Flashlight Off"),
    FIND_RING_START("Ring Target"),
    FIND_RING_STOP("Stop Ringing"),
    RINGER_MODE("Ringer Mode"),
    VIBRATE_PATTERN("Custom Vibration"),
    TTS_SPEAK("Speak Aloud (TTS)"),
    CLIPBOARD_PUSH("Push Clipboard"),
    CLIPBOARD_PULL("Pull Clipboard"),
    OPEN_URL("Open HTTPS Link"),
    CALL_DIAL("Trigger Call"),
    SMS_COMPOSE("Send SMS"),
    CAMERA_SNAP("Camera Capture"),
    STREAM_START("Start Live Stream"),
    STREAM_STOP("Stop Live Stream"),
    STREAM_ZOOM("Stream Zoom"),
    GUARD_MODE("Motion Guard Mode"),
    NOTIF_DISMISS("Dismiss Notification"),
    SHELL_EXEC("Shell / Diagnostics"),
    LOCATE_PING("Locate Target"),
    NAV_BACK("Back"),
    NAV_HOME("Home"),
    NAV_RECENTS("Recents"),
    NAV_NOTIFICATIONS("Notifications"),
    NAV_LOCK("Lock Screen"),
    WAKE_SCREEN("Wake / Unlock"),
    PING("Latency Ping");

    companion object {
        fun fromRaw(raw: String?): RemoteAction {
            val normalized = raw?.trim().orEmpty()
            return when {
                normalized.equals("start_live_stream", ignoreCase = true) -> STREAM_START
                normalized.equals("stop_live_stream", ignoreCase = true) -> STREAM_STOP
                else -> entries.firstOrNull { it.name.equals(normalized, ignoreCase = true) } ?: PING
            }
        }
    }
}

enum class GuardSensitivity(
    val label: String,
    val pixelDeltaThreshold: Int,
    val motionPctThreshold: Int
) {
    LOW("Low", 30, 26),
    MEDIUM("Med", 22, 16),
    HIGH("High", 14, 9);

    companion object {
        fun fromRaw(raw: String?): GuardSensitivity =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: MEDIUM
    }
}

enum class CameraLensOption(val label: String) {
    BACK("Back"),
    FRONT("Front");

    companion object {
        fun fromRaw(raw: String?): CameraLensOption =
            if (raw?.trim().equals("FRONT", ignoreCase = true)) FRONT else BACK
    }
}

enum class StreamQuality(
    val label: String,
    val width: Int,
    val height: Int,
    val jpegQuality: Int,
    val frameIntervalMs: Long,
    val audioSampleRateHz: Int
) {
    LOW(
        label = "Low Data",
        width = 320,
        height = 240,
        jpegQuality = 48,
        frameIntervalMs = 240L,
        audioSampleRateHz = 8000
    ),
    MEDIUM(
        label = "Medium Data",
        width = 640,
        height = 480,
        jpegQuality = 65,
        frameIntervalMs = 125L,
        audioSampleRateHz = 16000
    );

    companion object {
        fun fromRaw(raw: String?): StreamQuality =
            if (raw?.trim().equals("MEDIUM", ignoreCase = true)) MEDIUM else LOW
    }
}

enum class StreamAutoStopOption(val minutes: Int, val label: String) {
    FIVE_MIN(5, "Timer: 5m"),
    TEN_MIN(10, "Timer: 10m"),
    THREE_MIN(3, "Timer: 3m"),
    OFF(0, "Timer: Off");

    fun next(): StreamAutoStopOption = when (this) {
        FIVE_MIN -> TEN_MIN
        TEN_MIN -> THREE_MIN
        THREE_MIN -> OFF
        OFF -> FIVE_MIN
    }

    companion object {
        fun fromMinutes(minutes: Int): StreamAutoStopOption =
            entries.firstOrNull { it.minutes == minutes } ?: FIVE_MIN
    }
}

enum class StreamVideoState(val label: String) {
    IDLE("Idle"),
    STARTING("Connecting"),
    STREAMING("Live"),
    STOPPED("Stopped"),
    ERROR("Error");

    companion object {
        fun fromRaw(raw: String?): StreamVideoState =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: IDLE
    }
}

enum class StreamAudioState(val label: String) {
    IDLE("Idle"),
    STREAMING("Live Audio"),
    MUTED("Muted"),
    STOPPED("Stopped"),
    DENIED("Mic Denied"),
    UNAVAILABLE("No Audio");

    companion object {
        fun fromRaw(raw: String?): StreamAudioState =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: IDLE
    }
}

data class CustomMacroStep(
    val action: RemoteAction,
    val payload: String = ""
)

data class CustomMacro(
    val id: String,
    val name: String,
    val steps: List<CustomMacroStep>
)

data class MirroredNotification(
    val id: String,
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val otpCode: String?,
    val postedAtMs: Long
)

data class MotionAlertEvent(
    val id: String,
    val scorePct: Int,
    val lens: CameraLensOption,
    val jpegBytes: ByteArray?,
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class SavedTargetDevice(
    val deviceId: String,
    val secretPin: String,
    val displayName: String,
    val addedAtMs: Long = System.currentTimeMillis()
)

data class TargetLocalIdentity(
    val deviceId: String,
    val secretPin: String,
    val displayName: String,
    val armed: Boolean,
    val notifOtpOnly: Boolean = false
)

data class PersistentStoreSnapshot(
    val role: DeviceRole = DeviceRole.UNSET,
    val activeTargetId: String = "",
    val controllerClientId: String = "",
    val savedTargets: List<SavedTargetDevice> = emptyList(),
    val targetIdentity: TargetLocalIdentity = TargetLocalIdentity("", "", "Target Phone", false),
    val autoReconnectEnabled: Boolean = true,
    val bootRecoveryPending: Boolean = false,
    val customMacros: List<CustomMacro> = emptyList(),
    val customBrokerUrl: String = ""
) {
    val activeTarget: SavedTargetDevice?
        get() = savedTargets.firstOrNull { it.deviceId == activeTargetId } ?: savedTargets.firstOrNull()

    val effectiveBrokerUrl: String
        get() = customBrokerUrl.ifBlank { "wss://broker.hivemq.com:8884/mqtt" }
}

data class TargetTelemetrySnapshot(
    val batteryPct: Int = 100,
    val charging: Boolean = false,
    val networkTransport: NetworkTransport = NetworkTransport.WIFI,
    val torchOn: Boolean = false,
    val volumePct: Int = 50,
    val ringing: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val ringerMode: RingerModeOption = RingerModeOption.NORMAL,
    val clipboardText: String = "",
    val updatedAtMs: Long = System.currentTimeMillis(),
    val storageFreeMb: Int = 0,
    val ramFreePct: Int = 0,
    val batteryTempTenthsC: Int = 0
)

data class RemoteCapturedPhoto(
    val commandId: String,
    val lens: String,
    val jpegBytes: ByteArray,
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class RemoteLocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val provider: String,
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class RemoteVideoFrame(
    val seq: Long,
    val lens: CameraLensOption,
    val quality: StreamQuality,
    val jpegBytes: ByteArray,
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class RemoteAudioChunk(
    val seq: Long,
    val sampleRateHz: Int,
    val ulawBytes: ByteArray,
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class RemoteStreamStatus(
    val videoState: StreamVideoState = StreamVideoState.IDLE,
    val audioState: StreamAudioState = StreamAudioState.IDLE,
    val lens: CameraLensOption = CameraLensOption.BACK,
    val quality: StreamQuality = StreamQuality.LOW,
    val message: String = "Stream idle",
    val updatedAtMs: Long = System.currentTimeMillis(),
    val autoStopMin: Int = 5,
    val zoomRatio: Float = 1.0f
)

data class CommandRecord(
    val id: String,
    val action: RemoteAction,
    val payload: String? = null,
    val status: CommandStatus = CommandStatus.PENDING,
    val resultMessage: String = "Queued via persistent MQTT session",
    val timestampMs: Long = System.currentTimeMillis()
)

data class ConnectionEventRecord(
    val id: String,
    val eventType: ConnectionEventType,
    val detail: String,
    val timestampMs: Long = System.currentTimeMillis()
)
