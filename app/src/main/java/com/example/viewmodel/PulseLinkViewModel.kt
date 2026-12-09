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
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.MainActivity
import com.example.R
import com.example.data.PairingStore
import com.example.model.CameraLensOption
import com.example.model.CommandRecord
import com.example.model.CommandStatus
import com.example.model.ConnectionEventRecord
import com.example.model.ConnectionEventType
import com.example.model.DeviceRole
import com.example.model.MqttConnectionPhase
import com.example.model.MqttLinkStatus
import com.example.model.NetworkTransport
import com.example.model.PersistentStoreSnapshot
import com.example.model.RemoteAction
import com.example.model.RemoteCapturedPhoto
import com.example.model.RemoteLocationFix
import com.example.model.RemoteStreamStatus
import com.example.model.RemoteVideoFrame
import com.example.model.RingerModeOption
import com.example.model.StreamAudioState
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
import com.example.model.TargetTelemetrySnapshot
import com.example.mqtt.CryptoAuth
import com.example.mqtt.MqttTopicSubscription
import com.example.mqtt.MqttWebSocketClient
import com.example.mqtt.PulseTopics
import com.example.system.ControllerAudioPlayer
import com.example.system.RemoteTargetService
import com.example.system.TargetDeviceInspector
import com.example.system.TargetServiceRuntimeState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

enum class RemoteMacro(val label: String) {
    EMERGENCY_LOCATE("Emergency Locate"),
    BEDTIME("Bedtime Lock"),
    MEETING("Meeting Silent")
}

data class ControllerLiveState(
    val targetOnline: Boolean = false,
    val presenceSource: String = "LWT / Pending",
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
    val selectedStreamLens: CameraLensOption = CameraLensOption.BACK,
    val selectedStreamQuality: StreamQuality = StreamQuality.LOW
)

class PulseLinkViewModel(
    private val store: PairingStore,
    private val inspector: TargetDeviceInspector,
    private val appContext: Context
) : ViewModel() {

    val storeSnapshot: StateFlow<PersistentStoreSnapshot> = store.snapshot
    val targetServiceRuntime: StateFlow<TargetServiceRuntimeState> = RemoteTargetService.runtimeState

    private val controllerMqtt = MqttWebSocketClient()
    private val audioPlayer = ControllerAudioPlayer()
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

    private var activeMqttSessionKey: String = ""
    private var hadNetworkDrop: Boolean = false
    private var lastKnownTransport: NetworkTransport = inspector.readNetworkTransport()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lowBatteryAlertedForTarget: Boolean = false
    private var wasOnlineBeforeDrop: Boolean = false
    private var fpsWindowStartMs: Long = 0L
    private var fpsFrameCounter: Int = 0
    private var lastTelemetryTs: Long = 0L
    private val seenInboundIds = LinkedHashSet<String>()
    private val seenInboundOrder = ArrayDeque<String>()
    private val inboundDedupLock = Any()

    init {
        viewModelScope.launch {
            store.snapshot.collectLatest { snap ->
                syncRoleSession(snap)
            }
        }
        viewModelScope.launch {
            controllerMqtt.incomingMessages.collect { msg ->
                handleControllerIncoming(msg.topic, msg.payload)
            }
        }
        viewModelScope.launch {
            controllerMqtt.linkStatus.collectLatest { status ->
                if (status.phase == MqttConnectionPhase.CONNECTED && status.totalReconnects > 0) {
                    appendControllerEvent(
                        ConnectionEventType.RECONNECTED,
                        "Controller auto-reconnected to broker.hivemq.com:8884 (attempt #${status.totalReconnects})"
                    )
                }
            }
        }
        registerConnectivityWatchdog()
    }

    private fun syncRoleSession(snap: PersistentStoreSnapshot) {
        when (snap.role) {
            DeviceRole.TARGET -> {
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
                    audioPlayer.stopPlayback()
                    if (activeMqttSessionKey.isNotEmpty()) {
                        controllerMqtt.disconnectCleanly()
                        activeMqttSessionKey = ""
                    }
                    return
                }
                val newKey = "${snap.controllerClientId}:${target.deviceId}:${target.secretPin}"
                if (activeMqttSessionKey != newKey) {
                    audioPlayer.stopPlayback()
                    activeMqttSessionKey = newKey
                    fpsWindowStartMs = 0L
                    fpsFrameCounter = 0
                    lastTelemetryTs = 0L
                    synchronized(inboundDedupLock) {
                        seenInboundIds.clear()
                        seenInboundOrder.clear()
                    }
                    _controllerLive.value = ControllerLiveState()
                    _controllerCommands.value = emptyList()
                    appendControllerEvent(
                        ConnectionEventType.RECONNECTED,
                        "Opening persistent MQTT session for ${target.displayName} (${target.deviceId})"
                    )
                    controllerMqtt.startPersistentSession(
                        clientId = snap.controllerClientId,
                        subscriptions = listOf(
                            MqttTopicSubscription(PulseTopics.presence(target.deviceId), qos = 1),
                            MqttTopicSubscription(PulseTopics.telemetry(target.deviceId), qos = 1),
                            MqttTopicSubscription(PulseTopics.ack(target.deviceId), qos = 1),
                            MqttTopicSubscription(PulseTopics.media(target.deviceId), qos = 1)
                        ),
                        will = null,
                        onConnected = { sessionPresent ->
                            if (sessionPresent) {
                                appendControllerEvent(
                                    ConnectionEventType.RECONNECTED,
                                    "Resumed persistent MQTT session (clean_session=False)"
                                )
                            }
                        }
                    )
                }
            }
            DeviceRole.UNSET -> {
                audioPlayer.stopPlayback()
                stopTargetServiceSafely()
                if (activeMqttSessionKey.isNotEmpty()) {
                    controllerMqtt.disconnectCleanly()
                    activeMqttSessionKey = ""
                }
            }
        }
    }

    private fun handleControllerIncoming(topic: String, payload: String) {
        val target = storeSnapshot.value.activeTarget ?: return
        when (topic) {
            PulseTopics.presence(target.deviceId) -> {
                val obj = runCatching { JSONObject(payload) }.getOrNull() ?: return
                val status = obj.optString("status", "OFFLINE")
                val source = obj.optString("source", "LWT")
                val online = status.equals("ONLINE", ignoreCase = true)
                val curLive = _controllerLive.value
                val streamWasActive = curLive.streamStatus.videoState == StreamVideoState.STREAMING ||
                    curLive.streamStatus.videoState == StreamVideoState.STARTING
                if (!online && streamWasActive) {
                    audioPlayer.stopPlayback()
                    fpsFrameCounter = 0
                    fpsWindowStartMs = 0L
                }
                _controllerLive.value = curLive.copy(
                    targetOnline = online,
                    presenceSource = source,
                    streamFps = if (!online && streamWasActive) 0 else curLive.streamFps,
                    streamStatus = if (!online && streamWasActive) {
                        curLive.streamStatus.copy(
                            videoState = StreamVideoState.STOPPED,
                            audioState = StreamAudioState.STOPPED,
                            message = "Target went offline; live stream ended"
                        )
                    } else curLive.streamStatus
                )
                if (online) {
                    wasOnlineBeforeDrop = true
                } else if (wasOnlineBeforeDrop && source == "LWT") {
                    wasOnlineBeforeDrop = false
                    postControllerAlert(
                        title = "${target.displayName} went offline",
                        body = "Unexpected disconnection detected via MQTT Last Will."
                    )
                }
                appendControllerEvent(
                    if (online) ConnectionEventType.TARGET_ONLINE else ConnectionEventType.LWT_OFFLINE,
                    if (online) "${target.displayName} is ONLINE ($source)"
                    else "${target.displayName} went OFFLINE (detected via $source)"
                )
            }
            PulseTopics.telemetry(target.deviceId) -> {
                val parsed = PulseTopics.parseTelemetry(
                    jsonRaw = payload,
                    secretPin = target.secretPin,
                    expectedDeviceId = target.deviceId
                ) ?: return
                val telemetry = parsed.second
                if (telemetry.updatedAtMs < lastTelemetryTs) return
                lastTelemetryTs = telemetry.updatedAtMs
                wasOnlineBeforeDrop = true
                if (!telemetry.charging && telemetry.batteryPct <= 15 && !lowBatteryAlertedForTarget) {
                    lowBatteryAlertedForTarget = true
                    postControllerAlert(
                        title = "${target.displayName} low battery (${telemetry.batteryPct}%)",
                        body = "Plug in charger to keep Target online."
                    )
                } else if (telemetry.batteryPct >= 25 || telemetry.charging) {
                    lowBatteryAlertedForTarget = false
                }
                _controllerLive.value = _controllerLive.value.copy(
                    telemetry = telemetry,
                    targetDisplayNameOverride = parsed.first,
                    targetOnline = true,
                    pulledClipboard = telemetry.clipboardText.ifBlank { _controllerLive.value.pulledClipboard }
                )
            }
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
                if (parsedAction == RemoteAction.CLIPBOARD_PULL && parsedStatus == CommandStatus.ACKED) {
                    _controllerLive.value = _controllerLive.value.copy(
                        pulledClipboard = extra.ifBlank { msg }
                    )
                }
                if (parsedAction == RemoteAction.SHELL_EXEC && extra.isNotBlank()) {
                    _controllerLive.value = _controllerLive.value.copy(shellOutput = extra)
                }

                val updatedList = _controllerCommands.value.map { record ->
                    if (record.id == cmdId) {
                        record.copy(status = parsedStatus, resultMessage = msg, timestampMs = System.currentTimeMillis())
                    } else record
                }.let { list ->
                    if (list.any { it.id == cmdId }) list
                    else listOf(CommandRecord(cmdId, parsedAction, null, parsedStatus, msg)) + list
                }
                _controllerCommands.value = updatedList.take(30)
                appendControllerEvent(
                    if (parsedStatus == CommandStatus.ACKED) ConnectionEventType.COMMAND_EXECUTED else ConnectionEventType.COMMAND_FAILED,
                    "${parsedAction.title}: $msg"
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
                        _controllerLive.value = _controllerLive.value.copy(lastLocation = parsedMedia.fix)
                        appendControllerEvent(
                            ConnectionEventType.COMMAND_EXECUTED,
                            "Location fix: ${"%.4f".format(parsedMedia.fix.latitude)}, ${"%.4f".format(parsedMedia.fix.longitude)}"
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
                            streamFps = if (parsedMedia.status.videoState == StreamVideoState.STOPPED ||
                                parsedMedia.status.videoState == StreamVideoState.ERROR
                            ) 0 else _controllerLive.value.streamFps
                        )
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
        val parsed = PairingStore.parseQrPayload(rawQr)
        if (parsed == null) {
            _uiMessages.tryEmit("Unrecognized PulseLink QR code")
            return false
        }
        return pairNewTarget(parsed.first, parsed.second, parsed.third)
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
        _uiMessages.tryEmit("Target listener armed on broker.hivemq.com:8884")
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
        }.toString()
        audioPlayer.setMuted(cur.streamMuted)
        fpsFrameCounter = 0
        fpsWindowStartMs = 0L
        _controllerLive.value = cur.copy(
            streamStatus = RemoteStreamStatus(
                videoState = StreamVideoState.STARTING,
                audioState = if (cur.streamMuted) StreamAudioState.MUTED else StreamAudioState.IDLE,
                lens = cur.selectedStreamLens,
                quality = cur.selectedStreamQuality,
                message = "Requesting ${cur.selectedStreamLens.label} live stream..."
            ),
            streamFps = 0
        )
        sendRemoteCommand(RemoteAction.STREAM_START, payload)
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

    private fun postControllerAlert(title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                ALERT_CHANNEL_ID,
                "PulseLink Smart Alerts",
                NotificationManager.IMPORTANCE_HIGH
            )
            nm.createNotificationChannel(channel)
        }
        val intent = PendingIntent.getActivity(
            appContext,
            12,
            Intent(appContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(appContext, ALERT_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_round)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(intent)
            .build()
        nm.notify(title.hashCode(), notification)
    }

    fun forceReconnect() {
        val role = storeSnapshot.value.role
        if (role == DeviceRole.TARGET) {
            startTargetServiceSafely(fromBoot = false)
            _uiMessages.tryEmit("Re-arming Target MQTT session...")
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
            audioPlayer.stopPlayback()
            fpsFrameCounter = 0
            fpsWindowStartMs = 0L
            val curLive = _controllerLive.value
            if (curLive.streamStatus.videoState == StreamVideoState.STREAMING ||
                curLive.streamStatus.videoState == StreamVideoState.STARTING
            ) {
                _controllerLive.value = curLive.copy(
                    streamStatus = curLive.streamStatus.copy(
                        videoState = StreamVideoState.STOPPED,
                        audioState = StreamAudioState.STOPPED,
                        message = "MQTT disconnected"
                    ),
                    streamFps = 0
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
        const val MAX_INBOUND_NONCE_CACHE = 600
    }
}
