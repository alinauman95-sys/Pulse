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
    val statusDetail: String = "Idle",
    val activeBrokerUrl: String = ""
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
    MOTION_DETECTED("Motion Guard Alert"),
    LOW_BATTERY_PANIC("Low-Battery Panic Fix"),
    GEOFENCE_ALERT("Geofence Breach Alert"),
    INTRUDER_ALERT("Intruder / Anti-Theft Alert"),
    PIN_ROTATED("Secret PIN Rotated"),
    FILE_DROP("Encrypted File Drop"),
    SCREEN_CAST("Remote Display Session"),
    AUTOMATION_TRIGGERED("Automation Rule Fired"),
    ACCESS_DENIED("Scoped Access Denied"),
    BROKER_FAILOVER("Broker Failover Switched"),
    NETWORK_CHANGE("Target Network Changed"),
    SOUND_ALERT("Ambient Sound Spike Alert"),
    PERMISSION_REVOKED("Target Permission Revoked"),
    SOS_TRIGGERED("Shake-to-SOS Emergency Alert");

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
    STREAM_NC("Audio Noise Cancel"),
    GUARD_MODE("Motion Guard Mode"),
    SOUND_GUARD("Ambient Sound Guard"),
    NOTIF_DISMISS("Dismiss Notification"),
    NOTIF_REPLY("Reply to Notification"),
    NOTIF_ACTION("Run Notification Action"),
    SHELL_EXEC("Shell / Diagnostics"),
    LOCATE_PING("Locate Target"),
    NAV_BACK("Back"),
    NAV_HOME("Home"),
    NAV_RECENTS("Recents"),
    NAV_NOTIFICATIONS("Notifications"),
    NAV_LOCK("Lock Screen"),
    WAKE_SCREEN("Wake / Unlock"),
    INTRUDER_WATCH("Anti-Theft Watch"),
    APP_LIST("Fetch Installed Apps"),
    APP_LAUNCH("Launch Remote App"),
    FILE_DROP("Encrypted File / Note Drop"),
    PIN_ROTATE("Rotate Secret PIN"),
    SCREEN_START("Start Display Mirror"),
    SCREEN_STOP("Stop Display Mirror"),
    SCREEN_TOUCH("Remote Screen Tap"),
    SCREEN_SWIPE("Remote Screen Swipe"),
    SCREEN_TYPE("Type Text on Screen"),
    SCREEN_KEY("Remote Keyboard Key"),
    RULES_SYNC("Sync Smart Rules"),
    DISPLAY_STATUS("Read Display & Kiosk Status"),
    DISPLAY_BRIGHTNESS("Set Screen Brightness"),
    DND_MODE("Do Not Disturb Mode"),
    KEEP_AWAKE("Keep Screen Awake"),
    BROWSE_FILES("Browse Shared Files"),
    FILE_PULL("Pull Remote File"),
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
    val postedAtMs: Long,
    val canReply: Boolean = false,
    val quickActions: List<String> = emptyList()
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

data class TargetAutomationRules(
    val lowBatteryPanicEnabled: Boolean = true,
    val lowBatteryThresholdPct: Int = 15,
    val lowBatteryThrottleEnabled: Boolean = true,
    val shakeSosEnabled: Boolean = false,
    val nightScheduleEnabled: Boolean = false,
    val nightStartHour: Int = 23,
    val nightStartMinute: Int = 0,
    val nightEndHour: Int = 7,
    val nightEndMinute: Int = 0,
    val nightArmGuard: Boolean = true,
    val nightSilenceRinger: Boolean = true
)

data class GeofenceConfig(
    val enabled: Boolean = false,
    val centerLat: Double = 0.0,
    val centerLon: Double = 0.0,
    val radiusMeters: Int = 500,
    val autoPollMinutes: Int = 0
)

data class GeofenceZone(
    val id: String,
    val name: String,
    val centerLat: Double,
    val centerLon: Double,
    val radiusMeters: Int = 350,
    val enabled: Boolean = true,
    val alertOnEnter: Boolean = true,
    val alertOnExit: Boolean = true
)

enum class AlertTier(val label: String) {
    CRITICAL("Critical (SOS / Intruder)"),
    WARNING("Warning (Motion / Sound / Fence)"),
    INFO("Info (Network / Status)")
}

data class AlertPreferences(
    val quietHoursEnabled: Boolean = false,
    val quietStartHour: Int = 23,
    val quietStartMinute: Int = 0,
    val quietEndHour: Int = 7,
    val quietEndMinute: Int = 0,
    val vibrateOnCritical: Boolean = true,
    val soundOnWarning: Boolean = true,
    val vibrateOnWarning: Boolean = true,
    val soundOnInfo: Boolean = false,
    val suppressInfoInQuietHours: Boolean = true
)

data class TargetPermissionSnapshot(
    val cameraGranted: Boolean = true,
    val micGranted: Boolean = true,
    val locationGranted: Boolean = true,
    val accessibilityEnabled: Boolean = false,
    val notificationAccessEnabled: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class ClipboardHistoryItem(
    val id: String,
    val text: String,
    val source: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class UptimeDigestSummary(
    val uptimePct: Float = 100f,
    val disconnectCount: Int = 0,
    val batteryDrainPctPerHour: Float = 0f,
    val peakTempC: Float = 0f,
    val minBatteryPct: Int = -1,
    val topAlertLabel: String = "None",
    val sampleCount: Int = 0
)

enum class AudioLoopSource(val label: String) {
    LIVE_STREAM("Live Stream Audio"),
    MIC_LOOP("Local Mic Loop");

    companion object {
        fun fromRaw(raw: String?): AudioLoopSource =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: LIVE_STREAM
    }
}

data class AudioLoopConfig(
    val retentionHours: Int = 24,
    val segmentSeconds: Int = 30,
    val maxClips: Int = 120,
    val source: AudioLoopSource = AudioLoopSource.LIVE_STREAM,
    val skipSilence: Boolean = true,
    val wifiOnly: Boolean = false,
    val autoStartWithStream: Boolean = false
)

data class BackupImportSummary(
    val importedTargets: Int,
    val importedMacros: Int,
    val updatedBroker: Boolean,
    val importedRules: Int = 0
)

data class IntruderWatchConfig(
    val armed: Boolean = false,
    val watchCharger: Boolean = true,
    val watchPickup: Boolean = true,
    val captureFrontSnap: Boolean = true,
    val soundAlarm: Boolean = false
)

data class IntruderAlertEvent(
    val id: String,
    val reason: String,
    val message: String,
    val jpegBytes: ByteArray?,
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class RemoteAppInfo(
    val label: String,
    val packageName: String
)

data class EncryptedDropEntry(
    val id: String,
    val name: String,
    val mimeType: String,
    val isNote: Boolean,
    val textContent: String?,
    val sizeBytes: Int,
    val direction: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val savedLocalPath: String? = null
)

data class ControllerSecurityConfig(
    val appLockEnabled: Boolean = false,
    val confirmSensitiveCommands: Boolean = true,
    val autoPromptBiometric: Boolean = true,
    val passcodeHash: String = "",
    val passcodeSalt: String = ""
) {
    val hasCustomPasscode: Boolean
        get() = passcodeHash.isNotBlank() && passcodeSalt.isNotBlank()
}

enum class AutomationTrigger(val label: String, val unitHint: String) {
    BATTERY_BELOW("Battery Below", "%"),
    CHARGER_UNPLUGGED("Charger Unplugged", ""),
    CHARGER_PLUGGED("Charger Plugged In", ""),
    TEMP_ABOVE("Temp Above", "°C"),
    SCHEDULE_WINDOW("Time Window", "HH:MM-HH:MM");

    companion object {
        fun fromRaw(raw: String?): AutomationTrigger =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: BATTERY_BELOW
    }
}

enum class AutomationThenAction(val label: String) {
    LOCATE_PING("Locate Ping"),
    ARM_GUARD("Arm Motion Guard"),
    ARM_ANTI_THEFT("Arm Anti-Theft Watch"),
    SILENCE_RINGER("Vibrate / Silence Ringer"),
    SOUND_ALARM("Sound Alarm"),
    STOP_ALARM("Stop Alarm");

    companion object {
        fun fromRaw(raw: String?): AutomationThenAction =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: LOCATE_PING
    }
}

enum class RemoteKeyboardKey(val label: String, val code: String) {
    ENTER("Enter", "ENTER"),
    BACKSPACE("Backspace", "BACKSPACE"),
    SELECT_ALL("Select All", "SELECT_ALL"),
    CLEAR("Clear", "CLEAR"),
    PASTE("Paste", "PASTE");

    companion object {
        fun fromRaw(raw: String?): RemoteKeyboardKey =
            entries.firstOrNull {
                it.code.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true)
            } ?: ENTER
    }
}

data class SmartAutomationRule(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val trigger: AutomationTrigger = AutomationTrigger.BATTERY_BELOW,
    val thresholdValue: Int = 15,
    val scheduleWindow: String = "23:00-07:00",
    val thenAction: AutomationThenAction = AutomationThenAction.LOCATE_PING,
    val cooldownMinutes: Int = 5
)

data class TelemetrySample(
    val timestampMs: Long,
    val batteryPct: Int,
    val tempC: Float,
    val ramFreePct: Int
)

data class TelemetryAlertConfig(
    val enabled: Boolean = true,
    val thermalThresholdC: Float = 42.0f,
    val lowBatteryThresholdPct: Int = 15
)

data class MultiTargetStatus(
    val deviceId: String,
    val displayName: String,
    val online: Boolean = false,
    val presenceSource: String = "UNKNOWN",
    val batteryPct: Int? = null,
    val charging: Boolean = false,
    val tempC: Float = 0f,
    val ramFreePct: Int = 0,
    val networkTransport: NetworkTransport = NetworkTransport.OFFLINE,
    val torchOn: Boolean = false,
    val ringing: Boolean = false,
    val lastSeenMs: Long = 0L
)

enum class AccessScopeProfile(val label: String, val summary: String) {
    MONITOR_ONLY(
        "Monitor Only",
        "Telemetry, Locate Ping, Camera Snap, Live Stream, Screen View & Browse Files"
    ),
    STANDARD(
        "Standard Control",
        "Media, Volume, Torch, Ring, Display/DND & Drops — blocks PIN rotation, Lock, Dial/SMS, App Launch & Nav"
    ),
    ADMIN(
        "Full Admin",
        "Unrestricted control over all paired device features"
    );

    companion object {
        fun fromRaw(raw: String?): AccessScopeProfile =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: MONITOR_ONLY
    }
}

data class GuestAccessConfig(
    val enabled: Boolean = false,
    val guestPin: String = "",
    val scope: AccessScopeProfile = AccessScopeProfile.MONITOR_ONLY,
    val expiresAtMs: Long = 0L,
    val label: String = "Guest"
) {
    fun isCurrentlyActive(nowMs: Long = System.currentTimeMillis()): Boolean =
        enabled && guestPin.length >= 8 && (expiresAtMs <= 0L || nowMs < expiresAtMs)
}

enum class DndFilterMode(val label: String, val interruptionFilter: Int) {
    ALL("Off (All)", 1),
    PRIORITY("Priority Only", 2),
    ALARMS("Alarms Only", 4),
    NONE("Total Silence", 3);

    companion object {
        fun fromRaw(raw: String?): DndFilterMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: ALL

        fun fromInterruptionFilter(filter: Int): DndFilterMode =
            entries.firstOrNull { it.interruptionFilter == filter } ?: ALL
    }
}

data class DisplayKioskState(
    val brightnessPct: Int = 50,
    val autoBrightness: Boolean = false,
    val canWriteSettings: Boolean = false,
    val dndMode: DndFilterMode = DndFilterMode.ALL,
    val dndPolicyGranted: Boolean = false,
    val keepAwake: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class IncidentClipFrame(
    val frameIndex: Int,
    val jpegBytes: ByteArray,
    val capturedAtMs: Long
)

data class IncidentClip(
    val clipId: String,
    val source: String,
    val reason: String,
    val lens: CameraLensOption,
    val frames: List<IncidentClipFrame>,
    val expectedFrames: Int = 4,
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class RemoteFileItem(
    val id: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val modifiedAtMs: Long,
    val source: String
)

data class LanEndpointInfo(
    val host: String,
    val port: Int,
    val sessionToken: String,
    val expiresAtMs: Long
)

enum class RetentionDays(val days: Int, val label: String) {
    SEVEN(7, "7d"),
    FOURTEEN(14, "14d"),
    THIRTY(30, "30d"),
    NEVER(0, "Never");

    companion object {
        fun fromDays(days: Int): RetentionDays =
            entries.firstOrNull { it.days == days } ?: THIRTY
    }
}

data class RetentionConfig(
    val clipsDays: RetentionDays = RetentionDays.FOURTEEN,
    val trailDays: RetentionDays = RetentionDays.THIRTY,
    val timelineDays: RetentionDays = RetentionDays.THIRTY
) {
    fun isExpired(timestampMs: Long, rule: RetentionDays, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (rule.days <= 0 || timestampMs <= 0L) return false
        val maxAgeMs = rule.days.toLong() * 86_400_000L
        return (nowMs - timestampMs) > maxAgeMs
    }
}

data class QueuedCommand(
    val id: String,
    val targetDeviceId: String,
    val action: RemoteAction,
    val payload: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val expiresAtMs: Long = System.currentTimeMillis() + 30L * 60_000L
) {
    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        expiresAtMs in 1..nowMs
}

enum class DiagnosticSeverity {
    OK,
    WARN,
    ERROR
}

enum class DiagnosticAction {
    NONE,
    RECONNECT,
    BATTERY_SETTINGS,
    APP_SETTINGS,
    NOTIFICATION_ACCESS,
    ACCESSIBILITY_SETTINGS
}

data class DiagnosticCheckItem(
    val id: String,
    val title: String,
    val detail: String,
    val severity: DiagnosticSeverity,
    val action: DiagnosticAction = DiagnosticAction.NONE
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
    val customBrokerUrl: String = "",
    val backupBrokerUrls: List<String> = emptyList(),
    val brokerUsername: String = "",
    val brokerPassword: String = "",
    val targetAutomationRules: TargetAutomationRules = TargetAutomationRules(),
    val geofence: GeofenceConfig = GeofenceConfig(),
    val intruderWatch: IntruderWatchConfig = IntruderWatchConfig(),
    val controllerSecurity: ControllerSecurityConfig = ControllerSecurityConfig(),
    val smartRules: List<SmartAutomationRule> = emptyList(),
    val telemetryAlertConfig: TelemetryAlertConfig = TelemetryAlertConfig(),
    val guestAccess: GuestAccessConfig = GuestAccessConfig(),
    val targetSharedFolderUri: String = "",
    val locationTrailMinutes: Int = 0,
    val retentionConfig: RetentionConfig = RetentionConfig(),
    val autoQueueWhenOffline: Boolean = true,
    val queuedCommands: List<QueuedCommand> = emptyList(),
    val alertPreferences: AlertPreferences = AlertPreferences(),
    val geofenceZones: List<GeofenceZone> = emptyList(),
    val audioLoopConfig: AudioLoopConfig = AudioLoopConfig()
) {
    val activeTarget: SavedTargetDevice?
        get() = savedTargets.firstOrNull { it.deviceId == activeTargetId } ?: savedTargets.firstOrNull()

    val effectiveBrokerUrl: String
        get() = customBrokerUrl.ifBlank { "wss://broker.hivemq.com:8884/mqtt" }

    val allBrokerUrls: List<String>
        get() = buildList {
            add(effectiveBrokerUrl)
            backupBrokerUrls.forEach { backup ->
                if (backup.isNotBlank() && !contains(backup)) add(backup)
            }
        }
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
    val zoomRatio: Float = 1.0f,
    val noiseCancellation: Boolean = true
)

data class RemoteScreenFrame(
    val seq: Long,
    val quality: StreamQuality,
    val width: Int,
    val height: Int,
    val jpegBytes: ByteArray,
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class RemoteScreenStatus(
    val videoState: StreamVideoState = StreamVideoState.IDLE,
    val quality: StreamQuality = StreamQuality.LOW,
    val needsConsent: Boolean = false,
    val message: String = "Display mirror idle",
    val updatedAtMs: Long = System.currentTimeMillis()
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
