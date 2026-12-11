package com.example.mqtt

import android.util.Log
import com.example.model.MqttConnectionPhase
import com.example.model.MqttLinkStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    private val _linkStatus = MutableStateFlow(MqttLinkStatus())
    val linkStatus: StateFlow<MqttLinkStatus> = _linkStatus.asStateFlow()

    private val _incomingMessages = MutableSharedFlow<MqttIncomingMessage>(extraBufferCapacity = 64)
    val incomingMessages: SharedFlow<MqttIncomingMessage> = _incomingMessages.asSharedFlow()

    private val packetIdGen = AtomicInteger(1)
    private val running = AtomicBoolean(false)
    private val cleanDisconnectRequested = AtomicBoolean(false)

    @Volatile
    private var activeWebSocket: WebSocket? = null

    @Volatile
    private var connAckReceived = false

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

    private var loopJob: Job? = null
    private var keepAliveJob: Job? = null
    private val readBuffer = ByteArrayOutputStream()
    private val pendingOutboundQueue = ArrayDeque<QueuedPublish>()
    private val outboundLock = Any()

    fun setBrokerUrl(url: String) {
        val next = url.trim().ifBlank { DEFAULT_BROKER_URL }
        if (next != currentBrokerUrl) {
            currentBrokerUrl = next
            if (running.get()) {
                triggerImmediateReconnect()
            }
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
        onConnected: suspend (sessionPresent: Boolean) -> Unit = {}
    ) {
        activeClientId = clientId.take(64)
        activeSubscriptions = subscriptions
        activeWill = will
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
        val ws = activeWebSocket
        activeWebSocket = null
        connAckReceived = false
        keepAliveJob?.cancel()
        runCatching { ws?.cancel() }
        loopJob?.cancel()
        startReconnectLoop()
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
        keepAliveJob?.cancel()
        loopJob?.cancel()
        synchronized(outboundLock) {
            pendingOutboundQueue.clear()
        }
        val ws = activeWebSocket
        activeWebSocket = null
        connAckReceived = false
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
        httpClient.dispatcher.executorService.shutdown()
    }

    private fun startReconnectLoop() {
        loopJob?.cancel()
        loopJob = scope.launch {
            var attempt = 0
            var totalReconnects = _linkStatus.value.totalReconnects
            var hasConnectedOnce = totalReconnects > 0

            while (isActive && running.get()) {
                attempt += 1
                val hostLabel = currentBrokerUrl.removePrefix("wss://").substringBefore("/")
                _linkStatus.value = _linkStatus.value.copy(
                    phase = if (attempt == 1 && !hasConnectedOnce) {
                        MqttConnectionPhase.CONNECTING
                    } else {
                        MqttConnectionPhase.RECONNECTING
                    },
                    reconnectAttempt = attempt,
                    statusDetail = "Connecting to $hostLabel..."
                )

                val connectedCleanly = openSocketAndWaitUntilClosed(
                    onConnAck = { sessionPresent ->
                        attempt = 0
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
                                "Connected (Persistent Session Resumed)"
                            } else {
                                "Connected to $hostLabel"
                            }
                        )
                    }
                )

                if (!running.get() || cleanDisconnectRequested.get()) break

                val backoffMs = computeBackoffMs(attempt)
                val backoffSec = (backoffMs / 1000L).toInt().coerceAtLeast(3)
                _linkStatus.value = _linkStatus.value.copy(
                    phase = MqttConnectionPhase.RECONNECTING,
                    reconnectAttempt = attempt,
                    nextRetrySeconds = backoffSec,
                    totalReconnects = totalReconnects,
                    statusDetail = if (connectedCleanly) {
                        "Link dropped • retrying in ${backoffSec}s"
                    } else {
                        "Broker unreachable • retry #$attempt in ${backoffSec}s"
                    }
                )
                delay(backoffMs)
            }
        }
    }

    private suspend fun openSocketAndWaitUntilClosed(
        onConnAck: (Boolean) -> Unit
    ): Boolean {
        val latch = kotlinx.coroutines.CompletableDeferred<Boolean>()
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
                activeWebSocket = webSocket
                val connectPacket = encodeConnectPacket(
                    clientId = activeClientId,
                    cleanSession = false,
                    keepAliveSec = KEEP_ALIVE_SECONDS,
                    will = activeWill
                )
                webSocket.send(connectPacket.toByteString())
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleIncomingBytes(webSocket, bytes.toByteArray()) { sessionPresent ->
                    didReceiveConnAck = true
                    connAckReceived = true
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
                webSocket.close(1000, null)
                if (!latch.isCompleted) latch.complete(didReceiveConnAck)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (!latch.isCompleted) latch.complete(didReceiveConnAck)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "MQTT WebSocket failure: ${t.message}")
                if (!latch.isCompleted) latch.complete(didReceiveConnAck)
            }
        })

        val result = try {
            latch.await()
        } finally {
            keepAliveJob?.cancel()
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
                if (awaitingPingResp && System.currentTimeMillis() - lastPingSentAtMs > 10_000L) {
                    Log.w(TAG, "PINGRESP timeout; forcing WebSocket reconnect")
                    webSocket.cancel()
                    break
                }
                awaitingPingResp = true
                lastPingSentAtMs = System.currentTimeMillis()
                val sent = webSocket.send(byteArrayOf(0xC0.toByte(), 0x00).toByteString())
                if (!sent) {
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
        val next = packetIdGen.getAndIncrement()
        return if (next > 0xFFFF) {
            packetIdGen.set(1)
            1
        } else next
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
        will: MqttWillConfig?
    ): ByteArray {
        val variableHeader = ByteArrayOutputStream()
        // Protocol Name "MQTT"
        writeUtf8(variableHeader, "MQTT")
        // Protocol Level 4 (3.1.1)
        variableHeader.write(0x04)

        var flags = 0
        if (cleanSession) flags = flags or 0x02
        if (will != null) {
            flags = flags or 0x04
            flags = flags or ((will.qos and 0x03) shl 3)
            if (will.retain) flags = flags or 0x20
        }
        variableHeader.write(flags)
        variableHeader.write((keepAliveSec ushr 8) and 0xFF)
        variableHeader.write(keepAliveSec and 0xFF)

        val payload = ByteArrayOutputStream()
        writeUtf8(payload, clientId)
        if (will != null) {
            writeUtf8(payload, will.topic)
            writeUtf8(payload, will.message)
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
        private const val KEEP_ALIVE_PING_INTERVAL_MS = 20_000L
        private const val BASE_RETRY_MS = 3_000L
        private const val MAX_RETRY_MS = 30_000L
        private const val MAX_QOS0_QUEUE_BYTES = 384_000L
        internal const val MAX_INCOMING_PACKET_BYTES = 2 * 1024 * 1024
    }
}
