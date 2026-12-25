package com.example.network

import com.example.core.EventLogger
import com.example.core.InternetState
import com.example.core.LogCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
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
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-Kotlin MQTT 3.1.1 over TLS WebSocket transport powered by OkHttp.
 * Connects to a free public WSS broker with zero hosting, zero sign-in, and
 * automatic fallback + keep-alive + exponential reconnect.
 * All voice payloads are end-to-end encrypted with AES-256-GCM before leaving the device.
 */
class MqttInternetTransport(
    private val logger: EventLogger,
    private val onStateChanged: (InternetState, String, String?) -> Unit,
    private val onMessageReceived: (ByteArray) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .build()

    private val brokers = listOf(
        "wss://broker.emqx.io:8084/mqtt" to "EMQX TLS",
        "wss://broker.hivemq.com:8884/mqtt" to "HiveMQ TLS"
    )

    private var brokerIndex = 0
    private var activeTopic: String = ""
    private var clientId: String = "rt_${UUID.randomUUID().toString().take(12)}"
    private var enabled = false
    private var webSocket: WebSocket? = null
    private var connected = false
    private var reconnectJob: Job? = null
    private var keepAliveJob: Job? = null
    private var reconnectAttempt = 0
    private val packetId = AtomicInteger(1)
    private val readBuffer = ByteArrayOutputStream()

    fun start(topicHash: String) {
        val nextTopic = "relaytalk/v1/$topicHash"
        if (enabled && activeTopic == nextTopic && (connected || webSocket != null)) return
        enabled = true
        activeTopic = nextTopic
        reconnectAttempt = 0
        connectNow()
    }

    fun stop() {
        enabled = false
        reconnectJob?.cancel()
        keepAliveJob?.cancel()
        disconnectSocket()
        onStateChanged(InternetState.OFF, "Paused", null)
    }

    fun nudgeReconnect() {
        if (!enabled) return
        if (connected) return
        reconnectAttempt = 0
        connectNow()
    }

    /**
     * Immediately closes any stale WebSocket bound to a dropped Wi-Fi network
     * so mobile data (or another Wi-Fi) reconnects in ~1s instead of waiting for ping timeout.
     */
    fun onNetworkChanged() {
        if (!enabled) return
        reconnectJob?.cancel()
        keepAliveJob?.cancel()
        disconnectSocket()
        reconnectAttempt = 0
        reconnectJob = scope.launch {
            delay(800L)
            if (enabled && !connected) {
                connectNow()
            }
        }
    }

    fun publish(payload: ByteArray): Boolean {
        val ws = webSocket
        if (!enabled || !connected || ws == null || activeTopic.isBlank()) return false
        return try {
            val packet = MqttCodec.buildPublish(activeTopic, payload)
            ws.send(packet.toByteString())
        } catch (e: Exception) {
            logger.log(LogCategory.ERROR, "Internet send failed: ${e.message}")
            false
        }
    }

    private fun connectNow() {
        if (!enabled || activeTopic.isBlank()) return
        reconnectJob?.cancel()
        keepAliveJob?.cancel()
        disconnectSocket()

        val (url, label) = brokers[brokerIndex % brokers.size]
        onStateChanged(InternetState.CONNECTING, label, null)
        logger.log(LogCategory.INTERNET, "Connecting to $label bridge...")

        val request = Request.Builder()
            .url(url)
            .header("Sec-WebSocket-Protocol", "mqtt")
            .build()

        synchronized(readBuffer) { readBuffer.reset() }

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (!enabled) {
                    webSocket.close(1000, "Disabled")
                    return
                }
                val connectPacket = MqttCodec.buildConnect(clientId, keepAliveSec = 30)
                webSocket.send(connectPacket.toByteString())
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleIncomingBytes(webSocket, bytes.toByteArray())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val msg = t.message ?: "Connection dropped"
                if (this@MqttInternetTransport.webSocket === webSocket) {
                    connected = false
                    this@MqttInternetTransport.webSocket = null
                    keepAliveJob?.cancel()
                    if (enabled) {
                        onStateChanged(InternetState.ERROR, label, msg)
                        logger.log(LogCategory.INTERNET, "$label unavailable ($msg). Retrying...")
                        brokerIndex = (brokerIndex + 1) % brokers.size
                        scheduleReconnect()
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (this@MqttInternetTransport.webSocket === webSocket) {
                    connected = false
                    this@MqttInternetTransport.webSocket = null
                    keepAliveJob?.cancel()
                    if (enabled) {
                        onStateChanged(InternetState.CONNECTING, label, null)
                        scheduleReconnect()
                    }
                }
            }
        })
    }

    private fun handleIncomingBytes(ws: WebSocket, chunk: ByteArray) {
        val packets = synchronized(readBuffer) {
            readBuffer.write(chunk)
            val buffered = readBuffer.toByteArray()
            val (parsed, consumed) = MqttCodec.parsePackets(buffered)
            readBuffer.reset()
            if (consumed < buffered.size) {
                readBuffer.write(buffered, consumed, buffered.size - consumed)
            }
            parsed
        }

        val (_, label) = brokers[brokerIndex % brokers.size]
        for (pkt in packets) {
            when (pkt.type) {
                MqttCodec.TYPE_CONNACK -> {
                    val returnCode = if (pkt.body.size >= 2) pkt.body[1].toInt() and 0xFF else 255
                    if (returnCode == 0) {
                        connected = true
                        reconnectAttempt = 0
                        val subPacket = MqttCodec.buildSubscribe(
                            packetId = packetId.getAndIncrement() and 0x7FFF,
                            topic = activeTopic
                        )
                        ws.send(subPacket.toByteString())
                        startKeepAlive(ws)
                        onStateChanged(InternetState.ONLINE, label, null)
                        logger.log(LogCategory.INTERNET, "Internet bridge ONLINE via $label.")
                    } else {
                        logger.log(LogCategory.ERROR, "Broker rejected connection (code $returnCode).")
                        brokerIndex = (brokerIndex + 1) % brokers.size
                        scheduleReconnect()
                    }
                }

                MqttCodec.TYPE_PUBLISH -> {
                    val payload = MqttCodec.extractPublishPayload(pkt.body, pkt.flags)
                    if (payload != null && payload.isNotEmpty()) {
                        onMessageReceived(payload)
                    }
                }

                MqttCodec.TYPE_PINGRESP -> {
                    // Healthy link confirmed
                }
            }
        }
    }

    private fun startKeepAlive(ws: WebSocket) {
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch {
            while (isActive && enabled && connected) {
                delay(20_000L)
                try {
                    ws.send(MqttCodec.buildPingReq().toByteString())
                } catch (_: Exception) {
                    break
                }
            }
        }
    }

    private fun scheduleReconnect() {
        if (!enabled) return
        reconnectJob?.cancel()
        reconnectAttempt++
        val delayMs = when (reconnectAttempt) {
            1 -> 2_000L
            2 -> 4_000L
            3 -> 7_000L
            else -> 12_000L
        }
        reconnectJob = scope.launch {
            delay(delayMs)
            if (enabled && !connected) {
                connectNow()
            }
        }
    }

    private fun disconnectSocket() {
        val old = webSocket
        webSocket = null
        connected = false
        try {
            old?.send(MqttCodec.buildDisconnect().toByteString())
            old?.close(1000, "Stopped")
        } catch (_: Exception) {
        }
    }
}

/**
 * Compact, battle-tested MQTT 3.1.1 binary packet codec (QoS 0 publish/subscribe).
 */
internal object MqttCodec {
    const val TYPE_CONNECT = 1
    const val TYPE_CONNACK = 2
    const val TYPE_PUBLISH = 3
    const val TYPE_SUBSCRIBE = 8
    const val TYPE_PINGREQ = 12
    const val TYPE_PINGRESP = 13
    const val TYPE_DISCONNECT = 14

    data class RawPacket(val type: Int, val flags: Int, val body: ByteArray)

    fun buildConnect(clientId: String, keepAliveSec: Int): ByteArray {
        val body = ByteArrayOutputStream()
        // Protocol Name "MQTT"
        writeUtf8(body, "MQTT")
        // Protocol Level 4 (MQTT 3.1.1)
        body.write(0x04)
        // Connect Flags: Clean Session (0x02)
        body.write(0x02)
        // Keep Alive (big-endian uint16)
        body.write((keepAliveSec shr 8) and 0xFF)
        body.write(keepAliveSec and 0xFF)
        // Payload: Client ID
        writeUtf8(body, clientId)
        return frame(TYPE_CONNECT, 0, body.toByteArray())
    }

    fun buildSubscribe(packetId: Int, topic: String): ByteArray {
        val id = if (packetId == 0) 1 else packetId
        val body = ByteArrayOutputStream()
        body.write((id shr 8) and 0xFF)
        body.write(id and 0xFF)
        writeUtf8(body, topic)
        body.write(0x00) // Requested QoS 0
        return frame(TYPE_SUBSCRIBE, 0x02, body.toByteArray())
    }

    fun buildPublish(topic: String, payload: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        writeUtf8(body, topic)
        body.write(payload)
        return frame(TYPE_PUBLISH, 0x00, body.toByteArray())
    }

    fun buildPingReq(): ByteArray = byteArrayOf(0xC0.toByte(), 0x00)

    fun buildDisconnect(): ByteArray = byteArrayOf(0xE0.toByte(), 0x00)

    fun parsePackets(buffer: ByteArray): Pair<List<RawPacket>, Int> {
        val out = mutableListOf<RawPacket>()
        var offset = 0
        while (offset + 2 <= buffer.size) {
            val header = buffer[offset].toInt() and 0xFF
            val type = (header shr 4) and 0x0F
            val flags = header and 0x0F

            var multiplier = 1
            var remainingLength = 0
            var pos = offset + 1
            var foundEnd = false
            while (pos < buffer.size && multiplier <= 128 * 128 * 128) {
                val encodedByte = buffer[pos].toInt() and 0xFF
                remainingLength += (encodedByte and 0x7F) * multiplier
                pos++
                if ((encodedByte and 0x80) == 0) {
                    foundEnd = true
                    break
                }
                multiplier *= 128
            }
            if (!foundEnd) break
            if (pos + remainingLength > buffer.size) break

            val body = buffer.copyOfRange(pos, pos + remainingLength)
            out.add(RawPacket(type, flags, body))
            offset = pos + remainingLength
        }
        return out to offset
    }

    fun extractPublishPayload(body: ByteArray, flags: Int): ByteArray? {
        if (body.size < 2) return null
        val topicLen = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
        var offset = 2 + topicLen
        val qos = (flags shr 1) and 0x03
        if (qos > 0) offset += 2
        if (offset > body.size) return null
        return body.copyOfRange(offset, body.size)
    }

    private fun writeUtf8(out: ByteArrayOutputStream, text: String) {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        out.write((bytes.size shr 8) and 0xFF)
        out.write(bytes.size and 0xFF)
        out.write(bytes)
    }

    private fun frame(type: Int, flags: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(body.size + 5)
        out.write(((type and 0x0F) shl 4) or (flags and 0x0F))
        var x = body.size
        do {
            var digit = x % 128
            x /= 128
            if (x > 0) digit = digit or 0x80
            out.write(digit)
        } while (x > 0)
        out.write(body)
        return out.toByteArray()
    }
}
