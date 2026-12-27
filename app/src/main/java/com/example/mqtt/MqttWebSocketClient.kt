package com.example.mqtt

import android.util.Log
import com.example.model.MqttConnectionPhase
import com.example.model.MqttLinkStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLException

data class MqttTopicSubscription(
    val topic: String,
    val qos: Int = 1
)

data class MqttWillConfig(
    val topic: String,
    val message: String,
    val qos: Int = 1,
    val retain: Boolean = true
)

data class MqttIncomingMessage(
    val topic: String,
    val payload: String,
    val retained: Boolean
)

/**
 * Pure Kotlin MQTT 3.1.1 over Secure WebSockets (wss://broker.hivemq.com:8884/mqtt)
 * supporting cleanSession = false (Persistent Session), Last Will & Testament (LWT),
 * QoS 1 acknowledgements, keepalive PINGREQ/PINGRESP watchdog, and infinite exponential-backoff
 * auto-reconnection starting at 3 seconds.
 */
class MqttWebSocketClient(
    initialBrokerUrl: String = DEFAULT_BROKER_URL
) {
    @Volatile
    private var currentBrokerUrl: String = initialBrokerUrl.ifBlank { DEFAULT_BROKER_URL }

    @Volatile
    private var brokerUrls: List<String> = listOf(currentBrokerUrl)

    @Volatile
    private var currentBrokerIndex: Int = 0

    @Volatile
    private var activeUsername: String = ""

    @Volatile
    private var activePassword: String = ""

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val _linkStatus = MutableStateFlow(MqttLinkStatus())
    val linkStatus: StateFlow<MqttLinkStatus> = _linkStatus.asStateFlow()

    private val _incomingMessages = MutableSharedFlow<MqttIncomingMessage>(extraBufferCapacity = 64)
    val incomingMessages: SharedFlow<MqttIncomingMessage> = _incomingMessages.asSharedFlow()

    private val packetIdGen = AtomicInteger(1)
    private val connectionGen = AtomicLong(0L)
    private val running = AtomicBoolean(false)
    private val cleanDisconnectRequested = AtomicBoolean(false)

    @Volatile
    private var connectingWebSocket: WebSocket? = null

    @Volatile
    private var activeWebSocket: WebSocket? = null

    @Volatile
    private var connAckReceived = false

    @Volatile
    private var lastFailureReason: String? = null

    @Volatile
    private var lastPingSentAtMs = 0L

    @Volatile
    private var awaitingPingResp = false

    @Volatile
    private var activeClientId: String = ""

    @Volatile
    private var activeSubscriptions: List<MqttTopicSubscription> = emptyList()

    @Volatile
    private var activeWill: MqttWillConfig? = null

    @Volatile
    private var onSessionConnected: (suspend (Boolean) -> Unit)? = null

    @Volatile
    private var onBrokerFailover: ((String, String) -> Unit)? = null

    private var loopJob: Job? = null
    private var keepAliveJob: Job? = null
    private val readBuffer = ByteArrayOutputStream()
    private val pendingOutboundQueue = ArrayDeque<QueuedPublish>()
    private val outboundLock = Any()

    fun setBrokerUrl(url: String) {
        setBrokerConfig(primaryUrl = url, backupUrls = emptyList(), username = activeUsername, password = activePassword)
    }

    fun setBrokerConfig(
        primaryUrl: String,
        backupUrls: List<String> = emptyList(),
        username: String = "",
        password: String = ""
    ) {
        val normalizedList = normalizeBrokerList(primaryUrl, backupUrls)
        val cleanUser = username.trim().take(128)
        val cleanPass = password.take(256)
        val changed = normalizedList != brokerUrls || cleanUser != activeUsername || cleanPass != activePassword
        brokerUrls = normalizedList
        currentBrokerIndex = 0
        currentBrokerUrl = normalizedList.first()
        activeUsername = cleanUser
        activePassword = cleanPass
        if (changed && running.get()) {
            triggerImmediateReconnect()
        }
    }

    private data class QueuedPublish(
        val topic: String,
        val payload: String,
        val qos: Int,
        val retain: Boolean
    )

    fun startPersistentSession(
        clientId: String,
        subscriptions: List<MqttTopicSubscription>,
        will: MqttWillConfig? = null,
        brokerUrl: String? = null,
        backupBrokerUrls: List<String> = emptyList(),
        username: String = "",
        password: String = "",
        onFailover: ((fromUrl: String, toUrl: String) -> Unit)? = null,
        onConnected: suspend (sessionPresent: Boolean) -> Unit = {}
    ) {
        val nextList = normalizeBrokerList(brokerUrl ?: currentBrokerUrl, backupBrokerUrls)
        brokerUrls = nextList
        currentBrokerIndex = 0
        currentBrokerUrl = nextList.first()
        activeUsername = username.trim().take(128)
        activePassword = password.take(256)
        activeClientId = clientId.take(64)
        activeSubscriptions = subscriptions
        activeWill = will
        onBrokerFailover = onFailover
        onSessionConnected = onConnected
        cleanDisconnectRequested.set(false)

        if (running.compareAndSet(false, true)) {
            startReconnectLoop()
        } else {
            triggerImmediateReconnect()
        }
    }

    fun triggerImmediateReconnect() {
        if (!running.get()) return
        connectionGen.incrementAndGet()
        val pendingWs = connectingWebSocket
        connectingWebSocket = null
        val ws = activeWebSocket
        activeWebSocket = null
        connAckReceived = false
        keepAliveJob?.cancel()
        runCatching { pendingWs?.cancel() }
        runCatching { ws?.cancel() }
        val previousLoop = loopJob
        loopJob = null
        startReconnectLoop(previousLoop)
    }

    fun publish(
        topic: String,
        payload: String,
        qos: Int = 1,
        retain: Boolean = false
    ): Boolean {
        val ws = activeWebSocket
        if (ws != null && connAckReceived) {
            if (qos == 0 && ws.queueSize() > MAX_QOS0_QUEUE_BYTES) {
                return false
            }
            val packetId = if (qos > 0) nextPacketId() else 0
            val packet = encodePublishPacket(topic, payload, qos, retain, packetId)
            val sent = ws.send(packet.toByteString())
            if (sent) return true
        }
        if (qos > 0) {
            synchronized(outboundLock) {
                if (pendingOutboundQueue.size >= 40) {
                    pendingOutboundQueue.removeFirst()
                }
                pendingOutboundQueue.addLast(QueuedPublish(topic, payload, qos, retain))
            }
        }
        return false
    }

    fun disconnectCleanly() {
        running.set(false)
        cleanDisconnectRequested.set(true)
        connectionGen.incrementAndGet()
        keepAliveJob?.cancel()
        loopJob?.cancel()
        synchronized(outboundLock) {
            pendingOutboundQueue.clear()
        }
        val pendingWs = connectingWebSocket
        connectingWebSocket = null
        val ws = activeWebSocket
        activeWebSocket = null
        connAckReceived = false
        runCatching { pendingWs?.cancel() }
        if (ws != null) {
            runCatching {
                ws.send(byteArrayOf(0xE0.toByte(), 0x00).toByteString())
                ws.close(1000, "Clean disconnect")
            }
        }
        _linkStatus.value = _linkStatus.value.copy(
            phase = MqttConnectionPhase.DISCONNECTED,
            statusDetail = "Disconnected cleanly"
        )
    }

    fun shutdown() {
        disconnectCleanly()
        scope.cancel()
        runCatching { httpClient.connectionPool.evictAll() }
        httpClient.dispatcher.executorService.shutdown()
    }

    private fun startReconnectLoop(previousLoop: Job? = null) {
        loopJob?.cancel()
        loopJob = scope.launch {
            if (previousLoop != null) {
                runCatching { previousLoop.cancelAndJoin() }
            }
            var attempt = 0
            var consecutiveFailuresOnBroker = 0
            var totalReconnects = _linkStatus.value.totalReconnects
            var hasConnectedOnce = totalReconnects > 0

            while (isActive && running.get()) {
                val urls = brokerUrls.ifEmpty { listOf(DEFAULT_BROKER_URL) }
                if (currentBrokerIndex !in urls.indices) currentBrokerIndex = 0
                val targetUrl = urls[currentBrokerIndex]
                currentBrokerUrl = targetUrl

                attempt += 1
                lastFailureReason = null
                val hostLabel = targetUrl.removePrefix("wss://").substringBefore("/")
                val failoverTag = if (urls.size > 1 && currentBrokerIndex > 0) " (Failover #${currentBrokerIndex})" else ""
                _linkStatus.value = _linkStatus.value.copy(
                    phase = if (attempt == 1 && !hasConnectedOnce) {
                        MqttConnectionPhase.CONNECTING
                    } else {
                        MqttConnectionPhase.RECONNECTING
                    },
                    reconnectAttempt = attempt,
                    statusDetail = "Connecting to $hostLabel$failoverTag...",
                    activeBrokerUrl = targetUrl
                )

                val connectedCleanly = openSocketAndWaitUntilClosed(
                    onConnAck = { sessionPresent ->
                        attempt = 0
                        consecutiveFailuresOnBroker = 0
                        lastFailureReason = null
                        if (hasConnectedOnce) {
                            totalReconnects += 1
                        }
                        hasConnectedOnce = true
                        _linkStatus.value = MqttLinkStatus(
                            phase = MqttConnectionPhase.CONNECTED,
                            sessionPresent = sessionPresent,
                            reconnectAttempt = 0,
                            nextRetrySeconds = 0,
                            totalReconnects = totalReconnects,
                            statusDetail = if (sessionPresent) {
                                "Connected$failoverTag (Session Resumed)"
                            } else {
                                "Connected to $hostLabel$failoverTag"
                            },
                            activeBrokerUrl = targetUrl
                        )
                    }
                )

                if (!running.get() || cleanDisconnectRequested.get()) break

                if (connectedCleanly) {
                    consecutiveFailuresOnBroker = 0
                } else {
                    consecutiveFailuresOnBroker += 1
                    if (urls.size > 1 && consecutiveFailuresOnBroker >= FAILOVER_THRESHOLD_ATTEMPTS) {
                        consecutiveFailuresOnBroker = 0
                        val prevUrl = targetUrl
                        currentBrokerIndex = (currentBrokerIndex + 1) % urls.size
                        val nextUrl = urls[currentBrokerIndex]
                        currentBrokerUrl = nextUrl
                        runCatching { onBrokerFailover?.invoke(prevUrl, nextUrl) }
                    }
                }

                val backoffMs = computeBackoffMs(attempt)
                val backoffSec = (backoffMs / 1000L).toInt().coerceAtLeast(3)
                val reasonPrefix = lastFailureReason ?: if (connectedCleanly) {
                    "Link dropped"
                } else {
                    "Broker unreachable"
                }
                _linkStatus.value = _linkStatus.value.copy(
                    phase = MqttConnectionPhase.RECONNECTING,
                    reconnectAttempt = attempt,
                    nextRetrySeconds = backoffSec,
                    totalReconnects = totalReconnects,
                    statusDetail = "$reasonPrefix • retry #$attempt in ${backoffSec}s",
                    activeBrokerUrl = currentBrokerUrl
                )
                delay(backoffMs)
            }
        }
    }

    private suspend fun openSocketAndWaitUntilClosed(
        onConnAck: (Boolean) -> Unit
    ): Boolean {
        val myGen = connectionGen.incrementAndGet()
        val latch = kotlinx.coroutines.CompletableDeferred<Boolean>()
        val connAckLatch = kotlinx.coroutines.CompletableDeferred<Boolean>()
        var didReceiveConnAck = false
        synchronized(readBuffer) { readBuffer.reset() }
        connAckReceived = false
        awaitingPingResp = false

        val request = Request.Builder()
            .url(currentBrokerUrl)
            .header("Sec-WebSocket-Protocol", "mqtt")
            .build()

        val ws = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (myGen != connectionGen.get() || !running.get()) {
                    runCatching { webSocket.cancel() }
                    if (!connAckLatch.isCompleted) connAckLatch.complete(false)
                    if (!latch.isCompleted) latch.complete(false)
                    return
                }
                if (connectingWebSocket === webSocket) {
                    connectingWebSocket = null
                }
                activeWebSocket = webSocket
                val connectPacket = encodeConnectPacket(
                    clientId = activeClientId,
                    cleanSession = false,
                    keepAliveSec = KEEP_ALIVE_SECONDS,
                    will = activeWill,
                    username = activeUsername,
                    password = activePassword
                )
                webSocket.send(connectPacket.toByteString())
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (myGen != connectionGen.get()) return
                handleIncomingBytes(webSocket, bytes.toByteArray()) { sessionPresent ->
                    didReceiveConnAck = true
                    connAckReceived = true
                    if (!connAckLatch.isCompleted) connAckLatch.complete(true)
                    onConnAck(sessionPresent)
                    subscribeAll(webSocket)
                    flushOutboundQueue(webSocket)
                    startKeepAlive(webSocket)
                    scope.launch {
                        runCatching { onSessionConnected?.invoke(sessionPresent) }
                    }
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                runCatching { webSocket.close(1000, null) }
                if (reason.isNotBlank() && lastFailureReason == null && !didReceiveConnAck) {
                    lastFailureReason = reason.take(40)
                }
                if (!connAckLatch.isCompleted) connAckLatch.complete(false)
                if (!latch.isCompleted) latch.complete(didReceiveConnAck)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!connAckLatch.isCompleted) connAckLatch.complete(false)
                if (!latch.isCompleted) latch.complete(didReceiveConnAck)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val httpCode = response?.code
                val msg = when {
                    t is UnknownHostException -> "DNS / No internet"
                    t is SSLException -> "TLS / Port blocked"
                    t is SocketTimeoutException -> "Broker timeout"
                    httpCode != null -> "HTTP $httpCode from broker"
                    !t.message.isNullOrBlank() -> t.message.orEmpty().take(38)
                    else -> "Socket failed"
                }
                if (lastFailureReason == null) {
                    lastFailureReason = msg
                }
                Log.w(TAG, "MQTT WebSocket failure: $msg (${t.message})")
                if (!connAckLatch.isCompleted) connAckLatch.complete(false)
                if (!latch.isCompleted) latch.complete(didReceiveConnAck)
            }
        })
        connectingWebSocket = ws

        val handshakeGuard = scope.launch {
            val acked = withTimeoutOrNull(CONNACK_TIMEOUT_MS) {
                connAckLatch.await()
            }
            if (acked == null && !didReceiveConnAck && myGen == connectionGen.get()) {
                if (lastFailureReason == null) {
                    lastFailureReason = "Handshake timeout"
                }
                Log.w(TAG, "MQTT CONNACK timed out after ${CONNACK_TIMEOUT_MS}ms; resetting socket")
                runCatching { ws.cancel() }
                if (!latch.isCompleted) latch.complete(false)
            }
        }

        val result = try {
            latch.await()
        } finally {
            handshakeGuard.cancel()
            keepAliveJob?.cancel()
            if (connectingWebSocket === ws) {
                connectingWebSocket = null
            }
            if (activeWebSocket === ws) {
                activeWebSocket = null
                connAckReceived = false
            }
            runCatching { ws.cancel() }
        }
        return result
    }

    private fun subscribeAll(webSocket: WebSocket) {
        if (activeSubscriptions.isEmpty()) return
        val packet = encodeSubscribePacket(nextPacketId(), activeSubscriptions)
        webSocket.send(packet.toByteString())
    }

    private fun flushOutboundQueue(webSocket: WebSocket) {
        synchronized(outboundLock) {
            while (pendingOutboundQueue.isNotEmpty()) {
                val next = pendingOutboundQueue.first()
                val packet = encodePublishPacket(
                    topic = next.topic,
                    message = next.payload,
                    qos = next.qos,
                    retain = next.retain,
                    packetId = nextPacketId()
                )
                if (webSocket.send(packet.toByteString())) {
                    pendingOutboundQueue.removeFirst()
                } else {
                    break
                }
            }
        }
    }

    private fun startKeepAlive(webSocket: WebSocket) {
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (isActive && running.get() && activeWebSocket === webSocket && connAckReceived) {
                delay(KEEP_ALIVE_PING_INTERVAL_MS)
                if (!isActive || !running.get() || activeWebSocket !== webSocket || !connAckReceived) break
                awaitingPingResp = true
                lastPingSentAtMs = System.currentTimeMillis()
                val sent = webSocket.send(byteArrayOf(0xC0.toByte(), 0x00).toByteString())
                if (!sent) {
                    lastFailureReason = "Keepalive send failed"
                    webSocket.cancel()
                    break
                }
                delay(PINGRESP_TIMEOUT_MS)
                if (awaitingPingResp && activeWebSocket === webSocket) {
                    Log.w(TAG, "PINGRESP timeout; forcing WebSocket reconnect")
                    lastFailureReason = "Keepalive timeout"
                    webSocket.cancel()
                    break
                }
            }
        }
    }

    private fun handleIncomingBytes(
        webSocket: WebSocket,
        chunk: ByteArray,
        onConnAckSuccess: (Boolean) -> Unit
    ) {
        synchronized(readBuffer) {
            if (chunk.size > MAX_INCOMING_PACKET_BYTES ||
                readBuffer.size() + chunk.size > MAX_INCOMING_PACKET_BYTES
            ) {
                Log.w(TAG, "Incoming MQTT buffer exceeded ${MAX_INCOMING_PACKET_BYTES}B; resetting connection")
                readBuffer.reset()
                webSocket.cancel()
                return
            }
            readBuffer.write(chunk)
            val bytes = readBuffer.toByteArray()
            var offset = 0

            while (offset + 2 <= bytes.size) {
                val fixedHeader = bytes[offset].toInt() and 0xFF
                val packetType = (fixedHeader ushr 4) and 0x0F

                var multiplier = 1
                var remainingLength = 0
                var lenBytes = 0
                var incompleteVarInt = false
                var malformedVarInt = false

                while (true) {
                    val idx = offset + 1 + lenBytes
                    if (idx >= bytes.size) {
                        incompleteVarInt = true
                        break
                    }
                    val encodedByte = bytes[idx].toInt() and 0xFF
                    remainingLength += (encodedByte and 0x7F) * multiplier
                    lenBytes++
                    if ((encodedByte and 0x80) == 0) break
                    if (lenBytes >= 4) {
                        malformedVarInt = true
                        break
                    }
                    multiplier *= 128
                }

                if (malformedVarInt || remainingLength < 0 || remainingLength > MAX_INCOMING_PACKET_BYTES) {
                    Log.w(TAG, "Rejected malformed or oversized MQTT packet (len=$remainingLength)")
                    readBuffer.reset()
                    webSocket.cancel()
                    return
                }
                if (incompleteVarInt) break
                val totalPacketLen = 1 + lenBytes + remainingLength
                if (offset + totalPacketLen > bytes.size) break

                val bodyStart = offset + 1 + lenBytes
                val body = bytes.copyOfRange(bodyStart, offset + totalPacketLen)
                offset += totalPacketLen

                processPacket(webSocket, fixedHeader, packetType, body, onConnAckSuccess)
            }

            readBuffer.reset()
            if (offset < bytes.size) {
                readBuffer.write(bytes, offset, bytes.size - offset)
            }
        }
    }

    internal fun validateIncomingFrameForTest(packetBytes: ByteArray): Boolean {
        if (packetBytes.size > MAX_INCOMING_PACKET_BYTES || packetBytes.size < 2) return false
        var multiplier = 1
        var remainingLength = 0
        var lenBytes = 0
        while (true) {
            val idx = 1 + lenBytes
            if (idx >= packetBytes.size) return false
            val encodedByte = packetBytes[idx].toInt() and 0xFF
            remainingLength += (encodedByte and 0x7F) * multiplier
            lenBytes++
            if ((encodedByte and 0x80) == 0) break
            if (lenBytes >= 4) return false
            multiplier *= 128
        }
        return remainingLength in 0..MAX_INCOMING_PACKET_BYTES
    }

    private fun processPacket(
        webSocket: WebSocket,
        fixedHeader: Int,
        packetType: Int,
        body: ByteArray,
        onConnAckSuccess: (Boolean) -> Unit
    ) {
        when (packetType) {
            2 -> { // CONNACK
                if (body.size >= 2) {
                    val sessionPresent = (body[0].toInt() and 0x01) != 0
                    val returnCode = body[1].toInt() and 0xFF
                    if (returnCode == 0) {
                        onConnAckSuccess(sessionPresent)
                    } else {
                        Log.e(TAG, "MQTT CONNACK rejected with code $returnCode")
                        lastFailureReason = "CONNACK rejected (code $returnCode)"
                        webSocket.cancel()
                    }
                }
            }
            3 -> { // PUBLISH
                if (body.size >= 2) {
                    val qos = (fixedHeader ushr 1) and 0x03
                    val retained = (fixedHeader and 0x01) != 0
                    var pos = 0
                    val topicLen = ((body[pos].toInt() and 0xFF) shl 8) or (body[pos + 1].toInt() and 0xFF)
                    pos += 2
                    if (pos + topicLen <= body.size) {
                        val topic = String(body, pos, topicLen, StandardCharsets.UTF_8)
                        pos += topicLen
                        var packetId = 0
                        if (qos > 0 && pos + 2 <= body.size) {
                            packetId = ((body[pos].toInt() and 0xFF) shl 8) or (body[pos + 1].toInt() and 0xFF)
                            pos += 2
                        }
                        val payload = if (pos <= body.size) {
                            String(body, pos, body.size - pos, StandardCharsets.UTF_8)
                        } else ""

                        if (qos == 1 && packetId > 0) {
                            val pubAck = byteArrayOf(
                                0x40,
                                0x02,
                                ((packetId ushr 8) and 0xFF).toByte(),
                                (packetId and 0xFF).toByte()
                            )
                            webSocket.send(pubAck.toByteString())
                        }
                        _incomingMessages.tryEmit(MqttIncomingMessage(topic, payload, retained))
                    }
                }
            }
            13 -> { // PINGRESP
                awaitingPingResp = false
            }
        }
    }

    private fun nextPacketId(): Int {
        return packetIdGen.updateAndGet { current ->
            if (current >= 0xFFFF || current < 1) 1 else current + 1
        }
    }

    private fun computeBackoffMs(attempt: Int): Long {
        val step = (attempt - 1).coerceIn(0, 4)
        val raw = BASE_RETRY_MS shl step
        return raw.coerceAtMost(MAX_RETRY_MS)
    }

    internal fun encodeConnectPacket(
        clientId: String,
        cleanSession: Boolean,
        keepAliveSec: Int,
        will: MqttWillConfig?,
        username: String = "",
        password: String = ""
    ): ByteArray {
        val variableHeader = ByteArrayOutputStream()
        // Protocol Name "MQTT"
        writeUtf8(variableHeader, "MQTT")
        // Protocol Level 4 (3.1.1)
        variableHeader.write(0x04)

        val cleanUser = username.trim()
        val hasUser = cleanUser.isNotEmpty()
        val hasPass = hasUser && password.isNotEmpty()

        var flags = 0
        if (cleanSession) flags = flags or 0x02
        if (will != null) {
            flags = flags or 0x04
            flags = flags or ((will.qos and 0x03) shl 3)
            if (will.retain) flags = flags or 0x20
        }
        if (hasUser) flags = flags or 0x80
        if (hasPass) flags = flags or 0x40
        variableHeader.write(flags)
        variableHeader.write((keepAliveSec ushr 8) and 0xFF)
        variableHeader.write(keepAliveSec and 0xFF)

        val payload = ByteArrayOutputStream()
        writeUtf8(payload, clientId)
        if (will != null) {
            writeUtf8(payload, will.topic)
            writeUtf8(payload, will.message)
        }
        if (hasUser) {
            writeUtf8(payload, cleanUser)
        }
        if (hasPass) {
            writeUtf8(payload, password)
        }

        return buildFrame(0x10, variableHeader.toByteArray(), payload.toByteArray())
    }

    internal fun encodeSubscribePacket(
        packetId: Int,
        subscriptions: List<MqttTopicSubscription>
    ): ByteArray {
        val variableHeader = byteArrayOf(
            ((packetId ushr 8) and 0xFF).toByte(),
            (packetId and 0xFF).toByte()
        )
        val payload = ByteArrayOutputStream()
        for (sub in subscriptions) {
            writeUtf8(payload, sub.topic)
            payload.write(sub.qos and 0x03)
        }
        return buildFrame(0x82, variableHeader, payload.toByteArray())
    }

    internal fun encodePublishPacket(
        topic: String,
        message: String,
        qos: Int,
        retain: Boolean,
        packetId: Int
    ): ByteArray {
        val headerByte = 0x30 or ((qos and 0x03) shl 1) or (if (retain) 0x01 else 0x00)
        val variableHeader = ByteArrayOutputStream()
        writeUtf8(variableHeader, topic)
        if (qos > 0) {
            variableHeader.write((packetId ushr 8) and 0xFF)
            variableHeader.write(packetId and 0xFF)
        }
        val payloadBytes = message.toByteArray(StandardCharsets.UTF_8)
        return buildFrame(headerByte, variableHeader.toByteArray(), payloadBytes)
    }

    private fun buildFrame(headerByte: Int, varHeader: ByteArray, payload: ByteArray): ByteArray {
        val remainingLen = varHeader.size + payload.size
        val out = ByteArrayOutputStream(2 + remainingLen + 4)
        out.write(headerByte)
        var x = remainingLen
        do {
            var encoded = x % 128
            x /= 128
            if (x > 0) encoded = encoded or 0x80
            out.write(encoded)
        } while (x > 0)
        out.write(varHeader)
        out.write(payload)
        return out.toByteArray()
    }

    private fun writeUtf8(out: ByteArrayOutputStream, text: String) {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        out.write((bytes.size ushr 8) and 0xFF)
        out.write(bytes.size and 0xFF)
        out.write(bytes)
    }

    companion object {
        private const val TAG = "MqttWsClient"
        const val DEFAULT_BROKER_URL = "wss://broker.hivemq.com:8884/mqtt"
        private const val KEEP_ALIVE_SECONDS = 30
        private const val KEEP_ALIVE_PING_INTERVAL_MS = 15_000L
        private const val PINGRESP_TIMEOUT_MS = 7_000L
        private const val CONNACK_TIMEOUT_MS = 10_000L
        private const val BASE_RETRY_MS = 3_000L
        private const val MAX_RETRY_MS = 30_000L
        private const val FAILOVER_THRESHOLD_ATTEMPTS = 2
        private const val MAX_QOS0_QUEUE_BYTES = 384_000L
        internal const val MAX_INCOMING_PACKET_BYTES = 2 * 1024 * 1024

        fun normalizeBrokerList(primary: String, backups: List<String> = emptyList()): List<String> {
            val out = LinkedHashSet<String>()
            val cleanPrimary = primary.trim()
            if (cleanPrimary.startsWith("wss://", ignoreCase = true) && cleanPrimary.none { it.isWhitespace() }) {
                out.add(cleanPrimary)
            }
            backups.forEach { b ->
                val clean = b.trim()
                if (clean.startsWith("wss://", ignoreCase = true) && clean.none { it.isWhitespace() }) {
                    out.add(clean)
                }
            }
            if (out.isEmpty()) {
                out.add(DEFAULT_BROKER_URL)
            }
            return out.toList()
        }
    }
}
