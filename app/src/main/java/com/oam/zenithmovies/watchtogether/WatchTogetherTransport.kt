package com.oam.zenithmovies.watchtogether

import android.util.Log
import com.google.gson.JsonParser
import com.oam.zenithmovies.core.network.NetworkClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Bidirectional real-time room transport over OkHttp WebSocket.
 * Supports:
 * - MQTT 3.1.1 over WSS (`EMQX`, `HiveMQ`) with retained room state + QoS 1 delivery
 * - HTTPS port 443 (`NTFY` WebSocket + HTTP POST) fallback for strict corporate/college Wi-Fi
 */
internal class WatchTogetherTransport(
    private val roomCode: String,
    private val relay: WatchTogetherRelay,
    private val peerId: String,
    private val scope: CoroutineScope,
    private val lastWillMessageProvider: (() -> WatchTogetherWireMessage?)? = null,
    private val onConnected: () -> Unit,
    private val onDisconnected: (reason: String?) -> Unit,
    private val onMessageReceived: (message: WatchTogetherWireMessage, isRetainedOrReplay: Boolean) -> Unit
) {

    interface ConnectionListener {
        fun onMessage(message: WatchTogetherWireMessage, isReplay: Boolean)
    }

    private val wsClient: OkHttpClient by lazy {
        NetworkClient.buildBaseClient()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }

    private val postClient: OkHttpClient by lazy {
        NetworkClient.buildBaseClient()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var webSocket: WebSocket? = null
    @Volatile
    private var isClosedByUser: Boolean = false
    @Volatile
    private var isReady: Boolean = false

    private var keepAliveJob: Job? = null
    private var mqttTrailingBuffer = ByteArray(0)
    private val nextPacketId = AtomicInteger(1)
    private val lock = Any()

    suspend fun connectAndAwaitReady(timeoutMs: Long = 4_500L): Boolean {
        closeQuietly(sendDisconnect = false)
        isClosedByUser = false
        isReady = false
        mqttTrailingBuffer = ByteArray(0)

        val readySignal = CompletableDeferred<Boolean>()
        val targetUrl = when (relay) {
            WatchTogetherRelay.EMQX -> "wss://broker.emqx.io:8084/mqtt"
            WatchTogetherRelay.HIVEMQ -> "wss://broker.hivemq.com:8884/mqtt"
            WatchTogetherRelay.NTFY -> "wss://ntfy.sh/${WatchTogetherRoomCodec.ntfyTopic(roomCode)}/ws?since=30m"
        }

        val requestBuilder = Request.Builder().url(targetUrl)
        if (relay != WatchTogetherRelay.NTFY) {
            requestBuilder.header("Sec-WebSocket-Protocol", "mqtt")
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                if (isClosedByUser) {
                    ws.close(1000, "closed")
                    return
                }
                if (relay == WatchTogetherRelay.NTFY) {
                    isReady = true
                    if (!readySignal.isCompleted) readySignal.complete(true)
                    onConnected()
                } else {
                    val mqttClientId = "zm_${peerId.take(12)}_${System.currentTimeMillis() % 10000}"
                    val willMsg = lastWillMessageProvider?.invoke()
                    val willTopic = if (willMsg != null) WatchTogetherRoomCodec.mqttEventsTopic(roomCode) else null
                    val willBytes = willMsg?.let { WatchTogetherRoomCodec.encodeWireMessage(it).toByteArray(Charsets.UTF_8) }
                    val connectBytes = MqttWebSocketPacketCodec.encodeConnect(
                        clientId = mqttClientId,
                        keepAliveSec = 25,
                        willTopic = willTopic,
                        willPayload = willBytes
                    )
                    ws.send(connectBytes.toByteString())
                }
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                if (relay == WatchTogetherRelay.NTFY || isClosedByUser) return
                val combined = synchronized(lock) {
                    val raw = bytes.toByteArray()
                    val merged = if (mqttTrailingBuffer.isEmpty()) raw else (mqttTrailingBuffer + raw)
                    val (packets, leftover) = MqttWebSocketPacketCodec.decodeIncomingPackets(merged)
                    mqttTrailingBuffer = leftover
                    packets
                }
                combined.forEach { pkt ->
                    when (pkt) {
                        is MqttWebSocketPacketCodec.IncomingPacket.ConnAck -> {
                            if (pkt.returnCode == 0) {
                                val rootTopic = "${WatchTogetherRoomCodec.mqttRootTopic(roomCode)}/#"
                                val subBytes = MqttWebSocketPacketCodec.encodeSubscribe(
                                    packetId = nextPacketId.getAndIncrement().coerceIn(1, 65000),
                                    topicFilter = rootTopic,
                                    qos = 1
                                )
                                ws.send(subBytes.toByteString())
                                startMqttKeepAlive(ws)
                            } else {
                                Log.w(TAG, "MQTT CONNACK refused: ${pkt.returnCode}")
                                if (!readySignal.isCompleted) readySignal.complete(false)
                                onDisconnected("Relay refused connection (${pkt.returnCode})")
                            }
                        }
                        is MqttWebSocketPacketCodec.IncomingPacket.SubAck -> {
                            isReady = true
                            if (!readySignal.isCompleted) readySignal.complete(true)
                            onConnected()
                        }
                        is MqttWebSocketPacketCodec.IncomingPacket.Publish -> {
                            if (pkt.qos == 1 && pkt.packetId != null) {
                                ws.send(MqttWebSocketPacketCodec.encodePubAck(pkt.packetId).toByteString())
                            }
                            val text = pkt.payload.toString(Charsets.UTF_8)
                            WatchTogetherRoomCodec.decodeWireMessage(text)?.let { msg ->
                                onMessageReceived(msg, pkt.retain)
                            }
                        }
                        is MqttWebSocketPacketCodec.IncomingPacket.PubAck,
                        is MqttWebSocketPacketCodec.IncomingPacket.PingResp,
                        is MqttWebSocketPacketCodec.IncomingPacket.Other -> Unit
                    }
                }
            }

            override fun onMessage(ws: WebSocket, text: String) {
                if (relay != WatchTogetherRelay.NTFY || isClosedByUser) return
                runCatching {
                    val obj = JsonParser.parseString(text).asJsonObject
                    val event = obj.get("event")?.asString.orEmpty()
                    if (event == "open") {
                        isReady = true
                        if (!readySignal.isCompleted) readySignal.complete(true)
                        onConnected()
                        return
                    }
                    if (event == "message") {
                        val payloadJson = obj.get("message")?.asString
                        val msgTimeSec = obj.get("time")?.asLong ?: 0L
                        val ageSec = (System.currentTimeMillis() / 1000L) - msgTimeSec
                        val isReplay = ageSec > 3L
                        WatchTogetherRoomCodec.decodeWireMessage(payloadJson)?.let { msg ->
                            onMessageReceived(msg, isReplay)
                        }
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Failed parsing ntfy WS frame: ${err.message}")
                }
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                ws.close(code, reason)
                handleDrop(reason.takeIf { it.isNotBlank() }, readySignal)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                handleDrop(reason.takeIf { it.isNotBlank() }, readySignal)
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "WatchTogether relay [${relay.codePrefix}] failure: ${t.message}")
                handleDrop(t.message ?: "Network error", readySignal)
            }
        }

        webSocket = wsClient.newWebSocket(requestBuilder.build(), listener)

        val connected = withTimeoutOrNull(timeoutMs) {
            readySignal.await()
        } ?: false

        if (!connected) {
            closeQuietly(sendDisconnect = false)
        }
        return connected
    }

    private fun handleDrop(reason: String?, readySignal: CompletableDeferred<Boolean>) {
        keepAliveJob?.cancel()
        keepAliveJob = null
        isReady = false
        if (!readySignal.isCompleted) {
            readySignal.complete(false)
        }
        if (!isClosedByUser) {
            onDisconnected(reason)
        }
    }

    private fun startMqttKeepAlive(ws: WebSocket) {
        keepAliveJob?.cancel()
        keepAliveJob = scope.launch(Dispatchers.IO) {
            while (isActive && !isClosedByUser && webSocket === ws) {
                delay(18_000L)
                if (!isActive || isClosedByUser || webSocket !== ws) break
                runCatching {
                    ws.send(MqttWebSocketPacketCodec.encodePingReq().toByteString())
                }
            }
        }
    }

    fun publish(
        message: WatchTogetherWireMessage,
        retainedStateTopic: Boolean = false
    ) {
        if (isClosedByUser) return
        val json = WatchTogetherRoomCodec.encodeWireMessage(message)
        if (relay == WatchTogetherRelay.NTFY) {
            scope.launch(Dispatchers.IO) {
                val url = "https://ntfy.sh/${WatchTogetherRoomCodec.ntfyTopic(roomCode)}"
                val req = Request.Builder()
                    .url(url)
                    .post(json.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                    .build()
                runCatching {
                    postClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            Log.w(TAG, "ntfy publish HTTP ${resp.code}")
                        }
                    }
                }.onFailure { err ->
                    Log.w(TAG, "ntfy publish failed: ${err.message}")
                }
            }
            return
        }

        val ws = webSocket ?: return
        val topic = if (retainedStateTopic) {
            WatchTogetherRoomCodec.mqttStateTopic(roomCode)
        } else {
            WatchTogetherRoomCodec.mqttEventsTopic(roomCode)
        }
        val pid = if (retainedStateTopic) nextPacketId.getAndIncrement().coerceIn(1, 65000) else 0
        val packet = MqttWebSocketPacketCodec.encodePublish(
            topic = topic,
            payload = json.toByteArray(Charsets.UTF_8),
            qos = if (retainedStateTopic) 1 else 0,
            retain = retainedStateTopic,
            packetId = pid
        )
        ws.send(packet.toByteString())
    }

    fun clearRetainedState() {
        if (isClosedByUser || relay == WatchTogetherRelay.NTFY) return
        val ws = webSocket ?: return
        val packet = MqttWebSocketPacketCodec.encodePublish(
            topic = WatchTogetherRoomCodec.mqttStateTopic(roomCode),
            payload = ByteArray(0),
            qos = 1,
            retain = true,
            packetId = nextPacketId.getAndIncrement().coerceIn(1, 65000)
        )
        ws.send(packet.toByteString())
    }

    fun closeQuietly(sendDisconnect: Boolean = true) {
        isClosedByUser = true
        isReady = false
        keepAliveJob?.cancel()
        keepAliveJob = null
        val ws = webSocket
        webSocket = null
        if (ws != null) {
            runCatching {
                if (sendDisconnect && relay != WatchTogetherRelay.NTFY) {
                    ws.send(MqttWebSocketPacketCodec.encodeDisconnect().toByteString())
                }
                ws.close(1000, "Leaving room")
            }
        }
    }

    companion object {
        private const val TAG = "WatchTogetherTransport"
    }
}
