package com.example.viewmodel

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.MainActivity
import com.example.R
import com.example.data.AuditLogExporter
import com.example.data.BackupCrypto
import com.example.data.AudioLoopClipDocument
import com.example.data.CloudAudioLoopRepository
import com.example.data.CloudAuthManager
import com.example.data.CloudUserProfile
import com.example.data.CloudVaultRepository
import com.example.data.IncidentReportExporter
import com.example.data.PairingStore
import com.example.data.VaultSnapshotDocument
import com.example.model.AlertPreferences
import com.example.model.AlertTier
import com.example.model.AudioLoopConfig
import com.example.model.AudioLoopSource
import com.example.model.AutomationThenAction
import com.example.model.AutomationTrigger
import com.example.model.BackupImportSummary
import com.example.model.CameraLensOption
import com.example.model.ClipboardHistoryItem
import com.example.model.CommandRecord
import com.example.model.CommandStatus
import com.example.model.ConnectionEventRecord
import com.example.model.ConnectionEventType
import com.example.model.ControllerSecurityConfig
import com.example.model.CustomMacro
import com.example.model.CustomMacroStep
import com.example.model.DeviceRole
import com.example.model.DisplayKioskState
import com.example.model.DndFilterMode
import com.example.model.EncryptedDropEntry
import com.example.model.GeofenceConfig
import com.example.model.GeofenceZone
import com.example.model.GuardSensitivity
import com.example.model.GuestAccessConfig
import com.example.model.IncidentClip
import com.example.model.IncidentClipFrame
import com.example.model.IntruderAlertEvent
import com.example.model.IntruderWatchConfig
import com.example.model.LanEndpointInfo
import com.example.model.MirroredNotification
import com.example.model.MotionAlertEvent
import com.example.model.MqttConnectionPhase
import com.example.model.MqttLinkStatus
import com.example.model.MultiTargetStatus
import com.example.model.NetworkTransport
import com.example.model.DiagnosticCheckItem
import com.example.model.PersistentStoreSnapshot
import com.example.model.QueuedCommand
import com.example.model.RemoteAction
import com.example.model.RemoteAppInfo
import com.example.model.RemoteCapturedPhoto
import com.example.model.RemoteFileItem
import com.example.model.RemoteKeyboardKey
import com.example.model.RemoteLocationFix
import com.example.model.RemoteScreenFrame
import com.example.model.RemoteScreenStatus
import com.example.model.RemoteStreamStatus
import com.example.model.RemoteVideoFrame
import com.example.model.RetentionConfig
import com.example.model.RingerModeOption
import com.example.model.SmartAutomationRule
import com.example.model.StreamAudioState
import com.example.model.StreamAutoStopOption
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import com.example.model.TargetAutomationRules
import com.example.model.TargetPermissionSnapshot
import com.example.model.TargetTelemetrySnapshot
import com.example.model.TelemetryAlertConfig
import com.example.model.TelemetrySample
import com.example.model.UptimeDigestSummary
import com.example.mqtt.AlertPolicyEvaluator
import com.example.mqtt.ClipboardHistoryManager
import com.example.mqtt.CryptoAuth
import com.example.mqtt.GeofenceZoneEvaluator
import com.example.mqtt.MqttTopicSubscription
import com.example.mqtt.MqttWebSocketClient
import com.example.mqtt.NetworkAlertEvaluator
import com.example.mqtt.PermissionHealthEvaluator
import com.example.mqtt.PulseTopics
import com.example.mqtt.UptimeDigestCalculator
import com.example.system.AudioClipRecorder
import com.example.system.AudioLoopRuntimeState
import com.example.system.CloudAudioLoopController
import com.example.system.ControllerAudioPlayer
import com.example.system.ControllerIntercomStreamer
import com.example.system.DiagnosticsInspector
import com.example.system.LanFileTransferManager
import com.example.system.PulseControlWidgetProvider
import com.example.system.RemoteTargetService
import com.example.system.TargetDeviceInspector
import com.example.system.TargetServiceRuntimeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.math.roundToInt

enum class RemoteMacro(val label: String) {
    EMERGENCY_LOCATE("Emergency Locate"),
    BEDTIME("Bedtime Lock"),
    MEETING("Meeting Silent")
}

data class ControllerLiveState(
    val targetOnline: Boolean = false,
    val presenceSource: String = "LWT / Pending",
    val lastRttMs: Long? = null,
    val telemetry: TargetTelemetrySnapshot = TargetTelemetrySnapshot(),
    val targetDisplayNameOverride: String? = null,
    val pulledClipboard: String = "",
    val capturedPhoto: RemoteCapturedPhoto? = null,
    val lastLocation: RemoteLocationFix? = null,
    val shellOutput: String = "$ Ready for signed output...",
    val streamStatus: RemoteStreamStatus = RemoteStreamStatus(),
    val latestStreamFrame: RemoteVideoFrame? = null,
    val streamFps: Int = 0,
    val streamMuted: Boolean = false,
    val noiseCancellationEnabled: Boolean = true,
    val selectedStreamLens: CameraLensOption = CameraLensOption.BACK,
    val selectedStreamQuality: StreamQuality = StreamQuality.LOW,
    val selectedAutoStopOption: StreamAutoStopOption = StreamAutoStopOption.FIVE_MIN,
    val selectedStreamZoom: Float = 1.0f,
    val intercomActive: Boolean = false,
    val guardArmed: Boolean = false,
    val guardLens: CameraLensOption = CameraLensOption.BACK,
    val guardSensitivity: GuardSensitivity = GuardSensitivity.MEDIUM,
    val guardSirenOnMotion: Boolean = false,
    val guardNightFlash: Boolean = false,
    val guardStatusMessage: String = "Guard standby",
    val latestMotionAlert: MotionAlertEvent? = null,
    val mirroredNotifications: List<MirroredNotification> = emptyList(),
    val geofenceDistanceMeters: Double? = null,
    val geofenceAlertActive: Boolean = false,
    val intruderWatch: IntruderWatchConfig = IntruderWatchConfig(),
    val intruderStatusMessage: String = "Anti-Theft Watch standby",
    val latestIntruderAlert: IntruderAlertEvent? = null,
    val remoteApps: List<RemoteAppInfo> = emptyList(),
    val dropEntries: List<EncryptedDropEntry> = emptyList(),
    val screenStatus: RemoteScreenStatus = RemoteScreenStatus(),
    val latestScreenFrame: RemoteScreenFrame? = null,
    val screenFps: Int = 0,
    val selectedScreenQuality: StreamQuality = StreamQuality.LOW,
    val telemetryHistory: List<TelemetrySample> = emptyList(),
    val activeTelemetryAlert: String? = null,
    val multiTargetStatuses: Map<String, MultiTargetStatus> = emptyMap(),
    val incidentClips: List<IncidentClip> = emptyList(),
    val locationTrail: List<RemoteLocationFix> = emptyList(),
    val trailTotalMeters: Double = 0.0,
    val displayKioskState: DisplayKioskState = DisplayKioskState(),
    val remoteFilesFolder: String = "App Drops & Clips",
    val remoteFiles: List<RemoteFileItem> = emptyList(),
    val lanEndpoint: LanEndpointInfo? = null,
    val fileTransferStatus: String = "",
    val audioLevel: Float = 0f,
    val intercomLevel: Float = 0f,
    val isRecordingAudioClip: Boolean = false,
    val recordingDurationSec: Int = 0,
    val adaptiveStreamEnabled: Boolean = false,
    val diagnosticChecks: List<DiagnosticCheckItem> = emptyList(),
    val soundGuardArmed: Boolean = false,
    val soundGuardStatusMessage: String = "Sound Guard standby",
    val permissionSnapshot: TargetPermissionSnapshot? = null,
    val revokedPermissionsAlert: List<String> = emptyList(),
    val clipboardHistory: List<ClipboardHistoryItem> = emptyList(),
    val geofenceZoneStates: Map<String, Boolean> = emptyMap(),
    val uptimeDigest: UptimeDigestSummary = UptimeDigestSummary()
)

class PulseLinkViewModel(
    private val store: PairingStore,
    private val inspector: TargetDeviceInspector,
    private val appContext: Context
) : ViewModel() {

    val storeSnapshot: StateFlow<PersistentStoreSnapshot> = store.snapshot
    val targetServiceRuntime: StateFlow<TargetServiceRuntimeState> = RemoteTargetService.runtimeState

    private val controllerMqtt = MqttWebSocketClient()
    private val audioClipRecorder = AudioClipRecorder()
    private var recordingTickerJob: Job? = null
    private var lastAudioLevelEmitMs = 0L
    private var lastIntercomLevelEmitMs = 0L
    private val audioPlayer = ControllerAudioPlayer(
        onAudioLevel = { level ->
            val now = System.currentTimeMillis()
            if (level == 0f || now - lastAudioLevelEmitMs >= 90L) {
                lastAudioLevelEmitMs = now
                _controllerLive.value = _controllerLive.value.copy(audioLevel = level)
            }
        },
        onPcmChunk = { samples, length, rateHz ->
            audioClipRecorder.appendPcm16(samples, length, rateHz)
            audioLoopController.appendStreamPcm(samples, length, rateHz)
        }
    )
    private val intercomStreamer = ControllerIntercomStreamer(
        context = appContext,
        onMicLevel = { level ->
            val now = System.currentTimeMillis()
            if (level == 0f || now - lastIntercomLevelEmitMs >= 90L) {
                lastIntercomLevelEmitMs = now
                _controllerLive.value = _controllerLive.value.copy(intercomLevel = level)
            }
        }
    ) { seq, rateHz, b64Ulaw ->
        val target = store.currentSnapshot().activeTarget ?: return@ControllerIntercomStreamer
        val json = PulseTopics.buildSignedIntercomChunkJson(
            chunkId = "ic_${seq}_${System.currentTimeMillis()}",
            seq = seq,
            sampleRateHz = rateHz,
            base64Ulaw = b64Ulaw,
            secretPin = target.secretPin
        )
        controllerMqtt.publish(
            topic = PulseTopics.intercom(target.deviceId),
            payload = json,
            qos = 0,
            retain = false
        )
    }
    val controllerMqttStatus: StateFlow<MqttLinkStatus> = controllerMqtt.linkStatus

    private val _controllerLive = MutableStateFlow(ControllerLiveState())
    val controllerLive: StateFlow<ControllerLiveState> = _controllerLive.asStateFlow()

    private val _localNetwork = MutableStateFlow(inspector.readNetworkTransport())
    val localNetwork: StateFlow<NetworkTransport> = _localNetwork.asStateFlow()

    private val _controllerCommands = MutableStateFlow<List<CommandRecord>>(emptyList())
    val controllerCommands: StateFlow<List<CommandRecord>> = _controllerCommands.asStateFlow()

    private val _controllerEvents = MutableStateFlow<List<ConnectionEventRecord>>(emptyList())
    val controllerEvents: StateFlow<List<ConnectionEventRecord>> = _controllerEvents.asStateFlow()

    private val _uiMessages = MutableSharedFlow<String>(extraBufferCapacity = 10)
    val uiMessages: SharedFlow<String> = _uiMessages.asSharedFlow()

    private val cloudVaultRepo = CloudVaultRepository(appContext)
    private var cloudVaultJob: Job? = null

    private val cloudAudioLoopRepo = CloudAudioLoopRepository(appContext)
    private var cloudAudioLoopJob: Job? = null

    private val _cloudAudioLoopClips = MutableStateFlow<List<AudioLoopClipDocument>>(emptyList())
    val cloudAudioLoopClips: StateFlow<List<AudioLoopClipDocument>> = _cloudAudioLoopClips.asStateFlow()

    private val audioLoopController = CloudAudioLoopController(
        context = appContext,
        scope = viewModelScope
    ) { segment ->
        handleAudioLoopSegmentReady(segment.adpcmBytes, segment.sampleRateHz, segment.durationSec, segment.recordedAtMs, segment.source)
    }
    val audioLoopRuntime: StateFlow<AudioLoopRuntimeState> = audioLoopController.state

    private val _cloudUser = MutableStateFlow<CloudUserProfile?>(null)
    val cloudUser: StateFlow<CloudUserProfile?> = _cloudUser.asStateFlow()

    private val _cloudVaultMeta = MutableStateFlow<VaultSnapshotDocument?>(null)
    val cloudVaultMeta: StateFlow<VaultSnapshotDocument?> = _cloudVaultMeta.asStateFlow()

    private val _cloudBusy = MutableStateFlow(false)
    val cloudBusy: StateFlow<Boolean> = _cloudBusy.asStateFlow()

    private var activeMqttSessionKey: String = ""
    private var lastActiveTargetId: String = ""
    private var lastActiveTelemetryAlert: String? = null
    private var hadNetworkDrop: Boolean = false
    private var lastKnownTransport: NetworkTransport = inspector.readNetworkTransport()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lowBatteryAlertedForTarget: Boolean = false
    private var wasOnlineBeforeDrop: Boolean = false
    private var lastTargetTransport: NetworkTransport? = null
    private var lastNetworkAlertAtMs: Long = 0L
    private var lastWidgetPushAtMs: Long = 0L
    private var fpsWindowStartMs: Long = 0L
    private var fpsFrameCounter: Int = 0
    private var screenFpsWindowStartMs: Long = 0L
    private var screenFpsCounter: Int = 0
    private var lastTelemetryTs: Long = 0L
    private val seenInboundIds = LinkedHashSet<String>()
    private val seenInboundOrder = ArrayDeque<String>()
    private val inboundDedupLock = Any()
    private val pendingCommandSentAtMs = LinkedHashMap<String, Long>()
    private val pendingPinRotations = LinkedHashMap<String, Pair<String, String>>()
    private val pendingRttLock = Any()
    private var geofencePollJob: Job? = null
    private var geofenceBreachAlerted: Boolean = false
    private var lastPermissionSnapshot: TargetPermissionSnapshot? = null
    private var zoneInsideState: Map<String, Boolean> = emptyMap()

    private data class ChunkAssembly(
        val fileName: String,
        val mimeType: String,
        val totalSizeBytes: Long,
        val totalChunks: Int,
        val chunks: MutableMap<Int, ByteArray> = LinkedHashMap(),
        val createdAtMs: Long = System.currentTimeMillis()
    )
    private val pendingFileChunks = LinkedHashMap<String, ChunkAssembly>()

    init {
        viewModelScope.launch {
            store.snapshot.collectLatest { snap ->
                syncRoleSession(snap)
            }
        }
        viewModelScope.launch {
            controllerMqtt.incomingMessages.collect { msg ->
                handleControllerIncoming(msg.topic, msg.payload, msg.retained)
            }
        }
        viewModelScope.launch {
            controllerMqtt.linkStatus.collectLatest { status ->
                if (status.phase == MqttConnectionPhase.CONNECTED && status.totalReconnects > 0) {
                    val hostLabel = status.activeBrokerUrl
                        .ifBlank { storeSnapshot.value.effectiveBrokerUrl }
                        .removePrefix("wss://")
                        .substringBefore("/")
                    appendControllerEvent(
                        ConnectionEventType.RECONNECTED,
                        "Controller auto-reconnected to $hostLabel (attempt #${status.totalReconnects})"
                    )
                }
            }
        }
        viewModelScope.launch {
            CloudAuthManager.authStateFlow().collectLatest { user ->
                _cloudUser.value = user
                cloudVaultJob?.cancel()
                cloudVaultJob = null
                cloudAudioLoopJob?.cancel()
                cloudAudioLoopJob = null
                if (user == null) {
                    _cloudVaultMeta.value = null
                    _cloudAudioLoopClips.value = emptyList()
                    audioLoopController.stop(emitIdle = true)
                    audioLoopController.stopPlayback()
                } else {
                    cloudVaultJob = viewModelScope.launch {
                        cloudVaultRepo.observeDefaultVault(user.uid)
                            .catch { err ->
                                Log.w(TAG, "Cloud Vault listener paused: ${err.message}")
                            }
                            .collectLatest { meta ->
                                _cloudVaultMeta.value = meta
                            }
                    }
                    cloudAudioLoopJob = viewModelScope.launch {
                        cloudAudioLoopRepo.observeClips(user.uid)
                            .catch { err ->
                                Log.w(TAG, "Cloud Audio Loop listener paused: ${err.message}")
                            }
                            .collectLatest { clips ->
                                _cloudAudioLoopClips.value = clips
                            }
                    }
                    viewModelScope.launch {
                        val cfg = store.currentSnapshot().audioLoopConfig
                        val purged = cloudAudioLoopRepo.purgeExpiredAndOverflow(
                            retentionHours = cfg.retentionHours,
                            maxClips = cfg.maxClips
                        ).getOrDefault(0)
                        if (purged > 0) {
                            audioLoopController.recordSyncResult(
                                uploaded = false,
                                purged = purged,
                                message = "Auto-deleted $purged expired clip(s)"
                            )
                        }
                    }
                }
            }
        }
        registerConnectivityWatchdog()
    }

    private fun syncRoleSession(snap: PersistentStoreSnapshot) {
        when (snap.role) {
            DeviceRole.TARGET -> {
                intercomStreamer.stop()
                audioPlayer.stopPlayback()
                if (activeMqttSessionKey.isNotEmpty()) {
                    controllerMqtt.disconnectCleanly()
                    activeMqttSessionKey = ""
                }
                if (snap.targetIdentity.armed && snap.autoReconnectEnabled) {
                    startTargetServiceSafely(fromBoot = snap.bootRecoveryPending)
                }
            }
            DeviceRole.CONTROLLER -> {
                stopTargetServiceSafely()
                val target = snap.activeTarget
                if (target == null || !snap.autoReconnectEnabled) {
                    intercomStreamer.stop()
                    audioPlayer.stopPlayback()
                    if (activeMqttSessionKey.isNotEmpty()) {
                        controllerMqtt.disconnectCleanly()
                        activeMqttSessionKey = ""
                    }
                    return
                }
                val brokerUrl = snap.effectiveBrokerUrl
                val backupKey = snap.backupBrokerUrls.joinToString(",")
                val targetCredKey = snap.savedTargets.joinToString("|") { "${it.deviceId}:${it.secretPin}" }
                val newKey = "${snap.controllerClientId}:${target.deviceId}:${target.secretPin}:$brokerUrl|$backupKey|${snap.brokerUsername}:${snap.brokerPassword.length}|$targetCredKey"
                val seededGrid = snap.savedTargets.associate { saved ->
                    val existing = _controllerLive.value.multiTargetStatuses[saved.deviceId]
                    saved.deviceId to (existing?.copy(displayName = existing.displayName.ifBlank { saved.displayName })
                        ?: MultiTargetStatus(deviceId = saved.deviceId, displayName = saved.displayName))
                }
                if (activeMqttSessionKey != newKey) {
                    val activeChanged = lastActiveTargetId != target.deviceId
                    activeMqttSessionKey = newKey
                    lastActiveTargetId = target.deviceId
                    if (activeChanged) {
                        intercomStreamer.stop()
                        audioPlayer.stopPlayback()
                        fpsWindowStartMs = 0L
                        fpsFrameCounter = 0
                        screenFpsWindowStartMs = 0L
                        screenFpsCounter = 0
                        lastTelemetryTs = 0L
                        lowBatteryAlertedForTarget = false
                        lastActiveTelemetryAlert = null
                        wasOnlineBeforeDrop = false
                        lastTargetTransport = null
                        lastNetworkAlertAtMs = 0L
                        lastWidgetPushAtMs = 0L
                        lastPermissionSnapshot = null
                        zoneInsideState = emptyMap()
                        pendingFileChunks.clear()
                        synchronized(inboundDedupLock) {
                            seenInboundIds.clear()
                            seenInboundOrder.clear()
                        }
                        synchronized(pendingRttLock) {
                            pendingCommandSentAtMs.clear()
                        }
                        _controllerLive.value = ControllerLiveState(multiTargetStatuses = seededGrid)
                        _controllerCommands.value = emptyList()
                    } else {
                        _controllerLive.value = _controllerLive.value.copy(multiTargetStatuses = seededGrid)
                    }
                    appendControllerEvent(
                        ConnectionEventType.RECONNECTED,
                        "Opening persistent MQTT session for ${target.displayName} (+${(snap.savedTargets.size - 1).coerceAtLeast(0)} fleet)"
                    )
                    val subs = buildList {
                        add(MqttTopicSubscription(PulseTopics.presence(target.deviceId), qos = 1))
                        add(MqttTopicSubscription(PulseTopics.telemetry(target.deviceId), qos = 1))
                        add(MqttTopicSubscription(PulseTopics.ack(target.deviceId), qos = 1))
                        add(MqttTopicSubscription(PulseTopics.media(target.deviceId), qos = 1))
                        snap.savedTargets.forEach { other ->
                            if (other.deviceId != target.deviceId) {
                                add(MqttTopicSubscription(PulseTopics.presence(other.deviceId), qos = 1))
                                add(MqttTopicSubscription(PulseTopics.telemetry(other.deviceId), qos = 1))
                            }
                        }
                    }.distinctBy { it.topic }

                    controllerMqtt.startPersistentSession(
                        clientId = snap.controllerClientId,
                        subscriptions = subs,
                        will = null,
                        brokerUrl = brokerUrl,
                        backupBrokerUrls = snap.backupBrokerUrls,
                        username = snap.brokerUsername,
                        password = snap.brokerPassword,
                        onFailover = { fromUrl, toUrl ->
                            appendControllerEvent(
                                ConnectionEventType.BROKER_FAILOVER,
                                "Failover switched ${fromUrl.removePrefix("wss://").substringBefore("/")} -> ${toUrl.removePrefix("wss://").substringBefore("/")}"
                            )
                        },
                        onConnected = { sessionPresent ->
                            if (sessionPresent) {
                                appendControllerEvent(
                                    ConnectionEventType.RECONNECTED,
                                    "Resumed persistent MQTT session (clean_session=False)"
                                )
                            }
                        }
                    )
                } else if (_controllerLive.value.multiTargetStatuses.keys != seededGrid.keys) {
                    _controllerLive.value = _controllerLive.value.copy(multiTargetStatuses = seededGrid)
                }
            }
            DeviceRole.UNSET -> {
                intercomStreamer.stop()
                audioPlayer.stopPlayback()
                stopTargetServiceSafely()
                if (activeMqttSessionKey.isNotEmpty()) {
                    controllerMqtt.disconnectCleanly()
                    activeMqttSessionKey = ""
                }
            }
        }
        syncGeofencePolling(snap)
        PulseControlWidgetProvider.refreshAllWidgets(appContext)
    }

    private fun syncGeofencePolling(snap: PersistentStoreSnapshot) {
        geofencePollJob?.cancel()
        geofencePollJob = null
        val geofence = snap.geofence
        if (snap.role != DeviceRole.CONTROLLER ||
            !snap.autoReconnectEnabled ||
            snap.activeTarget == null ||
            !geofence.enabled ||
            geofence.autoPollMinutes <= 0
        ) {
            return
        }
        geofencePollJob = viewModelScope.launch {
            while (isActive) {
                delay(geofence.autoPollMinutes.toLong() * 60_000L)
                if (_controllerLive.value.targetOnline) {
                    sendRemoteCommand(RemoteAction.LOCATE_PING, null)
                }
            }
        }
    }

    private fun handleControllerIncoming(topic: String, payload: String, retained: Boolean = false) {
        val snap = storeSnapshot.value
        val target = snap.activeTarget ?: return

        val presenceTarget = snap.savedTargets.firstOrNull { PulseTopics.presence(it.deviceId) == topic }
        if (presenceTarget != null) {
            val parsed = PulseTopics.parseSignedPresence(
                jsonRaw = payload,
                secretPin = presenceTarget.secretPin,
                expectedDeviceId = presenceTarget.deviceId
            ) ?: return
            if (!recordInboundNonce("presence:${presenceTarget.deviceId}:${parsed.source}:${parsed.timestampMs}:${parsed.status}")) return
            val status = parsed.status
            val source = parsed.source
            val online = status.equals("ONLINE", ignoreCase = true)
            val curLive = _controllerLive.value
            val updatedGrid = curLive.multiTargetStatuses.toMutableMap()
            val prevEntry = updatedGrid[presenceTarget.deviceId]
                ?: MultiTargetStatus(deviceId = presenceTarget.deviceId, displayName = presenceTarget.displayName)
            updatedGrid[presenceTarget.deviceId] = prevEntry.copy(
                online = online,
                presenceSource = source,
                lastSeenMs = System.currentTimeMillis()
            )

            if (presenceTarget.deviceId == target.deviceId) {
                val streamWasActive = curLive.streamStatus.videoState == StreamVideoState.STREAMING ||
                    curLive.streamStatus.videoState == StreamVideoState.STARTING
                if (!online && streamWasActive) {
                    audioPlayer.stopPlayback()
                    fpsFrameCounter = 0
                    fpsWindowStartMs = 0L
                }
                val screenWasActive = curLive.screenStatus.videoState == StreamVideoState.STREAMING ||
                    curLive.screenStatus.videoState == StreamVideoState.STARTING
                if (!online && screenWasActive) {
                    screenFpsCounter = 0
                    screenFpsWindowStartMs = 0L
                }
                _controllerLive.value = curLive.copy(
                    targetOnline = online,
                    presenceSource = source,
                    multiTargetStatuses = updatedGrid,
                    streamFps = if (!online && streamWasActive) 0 else curLive.streamFps,
                    streamStatus = if (!online && streamWasActive) {
                        curLive.streamStatus.copy(
                            videoState = StreamVideoState.STOPPED,
                            audioState = StreamAudioState.STOPPED,
                            message = "Target went offline; live stream ended"
                        )
                    } else curLive.streamStatus,
                    screenFps = if (!online && screenWasActive) 0 else curLive.screenFps,
                    screenStatus = if (!online && screenWasActive) {
                        curLive.screenStatus.copy(
                            videoState = StreamVideoState.STOPPED,
                            needsConsent = false,
                            message = "Target went offline; display share ended"
                        )
                    } else curLive.screenStatus
                )
                if (online) {
                    wasOnlineBeforeDrop = true
                    if (store.currentSnapshot().queuedCommands.any { it.targetDeviceId == target.deviceId }) {
                        flushQueuedCommands(target.deviceId)
                    }
                } else if (wasOnlineBeforeDrop && source == "LWT") {
                    wasOnlineBeforeDrop = false
                    postControllerAlert(
                        title = "${target.displayName} went offline",
                        body = "Unexpected disconnection detected via MQTT Last Will."
                    )
                }
                if (!online) {
                    PulseControlWidgetProvider.saveWidgetTelemetry(
                        context = appContext,
                        online = false,
                        batteryPct = curLive.telemetry.batteryPct,
                        charging = curLive.telemetry.charging,
                        transportLabel = "Offline"
                    )
                    lastWidgetPushAtMs = System.currentTimeMillis()
                }
                appendControllerEvent(
                    if (online) ConnectionEventType.TARGET_ONLINE else ConnectionEventType.LWT_OFFLINE,
                    if (online) "${target.displayName} is ONLINE ($source)"
                    else "${target.displayName} went OFFLINE (detected via $source)"
                )
            } else {
                _controllerLive.value = curLive.copy(multiTargetStatuses = updatedGrid)
            }
            return
        }

        val telemetryTarget = snap.savedTargets.firstOrNull { PulseTopics.telemetry(it.deviceId) == topic }
        if (telemetryTarget != null) {
            val parsed = PulseTopics.parseTelemetry(
                jsonRaw = payload,
                secretPin = telemetryTarget.secretPin,
                expectedDeviceId = telemetryTarget.deviceId
            ) ?: return
            val telemetry = parsed.second
            val tempC = telemetry.batteryTempTenthsC / 10f
            val curLive = _controllerLive.value
            val updatedGrid = curLive.multiTargetStatuses.toMutableMap()
            val prevEntry = updatedGrid[telemetryTarget.deviceId]
                ?: MultiTargetStatus(deviceId = telemetryTarget.deviceId, displayName = telemetryTarget.displayName)
            val staleRetainedAfterOffline = retained &&
                !prevEntry.online &&
                (prevEntry.presenceSource.equals("LWT", ignoreCase = true) ||
                    prevEntry.presenceSource.equals("STOPPED", ignoreCase = true))
            val onlineFromTelemetry = !staleRetainedAfterOffline
            updatedGrid[telemetryTarget.deviceId] = prevEntry.copy(
                displayName = parsed.first?.ifBlank { null } ?: prevEntry.displayName,
                online = onlineFromTelemetry,
                presenceSource = if (onlineFromTelemetry) "TELEMETRY" else prevEntry.presenceSource,
                batteryPct = telemetry.batteryPct,
                charging = telemetry.charging,
                tempC = tempC,
                ramFreePct = telemetry.ramFreePct,
                networkTransport = telemetry.networkTransport,
                torchOn = telemetry.torchOn,
                ringing = telemetry.ringing,
                lastSeenMs = telemetry.updatedAtMs
            )

            if (telemetryTarget.deviceId == target.deviceId) {
                if (telemetry.updatedAtMs < lastTelemetryTs) {
                    _controllerLive.value = curLive.copy(multiTargetStatuses = updatedGrid)
                    return
                }
                lastTelemetryTs = telemetry.updatedAtMs
                if (onlineFromTelemetry) {
                    wasOnlineBeforeDrop = true
                }
                if (!telemetry.charging && telemetry.batteryPct <= 15 && !lowBatteryAlertedForTarget) {
                    lowBatteryAlertedForTarget = true
                    postControllerAlert(
                        title = "${target.displayName} low battery (${telemetry.batteryPct}%)",
                        body = "Plug in charger to keep Target online."
                    )
                } else if (telemetry.batteryPct >= 25 || telemetry.charging) {
                    lowBatteryAlertedForTarget = false
                }
                val sample = TelemetrySample(
                    timestampMs = telemetry.updatedAtMs,
                    batteryPct = telemetry.batteryPct,
                    tempC = tempC,
                    ramFreePct = telemetry.ramFreePct
                )
                val nextHistory = (curLive.telemetryHistory + sample).takeLast(MAX_TELEMETRY_HISTORY)
                val alertMsg = PulseTopics.validateTelemetryAlert(sample, snap.telemetryAlertConfig)
                if (alertMsg != null && alertMsg != lastActiveTelemetryAlert) {
                    postControllerAlert(
                        title = "${target.displayName} Vitals Alert",
                        body = alertMsg
                    )
                }
                val resolvedTargetName = parsed.first?.ifBlank { null } ?: target.displayName
                val nowMs = System.currentTimeMillis()
                val netAlert = NetworkAlertEvaluator.evaluate(
                    targetName = resolvedTargetName,
                    previous = lastTargetTransport,
                    current = telemetry.networkTransport,
                    lastAlertAtMs = lastNetworkAlertAtMs,
                    nowMs = nowMs
                )
                val transportChanged = lastTargetTransport != null && lastTargetTransport != telemetry.networkTransport
                lastTargetTransport = telemetry.networkTransport
                if (netAlert != null) {
                    lastNetworkAlertAtMs = nowMs
                    postControllerAlert(title = netAlert.title, body = netAlert.body, tier = AlertTier.INFO)
                    appendControllerEvent(ConnectionEventType.NETWORK_CHANGE, netAlert.body)
                }
                if (onlineFromTelemetry && (transportChanged || nowMs - lastWidgetPushAtMs >= 15_000L)) {
                    lastWidgetPushAtMs = nowMs
                    PulseControlWidgetProvider.saveWidgetTelemetry(
                        context = appContext,
                        online = true,
                        batteryPct = telemetry.batteryPct,
                        charging = telemetry.charging,
                        transportLabel = NetworkAlertEvaluator.transportLabel(telemetry.networkTransport)
                    )
                }
                lastActiveTelemetryAlert = alertMsg
                _controllerLive.value = curLive.copy(
                    telemetry = telemetry,
                    targetDisplayNameOverride = parsed.first,
                    targetOnline = onlineFromTelemetry,
                    pulledClipboard = telemetry.clipboardText.ifBlank { curLive.pulledClipboard },
                    telemetryHistory = nextHistory,
                    activeTelemetryAlert = alertMsg,
                    multiTargetStatuses = updatedGrid
                )
            } else {
                _controllerLive.value = curLive.copy(multiTargetStatuses = updatedGrid)
            }
            return
        }

        when (topic) {
            PulseTopics.ack(target.deviceId) -> {
                val obj = runCatching { JSONObject(payload) }.getOrNull() ?: return
                val cmdId = obj.optString("id").trim()
                if (cmdId.isBlank()) return
                val actionRaw = obj.optString("action")
                val statusRaw = obj.optString("status")
                val msg = obj.optString("message", "Done")
                val extra = obj.optString("extra", "")
                val ts = obj.optLong("ts", 0L)
                val sig = obj.optString("sig", "")
                val canonical = "$cmdId|$actionRaw|$statusRaw|$msg|$ts"
                if (!CryptoAuth.isTimestampFresh(ts)) return
                if (!CryptoAuth.verifyBody(target.secretPin, canonical, sig)) return
                if (!recordInboundNonce("ack:$cmdId")) return

                val parsedStatus = CommandStatus.fromRaw(statusRaw)
                val parsedAction = RemoteAction.fromRaw(actionRaw)
                val rttMs = synchronized(pendingRttLock) {
                    pendingCommandSentAtMs.remove(cmdId)
                }?.let { sentAt -> (System.currentTimeMillis() - sentAt).coerceAtLeast(1L) }
                val rotatedPair = synchronized(pendingRttLock) {
                    pendingPinRotations.remove(cmdId)
                }
                if (parsedAction == RemoteAction.PIN_ROTATE &&
                    parsedStatus == CommandStatus.ACKED &&
                    rotatedPair != null
                ) {
                    store.updateSavedTargetSecretPin(rotatedPair.first, rotatedPair.second)
                    appendControllerEvent(
                        ConnectionEventType.PIN_ROTATED,
                        "Rotated Secret PIN for ${target.displayName}"
                    )
                    _uiMessages.tryEmit("Secret PIN rotated for ${target.displayName}")
                }

                val pulledText = if (parsedAction == RemoteAction.CLIPBOARD_PULL && parsedStatus == CommandStatus.ACKED) {
                    extra.ifBlank { msg }.takeIf { it.isNotBlank() && it != "(Target clipboard is empty)" }
                } else null
                val nextClipHistory = if (pulledText != null) {
                    ClipboardHistoryManager.record(_controllerLive.value.clipboardHistory, pulledText, "Target")
                } else {
                    _controllerLive.value.clipboardHistory
                }
                _controllerLive.value = _controllerLive.value.copy(
                    lastRttMs = rttMs ?: _controllerLive.value.lastRttMs,
                    pulledClipboard = pulledText ?: _controllerLive.value.pulledClipboard,
                    clipboardHistory = nextClipHistory,
                    shellOutput = if (parsedAction == RemoteAction.SHELL_EXEC && extra.isNotBlank()) {
                        extra
                    } else {
                        _controllerLive.value.shellOutput
                    }
                )

                val displayMsg = if (rttMs != null) "$msg (${rttMs}ms)" else msg
                val updatedList = _controllerCommands.value.map { record ->
                    if (record.id == cmdId) {
                        record.copy(status = parsedStatus, resultMessage = displayMsg, timestampMs = System.currentTimeMillis())
                    } else record
                }.let { list ->
                    if (list.any { it.id == cmdId }) list
                    else listOf(CommandRecord(cmdId, parsedAction, null, parsedStatus, displayMsg)) + list
                }
                _controllerCommands.value = updatedList.take(30)
                appendControllerEvent(
                    if (parsedStatus == CommandStatus.ACKED) ConnectionEventType.COMMAND_EXECUTED else ConnectionEventType.COMMAND_FAILED,
                    "${parsedAction.title}: $displayMsg"
                )
            }
            PulseTopics.media(target.deviceId) -> {
                val parsedMedia = PulseTopics.parseMedia(payload, target.secretPin) ?: return
                val mediaId = runCatching { JSONObject(payload).optString("id").trim() }.getOrDefault("")
                if (mediaId.isBlank() || !recordInboundNonce("media:$mediaId")) return
                when (parsedMedia) {
                    is PulseTopics.ParsedMedia.Photo -> {
                        val media = parsedMedia
                        _controllerLive.value = _controllerLive.value.copy(capturedPhoto = media.photo)
                        appendControllerEvent(
                            ConnectionEventType.COMMAND_EXECUTED,
                            "Received ${media.photo.lens} camera Base64 photo (${media.photo.jpegBytes.size / 1024} KB)"
                        )
                    }
                    is PulseTopics.ParsedMedia.Shell -> {
                        _controllerLive.value = _controllerLive.value.copy(shellOutput = parsedMedia.output)
                    }
                    is PulseTopics.ParsedMedia.Location -> {
                        val fix = parsedMedia.fix
                        val cur = _controllerLive.value
                        val prevLast = cur.locationTrail.lastOrNull()
                        val isDistinct = prevLast == null ||
                            BackupCrypto.haversineMeters(prevLast.latitude, prevLast.longitude, fix.latitude, fix.longitude) >= 5.0 ||
                            (fix.capturedAtMs - prevLast.capturedAtMs) >= 30_000L
                        val nextTrail = if (isDistinct) (cur.locationTrail + fix).takeLast(50) else cur.locationTrail
                        val nextTotalMeters = PulseTopics.computePathDistanceMeters(nextTrail)
                        _controllerLive.value = cur.copy(
                            lastLocation = fix,
                            locationTrail = nextTrail,
                            trailTotalMeters = nextTotalMeters
                        )
                        evaluateGeofenceAgainstFix(fix, target.displayName)
                        appendControllerEvent(
                            ConnectionEventType.COMMAND_EXECUTED,
                            "Location fix: ${"%.4f".format(fix.latitude)}, ${"%.4f".format(fix.longitude)}"
                        )
                    }
                    is PulseTopics.ParsedMedia.VideoFrame -> {
                        val now = System.currentTimeMillis()
                        if (fpsWindowStartMs == 0L) fpsWindowStartMs = now
                        fpsFrameCounter++
                        var nextFps = _controllerLive.value.streamFps
                        if (now - fpsWindowStartMs >= 1000L) {
                            nextFps = fpsFrameCounter
                            fpsFrameCounter = 0
                            fpsWindowStartMs = now
                        }
                        val cur = _controllerLive.value
                        val promotedStatus = if (cur.streamStatus.videoState != StreamVideoState.STREAMING) {
                            cur.streamStatus.copy(videoState = StreamVideoState.STREAMING)
                        } else {
                            cur.streamStatus
                        }
                        _controllerLive.value = cur.copy(
                            latestStreamFrame = parsedMedia.frame,
                            streamFps = nextFps,
                            streamStatus = promotedStatus
                        )
                    }
                    is PulseTopics.ParsedMedia.AudioChunk -> {
                        val cur = _controllerLive.value
                        val streamActive = cur.streamStatus.videoState == StreamVideoState.STREAMING ||
                            cur.streamStatus.videoState == StreamVideoState.STARTING
                        if (!cur.streamMuted && streamActive) {
                            audioPlayer.enqueueUlawChunk(parsedMedia.chunk.sampleRateHz, parsedMedia.chunk.ulawBytes)
                            if (cur.streamStatus.audioState != StreamAudioState.STREAMING) {
                                _controllerLive.value = cur.copy(
                                    streamStatus = cur.streamStatus.copy(audioState = StreamAudioState.STREAMING)
                                )
                            }
                        }
                    }
                    is PulseTopics.ParsedMedia.StreamStatus -> {
                        if (parsedMedia.status.videoState == StreamVideoState.STOPPED ||
                            parsedMedia.status.videoState == StreamVideoState.ERROR
                        ) {
                            audioPlayer.stopPlayback()
                            fpsFrameCounter = 0
                            fpsWindowStartMs = 0L
                        }
                        _controllerLive.value = _controllerLive.value.copy(
                            streamStatus = parsedMedia.status,
                            noiseCancellationEnabled = parsedMedia.status.noiseCancellation,
                            selectedStreamZoom = parsedMedia.status.zoomRatio,
                            streamFps = if (parsedMedia.status.videoState == StreamVideoState.STOPPED ||
                                parsedMedia.status.videoState == StreamVideoState.ERROR
                            ) 0 else _controllerLive.value.streamFps
                        )
                        audioPlayer.setNoiseCancellationEnabled(parsedMedia.status.noiseCancellation)
                    }
                    is PulseTopics.ParsedMedia.ScreenFrame -> {
                        val now = System.currentTimeMillis()
                        if (screenFpsWindowStartMs == 0L) screenFpsWindowStartMs = now
                        screenFpsCounter++
                        var nextFps = _controllerLive.value.screenFps
                        if (now - screenFpsWindowStartMs >= 1000L) {
                            nextFps = screenFpsCounter
                            screenFpsCounter = 0
                            screenFpsWindowStartMs = now
                        }
                        val cur = _controllerLive.value
                        val promoted = if (cur.screenStatus.videoState != StreamVideoState.STREAMING || cur.screenStatus.needsConsent) {
                            cur.screenStatus.copy(
                                videoState = StreamVideoState.STREAMING,
                                needsConsent = false,
                                message = "Live display sharing (${parsedMedia.frame.width}x${parsedMedia.frame.height})"
                            )
                        } else {
                            cur.screenStatus
                        }
                        _controllerLive.value = cur.copy(
                            latestScreenFrame = parsedMedia.frame,
                            screenFps = nextFps,
                            screenStatus = promoted
                        )
                    }
                    is PulseTopics.ParsedMedia.ScreenStatus -> {
                        if (parsedMedia.status.videoState == StreamVideoState.STOPPED ||
                            parsedMedia.status.videoState == StreamVideoState.ERROR
                        ) {
                            screenFpsCounter = 0
                            screenFpsWindowStartMs = 0L
                        }
                        _controllerLive.value = _controllerLive.value.copy(
                            screenStatus = parsedMedia.status,
                            screenFps = if (parsedMedia.status.videoState == StreamVideoState.STOPPED ||
                                parsedMedia.status.videoState == StreamVideoState.ERROR
                            ) 0 else _controllerLive.value.screenFps
                        )
                    }
                    is PulseTopics.ParsedMedia.Notification -> {
                        val incoming = parsedMedia.notification
                        val existing = _controllerLive.value.mirroredNotifications
                            .filterNot { it.key == incoming.key && incoming.key.isNotBlank() }
                        _controllerLive.value = _controllerLive.value.copy(
                            mirroredNotifications = (listOf(incoming) + existing).take(15)
                        )
                    }
                    is PulseTopics.ParsedMedia.MotionAlert -> {
                        val alert = parsedMedia.alert
                        _controllerLive.value = _controllerLive.value.copy(
                            latestMotionAlert = alert,
                            guardArmed = true
                        )
                        appendControllerEvent(
                            ConnectionEventType.MOTION_DETECTED,
                            "Motion Alert on ${target.displayName} (${alert.scorePct}% on ${alert.lens.label})"
                        )
                        postControllerAlert(
                            title = "Motion detected on ${target.displayName}",
                            body = "${alert.scorePct}% change on ${alert.lens.label} camera."
                        )
                    }
                    is PulseTopics.ParsedMedia.GuardStatus -> {
                        _controllerLive.value = _controllerLive.value.copy(
                            guardArmed = parsedMedia.armed,
                            guardLens = parsedMedia.lens,
                            guardStatusMessage = parsedMedia.message
                        )
                    }
                    is PulseTopics.ParsedMedia.SoundAlert -> {
                        _controllerLive.value = _controllerLive.value.copy(
                            soundGuardArmed = true,
                            soundGuardStatusMessage = "Spike alert (~${parsedMedia.dbLevel} dB)"
                        )
                        appendControllerEvent(
                            ConnectionEventType.SOUND_ALERT,
                            "Loud sound on ${target.displayName} (~${parsedMedia.dbLevel} dB ≥ ${parsedMedia.thresholdDb} dB)"
                        )
                        postControllerAlert(
                            title = "Sound Alert on ${target.displayName}",
                            body = "Ambient spike detected (~${parsedMedia.dbLevel} dB).",
                            tier = AlertTier.WARNING
                        )
                    }
                    is PulseTopics.ParsedMedia.PermissionStatus -> {
                        val incoming = parsedMedia.snapshot
                        val revoked = PermissionHealthEvaluator.listRevoked(lastPermissionSnapshot, incoming)
                        lastPermissionSnapshot = incoming
                        val missingAll = PermissionHealthEvaluator.listMissing(incoming)
                        _controllerLive.value = _controllerLive.value.copy(
                            permissionSnapshot = incoming,
                            revokedPermissionsAlert = missingAll
                        )
                        if (revoked.isNotEmpty()) {
                            val summary = revoked.joinToString(", ")
                            appendControllerEvent(
                                ConnectionEventType.PERMISSION_REVOKED,
                                "${target.displayName} lost permission(s): $summary"
                            )
                            postControllerAlert(
                                title = "Permission Revoked: ${target.displayName}",
                                body = "Re-enable on Target: $summary",
                                tier = AlertTier.WARNING
                            )
                        }
                    }
                    is PulseTopics.ParsedMedia.IntruderAlert -> {
                        val alert = parsedMedia.alert
                        val isSos = alert.reason.contains("SOS", ignoreCase = true)
                        _controllerLive.value = _controllerLive.value.copy(
                            latestIntruderAlert = alert,
                            intruderStatusMessage = alert.message
                        )
                        appendControllerEvent(
                            if (isSos) ConnectionEventType.SOS_TRIGGERED else ConnectionEventType.INTRUDER_ALERT,
                            "${target.displayName}: ${alert.message}"
                        )
                        postControllerAlert(
                            title = if (isSos) "SOS EMERGENCY: ${target.displayName}" else "Anti-Theft Alert: ${target.displayName}",
                            body = alert.message,
                            tier = AlertTier.CRITICAL
                        )
                    }
                    is PulseTopics.ParsedMedia.IntruderStatus -> {
                        _controllerLive.value = _controllerLive.value.copy(
                            intruderWatch = parsedMedia.config,
                            intruderStatusMessage = parsedMedia.message
                        )
                    }
                    is PulseTopics.ParsedMedia.AppList -> {
                        _controllerLive.value = _controllerLive.value.copy(remoteApps = parsedMedia.apps)
                    }
                    is PulseTopics.ParsedMedia.FileDrop -> {
                        val decrypted = BackupCrypto.decryptPinGcm(parsedMedia.encryptedEnvelope, target.secretPin).getOrNull()
                        if (decrypted != null && decrypted.size <= MAX_DROP_BYTES) {
                            val dropsDir = File(appContext.filesDir, "drops").apply { mkdirs() }
                            val safeName = PulseTopics.sanitizeDropFileName(parsedMedia.name)
                            val outFile = File(dropsDir, "${System.currentTimeMillis()}_$safeName")
                            val savedPath = if (outFile.canonicalPath.startsWith(dropsDir.canonicalPath + File.separator)) {
                                runCatching {
                                    outFile.writeBytes(decrypted)
                                    outFile.absolutePath
                                }.getOrNull()
                            } else null
                            val noteText = if (parsedMedia.isNote) String(decrypted, StandardCharsets.UTF_8).take(8000) else null
                            val entry = EncryptedDropEntry(
                                id = parsedMedia.dropId,
                                name = safeName,
                                mimeType = PulseTopics.sanitizeDropMimeType(parsedMedia.mimeType),
                                isNote = parsedMedia.isNote,
                                textContent = noteText,
                                sizeBytes = decrypted.size,
                                direction = "INBOUND",
                                timestampMs = parsedMedia.timestampMs,
                                savedLocalPath = savedPath
                            )
                            _controllerLive.value = _controllerLive.value.copy(
                                dropEntries = (listOf(entry) + _controllerLive.value.dropEntries).take(15)
                            )
                            appendControllerEvent(
                                ConnectionEventType.FILE_DROP,
                                "Received ${if (entry.isNote) "note" else entry.name} from ${target.displayName}"
                            )
                            postControllerAlert(
                                title = "Encrypted Drop from ${target.displayName}",
                                body = if (entry.isNote) noteText?.take(80).orEmpty() else "${entry.name} (${entry.sizeBytes} B)"
                            )
                        }
                    }
                    is PulseTopics.ParsedMedia.ClipFrame -> {
                        val cur = _controllerLive.value
                        val existingClips = cur.incidentClips.toMutableList()
                        val idx = existingClips.indexOfFirst { it.clipId == parsedMedia.clipId }
                        val frame = IncidentClipFrame(
                            frameIndex = parsedMedia.frameIndex,
                            jpegBytes = parsedMedia.jpegBytes,
                            capturedAtMs = parsedMedia.capturedAtMs
                        )
                        if (idx >= 0) {
                            val prevClip = existingClips[idx]
                            val mergedFrames = (prevClip.frames.filterNot { it.frameIndex == frame.frameIndex } + frame)
                                .sortedBy { it.frameIndex }
                            existingClips[idx] = prevClip.copy(
                                frames = mergedFrames,
                                expectedFrames = maxOf(prevClip.expectedFrames, parsedMedia.totalFrames)
                            )
                        } else {
                            existingClips.add(
                                0,
                                IncidentClip(
                                    clipId = parsedMedia.clipId,
                                    source = parsedMedia.source,
                                    reason = parsedMedia.reason,
                                    lens = parsedMedia.lens,
                                    frames = listOf(frame),
                                    expectedFrames = parsedMedia.totalFrames,
                                    capturedAtMs = parsedMedia.capturedAtMs
                                )
                            )
                        }
                        _controllerLive.value = cur.copy(incidentClips = existingClips.take(12))
                    }
                    is PulseTopics.ParsedMedia.DisplayStatus -> {
                        _controllerLive.value = _controllerLive.value.copy(displayKioskState = parsedMedia.state)
                    }
                    is PulseTopics.ParsedMedia.FileList -> {
                        _controllerLive.value = _controllerLive.value.copy(
                            remoteFilesFolder = parsedMedia.folderLabel,
                            remoteFiles = parsedMedia.files,
                            lanEndpoint = parsedMedia.lanEndpoint,
                            fileTransferStatus = if (parsedMedia.lanEndpoint != null) {
                                "LAN direct ready (${parsedMedia.lanEndpoint.host}:${parsedMedia.lanEndpoint.port})"
                            } else {
                                "Loaded ${parsedMedia.files.size} file(s) via MQTT"
                            }
                        )
                    }
                    is PulseTopics.ParsedMedia.FileChunk -> {
                        handleIncomingFileChunk(parsedMedia, target.secretPin, target.displayName)
                    }
                }
            }
        }
    }

    fun pairNewTarget(deviceId: String, secretPin: String, displayName: String): Boolean {
        val res = store.saveAndActivateTarget(deviceId, secretPin, displayName)
        return res.fold(
            onSuccess = { saved ->
                appendControllerEvent(
                    ConnectionEventType.PAIRED,
                    "Saved ${saved.displayName} (${saved.deviceId}) permanently to local storage"
                )
                _uiMessages.tryEmit("Paired permanently with ${saved.displayName}")
                true
            },
            onFailure = { err ->
                _uiMessages.tryEmit(err.localizedMessage ?: "Invalid Device_ID or Secret_PIN")
                false
            }
        )
    }

    fun pairFromQrPayload(rawQr: String): Boolean {
        val parsed = PairingStore.parseQrPayloadWithBroker(rawQr)
        if (parsed == null) {
            _uiMessages.tryEmit("Unrecognized PulseLink QR code")
            return false
        }
        parsed.brokerUrl?.let { broker ->
            store.setCustomBrokerUrl(broker)
        }
        return pairNewTarget(parsed.deviceId, parsed.secretPin, parsed.displayName)
    }

    fun selectSavedTarget(deviceId: String) {
        store.selectSavedTarget(deviceId)
        _uiMessages.tryEmit("Switched active Target to $deviceId")
    }

    fun removeSavedTarget(deviceId: String) {
        store.removeSavedTarget(deviceId)
        _uiMessages.tryEmit("Removed $deviceId from saved devices")
    }

    fun resetAllPairings() {
        store.exitRoleToSetup(clearSavedDevices = true)
        _uiMessages.tryEmit("Cleared all saved pairings")
    }

    fun switchToPairNewScreen() {
        store.exitRoleToSetup(clearSavedDevices = false)
    }

    fun activateTargetMode() {
        store.activateTargetMode(armed = true)
        startTargetServiceSafely(fromBoot = false)
        val hostLabel = storeSnapshot.value.effectiveBrokerUrl.removePrefix("wss://").substringBefore("/")
        _uiMessages.tryEmit("Target listener armed on $hostLabel")
    }

    fun updateTargetIdentity(deviceId: String, secretPin: String, displayName: String) {
        store.updateTargetIdentity(deviceId, secretPin, displayName)
            .onSuccess { updated ->
                if (storeSnapshot.value.role == DeviceRole.TARGET && updated.armed) {
                    startTargetServiceSafely(fromBoot = false)
                }
                _uiMessages.tryEmit("Saved Target Device_ID & Secret_PIN permanently")
            }
            .onFailure { err ->
                _uiMessages.tryEmit(err.localizedMessage ?: "Invalid Device_ID or Secret_PIN")
            }
    }

    fun regenerateTargetIdentity() {
        store.regenerateTargetIdentity()
        if (storeSnapshot.value.role == DeviceRole.TARGET) {
            startTargetServiceSafely(fromBoot = false)
        }
        _uiMessages.tryEmit("Generated new permanent Device_ID & Secret_PIN")
    }

    fun sendRemoteCommand(action: RemoteAction, payload: String? = null) {
        val target = storeSnapshot.value.activeTarget
        if (target == null) {
            _uiMessages.tryEmit("Pair a Target phone first")
            return
        }
        val queueableWhenOffline = action !in setOf(
            RemoteAction.STREAM_START,
            RemoteAction.STREAM_STOP,
            RemoteAction.SCREEN_START,
            RemoteAction.SCREEN_STOP,
            RemoteAction.CAMERA_SNAP,
            RemoteAction.PING,
            RemoteAction.STREAM_ZOOM,
            RemoteAction.STREAM_NC
        )
        val snap = store.currentSnapshot()
        if (!_controllerLive.value.targetOnline && snap.autoQueueWhenOffline && queueableWhenOffline) {
            val queued = QueuedCommand(
                id = "q_${UUID.randomUUID().toString().take(8)}",
                targetDeviceId = target.deviceId,
                action = action,
                payload = payload
            )
            store.saveQueuedCommands(listOf(queued) + snap.queuedCommands)
            _uiMessages.tryEmit("Target offline — queued ${action.title} (30m expiry)")
            return
        }
        if (action == RemoteAction.CAMERA_SNAP) {
            val curLive = _controllerLive.value
            if (curLive.streamStatus.videoState == StreamVideoState.STREAMING ||
                curLive.streamStatus.videoState == StreamVideoState.STARTING
            ) {
                audioPlayer.stopPlayback()
                fpsFrameCounter = 0
                fpsWindowStartMs = 0L
                _controllerLive.value = curLive.copy(
                    streamStatus = curLive.streamStatus.copy(
                        videoState = StreamVideoState.STOPPED,
                        audioState = StreamAudioState.STOPPED,
                        message = "Stopped live stream for snapshot"
                    ),
                    streamFps = 0
                )
            }
        }
        val cmdId = "cmd-${UUID.randomUUID().toString().take(8)}"
        val json = PulseTopics.buildSignedCommandJson(
            commandId = cmdId,
            action = action,
            payload = payload,
            secretPin = target.secretPin
        )
        synchronized(pendingRttLock) {
            if (pendingCommandSentAtMs.size >= 100) {
                pendingCommandSentAtMs.keys.firstOrNull()?.let { pendingCommandSentAtMs.remove(it) }
            }
            pendingCommandSentAtMs[cmdId] = System.currentTimeMillis()
        }
        val sentImmediately = controllerMqtt.publish(
            topic = PulseTopics.command(target.deviceId),
            payload = json,
            qos = 1,
            retain = false
        )
        val newRecord = CommandRecord(
            id = cmdId,
            action = action,
            payload = payload,
            status = CommandStatus.PENDING,
            resultMessage = if (sentImmediately) "Sent to ${target.displayName}..." else "Queued for auto-reconnect delivery..."
        )
        _controllerCommands.value = (listOf(newRecord) + _controllerCommands.value).take(30)
        _uiMessages.tryEmit(if (sentImmediately) "Sent: ${action.title}" else "Queued (offline): ${action.title}")
    }

    fun startLiveStream() {
        val cur = _controllerLive.value
        val payload = JSONObject().apply {
            put("lens", cur.selectedStreamLens.name)
            put("quality", cur.selectedStreamQuality.name)
            put("audio", !cur.streamMuted)
            put("autoStopMin", cur.selectedAutoStopOption.minutes)
            put("zoom", cur.selectedStreamZoom.toDouble())
            put("nc", cur.noiseCancellationEnabled)
        }.toString()
        audioPlayer.setMuted(cur.streamMuted)
        audioPlayer.setNoiseCancellationEnabled(cur.noiseCancellationEnabled)
        fpsFrameCounter = 0
        fpsWindowStartMs = 0L
        _controllerLive.value = cur.copy(
            streamStatus = RemoteStreamStatus(
                videoState = StreamVideoState.STARTING,
                audioState = if (cur.streamMuted) StreamAudioState.MUTED else StreamAudioState.IDLE,
                lens = cur.selectedStreamLens,
                quality = cur.selectedStreamQuality,
                message = "Requesting ${cur.selectedStreamLens.label} live stream...",
                autoStopMin = cur.selectedAutoStopOption.minutes,
                zoomRatio = cur.selectedStreamZoom,
                noiseCancellation = cur.noiseCancellationEnabled
            ),
            streamFps = 0
        )
        sendRemoteCommand(RemoteAction.STREAM_START, payload)
        val loopCfg = store.currentSnapshot().audioLoopConfig
        if (loopCfg.autoStartWithStream && !cur.streamMuted && _cloudUser.value != null && !audioLoopRuntime.value.active) {
            audioLoopController.start(
                source = AudioLoopSource.LIVE_STREAM,
                segmentSec = loopCfg.segmentSeconds,
                skipSilence = loopCfg.skipSilence
            )
        }
    }

    fun cycleStreamZoom() {
        val cur = _controllerLive.value
        val nextZoom = when {
            cur.selectedStreamZoom < 1.4f -> 1.5f
            cur.selectedStreamZoom < 1.9f -> 2.0f
            cur.selectedStreamZoom < 2.8f -> 3.0f
            else -> 1.0f
        }
        val isStreaming = cur.streamStatus.videoState == StreamVideoState.STREAMING ||
            cur.streamStatus.videoState == StreamVideoState.STARTING
        _controllerLive.value = cur.copy(
            selectedStreamZoom = nextZoom,
            streamStatus = if (isStreaming) cur.streamStatus.copy(zoomRatio = nextZoom) else cur.streamStatus
        )
        if (isStreaming) {
            val payload = JSONObject().apply { put("zoom", nextZoom.toDouble()) }.toString()
            sendRemoteCommand(RemoteAction.STREAM_ZOOM, payload)
        } else {
            _uiMessages.tryEmit("Stream zoom preset: ${String.format(java.util.Locale.US, "%.1fx", nextZoom)}")
        }
    }

    fun stopLiveStream() {
        audioPlayer.stopPlayback()
        fpsFrameCounter = 0
        fpsWindowStartMs = 0L
        val cur = _controllerLive.value
        _controllerLive.value = cur.copy(
            streamStatus = cur.streamStatus.copy(
                videoState = StreamVideoState.STOPPED,
                audioState = StreamAudioState.STOPPED,
                message = "Live stream stopped"
            ),
            streamFps = 0
        )
        sendRemoteCommand(RemoteAction.STREAM_STOP, null)
        val loopCfg = store.currentSnapshot().audioLoopConfig
        if (loopCfg.autoStartWithStream && audioLoopRuntime.value.active && audioLoopRuntime.value.source == AudioLoopSource.LIVE_STREAM) {
            audioLoopController.stop(emitIdle = true)
        }
    }

    fun startScreenMirror() {
        val cur = _controllerLive.value
        val payload = JSONObject().apply {
            put("quality", cur.selectedScreenQuality.name)
        }.toString()
        screenFpsCounter = 0
        screenFpsWindowStartMs = 0L
        _controllerLive.value = cur.copy(
            screenStatus = RemoteScreenStatus(
                videoState = StreamVideoState.STARTING,
                quality = cur.selectedScreenQuality,
                needsConsent = false,
                message = "Requesting Target display share..."
            ),
            screenFps = 0
        )
        sendRemoteCommand(RemoteAction.SCREEN_START, payload)
    }

    fun stopScreenMirror() {
        screenFpsCounter = 0
        screenFpsWindowStartMs = 0L
        val cur = _controllerLive.value
        _controllerLive.value = cur.copy(
            screenStatus = cur.screenStatus.copy(
                videoState = StreamVideoState.STOPPED,
                needsConsent = false,
                message = "Display mirror stopped"
            ),
            screenFps = 0
        )
        sendRemoteCommand(RemoteAction.SCREEN_STOP, null)
    }

    fun toggleScreenQuality() {
        val cur = _controllerLive.value
        val nextQuality = if (cur.selectedScreenQuality == StreamQuality.LOW) {
            StreamQuality.MEDIUM
        } else {
            StreamQuality.LOW
        }
        _controllerLive.value = cur.copy(selectedScreenQuality = nextQuality)
        val isActive = cur.screenStatus.videoState == StreamVideoState.STREAMING ||
            cur.screenStatus.videoState == StreamVideoState.STARTING
        if (isActive) {
            startScreenMirror()
        } else {
            _uiMessages.tryEmit("Display quality: ${nextQuality.label}")
        }
    }

    fun sendRemoteTouch(nx: Float, ny: Float, longPress: Boolean = false) {
        val payload = JSONObject().apply {
            put("x", nx.coerceIn(0.01f, 0.99f).toDouble())
            put("y", ny.coerceIn(0.01f, 0.99f).toDouble())
            put("longPress", longPress)
        }.toString()
        sendRemoteCommand(RemoteAction.SCREEN_TOUCH, payload)
    }

    fun sendRemoteSwipe(
        nx1: Float,
        ny1: Float,
        nx2: Float,
        ny2: Float,
        durationMs: Long = 280L
    ) {
        val payload = JSONObject().apply {
            put("x1", nx1.coerceIn(0.01f, 0.99f).toDouble())
            put("y1", ny1.coerceIn(0.01f, 0.99f).toDouble())
            put("x2", nx2.coerceIn(0.01f, 0.99f).toDouble())
            put("y2", ny2.coerceIn(0.01f, 0.99f).toDouble())
            put("durationMs", durationMs.coerceIn(100L, 1200L))
        }.toString()
        sendRemoteCommand(RemoteAction.SCREEN_SWIPE, payload)
    }

    fun sendRemoteTypeText(text: String, append: Boolean = false) {
        val clean = text.take(500)
        if (clean.isEmpty()) {
            _uiMessages.tryEmit("Enter text to type onto Target display")
            return
        }
        val payload = JSONObject().apply {
            put("text", clean)
            put("append", append)
        }.toString()
        sendRemoteCommand(RemoteAction.SCREEN_TYPE, payload)
    }

    fun sendRemoteKey(key: RemoteKeyboardKey) {
        val payload = JSONObject().apply {
            put("key", key.code)
        }.toString()
        sendRemoteCommand(RemoteAction.SCREEN_KEY, payload)
    }

    fun sendBatchCommand(action: RemoteAction, payload: String? = null) {
        val targets = storeSnapshot.value.savedTargets
        if (targets.isEmpty()) {
            _uiMessages.tryEmit("Pair at least one Target phone first")
            return
        }
        var sentCount = 0
        val now = System.currentTimeMillis()
        val records = mutableListOf<CommandRecord>()
        targets.forEach { target ->
            val cmdId = "batch-${UUID.randomUUID().toString().take(8)}"
            val signed = PulseTopics.buildSignedCommandJson(
                commandId = cmdId,
                action = action,
                payload = payload,
                secretPin = target.secretPin
            )
            synchronized(pendingRttLock) {
                if (pendingCommandSentAtMs.size >= 100) {
                    pendingCommandSentAtMs.keys.firstOrNull()?.let { pendingCommandSentAtMs.remove(it) }
                }
                pendingCommandSentAtMs[cmdId] = now
            }
            val ok = controllerMqtt.publish(
                topic = PulseTopics.command(target.deviceId),
                payload = signed,
                qos = 1,
                retain = false
            )
            if (ok) sentCount++
            records += CommandRecord(
                id = cmdId,
                action = action,
                payload = target.displayName,
                status = CommandStatus.PENDING,
                resultMessage = if (ok) "Batch sent to ${target.displayName}" else "Batch queued for ${target.displayName}"
            )
        }
        _controllerCommands.value = (records + _controllerCommands.value).take(30)
        _uiMessages.tryEmit("Fleet ${action.title}: sent to $sentCount/${targets.size} device(s)")
    }

    fun updateTelemetryAlertConfig(config: TelemetryAlertConfig) {
        val updated = store.updateTelemetryAlertConfig(config)
        val latest = _controllerLive.value.telemetryHistory.lastOrNull()
        val nextAlert = if (latest != null) PulseTopics.validateTelemetryAlert(latest, updated.telemetryAlertConfig) else null
        lastActiveTelemetryAlert = nextAlert
        _controllerLive.value = _controllerLive.value.copy(activeTelemetryAlert = nextAlert)
        _uiMessages.tryEmit(
            if (updated.telemetryAlertConfig.enabled) "Telemetry alerts updated"
            else "Telemetry alerts paused"
        )
    }

    fun dismissTelemetryAlert() {
        _controllerLive.value = _controllerLive.value.copy(activeTelemetryAlert = null)
    }

    fun saveSmartRule(
        name: String,
        trigger: AutomationTrigger,
        thresholdValue: Int,
        scheduleWindow: String,
        thenAction: AutomationThenAction,
        cooldownMinutes: Int = 5
    ) {
        store.saveSmartRule(name, trigger, thresholdValue, scheduleWindow, thenAction, cooldownMinutes)
            .onSuccess { rule ->
                _uiMessages.tryEmit("Saved smart rule: ${rule.name}")
            }
            .onFailure { err ->
                _uiMessages.tryEmit(err.localizedMessage ?: "Unable to save rule")
            }
    }

    fun toggleSmartRule(ruleId: String) {
        store.toggleSmartRule(ruleId)
    }

    fun deleteSmartRule(ruleId: String) {
        store.deleteSmartRule(ruleId)
        _uiMessages.tryEmit("Deleted smart automation rule")
    }

    fun syncSmartRulesToTarget() {
        val snap = storeSnapshot.value
        val payload = PulseTopics.buildRulesSyncPayload(snap.smartRules)
        if (snap.role == DeviceRole.CONTROLLER) {
            if (snap.activeTarget == null) {
                _uiMessages.tryEmit("Pair a Target phone first")
                return
            }
            sendRemoteCommand(RemoteAction.RULES_SYNC, payload)
        } else if (snap.role == DeviceRole.TARGET) {
            runCatching {
                ContextCompat.startForegroundService(
                    appContext,
                    RemoteTargetService.createSyncRulesIntent(appContext)
                )
            }
            _uiMessages.tryEmit("Applied ${snap.smartRules.size} smart rule(s) to Target engine")
        }
    }

    fun signInCloud(context: Context) {
        _cloudBusy.value = true
        CloudAuthManager.onGoogleSignInClicked(
            context = context,
            onAuthSuccess = {
                _cloudBusy.value = false
                _uiMessages.tryEmit("Signed in to Google Cloud Vault")
            },
            onAuthError = { err ->
                _cloudBusy.value = false
                _uiMessages.tryEmit(err)
            },
            scope = viewModelScope,
            onAuthCancelled = {
                _cloudBusy.value = false
            }
        )
    }

    fun signOutCloud(context: Context) {
        cloudVaultJob?.cancel()
        cloudVaultJob = null
        _cloudUser.value = null
        _cloudVaultMeta.value = null
        CloudAuthManager.signOut(context, viewModelScope) {
            _uiMessages.tryEmit("Signed out of Cloud Vault")
        }
    }

    fun uploadCloudVault(passphrase: String) {
        if (_cloudUser.value == null) {
            _uiMessages.tryEmit("Sign in with Google first")
            return
        }
        val exportRes = store.exportEncryptedBackup(passphrase)
        val encryptedEnvelope = exportRes.getOrElse { err ->
            _uiMessages.tryEmit(err.localizedMessage ?: "Enter a valid backup passphrase")
            return
        }
        val snap = storeSnapshot.value
        val label = "${snap.savedTargets.size} devices • ${snap.customMacros.size} macros • ${snap.smartRules.size} rules"
        _cloudBusy.value = true
        viewModelScope.launch {
            val res = cloudVaultRepo.saveDefaultVault(
                encryptedEnvelope = encryptedEnvelope,
                deviceCount = snap.savedTargets.size,
                macroCount = snap.customMacros.size,
                ruleCount = snap.smartRules.size,
                updatedLabel = label
            )
            _cloudBusy.value = false
            res.onSuccess {
                _uiMessages.tryEmit("Synced encrypted vault to Google Cloud")
            }.onFailure { err ->
                _uiMessages.tryEmit(err.localizedMessage ?: "Cloud Vault upload failed")
            }
        }
    }

    fun restoreCloudVault(passphrase: String) {
        if (_cloudUser.value == null) {
            _uiMessages.tryEmit("Sign in with Google first")
            return
        }
        if (passphrase.length < BackupCrypto.MIN_PASSPHRASE_LENGTH) {
            _uiMessages.tryEmit("Passphrase must be at least ${BackupCrypto.MIN_PASSPHRASE_LENGTH} characters")
            return
        }
        _cloudBusy.value = true
        viewModelScope.launch {
            val fetchRes = cloudVaultRepo.fetchDefaultVault()
            val doc = fetchRes.getOrElse { err ->
                _cloudBusy.value = false
                _uiMessages.tryEmit(err.localizedMessage ?: "Cloud Vault download failed")
                return@launch
            }
            if (doc == null || doc.encryptedEnvelope.isBlank()) {
                _cloudBusy.value = false
                _uiMessages.tryEmit("No encrypted vault found in Google Cloud")
                return@launch
            }
            store.importEncryptedBackup(doc.encryptedEnvelope, passphrase)
                .onSuccess { summary ->
                    _uiMessages.tryEmit(
                        "Restored ${summary.importedTargets} target(s), ${summary.importedMacros} macro(s), ${summary.importedRules} rule(s)"
                    )
                }
                .onFailure { err ->
                    _uiMessages.tryEmit(err.localizedMessage ?: "Wrong passphrase or corrupted cloud vault")
                }
            _cloudBusy.value = false
        }
    }

    fun deleteCloudVault() {
        if (_cloudUser.value == null) {
            _uiMessages.tryEmit("Sign in with Google first")
            return
        }
        _cloudBusy.value = true
        viewModelScope.launch {
            val res = cloudVaultRepo.deleteDefaultVault()
            _cloudBusy.value = false
            res.onSuccess {
                _cloudVaultMeta.value = null
                _uiMessages.tryEmit("Deleted encrypted Cloud Vault snapshot")
            }.onFailure { err ->
                _uiMessages.tryEmit(err.localizedMessage ?: "Failed to delete Cloud Vault")
            }
        }
    }

    fun toggleStreamLens() {
        val cur = _controllerLive.value
        val nextLens = if (cur.selectedStreamLens == CameraLensOption.BACK) {
            CameraLensOption.FRONT
        } else {
            CameraLensOption.BACK
        }
        _controllerLive.value = cur.copy(selectedStreamLens = nextLens)
        if (cur.streamStatus.videoState == StreamVideoState.STREAMING ||
            cur.streamStatus.videoState == StreamVideoState.STARTING
        ) {
            startLiveStream()
        }
    }

    fun toggleStreamQuality() {
        val cur = _controllerLive.value
        val nextQuality = if (cur.selectedStreamQuality == StreamQuality.LOW) {
            StreamQuality.MEDIUM
        } else {
            StreamQuality.LOW
        }
        _controllerLive.value = cur.copy(selectedStreamQuality = nextQuality)
        if (cur.streamStatus.videoState == StreamVideoState.STREAMING ||
            cur.streamStatus.videoState == StreamVideoState.STARTING
        ) {
            startLiveStream()
        }
    }

    fun cycleAutoStopOption() {
        val cur = _controllerLive.value
        val nextOption = cur.selectedAutoStopOption.next()
        _controllerLive.value = cur.copy(selectedAutoStopOption = nextOption)
        _uiMessages.tryEmit("Stream safety ${nextOption.label}")
        if (cur.streamStatus.videoState == StreamVideoState.STREAMING ||
            cur.streamStatus.videoState == StreamVideoState.STARTING
        ) {
            startLiveStream()
        }
    }

    fun toggleIntercom() {
        val cur = _controllerLive.value
        if (cur.intercomActive) {
            intercomStreamer.stop()
            _controllerLive.value = cur.copy(intercomActive = false)
            _uiMessages.tryEmit("Intercom stopped")
            return
        }
        if (storeSnapshot.value.activeTarget == null) {
            _uiMessages.tryEmit("Pair a Target phone first")
            return
        }
        val (ok, msg) = intercomStreamer.start(noiseCancellation = cur.noiseCancellationEnabled)
        _controllerLive.value = _controllerLive.value.copy(intercomActive = ok)
        _uiMessages.tryEmit(msg)
    }

    fun setIntercomHeld(held: Boolean) {
        val cur = _controllerLive.value
        if (held) {
            if (!cur.intercomActive) {
                if (storeSnapshot.value.activeTarget == null) {
                    _uiMessages.tryEmit("Pair a Target phone first")
                    return
                }
                val (ok, msg) = intercomStreamer.start(noiseCancellation = cur.noiseCancellationEnabled)
                _controllerLive.value = _controllerLive.value.copy(intercomActive = ok)
                if (!ok) _uiMessages.tryEmit(msg)
            }
        } else if (cur.intercomActive) {
            intercomStreamer.stop()
            _controllerLive.value = _controllerLive.value.copy(intercomActive = false, intercomLevel = 0f)
        }
    }

    fun toggleAdaptiveStream() {
        val next = !_controllerLive.value.adaptiveStreamEnabled
        _controllerLive.value = _controllerLive.value.copy(adaptiveStreamEnabled = next)
        _uiMessages.tryEmit(if (next) "Adaptive FPS enabled" else "Manual stream pacing")
    }

    fun toggleRecordAudioClip() {
        if (audioClipRecorder.isRecording) {
            recordingTickerJob?.cancel()
            recordingTickerJob = null
            val res = audioClipRecorder.stopAndSave(appContext)
            _controllerLive.value = _controllerLive.value.copy(
                isRecordingAudioClip = false,
                recordingDurationSec = 0
            )
            res.fold(
                onSuccess = { msg -> _uiMessages.tryEmit(msg) },
                onFailure = { err -> _uiMessages.tryEmit(err.localizedMessage ?: "Audio clip save failed") }
            )
            return
        }
        val cur = _controllerLive.value
        if (cur.streamMuted) {
            _uiMessages.tryEmit("Unmute live stream audio before recording")
            return
        }
        audioClipRecorder.start(cur.selectedStreamQuality.audioSampleRateHz)
        _controllerLive.value = cur.copy(isRecordingAudioClip = true, recordingDurationSec = 0)
        recordingTickerJob?.cancel()
        recordingTickerJob = viewModelScope.launch {
            while (isActive && audioClipRecorder.isRecording) {
                delay(1000L)
                _controllerLive.value = _controllerLive.value.copy(
                    recordingDurationSec = audioClipRecorder.durationSeconds
                )
            }
        }
        _uiMessages.tryEmit("Recording live audio clip...")
    }

    fun setAutoQueueWhenOffline(enabled: Boolean) {
        store.setAutoQueueWhenOffline(enabled)
        _uiMessages.tryEmit(if (enabled) "Offline command queue enabled" else "Offline command queue paused")
    }

    fun removeQueuedCommand(cmdId: String) {
        val updated = store.currentSnapshot().queuedCommands.filterNot { it.id == cmdId }
        store.saveQueuedCommands(updated)
    }

    fun clearQueuedCommands() {
        store.saveQueuedCommands(emptyList())
        _uiMessages.tryEmit("Cleared offline command queue")
    }

    fun flushQueuedCommands(targetDeviceId: String? = store.currentSnapshot().activeTarget?.deviceId) {
        val snap = store.currentSnapshot()
        if (targetDeviceId.isNullOrBlank()) return
        val now = System.currentTimeMillis()
        val (toSend, remaining) = snap.queuedCommands
            .filterNot { it.isExpired(now) }
            .partition { it.targetDeviceId == targetDeviceId }
        if (toSend.isEmpty()) {
            store.saveQueuedCommands(remaining)
            return
        }
        store.saveQueuedCommands(remaining)
        val target = snap.savedTargets.firstOrNull { it.deviceId == targetDeviceId } ?: return
        toSend.reversed().forEach { cmd ->
            val json = PulseTopics.buildSignedCommandJson(
                commandId = "cmd-${UUID.randomUUID().toString().take(8)}",
                action = cmd.action,
                payload = cmd.payload,
                secretPin = target.secretPin
            )
            controllerMqtt.publish(PulseTopics.command(target.deviceId), json, qos = 1, retain = false)
        }
        _uiMessages.tryEmit("Sent ${toSend.size} queued command(s) to ${target.displayName}")
    }

    fun updateRetentionConfig(config: RetentionConfig) {
        store.updateRetentionConfig(config)
        pruneExpiredData(config, emitToast = false)
    }

    fun runRetentionCleanupNow() {
        pruneExpiredData(store.currentSnapshot().retentionConfig, emitToast = true)
    }

    private fun pruneExpiredData(config: RetentionConfig, emitToast: Boolean) {
        val now = System.currentTimeMillis()
        val curLive = _controllerLive.value
        val keptClips = curLive.incidentClips.filterNot { config.isExpired(it.capturedAtMs, config.clipsDays, now) }
        val keptTrail = curLive.locationTrail.filterNot { config.isExpired(it.capturedAtMs, config.trailDays, now) }
        val keptEvents = _controllerEvents.value.filterNot { config.isExpired(it.timestampMs, config.timelineDays, now) }
        val removed = (curLive.incidentClips.size - keptClips.size) +
            (curLive.locationTrail.size - keptTrail.size) +
            (_controllerEvents.value.size - keptEvents.size)
        if (removed > 0) {
            _controllerLive.value = curLive.copy(
                incidentClips = keptClips,
                locationTrail = keptTrail
            )
            _controllerEvents.value = keptEvents
        }
        if (emitToast) {
            _uiMessages.tryEmit(
                if (removed == 0) "Everything is within retention rules"
                else "Cleaned $removed expired item(s)"
            )
        }
    }

    fun runDiagnostics() {
        val checks = DiagnosticsInspector.runChecks(
            context = appContext,
            mqttStatus = controllerMqttStatus.value,
            lastRttMs = _controllerLive.value.lastRttMs
        )
        _controllerLive.value = _controllerLive.value.copy(diagnosticChecks = checks)
    }

    fun toggleGuardMode() {
        val cur = _controllerLive.value
        val nextArmed = !cur.guardArmed
        sendRemoteCommand(RemoteAction.GUARD_MODE, buildGuardPayload(enabled = nextArmed, cur = cur))
    }

    fun selectGuardLens(lens: CameraLensOption) {
        val cur = _controllerLive.value.copy(guardLens = lens)
        _controllerLive.value = cur
        if (cur.guardArmed) {
            sendRemoteCommand(RemoteAction.GUARD_MODE, buildGuardPayload(enabled = true, cur = cur))
        }
    }

    fun selectGuardSensitivity(sensitivity: GuardSensitivity) {
        val cur = _controllerLive.value.copy(guardSensitivity = sensitivity)
        _controllerLive.value = cur
        if (cur.guardArmed) {
            sendRemoteCommand(RemoteAction.GUARD_MODE, buildGuardPayload(enabled = true, cur = cur))
        } else {
            _uiMessages.tryEmit("Guard sensitivity: ${sensitivity.label}")
        }
    }

    fun toggleGuardSiren() {
        val nextSiren = !_controllerLive.value.guardSirenOnMotion
        val cur = _controllerLive.value.copy(guardSirenOnMotion = nextSiren)
        _controllerLive.value = cur
        if (cur.guardArmed) {
            sendRemoteCommand(RemoteAction.GUARD_MODE, buildGuardPayload(enabled = true, cur = cur))
        } else {
            _uiMessages.tryEmit(if (nextSiren) "Motion deterrent siren + strobe armed" else "Motion deterrent siren disabled")
        }
    }

    fun toggleGuardNightFlash() {
        val nextFlash = !_controllerLive.value.guardNightFlash
        val cur = _controllerLive.value.copy(guardNightFlash = nextFlash)
        _controllerLive.value = cur
        if (cur.guardArmed) {
            sendRemoteCommand(RemoteAction.GUARD_MODE, buildGuardPayload(enabled = true, cur = cur))
        } else {
            _uiMessages.tryEmit(if (nextFlash) "Night Flash armed for low-light Back cam alerts" else "Night Flash disabled")
        }
    }

    private fun buildGuardPayload(enabled: Boolean, cur: ControllerLiveState): String {
        return JSONObject().apply {
            put("enabled", enabled)
            put("lens", cur.guardLens.name)
            put("sensitivity", cur.guardSensitivity.name)
            put("siren", cur.guardSirenOnMotion)
            put("nightFlash", cur.guardNightFlash)
        }.toString()
    }

    fun setGeofenceHere() {
        val fix = _controllerLive.value.lastLocation
        if (fix == null) {
            _uiMessages.tryEmit("Tap Locate first to capture Target coordinates")
            return
        }
        val current = storeSnapshot.value.geofence
        geofenceBreachAlerted = false
        store.updateGeofenceConfig(
            current.copy(
                enabled = true,
                centerLat = fix.latitude,
                centerLon = fix.longitude
            )
        )
        _controllerLive.value = _controllerLive.value.copy(
            geofenceDistanceMeters = 0.0,
            geofenceAlertActive = false
        )
        _uiMessages.tryEmit("Geofence anchored (${current.radiusMeters}m radius)")
    }

    fun toggleGeofenceEnabled(enabled: Boolean) {
        val current = storeSnapshot.value.geofence
        if (enabled && current.centerLat == 0.0 && current.centerLon == 0.0) {
            setGeofenceHere()
            return
        }
        geofenceBreachAlerted = false
        store.updateGeofenceConfig(current.copy(enabled = enabled))
        val fix = _controllerLive.value.lastLocation
        if (enabled && fix != null) {
            evaluateGeofenceAgainstFix(fix, storeSnapshot.value.activeTarget?.displayName ?: "Target")
        } else if (!enabled) {
            _controllerLive.value = _controllerLive.value.copy(geofenceAlertActive = false)
        }
    }

    fun updateGeofenceRadius(radiusMeters: Int) {
        val current = storeSnapshot.value.geofence
        store.updateGeofenceConfig(current.copy(radiusMeters = radiusMeters))
        _controllerLive.value.lastLocation?.let { fix ->
            evaluateGeofenceAgainstFix(fix, storeSnapshot.value.activeTarget?.displayName ?: "Target")
        }
    }

    fun cycleGeofenceAutoPoll() {
        val current = storeSnapshot.value.geofence
        val nextMinutes = when (current.autoPollMinutes) {
            0 -> 5
            5 -> 15
            else -> 0
        }
        store.updateGeofenceConfig(current.copy(autoPollMinutes = nextMinutes))
        _uiMessages.tryEmit(
            if (nextMinutes == 0) "Geofence auto-locate paused"
            else "Geofence auto-locate every ${nextMinutes}m"
        )
    }

    private fun evaluateGeofenceAgainstFix(fix: RemoteLocationFix, targetName: String) {
        val gf = storeSnapshot.value.geofence
        if (!gf.enabled || (gf.centerLat == 0.0 && gf.centerLon == 0.0)) {
            _controllerLive.value = _controllerLive.value.copy(
                geofenceDistanceMeters = null,
                geofenceAlertActive = false
            )
            return
        }
        val distMeters = BackupCrypto.haversineMeters(gf.centerLat, gf.centerLon, fix.latitude, fix.longitude)
        if (!distMeters.isFinite()) return
        val breached = distMeters > gf.radiusMeters
        _controllerLive.value = _controllerLive.value.copy(
            geofenceDistanceMeters = distMeters,
            geofenceAlertActive = breached
        )
        if (breached && !geofenceBreachAlerted) {
            geofenceBreachAlerted = true
            val rounded = distMeters.roundToInt()
            appendControllerEvent(
                ConnectionEventType.GEOFENCE_ALERT,
                "$targetName moved ${rounded}m away (outside ${gf.radiusMeters}m zone)"
            )
            postControllerAlert(
                title = "Geofence Alert: $targetName",
                body = "Target is ${rounded}m from safe zone (${gf.radiusMeters}m limit)."
            )
        } else if (!breached) {
            geofenceBreachAlerted = false
        }

        // Evaluate multi-zone named geofences
        val zones = storeSnapshot.value.geofenceZones
        if (zones.isNotEmpty()) {
            val (nextMap, zoneEvents) = GeofenceZoneEvaluator.evaluate(
                zones = zones,
                previousInsideByZoneId = zoneInsideState,
                lat = fix.latitude,
                lon = fix.longitude
            )
            zoneInsideState = nextMap
            _controllerLive.value = _controllerLive.value.copy(geofenceZoneStates = nextMap)
            zoneEvents.forEach { evt ->
                val verb = if (evt.transition == GeofenceZoneEvaluator.Transition.ENTERED) "entered" else "exited"
                val detail = "$targetName $verb ${evt.zone.name} (${evt.distanceMeters.roundToInt()}m)"
                appendControllerEvent(ConnectionEventType.GEOFENCE_ALERT, detail)
                postControllerAlert(
                    title = "Zone ${evt.transition.name.lowercase().replaceFirstChar { it.uppercase() }}: ${evt.zone.name}",
                    body = detail,
                    tier = AlertTier.WARNING
                )
            }
        }
    }

    fun updateTargetAutomationRules(rules: TargetAutomationRules) {
        store.updateTargetAutomationRules(rules)
        _uiMessages.tryEmit("Updated Target automation rules")
    }

    fun exportEncryptedBackup(passphrase: String): Result<String> {
        return store.exportEncryptedBackup(passphrase)
    }

    fun importEncryptedBackup(rawPayload: String, passphrase: String): Result<BackupImportSummary> {
        return store.importEncryptedBackup(rawPayload, passphrase).onSuccess { summary ->
            _uiMessages.tryEmit(
                "Imported ${summary.importedTargets} target(s) & ${summary.importedMacros} macro(s)"
            )
        }
    }

    fun toggleIntruderWatch() {
        val cur = _controllerLive.value.intruderWatch
        val next = cur.copy(armed = !cur.armed)
        _controllerLive.value = _controllerLive.value.copy(intruderWatch = next)
        sendIntruderWatchPayload(next)
    }

    fun updateIntruderWatchOptions(
        watchCharger: Boolean? = null,
        watchPickup: Boolean? = null,
        captureFrontSnap: Boolean? = null,
        soundAlarm: Boolean? = null
    ) {
        val cur = _controllerLive.value.intruderWatch
        val next = cur.copy(
            watchCharger = watchCharger ?: cur.watchCharger,
            watchPickup = watchPickup ?: cur.watchPickup,
            captureFrontSnap = captureFrontSnap ?: cur.captureFrontSnap,
            soundAlarm = soundAlarm ?: cur.soundAlarm
        )
        _controllerLive.value = _controllerLive.value.copy(intruderWatch = next)
        if (next.armed) {
            sendIntruderWatchPayload(next)
        }
    }

    private fun sendIntruderWatchPayload(cfg: IntruderWatchConfig) {
        val payload = JSONObject().apply {
            put("armed", cfg.armed)
            put("charger", cfg.watchCharger)
            put("pickup", cfg.watchPickup)
            put("snap", cfg.captureFrontSnap)
            put("alarm", cfg.soundAlarm)
        }.toString()
        sendRemoteCommand(RemoteAction.INTRUDER_WATCH, payload)
    }

    fun toggleTargetIntruderWatchLocal(config: IntruderWatchConfig) {
        store.updateIntruderWatchConfig(config)
        runCatching {
            ContextCompat.startForegroundService(
                appContext,
                RemoteTargetService.createSyncIntruderIntent(appContext)
            )
        }
        _uiMessages.tryEmit(
            if (config.armed) "Anti-Theft Watch armed on this Target"
            else "Anti-Theft Watch disarmed"
        )
    }

    fun fetchRemoteApps() {
        sendRemoteCommand(RemoteAction.APP_LIST, null)
    }

    fun launchRemoteApp(packageName: String) {
        val payload = JSONObject().apply { put("pkg", packageName.trim()) }.toString()
        sendRemoteCommand(RemoteAction.APP_LAUNCH, payload)
    }

    fun sendEncryptedNoteDrop(noteText: String) {
        val target = storeSnapshot.value.activeTarget ?: run {
            _uiMessages.tryEmit("Pair a Target phone first")
            return
        }
        val cleanNote = noteText.trim().take(8000)
        if (cleanNote.isBlank()) {
            _uiMessages.tryEmit("Enter a note before sending")
            return
        }
        val bytes = cleanNote.toByteArray(StandardCharsets.UTF_8)
        val env = BackupCrypto.encryptPinGcm(bytes, target.secretPin).getOrElse {
            _uiMessages.tryEmit(it.localizedMessage ?: "Encryption failed")
            return
        }
        val payload = JSONObject().apply {
            put("name", "quick_note.txt")
            put("mime", "text/plain")
            put("isNote", true)
            put("size", bytes.size)
            put("envelope", env)
        }.toString()
        sendRemoteCommand(RemoteAction.FILE_DROP, payload)
        val entry = EncryptedDropEntry(
            id = "drop_${UUID.randomUUID().toString().take(8)}",
            name = "quick_note.txt",
            mimeType = "text/plain",
            isNote = true,
            textContent = cleanNote,
            sizeBytes = bytes.size,
            direction = "OUTBOUND"
        )
        _controllerLive.value = _controllerLive.value.copy(
            dropEntries = (listOf(entry) + _controllerLive.value.dropEntries).take(15)
        )
    }

    fun sendEncryptedFileDrop(uri: Uri) {
        val target = storeSnapshot.value.activeTarget ?: run {
            _uiMessages.tryEmit("Pair a Target phone first")
            return
        }
        val (name, mime, bytes) = readUriDropPayload(uri) ?: return
        val env = BackupCrypto.encryptPinGcm(bytes, target.secretPin).getOrElse {
            _uiMessages.tryEmit(it.localizedMessage ?: "Encryption failed")
            return
        }
        val payload = JSONObject().apply {
            put("name", name)
            put("mime", mime)
            put("isNote", false)
            put("size", bytes.size)
            put("envelope", env)
        }.toString()
        sendRemoteCommand(RemoteAction.FILE_DROP, payload)
        val entry = EncryptedDropEntry(
            id = "drop_${UUID.randomUUID().toString().take(8)}",
            name = name,
            mimeType = mime,
            isNote = false,
            textContent = null,
            sizeBytes = bytes.size,
            direction = "OUTBOUND"
        )
        _controllerLive.value = _controllerLive.value.copy(
            dropEntries = (listOf(entry) + _controllerLive.value.dropEntries).take(15)
        )
    }

    fun sendTargetNoteDrop(noteText: String) {
        val clean = noteText.trim().take(8000)
        if (clean.isBlank()) {
            _uiMessages.tryEmit("Enter a note to send to Controller")
            return
        }
        runCatching {
            ContextCompat.startForegroundService(
                appContext,
                RemoteTargetService.createSendDropIntent(
                    context = appContext,
                    name = "target_note.txt",
                    mimeType = "text/plain",
                    isNote = true,
                    noteText = clean
                )
            )
            _uiMessages.tryEmit("Encrypted note sent to Controller")
        }.onFailure {
            _uiMessages.tryEmit("Arm Target service first to send drops")
        }
    }

    fun sendTargetFileDrop(uri: Uri) {
        val (name, mime, bytes) = readUriDropPayload(uri) ?: return
        val dropsDir = File(appContext.filesDir, "drops").apply { mkdirs() }
        val staged = File(dropsDir, "out_${System.currentTimeMillis()}_$name")
        if (!staged.canonicalPath.startsWith(dropsDir.canonicalPath + File.separator)) return
        staged.writeBytes(bytes)
        runCatching {
            ContextCompat.startForegroundService(
                appContext,
                RemoteTargetService.createSendDropIntent(
                    context = appContext,
                    name = name,
                    mimeType = mime,
                    isNote = false,
                    stagedFilePath = staged.absolutePath
                )
            )
            _uiMessages.tryEmit("Sending encrypted $name to Controller...")
        }.onFailure {
            runCatching { staged.delete() }
            _uiMessages.tryEmit("Arm Target service first to send drops")
        }
    }

    private fun readUriDropPayload(uri: Uri): Triple<String, String, ByteArray>? {
        val cr = appContext.contentResolver
        val mime = cr.getType(uri)?.take(80).orEmpty().ifBlank { "application/octet-stream" }
        var displayName = "drop_file.bin"
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (col >= 0) {
                    displayName = PulseTopics.sanitizeDropFileName(cursor.getString(col).orEmpty())
                }
            }
        }
        val bytes = runCatching {
            cr.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull() ?: run {
            _uiMessages.tryEmit("Unable to read selected file")
            return null
        }
        if (bytes.isEmpty() || bytes.size > MAX_DROP_BYTES) {
            _uiMessages.tryEmit("Select a non-empty file up to 220 KB")
            return null
        }
        return Triple(displayName, mime, bytes)
    }

    fun rotateTargetSecretPin(customNewPin: String? = null) {
        val target = storeSnapshot.value.activeTarget ?: run {
            _uiMessages.tryEmit("Pair a Target phone first")
            return
        }
        val nextPin = customNewPin?.trim()?.takeIf { it.isNotBlank() } ?: PairingStore.generateSecretPin()
        if (nextPin.length < PairingStore.MIN_PIN_LENGTH || nextPin.length > 64) {
            _uiMessages.tryEmit("Secret PIN must be at least ${PairingStore.MIN_PIN_LENGTH} characters")
            return
        }
        val cmdId = "cmd-${UUID.randomUUID().toString().take(8)}"
        synchronized(pendingRttLock) {
            pendingPinRotations[cmdId] = target.deviceId to nextPin
        }
        val payload = JSONObject().apply { put("newPin", nextPin) }.toString()
        val json = PulseTopics.buildSignedCommandJson(
            commandId = cmdId,
            action = RemoteAction.PIN_ROTATE,
            payload = payload,
            secretPin = target.secretPin
        )
        synchronized(pendingRttLock) {
            pendingCommandSentAtMs[cmdId] = System.currentTimeMillis()
        }
        val sent = controllerMqtt.publish(
            topic = PulseTopics.command(target.deviceId),
            payload = json,
            qos = 1,
            retain = false
        )
        _controllerCommands.value = (
            listOf(
                CommandRecord(
                    id = cmdId,
                    action = RemoteAction.PIN_ROTATE,
                    payload = "••••",
                    status = CommandStatus.PENDING,
                    resultMessage = if (sent) "Rotating Target Secret PIN..." else "Queued (offline): PIN Rotate"
                )
            ) + _controllerCommands.value
        ).take(30)
        _uiMessages.tryEmit(if (sent) "Sent Secret PIN rotation request" else "Queued PIN rotation (Target offline)")
    }

    fun updateControllerSecurity(config: ControllerSecurityConfig) {
        store.updateControllerSecurityConfig(config)
        _uiMessages.tryEmit("Updated Controller security settings")
    }

    fun setControllerPasscode(passcode: String): Result<ControllerSecurityConfig> {
        return store.setAppLockPasscode(passcode).onSuccess {
            _uiMessages.tryEmit("Controller App Lock passcode saved")
        }.onFailure { err ->
            _uiMessages.tryEmit(err.localizedMessage ?: "Invalid App Lock passcode")
        }
    }

    fun clearControllerPasscode() {
        store.clearAppLockPasscode()
        _uiMessages.tryEmit("Cleared custom App Lock passcode")
    }

    fun verifyControllerPasscode(passcode: String): Boolean {
        return store.verifyAppLockPasscode(passcode)
    }

    fun setTargetNotifOtpOnly(enabled: Boolean) {
        store.setTargetNotifOtpOnly(enabled)
        _uiMessages.tryEmit(
            if (enabled) "Privacy filter on: only OTP notifications mirror"
            else "All Target notifications will mirror"
        )
    }

    fun updateCustomBrokerUrl(rawUrl: String): Boolean {
        val snap = storeSnapshot.value
        return updateBrokerConfig(
            primaryUrl = rawUrl,
            backupUrls = snap.backupBrokerUrls,
            username = snap.brokerUsername,
            password = snap.brokerPassword
        )
    }

    fun updateBrokerConfig(
        primaryUrl: String,
        backupUrls: List<String>,
        username: String,
        password: String
    ): Boolean {
        val result = store.updateBrokerConfig(primaryUrl, backupUrls, username, password)
        return result.fold(
            onSuccess = { updated ->
                if (updated.role == DeviceRole.TARGET && updated.targetIdentity.armed) {
                    startTargetServiceSafely(fromBoot = false)
                }
                val hostLabel = updated.effectiveBrokerUrl.removePrefix("wss://").substringBefore("/")
                val backupNote = if (updated.backupBrokerUrls.isNotEmpty()) {
                    " (+${updated.backupBrokerUrls.size} failover)"
                } else ""
                _uiMessages.tryEmit("MQTT broker set to $hostLabel$backupNote")
                true
            },
            onFailure = { err ->
                _uiMessages.tryEmit(err.localizedMessage ?: "Invalid wss:// broker URL")
                false
            }
        )
    }

    fun refreshDisplayKioskStatus() {
        sendRemoteCommand(RemoteAction.DISPLAY_STATUS, null)
    }

    fun setRemoteBrightness(pct: Int, auto: Boolean) {
        val payload = JSONObject().apply {
            put("auto", auto)
            put("pct", pct.coerceIn(5, 100))
        }.toString()
        sendRemoteCommand(RemoteAction.DISPLAY_BRIGHTNESS, payload)
    }

    fun setRemoteDndMode(mode: DndFilterMode) {
        sendRemoteCommand(RemoteAction.DND_MODE, mode.name)
    }

    fun toggleRemoteKeepAwake(enable: Boolean) {
        sendRemoteCommand(RemoteAction.KEEP_AWAKE, if (enable) "ON" else "OFF")
    }

    fun clearLocationTrail() {
        _controllerLive.value = _controllerLive.value.copy(
            locationTrail = emptyList(),
            trailTotalMeters = 0.0
        )
        _uiMessages.tryEmit("Cleared location breadcrumb trail")
    }

    fun deleteIncidentClip(clipId: String) {
        _controllerLive.value = _controllerLive.value.copy(
            incidentClips = _controllerLive.value.incidentClips.filterNot { it.clipId == clipId }
        )
    }

    fun browseRemoteFiles() {
        _controllerLive.value = _controllerLive.value.copy(fileTransferStatus = "Listing Target files...")
        sendRemoteCommand(RemoteAction.BROWSE_FILES, null)
    }

    fun pullRemoteFile(item: RemoteFileItem) {
        val target = storeSnapshot.value.activeTarget ?: run {
            _uiMessages.tryEmit("Pair a Target phone first")
            return
        }
        val lan = _controllerLive.value.lanEndpoint
        val lanValid = lan != null &&
            System.currentTimeMillis() < lan.expiresAtMs &&
            isPrivateLanIpv4(lan.host)
        if (!lanValid) {
            if (item.sizeBytes > 2_000_000L) {
                _uiMessages.tryEmit("File >2 MB requires Wi-Fi LAN; falling back to 2MB cap")
                return
            }
            _controllerLive.value = _controllerLive.value.copy(fileTransferStatus = "Pulling ${item.name} via MQTT chunks...")
            sendRemoteCommand(RemoteAction.FILE_PULL, item.id)
            return
        }

        _controllerLive.value = _controllerLive.value.copy(
            fileTransferStatus = "Downloading ${item.name} via LAN (${lan.host})..."
        )
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                downloadViaLanSocket(lan, item.id, target.secretPin)
            }
            if (bytes != null) {
                saveDownloadedTransfer(
                    transferId = "lan_${UUID.randomUUID().toString().take(8)}",
                    fileName = item.name,
                    mimeType = item.mimeType,
                    bytes = bytes,
                    sourceLabel = "LAN Wi-Fi"
                )
            } else {
                _controllerLive.value = _controllerLive.value.copy(
                    fileTransferStatus = "LAN unreachable; falling back to MQTT chunks..."
                )
                sendRemoteCommand(RemoteAction.FILE_PULL, item.id)
            }
        }
    }

    fun uploadLargeFileToTarget(uri: Uri) {
        val target = storeSnapshot.value.activeTarget ?: run {
            _uiMessages.tryEmit("Pair a Target phone first")
            return
        }
        viewModelScope.launch {
            val fileTriple = withContext(Dispatchers.IO) { readUriUpToLimit(uri, LanFileTransferManager.MAX_TRANSFER_BYTES) }
            if (fileTriple == null) {
                _uiMessages.tryEmit("Select a file up to 12 MB")
                return@launch
            }
            val (name, mime, bytes) = fileTriple
            val lan = _controllerLive.value.lanEndpoint
            val lanValid = lan != null &&
                System.currentTimeMillis() < lan.expiresAtMs &&
                isPrivateLanIpv4(lan.host)
            if (lanValid) {
                _controllerLive.value = _controllerLive.value.copy(
                    fileTransferStatus = "Uploading $name over LAN (${lan.host})..."
                )
                val uploaded = withContext(Dispatchers.IO) {
                    uploadViaLanSocket(lan, name, bytes, target.secretPin)
                }
                if (uploaded) {
                    val entry = EncryptedDropEntry(
                        id = "lan_up_${UUID.randomUUID().toString().take(8)}",
                        name = name,
                        mimeType = mime,
                        isNote = false,
                        textContent = null,
                        sizeBytes = bytes.size,
                        direction = "OUTBOUND"
                    )
                    _controllerLive.value = _controllerLive.value.copy(
                        dropEntries = (listOf(entry) + _controllerLive.value.dropEntries).take(15),
                        fileTransferStatus = "Uploaded $name (${(bytes.size / 1024).coerceAtLeast(1)} KB) via LAN"
                    )
                    _uiMessages.tryEmit("Uploaded $name over Wi-Fi LAN")
                    return@launch
                }
            }

            if (bytes.size <= MAX_DROP_BYTES) {
                sendEncryptedFileDrop(uri)
                _controllerLive.value = _controllerLive.value.copy(fileTransferStatus = "Sent $name via MQTT drop")
            } else {
                _controllerLive.value = _controllerLive.value.copy(
                    fileTransferStatus = "Tap 'Browse Files' on Target Wi-Fi LAN to transfer files >220 KB"
                )
                _uiMessages.tryEmit("Tap Browse Files on same Wi-Fi LAN to transfer >220 KB files")
            }
        }
    }

    fun updateGuestAccessConfig(config: GuestAccessConfig): Result<GuestAccessConfig> {
        val res = store.updateGuestAccessConfig(config)
        res.onSuccess { updated ->
            if (storeSnapshot.value.role == DeviceRole.TARGET && storeSnapshot.value.targetIdentity.armed) {
                startTargetServiceSafely(fromBoot = false)
            }
            _uiMessages.tryEmit(
                if (updated.enabled) "Guest access active (${updated.scope.label})"
                else "Guest access disabled"
            )
        }.onFailure { err ->
            _uiMessages.tryEmit(err.localizedMessage ?: "Invalid Guest PIN settings")
        }
        return res
    }

    fun setTargetSharedFolderUri(uriString: String) {
        store.setTargetSharedFolderUri(uriString)
        _uiMessages.tryEmit(
            if (uriString.isBlank()) "Shared folder cleared (using App Drops & Clips)"
            else "Shared SAF folder linked for Controller file browser"
        )
    }

    fun setTargetLocationTrailMinutes(minutes: Int) {
        val updated = store.setLocationTrailMinutes(minutes)
        if (updated.role == DeviceRole.TARGET && updated.targetIdentity.armed) {
            startTargetServiceSafely(fromBoot = false)
        }
        _uiMessages.tryEmit(
            if (updated.locationTrailMinutes <= 0) "Background location trail paused"
            else "Background location trail every ${updated.locationTrailMinutes}m"
        )
    }

    fun exportAuditReport(asJson: Boolean): Result<Uri> {
        val snap = storeSnapshot.value
        val events = if (snap.role == DeviceRole.TARGET) targetServiceRuntime.value.recentEvents else _controllerEvents.value
        val cmds = if (snap.role == DeviceRole.TARGET) targetServiceRuntime.value.recentCommands else _controllerCommands.value
        val activeUrl = if (snap.role == DeviceRole.TARGET) {
            targetServiceRuntime.value.mqttStatus.activeBrokerUrl
        } else {
            controllerMqttStatus.value.activeBrokerUrl
        }
        val telemetry = if (snap.role == DeviceRole.CONTROLLER) _controllerLive.value.telemetryHistory else emptyList()
        return AuditLogExporter.exportToShareUri(
            context = appContext,
            asJson = asJson,
            snapshot = snap,
            events = events,
            commands = cmds,
            telemetryHistory = telemetry,
            activeBrokerUrl = activeUrl
        ).onFailure { err ->
            _uiMessages.tryEmit(err.localizedMessage ?: "Audit export failed")
        }
    }

    fun exportIncidentReportZip(clip: IncidentClip?): Result<Uri> {
        val snap = storeSnapshot.value
        val events = if (snap.role == DeviceRole.TARGET) targetServiceRuntime.value.recentEvents else _controllerEvents.value
        val cmds = if (snap.role == DeviceRole.TARGET) targetServiceRuntime.value.recentCommands else _controllerCommands.value
        val activeUrl = if (snap.role == DeviceRole.TARGET) {
            targetServiceRuntime.value.mqttStatus.activeBrokerUrl
        } else {
            controllerMqttStatus.value.activeBrokerUrl
        }
        val live = _controllerLive.value
        val selectedClip = clip ?: live.incidentClips.firstOrNull()
        return IncidentReportExporter.exportToShareUri(
            context = appContext,
            clip = selectedClip,
            trail = live.locationTrail,
            snapshot = snap,
            events = events,
            commands = cmds,
            telemetryHistory = if (snap.role == DeviceRole.CONTROLLER) live.telemetryHistory else emptyList(),
            activeBrokerUrl = activeUrl
        ).onFailure { err ->
            _uiMessages.tryEmit(err.localizedMessage ?: "Incident ZIP export failed")
        }
    }

    private fun handleIncomingFileChunk(
        chunk: PulseTopics.ParsedMedia.FileChunk,
        secretPin: String,
        targetName: String
    ) {
        val plain = BackupCrypto.decryptPinGcm(chunk.encryptedEnvelope, secretPin).getOrNull() ?: return
        val now = System.currentTimeMillis()
        pendingFileChunks.entries.removeAll { (_, v) -> now - v.createdAtMs > 120_000L }
        val assembly = pendingFileChunks.getOrPut(chunk.transferId) {
            ChunkAssembly(
                fileName = chunk.fileName,
                mimeType = chunk.mimeType,
                totalSizeBytes = chunk.totalSizeBytes,
                totalChunks = chunk.totalChunks
            )
        }
        assembly.chunks[chunk.chunkIndex] = plain
        _controllerLive.value = _controllerLive.value.copy(
            fileTransferStatus = "Receiving ${chunk.fileName} (${assembly.chunks.size}/${chunk.totalChunks})..."
        )
        if (assembly.chunks.size >= assembly.totalChunks) {
            pendingFileChunks.remove(chunk.transferId)
            val combined = ByteArrayOutputStream()
            for (i in 0 until assembly.totalChunks) {
                val part = assembly.chunks[i] ?: return
                combined.write(part)
            }
            saveDownloadedTransfer(
                transferId = chunk.transferId,
                fileName = assembly.fileName,
                mimeType = assembly.mimeType,
                bytes = combined.toByteArray(),
                sourceLabel = "$targetName MQTT"
            )
        }
    }

    private fun saveDownloadedTransfer(
        transferId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        sourceLabel: String
    ) {
        val dropsDir = File(appContext.filesDir, "drops").apply { mkdirs() }
        val safeName = PulseTopics.sanitizeDropFileName(fileName)
        val outFile = File(dropsDir, "${System.currentTimeMillis()}_$safeName")
        val savedPath = if (outFile.canonicalPath.startsWith(dropsDir.canonicalPath + File.separator)) {
            runCatching {
                outFile.writeBytes(bytes)
                outFile.absolutePath
            }.getOrNull()
        } else null
        val entry = EncryptedDropEntry(
            id = transferId,
            name = safeName,
            mimeType = PulseTopics.sanitizeDropMimeType(mimeType),
            isNote = false,
            textContent = null,
            sizeBytes = bytes.size,
            direction = "INBOUND",
            savedLocalPath = savedPath
        )
        _controllerLive.value = _controllerLive.value.copy(
            dropEntries = (listOf(entry) + _controllerLive.value.dropEntries).take(15),
            fileTransferStatus = "Saved $safeName (${(bytes.size / 1024).coerceAtLeast(1)} KB via $sourceLabel)"
        )
        appendControllerEvent(ConnectionEventType.FILE_DROP, "Downloaded $safeName via $sourceLabel")
        _uiMessages.tryEmit("Downloaded $safeName (${(bytes.size / 1024).coerceAtLeast(1)} KB)")
    }

    private fun readUriUpToLimit(uri: Uri, maxBytes: Long): Triple<String, String, ByteArray>? {
        val cr = appContext.contentResolver
        val mime = cr.getType(uri)?.take(80).orEmpty().ifBlank { "application/octet-stream" }
        var displayName = "transfer_file.bin"
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (col >= 0) {
                    displayName = PulseTopics.sanitizeDropFileName(cursor.getString(col).orEmpty())
                }
            }
        }
        val bytes = runCatching {
            cr.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16384)
                var total = 0L
                while (true) {
                    val r = input.read(buf)
                    if (r <= 0) break
                    total += r
                    if (total > maxBytes) return null
                    out.write(buf, 0, r)
                }
                out.toByteArray()
            }
        }.getOrNull() ?: return null
        if (bytes.isEmpty()) return null
        return Triple(displayName, mime, bytes)
    }

    private fun isPrivateLanIpv4(host: String): Boolean {
        val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
        return addr is Inet4Address && addr.isSiteLocalAddress && !addr.isLoopbackAddress
    }

    private fun downloadViaLanSocket(lan: LanEndpointInfo, fileId: String, secretPin: String): ByteArray? {
        return runCatching {
            val encId = URLEncoder.encode(fileId, "UTF-8")
            val encTok = URLEncoder.encode(lan.sessionToken, "UTF-8")
            Socket().use { sock ->
                sock.connect(InetSocketAddress(lan.host, lan.port), 2500)
                sock.soTimeout = 15_000
                val out = sock.getOutputStream()
                val req = "GET /file?id=$encId&token=$encTok HTTP/1.1\r\nHost: ${lan.host}:${lan.port}\r\nConnection: close\r\n\r\n"
                out.write(req.toByteArray(StandardCharsets.US_ASCII))
                out.flush()
                val input = BufferedInputStream(sock.getInputStream())
                val statusLine = readSocketLine(input) ?: return null
                if (!statusLine.contains(" 200 ")) return null
                var contentLength = -1
                while (true) {
                    val h = readSocketLine(input) ?: break
                    if (h.isEmpty()) break
                    if (h.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = h.substringAfter(":").trim().toIntOrNull() ?: -1
                    }
                }
                val rawBody = if (contentLength > 0 && contentLength <= 20 * 1024 * 1024) {
                    val buf = ByteArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val r = input.read(buf, read, contentLength - read)
                        if (r <= 0) break
                        read += r
                    }
                    if (read != contentLength) return null
                    String(buf, StandardCharsets.UTF_8).trim()
                } else {
                    input.readBytes().toString(StandardCharsets.UTF_8).trim()
                }
                BackupCrypto.decryptPinGcm(rawBody, secretPin).getOrNull()
            }
        }.getOrNull()
    }

    private fun uploadViaLanSocket(lan: LanEndpointInfo, fileName: String, plainBytes: ByteArray, secretPin: String): Boolean {
        val env = BackupCrypto.encryptPinGcm(plainBytes, secretPin).getOrNull() ?: return false
        val bodyBytes = env.toByteArray(StandardCharsets.UTF_8)
        return runCatching {
            val encName = URLEncoder.encode(fileName, "UTF-8")
            val encTok = URLEncoder.encode(lan.sessionToken, "UTF-8")
            Socket().use { sock ->
                sock.connect(InetSocketAddress(lan.host, lan.port), 2500)
                sock.soTimeout = 15_000
                val out = sock.getOutputStream()
                val header = "POST /upload?name=$encName&token=$encTok HTTP/1.1\r\n" +
                    "Host: ${lan.host}:${lan.port}\r\n" +
                    "Content-Type: text/plain; charset=utf-8\r\n" +
                    "Content-Length: ${bodyBytes.size}\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(header.toByteArray(StandardCharsets.US_ASCII))
                out.write(bodyBytes)
                out.flush()
                val input = BufferedInputStream(sock.getInputStream())
                val statusLine = readSocketLine(input) ?: return false
                statusLine.contains(" 200 ")
            }
        }.getOrDefault(false)
    }

    private fun readSocketLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        while (baos.size() < 4096) {
            val b = input.read()
            if (b == -1) return if (baos.size() == 0) null else baos.toString("US-ASCII")
            if (b == '\n'.code) break
            if (b != '\r'.code) baos.write(b)
        }
        return baos.toString("US-ASCII")
    }

    fun dismissMirroredNotification(item: MirroredNotification) {
        _controllerLive.value = _controllerLive.value.copy(
            mirroredNotifications = _controllerLive.value.mirroredNotifications.filterNot { it.id == item.id }
        )
        sendRemoteCommand(RemoteAction.NOTIF_DISMISS, item.key)
    }

    fun clearMirroredNotifications() {
        _controllerLive.value = _controllerLive.value.copy(mirroredNotifications = emptyList())
    }

    fun replyToMirroredNotification(item: MirroredNotification, replyText: String) {
        val clean = replyText.trim().take(500)
        if (clean.isBlank()) return
        val payload = JSONObject().apply {
            put("key", item.key)
            put("text", clean)
        }.toString()
        sendRemoteCommand(RemoteAction.NOTIF_REPLY, payload)
        _uiMessages.tryEmit("Sending reply to ${item.appName}...")
    }

    fun triggerMirroredNotificationAction(item: MirroredNotification, actionLabel: String) {
        val payload = JSONObject().apply {
            put("key", item.key)
            put("label", actionLabel.take(24))
        }.toString()
        sendRemoteCommand(RemoteAction.NOTIF_ACTION, payload)
        _uiMessages.tryEmit("Triggered '$actionLabel' on ${item.appName}")
    }

    fun toggleSoundGuard(enabled: Boolean, thresholdDb: Int = 78) {
        val payload = JSONObject().apply {
            put("enabled", enabled)
            put("thresholdDb", thresholdDb.coerceIn(55, 95))
        }.toString()
        sendRemoteCommand(RemoteAction.SOUND_GUARD, payload)
        _controllerLive.value = _controllerLive.value.copy(
            soundGuardArmed = enabled,
            soundGuardStatusMessage = if (enabled) "Arming Sound Guard (≥$thresholdDb dB)..." else "Disarming Sound Guard..."
        )
    }

    fun pushClipboardWithHistory(text: String) {
        val clean = text.trim().take(2_000)
        if (clean.isBlank()) return
        sendRemoteCommand(RemoteAction.CLIPBOARD_PUSH, clean)
        _controllerLive.value = _controllerLive.value.copy(
            clipboardHistory = ClipboardHistoryManager.record(
                _controllerLive.value.clipboardHistory,
                clean,
                "Controller"
            )
        )
    }

    fun updateAlertPreferences(prefs: AlertPreferences) {
        store.updateAlertPreferences(prefs)
        _uiMessages.tryEmit(
            if (prefs.quietHoursEnabled) "Quiet Hours saved (SOS always breaks through)"
            else "Alert preferences updated"
        )
    }

    fun addGeofenceZoneAtCurrentLocation(name: String, radiusMeters: Int) {
        val cleanName = name.trim().take(28)
        if (cleanName.isBlank()) {
            _uiMessages.tryEmit("Enter a zone name (e.g., Home or Office)")
            return
        }
        val fix = _controllerLive.value.lastLocation
        if (fix == null || (fix.latitude == 0.0 && fix.longitude == 0.0)) {
            _uiMessages.tryEmit("Tap Locate Target first to capture coordinates")
            return
        }
        val zone = GeofenceZone(
            id = "gz_${System.currentTimeMillis()}",
            name = cleanName,
            centerLat = fix.latitude,
            centerLon = fix.longitude,
            radiusMeters = radiusMeters.coerceIn(50, 50_000),
            enabled = true,
            alertOnEnter = true,
            alertOnExit = true
        )
        val updated = (storeSnapshot.value.geofenceZones + zone).take(8)
        store.updateGeofenceZones(updated)
        _uiMessages.tryEmit("Added zone '$cleanName' (${zone.radiusMeters}m)")
    }

    fun toggleGeofenceZone(zoneId: String) {
        val updated = storeSnapshot.value.geofenceZones.map { z ->
            if (z.id == zoneId) z.copy(enabled = !z.enabled) else z
        }
        store.updateGeofenceZones(updated)
    }

    fun deleteGeofenceZone(zoneId: String) {
        val updated = storeSnapshot.value.geofenceZones.filterNot { it.id == zoneId }
        store.updateGeofenceZones(updated)
        zoneInsideState = zoneInsideState - zoneId
        _controllerLive.value = _controllerLive.value.copy(geofenceZoneStates = zoneInsideState)
    }

    fun refreshUptimeDigest() {
        val snap = storeSnapshot.value
        val events = if (snap.role == DeviceRole.TARGET) targetServiceRuntime.value.recentEvents else _controllerEvents.value
        val digest = UptimeDigestCalculator.compute(
            events = events,
            telemetry = _controllerLive.value.telemetryHistory
        )
        _controllerLive.value = _controllerLive.value.copy(uptimeDigest = digest)
    }

    fun updateAudioLoopConfig(config: AudioLoopConfig) {
        val safeRetention = if (config.retentionHours >= 168) 168 else 24
        val normalized = config.copy(
            retentionHours = safeRetention,
            segmentSeconds = if (config.segmentSeconds >= 60) 60 else 30,
            maxClips = if (safeRetention >= 168) 200 else 120
        )
        store.updateAudioLoopConfig(normalized)
        _uiMessages.tryEmit("Audio loop set to ${if (normalized.retentionHours >= 168) "7 Days" else "24 Hours"} • ${normalized.segmentSeconds}s segments")
    }

    fun toggleCloudAudioLoop() {
        if (audioLoopRuntime.value.active) {
            audioLoopController.stop(emitIdle = true)
            _uiMessages.tryEmit("Cloud audio loop paused")
            return
        }
        val user = _cloudUser.value
        if (user == null) {
            _uiMessages.tryEmit("Sign in with your Google/Gmail account first")
            return
        }
        val cfg = store.currentSnapshot().audioLoopConfig
        val (ok, msg) = audioLoopController.start(cfg.source, cfg.segmentSeconds, cfg.skipSilence)
        if (!ok) {
            _uiMessages.tryEmit(msg)
        } else {
            _uiMessages.tryEmit(msg)
        }
    }

    private suspend fun handleAudioLoopSegmentReady(
        adpcmBytes: ByteArray,
        sampleRateHz: Int,
        durationSec: Int,
        recordedAtMs: Long,
        source: AudioLoopSource
    ) {
        val user = _cloudUser.value
        if (user == null) {
            audioLoopController.recordSyncResult(false, 0, "Sign in with Google to upload segment")
            return
        }
        val snap = store.currentSnapshot()
        val cfg = snap.audioLoopConfig
        if (cfg.wifiOnly && inspector.readNetworkTransport() != NetworkTransport.WIFI) {
            audioLoopController.recordSyncResult(
                uploaded = false,
                purged = 0,
                message = "Paused upload — Wi-Fi Only enabled"
            )
            return
        }
        val deviceLabel = if (snap.role == DeviceRole.TARGET) {
            snap.targetIdentity.displayName
        } else {
            snap.activeTarget?.displayName ?: "Controller"
        }
        val uploadRes = cloudAudioLoopRepo.uploadSegment(
            deviceLabel = deviceLabel,
            source = source.name,
            encodedAdpcm = adpcmBytes,
            sampleRateHz = sampleRateHz,
            durationSec = durationSec,
            recordedAtMs = recordedAtMs,
            retentionHours = cfg.retentionHours
        )
        uploadRes.fold(
            onSuccess = {
                val purged = cloudAudioLoopRepo.purgeExpiredAndOverflow(
                    retentionHours = cfg.retentionHours,
                    maxClips = cfg.maxClips
                ).getOrDefault(0)
                val suffix = if (purged > 0) " • purged $purged old" else ""
                val retLabel = if (cfg.retentionHours >= 168) "7d" else "24h"
                audioLoopController.recordSyncResult(
                    uploaded = true,
                    purged = purged,
                    message = "Synced ${durationSec}s (${adpcmBytes.size / 1024} KB) to ${user.email} • $retLabel loop$suffix"
                )
            },
            onFailure = { err ->
                audioLoopController.recordSyncResult(
                    uploaded = false,
                    purged = 0,
                    message = err.localizedMessage ?: "Cloud audio sync failed"
                )
            }
        )
    }

    fun playCloudAudioClip(clip: AudioLoopClipDocument) {
        if (audioLoopRuntime.value.playingClipId == clip.id) {
            audioLoopController.stopPlayback()
            return
        }
        audioLoopController.playClip(clip) { err ->
            _uiMessages.tryEmit(err)
        }
    }

    fun saveCloudAudioClip(clip: AudioLoopClipDocument) {
        viewModelScope.launch {
            CloudAudioLoopRepository.saveClipToDownloads(appContext, clip).fold(
                onSuccess = { msg -> _uiMessages.tryEmit(msg) },
                onFailure = { err -> _uiMessages.tryEmit(err.localizedMessage ?: "Save failed") }
            )
        }
    }

    fun shareCloudAudioClip(clip: AudioLoopClipDocument) {
        viewModelScope.launch {
            CloudAudioLoopRepository.createShareableWavUri(appContext, clip).fold(
                onSuccess = { uri ->
                    runCatching {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "audio/wav"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, "PulseLink Audio Loop (${clip.deviceLabel})")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        val chooser = Intent.createChooser(sendIntent, "Share Audio Loop Clip").apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        appContext.startActivity(chooser)
                    }.onFailure { err ->
                        _uiMessages.tryEmit(err.localizedMessage ?: "No app available to share audio")
                    }
                },
                onFailure = { err ->
                    _uiMessages.tryEmit(err.localizedMessage ?: "Unable to prepare clip for sharing")
                }
            )
        }
    }

    fun deleteCloudAudioClip(clipId: String) {
        viewModelScope.launch {
            if (audioLoopRuntime.value.playingClipId == clipId) {
                audioLoopController.stopPlayback()
            }
            cloudAudioLoopRepo.deleteClip(clipId).fold(
                onSuccess = { _uiMessages.tryEmit("Deleted cloud clip") },
                onFailure = { err -> _uiMessages.tryEmit(err.localizedMessage ?: "Delete failed") }
            )
        }
    }

    fun purgeExpiredCloudAudioClips() {
        val cfg = store.currentSnapshot().audioLoopConfig
        viewModelScope.launch {
            cloudAudioLoopRepo.purgeExpiredAndOverflow(
                retentionHours = cfg.retentionHours,
                maxClips = cfg.maxClips
            ).fold(
                onSuccess = { count ->
                    audioLoopController.recordSyncResult(
                        uploaded = false,
                        purged = count,
                        message = if (count > 0) "Purged $count expired clip(s)" else "No expired clips yet"
                    )
                    _uiMessages.tryEmit(if (count > 0) "Deleted $count expired clip(s)" else "All clips still within retention window")
                },
                onFailure = { err -> _uiMessages.tryEmit(err.localizedMessage ?: "Purge failed") }
            )
        }
    }

    fun deleteAllCloudAudioClips() {
        audioLoopController.stopPlayback()
        viewModelScope.launch {
            cloudAudioLoopRepo.deleteAllClips().fold(
                onSuccess = { count ->
                    _uiMessages.tryEmit("Cleared $count cloud audio clip(s)")
                    audioLoopController.recordSyncResult(false, count, "Cleared $count clip(s)")
                },
                onFailure = { err -> _uiMessages.tryEmit(err.localizedMessage ?: "Clear failed") }
            )
        }
    }

    fun saveCustomMacro(name: String, steps: List<CustomMacroStep>) {
        store.saveCustomMacro(name, steps)
            .onSuccess { macro ->
                _uiMessages.tryEmit("Saved custom macro: ${macro.name}")
            }
            .onFailure { err ->
                _uiMessages.tryEmit(err.localizedMessage ?: "Unable to save macro")
            }
    }

    fun deleteCustomMacro(macroId: String) {
        store.deleteCustomMacro(macroId)
        _uiMessages.tryEmit("Removed custom macro")
    }

    fun runCustomMacro(macro: CustomMacro) {
        if (storeSnapshot.value.activeTarget == null) {
            _uiMessages.tryEmit("Pair a Target phone first")
            return
        }
        viewModelScope.launch {
            macro.steps.forEachIndexed { idx, step ->
                if (idx > 0) kotlinx.coroutines.delay(220L)
                sendRemoteCommand(step.action, step.payload.ifBlank { null })
            }
            _uiMessages.tryEmit("Ran macro: ${macro.name}")
        }
    }

    fun toggleStreamMute() {
        val cur = _controllerLive.value
        val nextMuted = !cur.streamMuted
        audioPlayer.setMuted(nextMuted)
        _controllerLive.value = cur.copy(streamMuted = nextMuted)
        val isStreaming = cur.streamStatus.videoState == StreamVideoState.STREAMING ||
            cur.streamStatus.videoState == StreamVideoState.STARTING
        if (isStreaming && !nextMuted && cur.streamStatus.audioState == StreamAudioState.MUTED) {
            startLiveStream()
        }
    }

    fun toggleStreamNoiseCancellation() {
        val cur = _controllerLive.value
        val nextEnabled = !cur.noiseCancellationEnabled
        audioPlayer.setNoiseCancellationEnabled(nextEnabled)
        intercomStreamer.setNoiseCancellationEnabled(nextEnabled)
        val isStreaming = cur.streamStatus.videoState == StreamVideoState.STREAMING ||
            cur.streamStatus.videoState == StreamVideoState.STARTING
        _controllerLive.value = cur.copy(
            noiseCancellationEnabled = nextEnabled,
            streamStatus = if (isStreaming) {
                cur.streamStatus.copy(noiseCancellation = nextEnabled)
            } else {
                cur.streamStatus
            }
        )
        if (isStreaming) {
            sendRemoteCommand(RemoteAction.STREAM_NC, if (nextEnabled) "ON" else "OFF")
        } else {
            _uiMessages.tryEmit(
                if (nextEnabled) "Audio noise cancellation enabled" else "Audio noise cancellation disabled"
            )
        }
    }

    fun runMacro(macro: RemoteMacro) {
        if (storeSnapshot.value.activeTarget == null) {
            _uiMessages.tryEmit("Pair a Target phone first")
            return
        }
        viewModelScope.launch {
            val steps: List<Pair<RemoteAction, String?>> = when (macro) {
                RemoteMacro.EMERGENCY_LOCATE -> listOf(
                    RemoteAction.FIND_RING_START to null,
                    RemoteAction.TORCH_ON to null,
                    RemoteAction.LOCATE_PING to null
                )
                RemoteMacro.BEDTIME -> listOf(
                    RemoteAction.RINGER_MODE to RingerModeOption.SILENT.name,
                    RemoteAction.VOLUME_SET to "10",
                    RemoteAction.TORCH_OFF to null,
                    RemoteAction.NAV_LOCK to null
                )
                RemoteMacro.MEETING -> listOf(
                    RemoteAction.RINGER_MODE to RingerModeOption.VIBRATE.name,
                    RemoteAction.VOLUME_SET to "0"
                )
            }
            steps.forEachIndexed { index, (action, payload) ->
                if (index > 0) kotlinx.coroutines.delay(220L)
                sendRemoteCommand(action, payload)
            }
            _uiMessages.tryEmit("Ran macro: ${macro.label}")
        }
    }

    private fun postControllerAlert(
        title: String,
        body: String,
        tier: AlertTier = AlertTier.WARNING
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val cal = java.util.Calendar.getInstance()
        val decision = AlertPolicyEvaluator.evaluate(
            tier = tier,
            prefs = storeSnapshot.value.alertPreferences,
            nowHour = cal.get(java.util.Calendar.HOUR_OF_DAY),
            nowMinute = cal.get(java.util.Calendar.MINUTE)
        )
        if (!decision.shouldNotify) return

        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelId = when (decision.channelKey) {
            "CRITICAL" -> ALERT_CHANNEL_CRITICAL
            "QUIET" -> ALERT_CHANNEL_QUIET
            "INFO" -> ALERT_CHANNEL_INFO
            else -> ALERT_CHANNEL_ID
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = when (channelId) {
                ALERT_CHANNEL_CRITICAL -> NotificationChannel(
                    ALERT_CHANNEL_CRITICAL,
                    "PulseLink Critical SOS & Anti-Theft",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    enableVibration(decision.vibrate)
                    vibrationPattern = longArrayOf(0, 350, 150, 350, 150, 500)
                }
                ALERT_CHANNEL_QUIET -> NotificationChannel(
                    ALERT_CHANNEL_QUIET,
                    "PulseLink Quiet Hours Alerts",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    setSound(null, null)
                    enableVibration(false)
                }
                ALERT_CHANNEL_INFO -> NotificationChannel(
                    ALERT_CHANNEL_INFO,
                    "PulseLink Status & Network Info",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    if (decision.silent) setSound(null, null)
                    enableVibration(false)
                }
                else -> NotificationChannel(
                    ALERT_CHANNEL_ID,
                    "PulseLink Smart Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    if (decision.silent) setSound(null, null)
                    enableVibration(decision.vibrate)
                }
            }
            nm.createNotificationChannel(channel)
        }
        val intent = PendingIntent.getActivity(
            appContext,
            12,
            Intent(appContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val priority = when (tier) {
            AlertTier.CRITICAL -> NotificationCompat.PRIORITY_MAX
            AlertTier.WARNING -> if (decision.silent) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH
            AlertTier.INFO -> NotificationCompat.PRIORITY_DEFAULT
        }
        val notification = NotificationCompat.Builder(appContext, channelId)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(priority)
            .setSilent(decision.silent)
            .setAutoCancel(true)
            .setContentIntent(intent)
            .build()
        nm.notify(title.hashCode(), notification)
    }

    fun forceReconnect() {
        val role = storeSnapshot.value.role
        if (role == DeviceRole.TARGET) {
            runCatching {
                ContextCompat.startForegroundService(
                    appContext,
                    RemoteTargetService.createForceReconnectIntent(appContext)
                )
            }.onFailure { err ->
                Log.w(TAG, "Unable to force-reconnect RemoteTargetService", err)
            }
            _uiMessages.tryEmit("Reconnecting Target MQTT session...")
        } else if (role == DeviceRole.CONTROLLER) {
            controllerMqtt.triggerImmediateReconnect()
            _uiMessages.tryEmit("Triggering immediate MQTT reconnect...")
        }
    }

    fun setAutoReconnect(enabled: Boolean) {
        val snap = store.setAutoReconnect(enabled)
        if (snap.role == DeviceRole.TARGET) {
            if (enabled) startTargetServiceSafely(fromBoot = false) else stopTargetServiceSafely()
        } else if (snap.role == DeviceRole.CONTROLLER && !enabled) {
            intercomStreamer.stop()
            audioPlayer.stopPlayback()
            fpsFrameCounter = 0
            fpsWindowStartMs = 0L
            val curLive = _controllerLive.value
            if (curLive.streamStatus.videoState == StreamVideoState.STREAMING ||
                curLive.streamStatus.videoState == StreamVideoState.STARTING ||
                curLive.intercomActive
            ) {
                _controllerLive.value = curLive.copy(
                    streamStatus = curLive.streamStatus.copy(
                        videoState = StreamVideoState.STOPPED,
                        audioState = StreamAudioState.STOPPED,
                        message = "MQTT disconnected"
                    ),
                    streamFps = 0,
                    intercomActive = false
                )
            }
            controllerMqtt.disconnectCleanly()
            activeMqttSessionKey = ""
        }
    }

    private fun startTargetServiceSafely(fromBoot: Boolean) {
        runCatching {
            ContextCompat.startForegroundService(
                appContext,
                RemoteTargetService.createStartIntent(appContext, fromBoot = fromBoot)
            )
        }.onFailure { err ->
            Log.w(TAG, "Unable to start RemoteTargetService", err)
        }
    }

    private fun stopTargetServiceSafely() {
        runCatching {
            appContext.stopService(RemoteTargetService.createStartIntent(appContext))
        }
    }

    private fun registerConnectivityWatchdog() {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val transport = inspector.readNetworkTransport()
                val transportChanged = transport != lastKnownTransport && transport != NetworkTransport.OFFLINE
                lastKnownTransport = transport
                _localNetwork.value = transport
                if ((hadNetworkDrop || transportChanged) &&
                    storeSnapshot.value.role == DeviceRole.CONTROLLER &&
                    storeSnapshot.value.autoReconnectEnabled
                ) {
                    hadNetworkDrop = false
                    appendControllerEvent(
                        ConnectionEventType.NETWORK_RESTORED,
                        "Network active (${transport.name}); reconnecting MQTT immediately"
                    )
                    controllerMqtt.triggerImmediateReconnect()
                }
            }

            override fun onLost(network: Network) {
                val transport = inspector.readNetworkTransport()
                lastKnownTransport = transport
                _localNetwork.value = transport
                if (transport == NetworkTransport.OFFLINE && storeSnapshot.value.role == DeviceRole.CONTROLLER) {
                    hadNetworkDrop = true
                    appendControllerEvent(
                        ConnectionEventType.NETWORK_DROP,
                        "Network dropped • Waiting to auto-reconnect (3s backoff)"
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

    private fun appendControllerEvent(type: ConnectionEventType, detail: String) {
        val evt = ConnectionEventRecord(
            id = UUID.randomUUID().toString(),
            eventType = type,
            detail = detail
        )
        _controllerEvents.value = (listOf(evt) + _controllerEvents.value).take(40)
    }

    private fun recordInboundNonce(key: String): Boolean = synchronized(inboundDedupLock) {
        if (!seenInboundIds.add(key)) return@synchronized false
        seenInboundOrder.addLast(key)
        if (seenInboundOrder.size > MAX_INBOUND_NONCE_CACHE) {
            val oldest = seenInboundOrder.removeFirst()
            seenInboundIds.remove(oldest)
        }
        true
    }

    override fun onCleared() {
        super.onCleared()
        geofencePollJob?.cancel()
        cloudVaultJob?.cancel()
        cloudAudioLoopJob?.cancel()
        audioLoopController.release()
        recordingTickerJob?.cancel()
        audioClipRecorder.cancel()
        intercomStreamer.stop()
        audioPlayer.release()
        controllerMqtt.shutdown()
        networkCallback?.let { cb ->
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            runCatching { cm?.unregisterNetworkCallback(cb) }
        }
    }

    private companion object {
        const val TAG = "PulseLinkVM"
        const val ALERT_CHANNEL_ID = "pulselink_smart_alerts"
        const val ALERT_CHANNEL_CRITICAL = "pulselink_critical_alerts"
        const val ALERT_CHANNEL_QUIET = "pulselink_quiet_alerts"
        const val ALERT_CHANNEL_INFO = "pulselink_info_alerts"
        const val MAX_INBOUND_NONCE_CACHE = 600
        const val MAX_DROP_BYTES = 225_000
        const val MAX_TELEMETRY_HISTORY = 40
    }
}
