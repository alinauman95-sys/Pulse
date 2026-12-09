package com.example.system

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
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
import com.example.model.RemoteAction
import com.example.model.RemoteStreamStatus
import com.example.model.StreamAudioState
import com.example.model.StreamQuality
import com.example.model.StreamVideoState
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
import java.util.Collections
import java.util.UUID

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
    val streamStatusMessage: String = ""
)

class RemoteTargetService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var store: PairingStore
    private lateinit var inspector: TargetDeviceInspector
    private lateinit var liveStreamer: TargetLiveStreamer
    private lateinit var executor: TargetCommandExecutor
    private lateinit var mqttClient: MqttWebSocketClient

    private var heartbeatJob: Job? = null
    private var messageCollectorJob: Job? = null
    private var statusCollectorJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private var activeDeviceId: String = ""
    private var activeSecretPin: String = ""
    private var activeDisplayName: String = ""
    private var hadNetworkDrop: Boolean = false
    private var lastKnownTransport: NetworkTransport = NetworkTransport.WIFI
    private val processedCommandIds = LinkedHashSet<String>()
    private val processedCommandOrder = ArrayDeque<String>()
    private val commandDedupLock = Any()

    override fun onCreate() {
        super.onCreate()
        store = PairingStore(applicationContext)
        inspector = TargetDeviceInspector(applicationContext)
        mqttClient = MqttWebSocketClient()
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
        val streamController = object : LiveStreamController {
            override fun isStreaming(): Boolean = liveStreamer.isStreaming

            override fun startStream(
                lens: CameraLensOption,
                quality: StreamQuality,
                includeAudio: Boolean
            ): RemoteStreamStatus {
                runCatching { startForegroundWithGrantedTypes(fromBoot = false) }
                return liveStreamer.start(lens, quality, includeAudio)
            }

            override fun stopStream(reason: String): RemoteStreamStatus =
                liveStreamer.stop(reason)
        }
        executor = TargetCommandExecutor(applicationContext, inspector, streamController)
        createSilentNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val fromBoot = intent?.getBooleanExtra(EXTRA_FROM_BOOT, false) ?: false
        startForegroundWithGrantedTypes(fromBoot)

        serviceScope.launch {
            initializeTargetMqtt(fromBoot)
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
            liveStreamer.stop("Target disarmed")
            _runtimeState.value = TargetServiceRuntimeState(running = false)
            stopSelf()
            return
        }

        val credentialsChanged = activeDeviceId != identity.deviceId || activeSecretPin != identity.secretPin
        activeDeviceId = identity.deviceId
        activeSecretPin = identity.secretPin
        activeDisplayName = identity.displayName
        if (snap.bootRecoveryPending) {
            store.setBootRecoveryPending(false)
        }

        val transport = inspector.readNetworkTransport()
        lastKnownTransport = transport
        _runtimeState.value = _runtimeState.value.copy(
            running = true,
            deviceId = activeDeviceId,
            networkTransport = transport,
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

        if (credentialsChanged || statusCollectorJob == null) {
            observeMqttStatus()
            observeIncomingCommands()
            registerNetworkWatchdog()
            startHeartbeatLoop()

            mqttClient.startPersistentSession(
                clientId = "pl_tgt_${activeDeviceId}",
                subscriptions = listOf(MqttTopicSubscription(PulseTopics.command(activeDeviceId), qos = 1)),
                will = MqttWillConfig(
                    topic = PulseTopics.presence(activeDeviceId),
                    message = PulseTopics.buildPresenceJson(activeDeviceId, "OFFLINE", "LWT"),
                    qos = 1,
                    retain = true
                ),
                onConnected = { sessionPresent ->
                    publishOnlineAndTelemetry()
                    appendEvent(
                        ConnectionEventType.RECONNECTED,
                        if (sessionPresent) "Resumed persistent MQTT session (clean_session=False)" else "Connected to broker.hivemq.com:8884"
                    )
                    updateNotification("Connected • $activeDeviceId")
                }
            )
        }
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
                if (msg.topic != PulseTopics.command(activeDeviceId)) return@collect
                handleIncomingCommandPayload(msg.payload)
            }
        }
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

        if (!CryptoAuth.verifyCommandSignature(activeSecretPin, cmdId, actionRaw, payload, ts, sig)) {
            val rejectMsg = "Rejected unauthorized command (PIN signature mismatch)"
            appendCommand(CommandRecord(cmdId, action, payload, CommandStatus.FAILED, rejectMsg))
            appendEvent(ConnectionEventType.COMMAND_FAILED, rejectMsg)
            return
        }

        if (!CryptoAuth.isTimestampFresh(ts)) {
            val expiredMsg = "Rejected expired or replayed command"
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

        val result = executor.execute(action, payload.ifBlank { null })
        val status = if (result.success) CommandStatus.ACKED else CommandStatus.FAILED
        val ackPayload = PulseTopics.buildSignedAckJson(
            commandId = cmdId,
            action = action,
            status = status,
            message = result.message,
            secretPin = activeSecretPin,
            extra = result.extra
        )
        mqttClient.publish(PulseTopics.ack(activeDeviceId), ackPayload, qos = 1, retain = false)

        if (result.mediaPhotoBase64 != null) {
            val mediaJson = PulseTopics.buildSignedPhotoMediaJson(
                commandId = cmdId,
                lens = result.mediaPhotoLens ?: "BACK",
                base64Jpeg = result.mediaPhotoBase64,
                secretPin = activeSecretPin
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), mediaJson, qos = 1, retain = false)
        } else if (result.mediaShellOutput != null) {
            val mediaJson = PulseTopics.buildSignedShellMediaJson(
                commandId = cmdId,
                output = result.mediaShellOutput,
                secretPin = activeSecretPin
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), mediaJson, qos = 1, retain = false)
        } else if (result.mediaLocationFix != null) {
            val mediaJson = PulseTopics.buildSignedLocationMediaJson(
                commandId = cmdId,
                location = result.mediaLocationFix,
                secretPin = activeSecretPin
            )
            mqttClient.publish(PulseTopics.media(activeDeviceId), mediaJson, qos = 1, retain = false)
        }

        publishOnlineAndTelemetry()

        appendCommand(CommandRecord(cmdId, action, payload.ifBlank { null }, status, result.message))
        appendEvent(
            if (result.success) ConnectionEventType.COMMAND_EXECUTED else ConnectionEventType.COMMAND_FAILED,
            "${action.title}: ${result.message}"
        )
        _runtimeState.value = _runtimeState.value.copy(
            lastCommandFeedback = "${action.title}: ${result.message}"
        )
    }

    private fun publishOnlineAndTelemetry() {
        if (activeDeviceId.isBlank() || activeSecretPin.isBlank()) return
        mqttClient.publish(
            topic = PulseTopics.presence(activeDeviceId),
            payload = PulseTopics.buildPresenceJson(activeDeviceId, "ONLINE", "TARGET"),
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
            payload = PulseTopics.buildSignedTelemetryJson(activeDeviceId, activeDisplayName, snap, activeSecretPin),
            qos = 1,
            retain = true
        )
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
        }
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
        runCatching { liveStreamer.stop("Target service stopped") }
        if (activeDeviceId.isNotBlank()) {
            mqttClient.publish(
                topic = PulseTopics.presence(activeDeviceId),
                payload = PulseTopics.buildPresenceJson(activeDeviceId, "OFFLINE", "STOPPED"),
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
        private const val NOTIFICATION_ID = 4109
        private const val EXTRA_FROM_BOOT = "extra_from_boot"
        private const val HEARTBEAT_INTERVAL_MS = 5_000L
        private const val MAX_REPLAY_CACHE = 500

        private val _runtimeState = MutableStateFlow(TargetServiceRuntimeState())
        val runtimeState: StateFlow<TargetServiceRuntimeState> = _runtimeState.asStateFlow()

        fun createStartIntent(context: Context, fromBoot: Boolean = false): Intent {
            return Intent(context, RemoteTargetService::class.java).apply {
                putExtra(EXTRA_FROM_BOOT, fromBoot)
            }
        }
    }
}
