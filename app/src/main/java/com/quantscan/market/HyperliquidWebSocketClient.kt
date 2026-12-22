package com.quantscan.market

import com.quantscan.core.DiagnosticsLogger
import com.quantscan.core.HyperliquidNetwork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.math.pow

class HyperliquidWebSocketClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build(),
    private val logger: DiagnosticsLogger? = null
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var webSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var shouldRun = false
    private var reconnectAttempt = 0
    private var currentNetwork: HyperliquidNetwork = HyperliquidNetwork.TESTNET
    private var subscribedCoins: Set<String> = emptySet()
    private var subscribedInterval: String = "1h"

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _midsUpdates = MutableSharedFlow<Map<String, Double>>(extraBufferCapacity = 32)
    val midsUpdates: SharedFlow<Map<String, Double>> = _midsUpdates.asSharedFlow()

    private val _candleUpdates = MutableSharedFlow<Candle>(extraBufferCapacity = 64)
    val candleUpdates: SharedFlow<Candle> = _candleUpdates.asSharedFlow()

    private val _lastMessageTimeMs = MutableStateFlow(0L)
    val lastMessageTimeMs: StateFlow<Long> = _lastMessageTimeMs.asStateFlow()

    fun connect(network: HyperliquidNetwork, coins: Set<String>, interval: String) {
        shouldRun = true
        currentNetwork = network
        subscribedCoins = coins
        subscribedInterval = interval
        reconnectAttempt = 0
        openSocket()
    }

    fun updateSubscriptions(coins: Set<String>, interval: String) {
        val removed = subscribedCoins - coins
        val added = coins - subscribedCoins
        val intervalChanged = subscribedInterval != interval
        subscribedCoins = coins
        subscribedInterval = interval

        if (intervalChanged) {
            // Reconecta limpo para re-subscrever no novo intervalo
            if (shouldRun) openSocket()
            return
        }

        val ws = webSocket ?: return
        removed.forEach { coin ->
            sendUnsubscribeCandle(ws, coin, subscribedInterval)
        }
        added.forEach { coin ->
            sendSubscribeCandle(ws, coin, subscribedInterval)
        }
    }

    fun disconnect() {
        shouldRun = false
        reconnectJob?.cancel()
        reconnectJob = null
        webSocket?.close(1000, "Encerrado pelo usuário")
        webSocket = null
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    private fun openSocket() {
        reconnectJob?.cancel()
        webSocket?.cancel()
        _connectionState.value =
            if (reconnectAttempt == 0) ConnectionState.CONNECTING else ConnectionState.RECONNECTING

        val request = Request.Builder().url(currentNetwork.wsUrl).build()
        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                reconnectAttempt = 0
                _connectionState.value = ConnectionState.CONNECTED
                logger?.info("HyperliquidWS", "Conectado em ${currentNetwork.label}")
                sendSubscribeAllMids(webSocket)
                subscribedCoins.forEach { coin ->
                    sendSubscribeCandle(webSocket, coin, subscribedInterval)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                _lastMessageTimeMs.value = System.currentTimeMillis()
                handleIncomingMessage(text)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                if (shouldRun) scheduleReconnect("Closing ($code): $reason")
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                _connectionState.value = ConnectionState.ERROR
                logger?.warn("HyperliquidWS", "Falha WS: ${t.message}")
                if (shouldRun) scheduleReconnect(t.message ?: "Erro desconhecido")
            }
        })
    }

    internal fun handleIncomingMessage(text: String) {
        runCatching {
            val envelope = json.decodeFromString<WsEnvelopeDto>(text)
            val data = envelope.data ?: return
            when (envelope.channel) {
                "allMids" -> {
                    val midsDto = json.decodeFromJsonElement<WsAllMidsDataDto>(data)
                    val parsed = midsDto.mids.mapNotNull { (k, v) ->
                        v.toDoubleOrNull()?.let { k to it }
                    }.toMap()
                    if (parsed.isNotEmpty()) {
                        _midsUpdates.tryEmit(parsed)
                    }
                }
                "candle" -> {
                    val candleDto = json.decodeFromJsonElement<CandleDto>(data)
                    candleDto.toDomain()?.let { _candleUpdates.tryEmit(it) }
                }
                "error" -> {
                    logger?.warn("HyperliquidWS", "Erro do servidor WS: ${data.toString().take(160)}")
                }
                else -> Unit
            }
        }.onFailure { err ->
            logger?.warn("HyperliquidWS", "Mensagem WS inválida ignorada: ${err.message}")
        }
    }

    private fun scheduleReconnect(reason: String) {
        reconnectJob?.cancel()
        val delayMs = computeBackoffMs(reconnectAttempt)
        reconnectAttempt++
        _connectionState.value = ConnectionState.RECONNECTING
        logger?.info("HyperliquidWS", "Reconectando em ${delayMs}ms ($reason)")
        reconnectJob = scope.launch {
            delay(delayMs)
            if (shouldRun) openSocket()
        }
    }

    private fun sendSubscribeAllMids(ws: WebSocket) {
        val msg = buildJsonObject {
            put("method", "subscribe")
            put("subscription", buildJsonObject { put("type", "allMids") })
        }
        ws.send(msg.toString())
    }

    private fun sendSubscribeCandle(ws: WebSocket, coin: String, interval: String) {
        val msg = buildJsonObject {
            put("method", "subscribe")
            put(
                "subscription",
                buildJsonObject {
                    put("type", "candle")
                    put("coin", coin)
                    put("interval", interval)
                }
            )
        }
        ws.send(msg.toString())
    }

    private fun sendUnsubscribeCandle(ws: WebSocket, coin: String, interval: String) {
        val msg = buildJsonObject {
            put("method", "unsubscribe")
            put(
                "subscription",
                buildJsonObject {
                    put("type", "candle")
                    put("coin", coin)
                    put("interval", interval)
                }
            )
        }
        ws.send(msg.toString())
    }

    companion object {
        fun computeBackoffMs(attempt: Int, baseMs: Long = 1_000L, maxMs: Long = 30_000L): Long {
            val exp = 2.0.pow(attempt.coerceIn(0, 6)).toLong()
            return min(baseMs * exp, maxMs)
        }
    }
}
