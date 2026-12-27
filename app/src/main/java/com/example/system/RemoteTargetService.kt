package com.example.system

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.BackupCrypto
import com.example.data.PairingStore
import com.example.model.AutomationThenAction
import com.example.model.AutomationTrigger
import com.example.model.CameraLensOption
import com.example.model.CommandRecord
import com.example.model.CommandStatus
import com.example.model.ConnectionEventRecord
import com.example.model.ConnectionEventType
import com.example.model.DeviceRole
import com.example.model.EncryptedDropEntry
import com.example.model.GuardSensitivity
import com.example.model.IntruderWatchConfig
import com.example.model.MqttConnectionPhase
import com.example.model.MqttLinkStatus
import com.example.model.NetworkTransport
import com.example.model.RemoteAction
import com.example.model.RemoteScreenStatus
import com.example.model.RemoteStreamStatus
import com.example.model.RingerModeOption
import com.example.model.SmartAutomationRule
import com.example.model.StreamAudioState
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import com.example.model.TargetTelemetrySnapshot
import com.example.mqtt.CryptoAuth
import com.example.mqtt.MqttTopicSubscription
import com.example.mqtt.MqttWebSocketClient
import com.example.mqtt.MqttWillConfig
import com.example.mqtt.PulseTopics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Calendar
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.sqrt

data class TargetServiceRuntimeState(
    val running: Boolean = false,
    val deviceId: String = "",
    val mqttStatus: MqttLinkStatus = MqttLinkStatus(),
    val networkTransport: NetworkTransport = NetworkTransport.WIFI,
    val lastCommandFeedback: String = "Idle",
    val recentCommands: List<CommandRecord> = emptyList(),
    val recentEvents: List<ConnectionEventRecord> = emptyList(),
    val liveStreaming: Boolean = false,
    val streamLens: CameraLensOption = CameraLensOption.BACK,
    val streamAudioActive: Boolean = false,
    val streamStatusMessage: String = "",
    val guardArmed: Boolean = false,
    val guardLens: CameraLensOption = CameraLensOption.BACK,
    val guardStatusMessage: String = "",
    val intruderWatchArmed: Boolean = false,
    val intruderStatusMessage: String = "",
    val receivedDrops: List<EncryptedDropEntry> = emptyList(),
    val screenCasting: Boolean = false,
    val lanServerEndpoint: String = "",
    val locationTrailActive: Boolean = false,
    val soundGuardArmed: Boolean = false,
    val soundGuardStatusMessage: String = "Sound Guard standby"
)

class RemoteTargetService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var store: PairingStore
    private lateinit var inspector: TargetDeviceInspector
    private lateinit var lanFileManager: LanFileTransferManager
    private lateinit var liveStreamer: TargetLiveStreamer
    private lateinit var motionGuard: TargetMotionGuard
    private lateinit var soundGuard: TargetSoundGuard
    private lateinit var shakeSosDetector: ShakeSosDetector
    private lateinit var intercomPlayer: ControllerAudioPlayer
    private lateinit var executor: TargetCommandExecutor
    private lateinit var mqttClient: MqttWebSocketClient

    private var heartbeatJob: Job? = null
    private var locationTrailJob: Job? = null
    private var messageCollectorJob: Job? = null
    private var statusCollectorJob: Job? = null
    private var streamAutoStopJob: Job? = null
    private var deterrentJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var powerDisconnectReceiver: BroadcastReceiver? = null
    private var smartPowerReceiver: BroadcastReceiver? = null
    private var sensorManager: SensorManager? = null
    private var pickupSensorListener: SensorEventListener? = null
    @Volatile
    private var intruderArmedSinceMs: Long = 0L
    @Volatile
    private var lastIntruderAlertMs: Long = 0L
    private var lastAccelMagnitude: Float = 9.81f
    private var consecutivePickupSpikes: Int = 0
    @Volatile
    private var lastObservedCharging: Boolean? = null
    private val smartRuleCooldowns = ConcurrentHashMap<String, Long>()

    private var activeDeviceId: String = ""
    private var activeSecretPin: String = ""
    private var activeDisplayName: String = ""
    private var activeBrokerConfigKey: String = ""
    private var activeTrailMinutes: Int = 0
    private var hadNetworkDrop: Boolean = false
    private var lastKnownTransport: NetworkTransport = NetworkTransport.WIFI
    private val processedCommandIds = LinkedHashSet<String>()
    private val processedCommandOrder = ArrayDeque<String>()
    private val processedIntercomIds = LinkedHashSet<String>()
    private val processedIntercomOrder = ArrayDeque<String>()
    private val commandDedupLock = Any()
    @Volatile
    private var lowBatteryPanicDispatched = false
    private var nightScheduleAppliedWindowActive: Boolean? = null
    private var nightScheduleAutoArmedGuard = false
    private var lastPublishedPermissions: com.example.model.TargetPermissionSnapshot? = null
    private var lastPermissionPushAtMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        activeServiceInstance = this
        store = PairingStore(applicationContext)
        inspector = TargetDeviceInspector(applicationContext)
        mqttClient = MqttWebSocketClient()
        intercomPlayer = ControllerAudioPlayer()
        shakeSosDetector = ShakeSosDetector(applicationContext) {
            triggerEmergencySos("SHAKE_SOS")
        }
        lanFileManager = LanFileTransferManager(
            context = applicationContext,
            onUploadedViaLan = { name, sizeBytes, savedPath ->
                val entry = EncryptedDropEntry(
                    id = "lan_${UUID.randomUUID().toString().take(8)}",
                    name = name,
                    mimeType = "application/octet-stream",
                    isNote = false,
                    textContent = null,
                    sizeBytes = sizeBytes,
                    direction = "INBOUND",
                    savedLocalPath = savedPath
                )
                val updatedDrops = (listOf(entry) + _runtimeState.value.receivedDrops).take(15)
                _runtimeState.value = _runtimeState.value.copy(
                    receivedDrops = updatedDrops,
                    lastCommandFeedback = "LAN upload received: $name (${(sizeBytes / 1024).coerceAtLeast(1)} KB)"
                )
                appendEvent(ConnectionEventType.FILE_DROP, "Fast LAN upload received: $name ($sizeBytes B)")
            }
        )
        liveStreamer = TargetLiveStreamer(
            context = applicationContext,
            onVideoFrame = { seq, lens, quality, b64Jpeg ->
                if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return@TargetLiveStreamer
                val frameJson = PulseTopics.buildSignedVideoFrameJson(
                    frameId = "vf_${seq}_${System.currentTimeMillis()}",
                    seq = seq,
                    lens = lens,
                    quality = quality,
                    base64Jpeg = b64Jpeg,
                    secretPin = activeSecretPin
                )
                mqttClient.publish(PulseTopics.media(activeDeviceId), frameJson, qos = 0, retain = false)
            },
            onAudioChunk = { seq, rateHz, b64Ulaw ->
                if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return@TargetLiveStreamer
                val chunkJson = PulseTopics.buildSignedAudioChunkJson(
                    chunkId = "ac_${seq}_${System.currentTimeMillis()}",
                    seq = seq,
                    sampleRateHz = rateHz,
                    base64Ulaw = b64Ulaw,
                    secretPin = activeSecretPin
                )
                mqttClient.publish(PulseTopics.media(activeDeviceId), chunkJson, qos = 0, retain = false)
            },
            onStatusChanged = { status ->
                val isLive = status.videoState == StreamVideoState.STREAMING || status.videoState == StreamVideoState.STARTING
                if (!isLive) {
                    streamAutoStopJob?.cancel()
                    streamAutoStopJob = null
                }
                val audioLive = isLive && status.audioState == StreamAudioState.STREAMING
                _runtimeState.value = _runtimeState.value.copy(
                    liveStreaming = isLive,
                    streamLens = status.lens,
                    streamAudioActive = audioLive,
                    streamStatusMessage = status.message
                )
                if (activeDeviceId.isNotBlank() && activeSecretPin.isNotBlank()) {
                    val statusJson = PulseTopics.buildSignedStreamStatusJson(
                        statusId = "ss_${UUID.randomUUID().toString().take(8)}",
                        status = status,
                        secretPin = activeSecretPin
                    )
                    mqttClient.publish(PulseTopics.media(activeDeviceId), statusJson, qos = 1, retain = false)
                }
            }
        )
        motionGuard = TargetMotionGuard(
            context = applicationContext,
            onMotionDetected = { scorePct, lens, b64Jpeg, sirenEnabled ->
                if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return@TargetMotionGuard
                val alertId = "ma_${UUID.randomUUID().toString().take(8)}"
                val alertJson = PulseTopics.buildSignedMotionAlertJson(
                    alertId = alertId,
                    scorePct = scorePct,
                    lens = lens,
                    base64Jpeg = b64Jpeg,
                    secretPin = activeSecretPin
                )
                mqttClient.publish(PulseTopics.media(activeDeviceId), alertJson, qos = 1, retain = false)
                if (sirenEnabled) {
                    triggerDeterrentBurst(lens)
                }
                appendEvent(
                    ConnectionEventType.MOTION_DETECTED,
                    if (sirenEnabled) {
                        "Motion Guard triggered ($scorePct% on ${lens.label}) • Siren + strobe burst"
                    } else {
                        "Motion Guard triggered ($scorePct% on ${lens.label} camera)"
                    }
                )
            },
            onGuardStatusChanged = { armed, lens, message ->
                _runtimeState.value = _runtimeState.value.copy(
                    guardArmed = armed,
                    guardLens = lens,
                    guardStatusMessage = message
                )
                if (activeDeviceId.isNotBlank() && activeSecretPin.isNotBlank()) {
                    val statusJson = PulseTopics.buildSignedGuardStatusJson(
                        statusId = "gs_${UUID.randomUUID().toString().take(8)}",
                        armed = armed,
                        lens = lens,
                        message = message,
                        secretPin = activeSecretPin
                    )
                    mqttClient.publish(PulseTopics.media(activeDeviceId), statusJson, qos = 1, retain = false)
                }
            },
            onMotionClipBurst = { clipId, frameIndex, totalFrames, lens, jpegBytes ->
                saveClipFrameToDisk(clipId, frameIndex, jpegBytes)
                publishSignedClipFrame(
                    clipId = clipId,
                    frameIndex = frameIndex,
                    totalFrames = totalFrames,
                    source = "MOTION",
                    reason = "Motion Guard burst (${lens.label})",
                    lens = lens,
                    jpegBytes = jpegBytes
                )
            }
        )
        soundGuard = TargetSoundGuard(
            context = applicationContext,
            scope = serviceScope,
            onSoundSpike = { db ->
                if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return@TargetSoundGuard
                val alertJson = PulseTopics.buildSignedSoundAlertJson(
                    alertId = "snd_${UUID.randomUUID().toString().take(8)}",
                    dbLevel = db,
                    thresholdDb = TargetSoundGuard.DEFAULT_THRESHOLD_DB,
                    secretPin = activeSecretPin
                )
                mqttClient.publish(PulseTopics.media(activeDeviceId), alertJson, qos = 1, retain = false)
                appendEvent(ConnectionEventType.SOUND_ALERT, "Loud ambient sound detected (~$db dB)")
                _runtimeState.value = _runtimeState.value.copy(
                    soundGuardStatusMessage = "Spike alert (~$db dB)",
                    lastCommandFeedback = "Sound Guard alert: ~$db dB"
                )
            },
            onStatusChanged = { armed, message ->
                _runtimeState.value = _runtimeState.value.copy(
                    soundGuardArmed = armed,
                    soundGuardStatusMessage = message
                )
            }
        )
        PulseNotificationListenerService.setNotificationCallback { captured ->
            if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return@setNotificationCallback
            val snap = store.currentSnapshot()
            if (snap.role != DeviceRole.TARGET || !snap.targetIdentity.armed) return@setNotificationCallback
            if (snap.targetIdentity.notifOtpOnly &&
                PulseTopics.extractOtpCode("${captured.title} ${captured.text}") == null
            ) {
                return@setNotificationCallback
            }
            val payload = PulseTopics.buildSignedNotificationMediaJson(
                notifId = "ntf_${UUID.randomUUID().toString().take(10)}",
                key = captured.key,
                packageName = captured.packageName,
                appName = captured.appName,
                title = captured.title,
                text = captured.text,
                postedAtMs = captured.postedAtMs,
                secretPin = activeSecretPin,
                canReply = captured.canReply,
                quickActions = captured.quickActions
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), payload, qos = 1, retain = false)
        }
        val streamController = object : LiveStreamController {
            override fun isStreaming(): Boolean = liveStreamer.isStreaming

            override fun startStream(
                lens: CameraLensOption,
                quality: StreamQuality,
                includeAudio: Boolean,
                autoStopMin: Int,
                initialTorch: Boolean,
                initialZoom: Float,
                noiseCancellation: Boolean
            ): RemoteStreamStatus {
                runCatching { startForegroundWithGrantedTypes(fromBoot = false) }
                streamAutoStopJob?.cancel()
                val status = liveStreamer.start(
                    lens = lens,
                    quality = quality,
                    includeAudio = includeAudio,
                    autoStopMin = autoStopMin,
                    initialTorch = initialTorch,
                    initialZoom = initialZoom,
                    noiseCancellation = noiseCancellation
                )
                if (status.videoState != StreamVideoState.ERROR && autoStopMin > 0) {
                    streamAutoStopJob = serviceScope.launch {
                        delay(autoStopMin.toLong() * 60_000L)
                        if (liveStreamer.isStreaming) {
                            liveStreamer.stop("Auto-stopped after ${autoStopMin}m safety timer")
                            publishOnlineAndTelemetry()
                        }
                    }
                }
                return status
            }

            override fun stopStream(reason: String): RemoteStreamStatus {
                streamAutoStopJob?.cancel()
                streamAutoStopJob = null
                return liveStreamer.stop(reason)
            }

            override fun setStreamTorch(enabled: Boolean): Boolean =
                liveStreamer.setTorchEnabled(enabled)

            override fun setStreamZoom(zoomRatio: Float): Pair<Boolean, String> =
                liveStreamer.setZoomRatio(zoomRatio)

            override fun setStreamNoiseCancellation(enabled: Boolean): Pair<Boolean, String> =
                liveStreamer.setNoiseCancellationEnabled(enabled)
        }
        val guardController = object : MotionGuardController {
            override fun isArmed(): Boolean = motionGuard.isArmed

            override fun startGuard(
                lens: CameraLensOption,
                sensitivity: GuardSensitivity,
                sirenEnabled: Boolean,
                nightFlash: Boolean
            ): Pair<Boolean, String> {
                runCatching { startForegroundWithGrantedTypes(fromBoot = false) }
                return motionGuard.start(lens, sensitivity, sirenEnabled, nightFlash)
            }

            override fun stopGuard(reason: String): Pair<Boolean, String> {
                deterrentJob?.cancel()
                deterrentJob = null
                return motionGuard.stop(reason)
            }

            override fun setGuardTorch(enabled: Boolean): Boolean =
                motionGuard.setTorchEnabled(enabled)
        }
        val intruderController = object : IntruderWatchController {
            override fun getConfig(): IntruderWatchConfig = store.currentSnapshot().intruderWatch

            override fun armWatch(config: IntruderWatchConfig): Pair<Boolean, String> {
                val saved = config.copy(armed = true)
                store.updateIntruderWatchConfig(saved)
                applyIntruderWatchState(saved)
                val modes = buildList {
                    if (saved.watchCharger) add("Charger")
                    if (saved.watchPickup) add("Pickup")
                    if (saved.captureFrontSnap) add("FrontSnap")
                    if (saved.soundAlarm) add("Alarm")
                }.joinToString("+").ifBlank { "Standby" }
                val msg = "Anti-Theft Watch armed ($modes)"
                publishIntruderStatus(saved, msg)
                return true to msg
            }

            override fun disarmWatch(reason: String): Pair<Boolean, String> {
                val next = store.currentSnapshot().intruderWatch.copy(armed = false)
                store.updateIntruderWatchConfig(next)
                applyIntruderWatchState(next)
                publishIntruderStatus(next, reason)
                return true to reason
            }
        }
        val screenCastController = object : ScreenCastController {
            override fun isCasting(): Boolean = ScreenCastService.isStreaming()

            override fun startMirror(quality: StreamQuality): Pair<Boolean, String> {
                return if (ScreenCastService.isRunning()) {
                    ScreenCastService.updateStreamingState(streaming = true, quality = quality)
                    true to "Display mirror live (${quality.label})"
                } else {
                    postScreenConsentNotification(quality)
                    val msg = "Tap 'Allow Screen Share' notification on Target phone"
                    publishScreenStatusInternal(
                        RemoteScreenStatus(
                            videoState = StreamVideoState.STARTING,
                            quality = quality,
                            needsConsent = true,
                            message = msg
                        )
                    )
                    true to msg
                }
            }

            override fun stopMirror(reason: String): Pair<Boolean, String> {
                cancelScreenConsentPrompt(applicationContext)
                return if (ScreenCastService.isRunning()) {
                    ScreenCastService.stopCastIfRunning(reason)
                    true to reason
                } else {
                    publishScreenStatusInternal(
                        RemoteScreenStatus(
                            videoState = StreamVideoState.STOPPED,
                            quality = StreamQuality.LOW,
                            needsConsent = false,
                            message = reason
                        )
                    )
                    true to reason
                }
            }
        }
        val smartRulesController = object : SmartRulesController {
            override fun getRules(): List<SmartAutomationRule> = store.currentSnapshot().smartRules

            override fun syncRules(rules: List<SmartAutomationRule>): Pair<Boolean, String> {
                store.replaceSmartRulesFromRemote(rules)
                refreshSmartPowerReceiver()
                appendEvent(
                    ConnectionEventType.AUTOMATION_TRIGGERED,
                    "Synced ${rules.size} smart automation rule(s) from Controller"
                )
                return true to "Synced ${rules.size} smart automation rule(s)"
            }
        }
        val soundGuardController = object : SoundGuardController {
            override fun isArmed(): Boolean = soundGuard.isArmed
            override fun startGuard(thresholdDb: Int): Pair<Boolean, String> = soundGuard.start(thresholdDb)
            override fun stopGuard(reason: String): Pair<Boolean, String> {
                soundGuard.stop(reason)
                return true to reason
            }
        }
        executor = TargetCommandExecutor(
            context = applicationContext,
            inspector = inspector,
            liveStreamController = streamController,
            motionGuardController = guardController,
            intruderWatchController = intruderController,
            screenCastController = screenCastController,
            smartRulesController = smartRulesController,
            lanFileManager = lanFileManager,
            sharedFolderUriProvider = { store.currentSnapshot().targetSharedFolderUri },
            soundGuardController = soundGuardController
        )
        createSilentNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val fromBoot = intent?.getBooleanExtra(EXTRA_FROM_BOOT, false) ?: false
        startForegroundWithGrantedTypes(fromBoot)

        when (intent?.action) {
            ACTION_SYNC_INTRUDER -> {
                serviceScope.launch {
                    initializeTargetMqtt(fromBoot)
                    val cfg = store.currentSnapshot().intruderWatch
                    applyIntruderWatchState(cfg)
                    publishIntruderStatus(
                        cfg,
                        if (cfg.armed) "Anti-Theft Watch armed locally" else "Anti-Theft Watch disarmed"
                    )
                }
            }
            ACTION_SYNC_RULES -> {
                serviceScope.launch {
                    initializeTargetMqtt(fromBoot)
                    refreshSmartPowerReceiver()
                    shakeSosDetector.setEnabled(store.currentSnapshot().targetAutomationRules.shakeSosEnabled)
                }
            }
            ACTION_FORCE_RECONNECT -> {
                serviceScope.launch {
                    initializeTargetMqtt(fromBoot)
                    if (mqttClient.linkStatus.value.phase == MqttConnectionPhase.CONNECTED) {
                        publishOnlineAndTelemetry()
                        appendEvent(
                            ConnectionEventType.TARGET_ONLINE,
                            "Synced ONLINE presence & telemetry on $activeDeviceId"
                        )
                    } else {
                        mqttClient.triggerImmediateReconnect()
                    }
                }
            }
            ACTION_SEND_DROP -> {
                val dropName = intent.getStringExtra(EXTRA_DROP_NAME).orEmpty()
                val dropMime = intent.getStringExtra(EXTRA_DROP_MIME).orEmpty()
                val isNote = intent.getBooleanExtra(EXTRA_DROP_IS_NOTE, false)
                val dropPath = intent.getStringExtra(EXTRA_DROP_PATH).orEmpty()
                val dropText = intent.getStringExtra(EXTRA_DROP_TEXT).orEmpty()
                serviceScope.launch {
                    initializeTargetMqtt(fromBoot)
                    publishOutboundTargetDrop(dropName, dropMime, isNote, dropPath, dropText)
                }
            }
            else -> {
                serviceScope.launch {
                    initializeTargetMqtt(fromBoot)
                }
            }
        }
        return START_STICKY
    }

    private fun startForegroundWithGrantedTypes(fromBoot: Boolean) {
        val notification = buildSilentNotification(
            if (liveStreamer.isStreaming) "Streaming live video/audio • $activeDeviceId"
            else "PulseLink Target standby..."
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            var fgsTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            if (!fromBoot) {
                val hasCamera = ContextCompat.checkSelfPermission(
                    applicationContext,
                    Manifest.permission.CAMERA
                ) == PackageManager.PERMISSION_GRANTED
                val hasMic = ContextCompat.checkSelfPermission(
                    applicationContext,
                    Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (hasCamera) {
                    fgsTypes = fgsTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                }
                if (hasMic) {
                    fgsTypes = fgsTypes or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
            }
            runCatching {
                startForeground(NOTIFICATION_ID, notification, fgsTypes)
            }.onFailure {
                runCatching {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                }
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun initializeTargetMqtt(fromBoot: Boolean) {
        val snap = store.currentSnapshot()
        val identity = snap.targetIdentity
        if (snap.role != DeviceRole.TARGET || !identity.armed || identity.deviceId.isBlank() || identity.secretPin.isBlank()) {
            Log.w(TAG, "Target mode not armed; stopping RemoteTargetService")
            streamAutoStopJob?.cancel()
            liveStreamer.stop("Target disarmed")
            motionGuard.stop("Target disarmed")
            ScreenCastService.stopCastIfRunning("Target disarmed")
            intercomPlayer.stopPlayback()
            _runtimeState.value = TargetServiceRuntimeState(running = false)
            stopSelf()
            return
        }

        val credentialsChanged = activeDeviceId != identity.deviceId || activeSecretPin != identity.secretPin
        val targetBroker = snap.effectiveBrokerUrl
        val brokerConfigKey = "${snap.allBrokerUrls.joinToString(",")}|${snap.brokerUsername}|${snap.brokerPassword.length}"
        val brokerChanged = activeBrokerConfigKey != brokerConfigKey
        activeDeviceId = identity.deviceId
        activeSecretPin = identity.secretPin
        activeDisplayName = identity.displayName
        activeBrokerConfigKey = brokerConfigKey
        if (snap.bootRecoveryPending) {
            store.setBootRecoveryPending(false)
        }

        val transport = inspector.readNetworkTransport()
        lastKnownTransport = transport
        _runtimeState.value = _runtimeState.value.copy(
            running = true,
            deviceId = activeDeviceId,
            networkTransport = transport,
            locationTrailActive = snap.locationTrailMinutes > 0,
            lastCommandFeedback = if (fromBoot || snap.bootRecoveryPending) {
                "Auto-started after device reboot"
            } else {
                "Persistent MQTT listener armed"
            }
        )
        appendEvent(
            if (fromBoot || snap.bootRecoveryPending) ConnectionEventType.BOOT_RECOVERY else ConnectionEventType.SERVICE_STARTED,
            if (fromBoot || snap.bootRecoveryPending) "Target service auto-recovered after reboot" else "ForegroundService armed for $activeDeviceId"
        )

        if (credentialsChanged || brokerChanged || statusCollectorJob == null) {
            observeMqttStatus()
            observeIncomingCommands()
            registerNetworkWatchdog()
            startHeartbeatLoop()

            val hostLabel = targetBroker.removePrefix("wss://").substringBefore("/")
            val guestPin = activeGuestPinOrNull(snap)
            mqttClient.startPersistentSession(
                clientId = "pl_tgt_${activeDeviceId}",
                subscriptions = listOf(
                    MqttTopicSubscription(PulseTopics.command(activeDeviceId), qos = 1),
                    MqttTopicSubscription(PulseTopics.intercom(activeDeviceId), qos = 0)
                ),
                will = MqttWillConfig(
                    topic = PulseTopics.presence(activeDeviceId),
                    message = PulseTopics.buildSignedPresenceJson(
                        deviceId = activeDeviceId,
                        status = "OFFLINE",
                        source = "LWT",
                        secretPin = activeSecretPin,
                        guestPin = guestPin
                    ),
                    qos = 1,
                    retain = true
                ),
                brokerUrl = targetBroker,
                backupBrokerUrls = snap.backupBrokerUrls,
                username = snap.brokerUsername,
                password = snap.brokerPassword,
                onFailover = { fromUrl, toUrl ->
                    appendEvent(
                        ConnectionEventType.BROKER_FAILOVER,
                        "Failover switched ${fromUrl.removePrefix("wss://").substringBefore("/")} -> ${toUrl.removePrefix("wss://").substringBefore("/")}"
                    )
                },
                onConnected = { sessionPresent ->
                    publishOnlineAndTelemetry()
                    appendEvent(
                        ConnectionEventType.RECONNECTED,
                        if (sessionPresent) "Resumed persistent MQTT session (clean_session=False)" else "Connected to $hostLabel"
                    )
                    updateNotification("Connected • $activeDeviceId")
                }
            )
        }
        applyIntruderWatchState(snap.intruderWatch)
        refreshSmartPowerReceiver()
        refreshLocationTrailLoop(snap.locationTrailMinutes)
    }

    private fun observeMqttStatus() {
        statusCollectorJob?.cancel()
        statusCollectorJob = serviceScope.launch {
            mqttClient.linkStatus.collectLatest { status ->
                _runtimeState.value = _runtimeState.value.copy(mqttStatus = status)
                when (status.phase) {
                    MqttConnectionPhase.CONNECTED -> updateNotification("Armed & Online • $activeDeviceId")
                    MqttConnectionPhase.RECONNECTING -> updateNotification("Reconnecting (#${status.reconnectAttempt})...")
                    MqttConnectionPhase.CONNECTING -> updateNotification("Connecting to MQTT broker...")
                    MqttConnectionPhase.DISCONNECTED -> Unit
                }
            }
        }
    }

    private fun observeIncomingCommands() {
        messageCollectorJob?.cancel()
        messageCollectorJob = serviceScope.launch {
            mqttClient.incomingMessages.collect { msg ->
                when (msg.topic) {
                    PulseTopics.command(activeDeviceId) -> handleIncomingCommandPayload(msg.payload)
                    PulseTopics.intercom(activeDeviceId) -> handleIncomingIntercomPayload(msg.payload)
                }
            }
        }
    }

    private fun handleIncomingIntercomPayload(rawJson: String) {
        val (chunkId, chunk) = PulseTopics.parseIntercomChunk(rawJson, activeSecretPin) ?: return
        val isFresh = synchronized(commandDedupLock) {
            if (!processedIntercomIds.add(chunkId)) {
                false
            } else {
                processedIntercomOrder.addLast(chunkId)
                if (processedIntercomOrder.size > 600) {
                    val oldest = processedIntercomOrder.removeFirst()
                    processedIntercomIds.remove(oldest)
                }
                true
            }
        }
        if (!isFresh) return
        liveStreamer.duckMicBriefly(1800L)
        intercomPlayer.enqueueUlawChunk(chunk.sampleRateHz, chunk.ulawBytes)
    }

    private suspend fun handleIncomingCommandPayload(rawJson: String) {
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        val cmdId = obj.optString("id").trim()
        if (cmdId.isBlank()) return

        val actionRaw = obj.optString("action")
        val payload = obj.optString("payload", "")
        val ts = obj.optLong("ts", 0L)
        val sig = obj.optString("sig", "")
        val action = RemoteAction.fromRaw(actionRaw)

        val snap = store.currentSnapshot()
        val guestConfig = snap.guestAccess
        val verifiedAdmin = CryptoAuth.verifyCommandSignature(activeSecretPin, cmdId, actionRaw, payload, ts, sig)
        val verifiedGuest = !verifiedAdmin &&
            guestConfig.isCurrentlyActive() &&
            CryptoAuth.verifyCommandSignature(guestConfig.guestPin, cmdId, actionRaw, payload, ts, sig)

        if (!verifiedAdmin && !verifiedGuest) {
            val rejectMsg = "Rejected unauthorized command (PIN signature mismatch)"
            appendCommand(CommandRecord(cmdId, action, payload, CommandStatus.FAILED, rejectMsg))
            appendEvent(ConnectionEventType.COMMAND_FAILED, rejectMsg)
            return
        }

        val ackPin = if (verifiedAdmin) activeSecretPin else guestConfig.guestPin

        if (!CryptoAuth.isTimestampFresh(ts)) {
            val skewMin = kotlin.math.abs(System.currentTimeMillis() - ts) / 60_000L
            val expiredMsg = "Clock skew (${skewMin}m) or expired command — check Date & Time on both phones"
            val firstSeen = synchronized(commandDedupLock) { processedCommandIds.add(cmdId) }
            if (firstSeen) {
                val failAck = PulseTopics.buildSignedAckJson(
                    commandId = cmdId,
                    action = action,
                    status = CommandStatus.FAILED,
                    message = expiredMsg,
                    secretPin = ackPin
                )
                mqttClient.publish(PulseTopics.ack(activeDeviceId), failAck, qos = 1, retain = false)
            }
            appendCommand(CommandRecord(cmdId, action, payload, CommandStatus.FAILED, expiredMsg))
            appendEvent(ConnectionEventType.COMMAND_FAILED, expiredMsg)
            return
        }

        val isFreshNonce = synchronized(commandDedupLock) {
            if (!processedCommandIds.add(cmdId)) {
                false
            } else {
                processedCommandOrder.addLast(cmdId)
                if (processedCommandOrder.size > MAX_REPLAY_CACHE) {
                    val oldest = processedCommandOrder.removeFirst()
                    processedCommandIds.remove(oldest)
                }
                true
            }
        }
        if (!isFreshNonce) return

        if (verifiedGuest && !PulseTopics.isActionAllowedForScope(action, guestConfig.scope)) {
            val deniedMsg = "Denied: '${guestConfig.label}' (${guestConfig.scope.label}) cannot run ${action.title}"
            val failAck = PulseTopics.buildSignedAckJson(
                commandId = cmdId,
                action = action,
                status = CommandStatus.FAILED,
                message = deniedMsg,
                secretPin = ackPin
            )
            mqttClient.publish(PulseTopics.ack(activeDeviceId), failAck, qos = 1, retain = false)
            appendCommand(CommandRecord(cmdId, action, payload.ifBlank { null }, CommandStatus.FAILED, deniedMsg))
            appendEvent(ConnectionEventType.ACCESS_DENIED, deniedMsg)
            return
        }

        val result = executor.execute(action, payload.ifBlank { null }, ackPin)
        val status = if (result.success) CommandStatus.ACKED else CommandStatus.FAILED

        if (result.rotatedNewPin != null && result.success && verifiedAdmin) {
            store.updateTargetSecretPin(result.rotatedNewPin)
        }

        val ackPayload = PulseTopics.buildSignedAckJson(
            commandId = cmdId,
            action = action,
            status = status,
            message = result.message,
            secretPin = ackPin,
            extra = result.extra
        )
        mqttClient.publish(PulseTopics.ack(activeDeviceId), ackPayload, qos = 1, retain = false)

        if (result.rotatedNewPin != null && result.success && verifiedAdmin) {
            activeSecretPin = result.rotatedNewPin
            appendEvent(
                ConnectionEventType.PIN_ROTATED,
                "Secret PIN rotated via verified remote command"
            )
        }

        if (result.mediaPhotoBase64 != null) {
            val mediaJson = PulseTopics.buildSignedPhotoMediaJson(
                commandId = cmdId,
                lens = result.mediaPhotoLens ?: "BACK",
                base64Jpeg = result.mediaPhotoBase64,
                secretPin = ackPin
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), mediaJson, qos = 1, retain = false)
        } else if (result.mediaShellOutput != null) {
            val mediaJson = PulseTopics.buildSignedShellMediaJson(
                commandId = cmdId,
                output = result.mediaShellOutput,
                secretPin = ackPin
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), mediaJson, qos = 1, retain = false)
        } else if (result.mediaLocationFix != null) {
            val mediaJson = PulseTopics.buildSignedLocationMediaJson(
                commandId = cmdId,
                location = result.mediaLocationFix,
                secretPin = ackPin
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), mediaJson, qos = 1, retain = false)
        } else if (result.mediaAppList != null) {
            val mediaJson = PulseTopics.buildSignedAppListJson(
                listId = cmdId,
                apps = result.mediaAppList,
                secretPin = ackPin
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), mediaJson, qos = 1, retain = false)
        } else if (result.mediaFileList != null) {
            val (folderLabel, items, lanEndpoint) = result.mediaFileList
            if (lanEndpoint != null) {
                _runtimeState.value = _runtimeState.value.copy(
                    lanServerEndpoint = "http://${lanEndpoint.host}:${lanEndpoint.port}"
                )
            }
            val mediaJson = PulseTopics.buildSignedFileListJson(
                listId = cmdId,
                folderLabel = folderLabel,
                items = items,
                lanEndpoint = lanEndpoint,
                secretPin = ackPin
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), mediaJson, qos = 1, retain = false)
        } else if (result.mediaFilePull != null) {
            val (fileName, mimeType, bytes) = result.mediaFilePull
            publishChunkedEncryptedFile(
                transferId = cmdId,
                fileName = fileName,
                mimeType = mimeType,
                bytes = bytes,
                secretPin = ackPin
            )
        }

        result.mediaDisplayState?.let { displayState ->
            val dispJson = PulseTopics.buildSignedDisplayStatusJson(
                statusId = "ds_${cmdId.take(12)}",
                state = displayState,
                secretPin = ackPin
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), dispJson, qos = 1, retain = false)
        }

        result.receivedDrop?.let { drop ->
            val updatedDrops = (listOf(drop) + _runtimeState.value.receivedDrops).take(15)
            _runtimeState.value = _runtimeState.value.copy(receivedDrops = updatedDrops)
            appendEvent(
                ConnectionEventType.FILE_DROP,
                "Received ${if (drop.isNote) "note" else drop.name} (${drop.sizeBytes} B)"
            )
        }

        publishOnlineAndTelemetry()

        val guestPrefix = if (verifiedGuest) "[Guest: ${guestConfig.label}] " else ""
        appendCommand(CommandRecord(cmdId, action, payload.ifBlank { null }, status, "$guestPrefix${result.message}"))
        appendEvent(
            if (result.success) ConnectionEventType.COMMAND_EXECUTED else ConnectionEventType.COMMAND_FAILED,
            "$guestPrefix${action.title}: ${result.message}"
        )
        _runtimeState.value = _runtimeState.value.copy(
            lastCommandFeedback = "$guestPrefix${action.title}: ${result.message}"
        )
    }

    private fun applyIntruderWatchState(config: IntruderWatchConfig) {
        unregisterIntruderMonitors()
        if (!config.armed) {
            _runtimeState.value = _runtimeState.value.copy(
                intruderWatchArmed = false,
                intruderStatusMessage = "Anti-Theft Watch standby"
            )
            return
        }
        intruderArmedSinceMs = System.currentTimeMillis()
        lastAccelMagnitude = 9.81f
        consecutivePickupSpikes = 0

        if (config.watchCharger) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    if (intent?.action == Intent.ACTION_POWER_DISCONNECTED) {
                        triggerIntruderAlert(
                            reason = "CHARGER_UNPLUGGED",
                            detail = "Power cable unplugged while Anti-Theft Watch was armed!"
                        )
                    }
                }
            }
            val filter = IntentFilter(Intent.ACTION_POWER_DISCONNECTED)
            runCatching { ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED) }
            powerDisconnectReceiver = receiver
        }

        if (config.watchPickup) {
            val sm = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (sm != null && accel != null) {
                val listener = object : SensorEventListener {
                    override fun onSensorChanged(event: SensorEvent?) {
                        val vals = event?.values ?: return
                        if (vals.size < 3) return
                        if (System.currentTimeMillis() - intruderArmedSinceMs < 2_500L) return
                        val mag = sqrt(vals[0] * vals[0] + vals[1] * vals[1] + vals[2] * vals[2])
                        val delta = abs(mag - lastAccelMagnitude)
                        lastAccelMagnitude = mag
                        if (abs(mag - 9.81f) > 3.6f || delta > 4.4f) {
                            consecutivePickupSpikes++
                            if (consecutivePickupSpikes >= 2) {
                                consecutivePickupSpikes = 0
                                triggerIntruderAlert(
                                    reason = "PICKUP_MOVEMENT",
                                    detail = "Target phone picked up or moved while Anti-Theft Watch was armed!"
                                )
                            }
                        } else {
                            consecutivePickupSpikes = 0
                        }
                    }

                    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                }
                sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_NORMAL)
                sensorManager = sm
                pickupSensorListener = listener
            }
        }

        val activeList = buildList {
            if (config.watchCharger) add("Charger")
            if (config.watchPickup) add("Pickup")
        }.joinToString(" + ").ifBlank { "Standby" }
        _runtimeState.value = _runtimeState.value.copy(
            intruderWatchArmed = true,
            intruderStatusMessage = "Armed ($activeList)"
        )
    }

    private fun unregisterIntruderMonitors() {
        powerDisconnectReceiver?.let { r -> runCatching { unregisterReceiver(r) } }
        powerDisconnectReceiver = null
        pickupSensorListener?.let { l -> runCatching { sensorManager?.unregisterListener(l) } }
        pickupSensorListener = null
    }

    private fun triggerIntruderAlert(reason: String, detail: String) {
        val cfg = store.currentSnapshot().intruderWatch
        if (!cfg.armed || activeDeviceId.isBlank() || activeSecretPin.isBlank()) return
        val now = System.currentTimeMillis()
        if (now - lastIntruderAlertMs < 25_000L) return
        lastIntruderAlertMs = now

        serviceScope.launch {
            if (cfg.soundAlarm) {
                runCatching { executor.execute(RemoteAction.FIND_RING_START, null, activeSecretPin) }
            }
            val snapB64 = if (cfg.captureFrontSnap && !liveStreamer.isStreaming && !motionGuard.isArmed) {
                executor.captureFrontSnapBase64()
            } else null

            val alertId = "ia_${UUID.randomUUID().toString().take(8)}"
            val json = PulseTopics.buildSignedIntruderAlertJson(
                alertId = alertId,
                reason = reason,
                message = detail,
                base64Jpeg = snapB64,
                secretPin = activeSecretPin
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), json, qos = 1, retain = false)
            appendEvent(ConnectionEventType.INTRUDER_ALERT, detail)
            _runtimeState.value = _runtimeState.value.copy(
                intruderStatusMessage = detail,
                lastCommandFeedback = "Anti-Theft Alert: $reason"
            )
            if (cfg.captureFrontSnap && !liveStreamer.isStreaming && !motionGuard.isArmed) {
                val clipId = "ia_${System.currentTimeMillis()}"
                val frames = executor.captureFrontBurstJpegs(count = 3, delayMs = 350L)
                frames.forEachIndexed { idx, bytes ->
                    saveClipFrameToDisk(clipId, idx, bytes)
                    publishSignedClipFrame(
                        clipId = clipId,
                        frameIndex = idx,
                        totalFrames = frames.size,
                        source = "INTRUDER",
                        reason = reason,
                        lens = CameraLensOption.FRONT,
                        jpegBytes = bytes
                    )
                }
            }
        }
    }

    private fun triggerEmergencySos(reason: String) {
        if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return
        val now = System.currentTimeMillis()
        if (reason != "MANUAL_SOS" && now - lastIntruderAlertMs < 20_000L) return
        lastIntruderAlertMs = now

        serviceScope.launch {
            val locRes = runCatching { executor.execute(RemoteAction.LOCATE_PING, null, activeSecretPin) }.getOrNull()
            locRes?.mediaLocationFix?.let { fix ->
                val locJson = PulseTopics.buildSignedLocationMediaJson(
                    commandId = "sos_${System.currentTimeMillis()}",
                    location = fix,
                    secretPin = activeSecretPin,
                    guestPin = activeGuestPinOrNull()
                )
                mqttClient.publish(PulseTopics.media(activeDeviceId), locJson, qos = 1, retain = false)
            }
            val snapB64 = if (!liveStreamer.isStreaming && !motionGuard.isArmed) {
                executor.captureFrontSnapBase64()
            } else null

            val label = if (reason == "SHAKE_SOS") {
                "Emergency SOS triggered by 3x shake!"
            } else {
                "Manual Emergency SOS triggered on Target!"
            }
            val detail = buildString {
                append(label)
                locRes?.mediaLocationFix?.let { fix ->
                    append(" Fix: ${String.format(java.util.Locale.US, "%.5f, %.5f", fix.latitude, fix.longitude)}")
                }
            }
            val alertJson = PulseTopics.buildSignedIntruderAlertJson(
                alertId = "sos_${UUID.randomUUID().toString().take(8)}",
                reason = reason,
                message = detail,
                base64Jpeg = snapB64,
                secretPin = activeSecretPin
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), alertJson, qos = 1, retain = false)
            appendEvent(ConnectionEventType.SOS_TRIGGERED, detail)
            _runtimeState.value = _runtimeState.value.copy(
                lastCommandFeedback = "SOS Alert sent ($reason)"
            )
        }
    }

    private fun publishIntruderStatus(config: IntruderWatchConfig, message: String) {
        _runtimeState.value = _runtimeState.value.copy(
            intruderWatchArmed = config.armed,
            intruderStatusMessage = message
        )
        if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return
        val json = PulseTopics.buildSignedIntruderStatusJson(
            statusId = "is_${UUID.randomUUID().toString().take(8)}",
            config = config,
            message = message,
            secretPin = activeSecretPin
        )
        mqttClient.publish(PulseTopics.media(activeDeviceId), json, qos = 1, retain = false)
    }

    private fun publishOutboundTargetDrop(
        rawName: String,
        mime: String,
        isNote: Boolean,
        filePath: String,
        noteText: String
    ) {
        if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return
        val rawBytes = if (isNote) {
            noteText.take(8000).toByteArray(StandardCharsets.UTF_8)
        } else {
            val f = File(filePath)
            val dropsCanonical = File(applicationContext.filesDir, "drops").canonicalPath + File.separator
            if (!f.exists() || !f.canonicalPath.startsWith(dropsCanonical)) return
            f.readBytes().also { runCatching { f.delete() } }
        }
        if (rawBytes.isEmpty() || rawBytes.size > 225_000) return
        val env = BackupCrypto.encryptPinGcm(rawBytes, activeSecretPin).getOrNull() ?: return
        val dropId = "drop_${UUID.randomUUID().toString().take(8)}"
        val safeName = PulseTopics.sanitizeDropFileName(rawName.ifBlank { if (isNote) "target_note.txt" else "target_file.bin" })
        val json = PulseTopics.buildSignedFileDropJson(
            dropId = dropId,
            encryptedEnvelope = env,
            name = safeName,
            mimeType = mime.ifBlank { if (isNote) "text/plain" else "application/octet-stream" },
            isNote = isNote,
            sizeBytes = rawBytes.size,
            secretPin = activeSecretPin
        )
        mqttClient.publish(PulseTopics.media(activeDeviceId), json, qos = 1, retain = false)
        appendEvent(ConnectionEventType.FILE_DROP, "Sent encrypted ${if (isNote) "note" else safeName} to Controller")
    }

    private fun activeGuestPinOrNull(snap: com.example.model.PersistentStoreSnapshot = store.currentSnapshot()): String? {
        return snap.guestAccess.takeIf { it.isCurrentlyActive() }?.guestPin
    }

    private fun saveClipFrameToDisk(clipId: String, frameIndex: Int, jpegBytes: ByteArray) {
        runCatching {
            val clipsDir = File(applicationContext.filesDir, "clips").apply { mkdirs() }
            val safeId = clipId.replace(Regex("[^A-Za-z0-9_-]"), "").take(32)
            File(clipsDir, "${safeId}_f$frameIndex.jpg").writeBytes(jpegBytes)
            val all = clipsDir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
            if (all.size > 40) {
                all.drop(40).forEach { runCatching { it.delete() } }
            }
        }
    }

    private fun publishSignedClipFrame(
        clipId: String,
        frameIndex: Int,
        totalFrames: Int,
        source: String,
        reason: String,
        lens: CameraLensOption,
        jpegBytes: ByteArray
    ) {
        if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return
        val b64 = android.util.Base64.encodeToString(jpegBytes, android.util.Base64.NO_WRAP)
        val json = PulseTopics.buildSignedClipFrameJson(
            frameId = "cf_${clipId}_${frameIndex}_${System.currentTimeMillis()}",
            clipId = clipId,
            frameIndex = frameIndex,
            totalFrames = totalFrames,
            source = source,
            reason = reason,
            lens = lens,
            base64Jpeg = b64,
            secretPin = activeSecretPin,
            guestPin = activeGuestPinOrNull()
        )
        mqttClient.publish(PulseTopics.media(activeDeviceId), json, qos = 1, retain = false)
    }

    private suspend fun publishChunkedEncryptedFile(
        transferId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        secretPin: String
    ) {
        if (activeDeviceId.isBlank() || secretPin.isBlank() || bytes.isEmpty()) return
        val chunkSize = LanFileTransferManager.MQTT_CHUNK_PLAIN_BYTES
        val totalChunks = ((bytes.size + chunkSize - 1) / chunkSize).coerceAtLeast(1)
        for (idx in 0 until totalChunks) {
            val start = idx * chunkSize
            val end = minOf(bytes.size, start + chunkSize)
            val slice = bytes.copyOfRange(start, end)
            val env = BackupCrypto.encryptPinGcm(slice, secretPin).getOrNull() ?: continue
            val chunkJson = PulseTopics.buildSignedFileChunkJson(
                chunkId = "fc_${transferId}_$idx",
                transferId = transferId,
                fileName = fileName,
                mimeType = mimeType,
                totalSizeBytes = bytes.size.toLong(),
                chunkIndex = idx,
                totalChunks = totalChunks,
                encryptedEnvelope = env,
                secretPin = secretPin
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), chunkJson, qos = 1, retain = false)
            delay(55L)
        }
    }

    private fun refreshLocationTrailLoop(intervalMinutes: Int) {
        if (activeTrailMinutes == intervalMinutes && (intervalMinutes <= 0 || locationTrailJob?.isActive == true)) {
            return
        }
        activeTrailMinutes = intervalMinutes
        locationTrailJob?.cancel()
        locationTrailJob = null
        if (intervalMinutes <= 0) {
            _runtimeState.value = _runtimeState.value.copy(locationTrailActive = false)
            return
        }
        _runtimeState.value = _runtimeState.value.copy(locationTrailActive = true)
        locationTrailJob = serviceScope.launch {
            while (isActive && activeTrailMinutes > 0) {
                val rules = store.currentSnapshot().targetAutomationRules
                val latestBatt = inspector.captureTelemetry(torchOn = false, ringing = false)
                val throttleActive = rules.lowBatteryThrottleEnabled &&
                    !latestBatt.charging &&
                    latestBatt.batteryPct in 1..20
                val effectiveMinutes = if (throttleActive) maxOf(activeTrailMinutes, 15) else activeTrailMinutes
                delay(effectiveMinutes.toLong() * 60_000L)
                if (!isActive || activeDeviceId.isBlank() || activeSecretPin.isBlank()) break
                if (mqttClient.linkStatus.value.phase == MqttConnectionPhase.CONNECTED) {
                    val res = executor.execute(RemoteAction.LOCATE_PING, null, activeSecretPin)
                    res.mediaLocationFix?.let { fix ->
                        val locJson = PulseTopics.buildSignedLocationMediaJson(
                            commandId = "trail_${System.currentTimeMillis()}",
                            location = fix,
                            secretPin = activeSecretPin,
                            guestPin = activeGuestPinOrNull()
                        )
                        mqttClient.publish(PulseTopics.media(activeDeviceId), locJson, qos = 1, retain = false)
                    }
                }
            }
        }
    }

    private fun publishOnlineAndTelemetry() {
        if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return
        val guestPin = activeGuestPinOrNull()
        mqttClient.publish(
            topic = PulseTopics.presence(activeDeviceId),
            payload = PulseTopics.buildSignedPresenceJson(
                deviceId = activeDeviceId,
                status = "ONLINE",
                source = "TARGET",
                secretPin = activeSecretPin,
                guestPin = guestPin
            ),
            qos = 1,
            retain = true
        )
        val snap = inspector.captureTelemetry(
            torchOn = executor.torchOn,
            ringing = executor.ringing,
            includeClipboard = false
        )
        _runtimeState.value = _runtimeState.value.copy(networkTransport = snap.networkTransport)
        mqttClient.publish(
            topic = PulseTopics.telemetry(activeDeviceId),
            payload = PulseTopics.buildSignedTelemetryJson(
                deviceId = activeDeviceId,
                displayName = activeDisplayName,
                snapshot = snap,
                secretPin = activeSecretPin,
                guestPin = guestPin
            ),
            qos = 1,
            retain = true
        )
        val permSnap = capturePermissionSnapshot()
        val nowMs = System.currentTimeMillis()
        if (permSnap != lastPublishedPermissions || nowMs - lastPermissionPushAtMs >= 30_000L) {
            lastPublishedPermissions = permSnap
            lastPermissionPushAtMs = nowMs
            mqttClient.publish(
                topic = PulseTopics.media(activeDeviceId),
                payload = PulseTopics.buildSignedPermissionStatusJson(
                    statusId = "prm_${UUID.randomUUID().toString().take(8)}",
                    snapshot = permSnap,
                    secretPin = activeSecretPin
                ),
                qos = 1,
                retain = false
            )
        }
        evaluateTargetAutomationRules(snap)
    }

    private fun capturePermissionSnapshot(): com.example.model.TargetPermissionSnapshot {
        val cam = ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        val mic = ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        val loc = ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(applicationContext, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val a11y = PulseAccessibilityService.isServiceEnabled(applicationContext)
        val notif = PulseNotificationListenerService.isListenerEnabled(applicationContext)
        return com.example.model.TargetPermissionSnapshot(
            cameraGranted = cam,
            micGranted = mic,
            locationGranted = loc,
            accessibilityEnabled = a11y,
            notificationAccessEnabled = notif
        )
    }

    private fun evaluateTargetAutomationRules(telemetrySnap: TargetTelemetrySnapshot) {
        if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return
        val rules = store.currentSnapshot().targetAutomationRules
        shakeSosDetector.setEnabled(rules.shakeSosEnabled)

        // 0. Battery-Aware Smart Throttling (<= 20% unplugged)
        if (rules.lowBatteryThrottleEnabled && !telemetrySnap.charging && telemetrySnap.batteryPct in 1..20) {
            liveStreamer.setDynamicFrameIntervalMs(500L)
        } else if (telemetrySnap.charging || telemetrySnap.batteryPct >= 25 || !rules.lowBatteryThrottleEnabled) {
            liveStreamer.setDynamicFrameIntervalMs(0L)
        }

        // 1. Low-Battery Panic Auto-Locate
        if (telemetrySnap.charging || telemetrySnap.batteryPct >= rules.lowBatteryThresholdPct + 8) {
            lowBatteryPanicDispatched = false
        } else if (
            rules.lowBatteryPanicEnabled &&
            !lowBatteryPanicDispatched &&
            !telemetrySnap.charging &&
            telemetrySnap.batteryPct in 1..rules.lowBatteryThresholdPct
        ) {
            lowBatteryPanicDispatched = true
            serviceScope.launch {
                val res = executor.execute(RemoteAction.LOCATE_PING, null)
                val fix = res.mediaLocationFix
                if (fix != null) {
                    val panicJson = PulseTopics.buildSignedLocationMediaJson(
                        commandId = "panic_${System.currentTimeMillis()}",
                        location = fix,
                        secretPin = activeSecretPin,
                        guestPin = activeGuestPinOrNull()
                    )
                    mqttClient.publish(PulseTopics.media(activeDeviceId), panicJson, qos = 1, retain = false)
                }
                appendEvent(
                    ConnectionEventType.LOW_BATTERY_PANIC,
                    "Low battery (${telemetrySnap.batteryPct}%) • Emergency fix: ${res.message}"
                )
                _runtimeState.value = _runtimeState.value.copy(
                    lastCommandFeedback = "Low-Battery Panic (${telemetrySnap.batteryPct}%): ${res.message}"
                )
            }
        }

        // 2. Night Schedule Auto-Rules
        if (!rules.nightScheduleEnabled) {
            nightScheduleAppliedWindowActive = null
            nightScheduleAutoArmedGuard = false
        } else {
            val cal = Calendar.getInstance()
            val inNightWindow = BackupCrypto.isInNightWindow(
                nowHour = cal.get(Calendar.HOUR_OF_DAY),
                nowMinute = cal.get(Calendar.MINUTE),
                startHour = rules.nightStartHour,
                startMinute = rules.nightStartMinute,
                endHour = rules.nightEndHour,
                endMinute = rules.nightEndMinute
            )
            if (inNightWindow && nightScheduleAppliedWindowActive != true) {
                nightScheduleAppliedWindowActive = true
                serviceScope.launch {
                    if (rules.nightSilenceRinger) {
                        executor.execute(RemoteAction.RINGER_MODE, RingerModeOption.VIBRATE.name)
                    }
                    if (rules.nightArmGuard && !motionGuard.isArmed && !liveStreamer.isStreaming) {
                        val payload = JSONObject().apply {
                            put("enabled", true)
                            put("lens", CameraLensOption.BACK.name)
                            put("sensitivity", GuardSensitivity.MEDIUM.name)
                            put("siren", false)
                            put("nightFlash", true)
                        }.toString()
                        val guardRes = executor.execute(RemoteAction.GUARD_MODE, payload)
                        if (guardRes.success) {
                            nightScheduleAutoArmedGuard = true
                        }
                    }
                    appendEvent(
                        ConnectionEventType.SERVICE_STARTED,
                        "Night schedule active • Applied auto-rules"
                    )
                }
            } else if (!inNightWindow && nightScheduleAppliedWindowActive == true) {
                nightScheduleAppliedWindowActive = false
                if (nightScheduleAutoArmedGuard && motionGuard.isArmed) {
                    nightScheduleAutoArmedGuard = false
                    motionGuard.stop("Night schedule ended • Motion Guard disarmed")
                }
            }
        }

        evaluateCustomSmartRules(telemetrySnap)
    }

    private fun evaluateCustomSmartRules(telemetrySnap: TargetTelemetrySnapshot) {
        val snap = store.currentSnapshot()
        val smartRules = snap.smartRules
        val prevCharging = lastObservedCharging
        lastObservedCharging = telemetrySnap.charging
        if (smartRules.isEmpty()) return

        val cal = Calendar.getInstance()
        val nowHour = cal.get(Calendar.HOUR_OF_DAY)
        val nowMinute = cal.get(Calendar.MINUTE)
        val nowMs = System.currentTimeMillis()
        val tempC = telemetrySnap.batteryTempTenthsC / 10f

        for (rule in smartRules) {
            val lastFired = smartRuleCooldowns[rule.id] ?: 0L
            val shouldFire = PulseTopics.shouldTriggerAutomationRule(
                rule = rule,
                batteryPct = telemetrySnap.batteryPct,
                charging = telemetrySnap.charging,
                wasCharging = prevCharging,
                tempC = tempC,
                nowHour = nowHour,
                nowMinute = nowMinute,
                nowMs = nowMs,
                lastFiredMs = lastFired
            )
            if (!shouldFire) continue
            smartRuleCooldowns[rule.id] = nowMs
            executeSmartRuleAction(rule)
        }
    }

    private fun executeSmartRuleAction(rule: SmartAutomationRule) {
        serviceScope.launch {
            val res = when (rule.thenAction) {
                AutomationThenAction.LOCATE_PING -> {
                    val r = executor.execute(RemoteAction.LOCATE_PING, null, activeSecretPin)
                    r.mediaLocationFix?.let { fix ->
                        val json = PulseTopics.buildSignedLocationMediaJson(
                            commandId = "rule_${System.currentTimeMillis()}",
                            location = fix,
                            secretPin = activeSecretPin,
                            guestPin = activeGuestPinOrNull()
                        )
                        mqttClient.publish(PulseTopics.media(activeDeviceId), json, qos = 1, retain = false)
                    }
                    r
                }
                AutomationThenAction.ARM_GUARD -> {
                    if (motionGuard.isArmed || liveStreamer.isStreaming) {
                        return@launch
                    }
                    val payload = JSONObject().apply {
                        put("enabled", true)
                        put("lens", CameraLensOption.BACK.name)
                        put("sensitivity", GuardSensitivity.MEDIUM.name)
                        put("siren", false)
                        put("nightFlash", true)
                    }.toString()
                    executor.execute(RemoteAction.GUARD_MODE, payload, activeSecretPin)
                }
                AutomationThenAction.ARM_ANTI_THEFT -> {
                    val payload = JSONObject().apply { put("armed", true) }.toString()
                    executor.execute(RemoteAction.INTRUDER_WATCH, payload, activeSecretPin)
                }
                AutomationThenAction.SILENCE_RINGER -> {
                    executor.execute(RemoteAction.RINGER_MODE, RingerModeOption.VIBRATE.name, activeSecretPin)
                }
                AutomationThenAction.SOUND_ALARM -> {
                    executor.execute(RemoteAction.FIND_RING_START, null, activeSecretPin)
                }
                AutomationThenAction.STOP_ALARM -> {
                    executor.execute(RemoteAction.FIND_RING_STOP, null, activeSecretPin)
                }
            }
            val msg = "Rule '${rule.name}': ${res.message}"
            appendEvent(ConnectionEventType.AUTOMATION_TRIGGERED, msg)
            _runtimeState.value = _runtimeState.value.copy(lastCommandFeedback = msg)
        }
    }

    private fun refreshSmartPowerReceiver() {
        smartPowerReceiver?.let { r -> runCatching { unregisterReceiver(r) } }
        smartPowerReceiver = null

        val snap = store.currentSnapshot()
        shakeSosDetector.setEnabled(snap.targetAutomationRules.shakeSosEnabled)
        val rules = snap.smartRules
        val needsPower = rules.any {
            it.enabled && (it.trigger == AutomationTrigger.CHARGER_UNPLUGGED || it.trigger == AutomationTrigger.CHARGER_PLUGGED)
        }
        if (!needsPower) return

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val chargingNow = when (intent?.action) {
                    Intent.ACTION_POWER_CONNECTED -> true
                    Intent.ACTION_POWER_DISCONNECTED -> false
                    else -> return
                }
                val prevCharging = lastObservedCharging ?: !chargingNow
                lastObservedCharging = chargingNow
                serviceScope.launch {
                    val snap = inspector.captureTelemetry(executor.torchOn, executor.ringing, includeClipboard = false)
                    val cal = Calendar.getInstance()
                    val nowMs = System.currentTimeMillis()
                    for (rule in store.currentSnapshot().smartRules) {
                        val lastFired = smartRuleCooldowns[rule.id] ?: 0L
                        val fired = PulseTopics.shouldTriggerAutomationRule(
                            rule = rule,
                            batteryPct = snap.batteryPct,
                            charging = chargingNow,
                            wasCharging = prevCharging,
                            tempC = snap.batteryTempTenthsC / 10f,
                            nowHour = cal.get(Calendar.HOUR_OF_DAY),
                            nowMinute = cal.get(Calendar.MINUTE),
                            nowMs = nowMs,
                            lastFiredMs = lastFired
                        )
                        if (fired) {
                            smartRuleCooldowns[rule.id] = nowMs
                            executeSmartRuleAction(rule)
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        runCatching { ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED) }
        smartPowerReceiver = receiver
    }

    private fun triggerDeterrentBurst(lens: CameraLensOption) {
        deterrentJob?.cancel()
        deterrentJob = serviceScope.launch {
            val toneGen = runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 95) }.getOrNull()
            try {
                repeat(3) {
                    if (!motionGuard.isArmed) return@launch
                    runCatching { toneGen?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 520) }
                    if (lens == CameraLensOption.BACK) {
                        motionGuard.setTorchEnabled(true)
                    }
                    delay(360L)
                    if (lens == CameraLensOption.BACK && motionGuard.isArmed) {
                        motionGuard.setTorchEnabled(false)
                    }
                    delay(260L)
                }
            } finally {
                runCatching { toneGen?.stopTone() }
                runCatching { toneGen?.release() }
                if (lens == CameraLensOption.BACK && motionGuard.isArmed) {
                    motionGuard.setTorchEnabled(executor.torchOn)
                }
            }
        }
    }

    private fun startHeartbeatLoop() {
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch {
            while (isActive) {
                delay(HEARTBEAT_INTERVAL_MS)
                if (mqttClient.linkStatus.value.phase == MqttConnectionPhase.CONNECTED) {
                    publishOnlineAndTelemetry()
                }
            }
        }
    }

    private fun registerNetworkWatchdog() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        networkCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val transport = inspector.readNetworkTransport()
                val transportChanged = transport != lastKnownTransport && transport != NetworkTransport.OFFLINE
                lastKnownTransport = transport
                _runtimeState.value = _runtimeState.value.copy(networkTransport = transport)
                if (hadNetworkDrop || transportChanged) {
                    hadNetworkDrop = false
                    appendEvent(
                        ConnectionEventType.NETWORK_RESTORED,
                        "Network active (${transport.name}); triggering immediate MQTT reconnect"
                    )
                    mqttClient.triggerImmediateReconnect()
                }
            }

            override fun onLost(network: Network) {
                val transport = inspector.readNetworkTransport()
                lastKnownTransport = transport
                _runtimeState.value = _runtimeState.value.copy(networkTransport = transport)
                if (transport == NetworkTransport.OFFLINE) {
                    hadNetworkDrop = true
                    appendEvent(
                        ConnectionEventType.NETWORK_DROP,
                        "Network lost • Exponential backoff retry loop active (3s base)"
                    )
                }
            }
        }

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(request, callback) }
        networkCallback = callback
    }

    private fun appendCommand(record: CommandRecord) {
        val updated = (listOf(record) + _runtimeState.value.recentCommands).take(30)
        _runtimeState.value = _runtimeState.value.copy(recentCommands = updated)
    }

    private fun appendEvent(type: ConnectionEventType, detail: String) {
        val evt = ConnectionEventRecord(
            id = UUID.randomUUID().toString(),
            eventType = type,
            detail = detail
        )
        val updated = (listOf(evt) + _runtimeState.value.recentEvents).take(40)
        _runtimeState.value = _runtimeState.value.copy(recentEvents = updated)
    }

    private fun createSilentNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
            val consentChannel = NotificationChannel(
                CONSENT_CHANNEL_ID,
                "PulseLink Display Share Requests",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts you when your paired Controller requests one-time screen-share permission."
            }
            nm.createNotificationChannel(consentChannel)
        }
    }

    private fun postScreenConsentNotification(quality: StreamQuality) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val consentIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_REQUEST_SCREEN_CAST, true)
            putExtra(MainActivity.EXTRA_SCREEN_CAST_QUALITY, quality.name)
        }
        val pending = PendingIntent.getActivity(
            applicationContext,
            CONSENT_NOTIFICATION_ID,
            consentIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(applicationContext, CONSENT_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle("Remote Display Request")
            .setContentText("Tap to allow live screen sharing with your Controller")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(CONSENT_NOTIFICATION_ID, notification)
    }

    private fun publishScreenFrameInternal(
        seq: Long,
        quality: StreamQuality,
        width: Int,
        height: Int,
        base64Jpeg: String
    ) {
        if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return
        val json = PulseTopics.buildSignedScreenFrameJson(
            frameId = "sf_${seq}_${System.currentTimeMillis()}",
            seq = seq,
            quality = quality,
            width = width,
            height = height,
            base64Jpeg = base64Jpeg,
            secretPin = activeSecretPin
        )
        mqttClient.publish(PulseTopics.media(activeDeviceId), json, qos = 0, retain = false)
    }

    private fun publishScreenStatusInternal(status: RemoteScreenStatus) {
        if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return
        val json = PulseTopics.buildSignedScreenStatusJson(
            statusId = "scs_${UUID.randomUUID().toString().take(8)}",
            status = status,
            secretPin = activeSecretPin
        )
        mqttClient.publish(PulseTopics.media(activeDeviceId), json, qos = 1, retain = false)
    }

    private fun buildSilentNotification(statusText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(statusText)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(openAppIntent)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun updateNotification(statusText: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(NOTIFICATION_ID, buildSilentNotification(statusText))
    }

    override fun onDestroy() {
        if (activeServiceInstance === this) {
            activeServiceInstance = null
        }
        unregisterIntruderMonitors()
        smartPowerReceiver?.let { r -> runCatching { unregisterReceiver(r) } }
        smartPowerReceiver = null
        streamAutoStopJob?.cancel()
        deterrentJob?.cancel()
        locationTrailJob?.cancel()
        PulseNotificationListenerService.setNotificationCallback(null)
        runCatching { lanFileManager.release() }
        runCatching { liveStreamer.stop("Target service stopped") }
        runCatching { motionGuard.stop("Target service stopped") }
        runCatching { soundGuard.stop("Target service stopped") }
        runCatching { ScreenCastService.stopCastIfRunning("Target service stopped") }
        runCatching { intercomPlayer.release() }
        runCatching { shakeSosDetector.release() }
        if (activeDeviceId.isNotBlank() && activeSecretPin.isNotBlank()) {
            mqttClient.publish(
                topic = PulseTopics.presence(activeDeviceId),
                payload = PulseTopics.buildSignedPresenceJson(
                    deviceId = activeDeviceId,
                    status = "OFFLINE",
                    source = "STOPPED",
                    secretPin = activeSecretPin,
                    guestPin = activeGuestPinOrNull()
                ),
                qos = 1,
                retain = true
            )
        }
        mqttClient.shutdown()
        executor.release()
        networkCallback?.let { cb ->
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            runCatching { cm?.unregisterNetworkCallback(cb) }
        }
        _runtimeState.value = TargetServiceRuntimeState(running = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "RemoteTargetService"
        private const val CHANNEL_ID = "pulselink_silent_listener"
        private const val CONSENT_CHANNEL_ID = "pulselink_screen_consent"
        private const val NOTIFICATION_ID = 4109
        private const val CONSENT_NOTIFICATION_ID = 4119
        private const val EXTRA_FROM_BOOT = "extra_from_boot"
        private const val ACTION_SYNC_INTRUDER = "com.example.action.SYNC_INTRUDER"
        private const val ACTION_SYNC_RULES = "com.example.action.SYNC_RULES"
        private const val ACTION_FORCE_RECONNECT = "com.example.action.FORCE_RECONNECT"
        private const val ACTION_SEND_DROP = "com.example.action.SEND_DROP"
        private const val EXTRA_DROP_NAME = "extra_drop_name"
        private const val EXTRA_DROP_MIME = "extra_drop_mime"
        private const val EXTRA_DROP_IS_NOTE = "extra_drop_is_note"
        private const val EXTRA_DROP_PATH = "extra_drop_path"
        private const val EXTRA_DROP_TEXT = "extra_drop_text"
        private const val HEARTBEAT_INTERVAL_MS = 5_000L
        private const val MAX_REPLAY_CACHE = 500

        @Volatile
        private var activeServiceInstance: RemoteTargetService? = null

        private val _runtimeState = MutableStateFlow(TargetServiceRuntimeState())
        val runtimeState: StateFlow<TargetServiceRuntimeState> = _runtimeState.asStateFlow()

        fun publishScreenFrame(
            seq: Long,
            quality: StreamQuality,
            width: Int,
            height: Int,
            base64Jpeg: String
        ) {
            activeServiceInstance?.publishScreenFrameInternal(seq, quality, width, height, base64Jpeg)
        }

        fun publishScreenStatus(status: RemoteScreenStatus) {
            activeServiceInstance?.publishScreenStatusInternal(status)
        }

        fun notifyScreenCastActive(
            active: Boolean,
            quality: StreamQuality,
            width: Int,
            height: Int
        ) {
            _runtimeState.value = _runtimeState.value.copy(screenCasting = active)
            activeServiceInstance?.appendEvent(
                ConnectionEventType.SCREEN_CAST,
                if (active) "Live display share started (${width}x${height} • ${quality.label})"
                else "Live display share stopped"
            )
        }

        fun cancelScreenConsentPrompt(context: Context) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.cancel(CONSENT_NOTIFICATION_ID)
        }

        fun triggerManualSos(context: Context): Boolean {
            val instance = activeServiceInstance ?: return false
            if (instance.activeDeviceId.isBlank() || instance.activeSecretPin.isBlank()) return false
            instance.triggerEmergencySos("MANUAL_SOS")
            return true
        }

        fun createStartIntent(context: Context, fromBoot: Boolean = false): Intent {
            return Intent(context, RemoteTargetService::class.java).apply {
                putExtra(EXTRA_FROM_BOOT, fromBoot)
            }
        }

        fun createSyncIntruderIntent(context: Context): Intent {
            return Intent(context, RemoteTargetService::class.java).apply {
                action = ACTION_SYNC_INTRUDER
            }
        }

        fun createSyncRulesIntent(context: Context): Intent {
            return Intent(context, RemoteTargetService::class.java).apply {
                action = ACTION_SYNC_RULES
            }
        }

        fun createForceReconnectIntent(context: Context): Intent {
            return Intent(context, RemoteTargetService::class.java).apply {
                action = ACTION_FORCE_RECONNECT
            }
        }

        fun createSendDropIntent(
            context: Context,
            name: String,
            mimeType: String,
            isNote: Boolean,
            stagedFilePath: String = "",
            noteText: String = ""
        ): Intent {
            return Intent(context, RemoteTargetService::class.java).apply {
                action = ACTION_SEND_DROP
                putExtra(EXTRA_DROP_NAME, name)
                putExtra(EXTRA_DROP_MIME, mimeType)
                putExtra(EXTRA_DROP_IS_NOTE, isNote)
                putExtra(EXTRA_DROP_PATH, stagedFilePath)
                putExtra(EXTRA_DROP_TEXT, noteText)
            }
        }
    }
}
