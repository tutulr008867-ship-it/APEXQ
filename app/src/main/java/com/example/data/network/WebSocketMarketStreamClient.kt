package com.example.data.network

import android.util.Log
import com.example.BuildConfig
import com.example.domain.model.AssetClass
import com.example.domain.model.FeedStatus
import com.example.domain.model.MarketTick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "WsMarketStream"

enum class WsConnectionState(val label: String) {
    DISCONNECTED("DISCONNECTED"),
    CONNECTING("CONNECTING"),
    CONNECTED("LIVE STREAMING"),
    RECONNECTING("RECONNECTING"),
    ERROR("FEED ERROR")
}

class WebSocketMarketStreamClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build(),
    private val scope: CoroutineScope
) {
    private val _ticks = MutableStateFlow<Map<String, MarketTick>>(emptyMap())
    val ticks: StateFlow<Map<String, MarketTick>> = _ticks.asStateFlow()

    private val _coinbaseState = MutableStateFlow(WsConnectionState.DISCONNECTED)
    val coinbaseState: StateFlow<WsConnectionState> = _coinbaseState.asStateFlow()

    private val _finnhubState = MutableStateFlow(WsConnectionState.DISCONNECTED)
    val finnhubState: StateFlow<WsConnectionState> = _finnhubState.asStateFlow()

    private val _lastLatencyMicros = MutableStateFlow(0L)
    val lastLatencyMicros: StateFlow<Long> = _lastLatencyMicros.asStateFlow()

    private val _messagesPerSecond = MutableStateFlow(0)
    val messagesPerSecond: StateFlow<Int> = _messagesPerSecond.asStateFlow()

    private var coinbaseWs: WebSocket? = null
    private var finnhubWs: WebSocket? = null
    private var coinbaseReconnectJob: Job? = null
    private var finnhubReconnectJob: Job? = null
    private var rateCounterJob: Job? = null

    @Volatile
    private var msgCounter = 0

    @Volatile
    private var activeCryptoSymbols: List<String> = emptyList()

    @Volatile
    private var activeEquitySymbols: List<String> = emptyList()

    fun startStreams(cryptoSymbols: List<String>, equitySymbols: List<String>) {
        activeCryptoSymbols = cryptoSymbols.distinct().take(100)
        activeEquitySymbols = equitySymbols.distinct().take(50)
        startRateCounter()
        connectCoinbase()
        connectFinnhubIfConfigured()
    }

    fun updateSubscriptions(cryptoSymbols: List<String>, equitySymbols: List<String>) {
        val newCrypto = cryptoSymbols.distinct().take(100)
        val newEquities = equitySymbols.distinct().take(50)
        if (newCrypto != activeCryptoSymbols) {
            activeCryptoSymbols = newCrypto
            coinbaseWs?.let { sendCoinbaseSubscribe(it, newCrypto) }
        }
        if (newEquities != activeEquitySymbols) {
            activeEquitySymbols = newEquities
            finnhubWs?.let { sendFinnhubSubscribe(it, newEquities) }
        }
    }

    fun injectRestSnapshotTicks(snapshots: List<MarketTick>) {
        if (snapshots.isEmpty()) return
        _ticks.update { current ->
            val mutable = current.toMutableMap()
            snapshots.forEach { tick ->
                val existing = mutable[tick.symbol]
                // Never overwrite a newer live WS tick with a delayed REST snapshot
                if (existing == null || existing.feedStatus != FeedStatus.LIVE_WS || tick.feedStatus == FeedStatus.LIVE_WS) {
                    mutable[tick.symbol] = tick
                }
            }
            mutable
        }
    }

    private fun startRateCounter() {
        rateCounterJob?.cancel()
        rateCounterJob = scope.launch(Dispatchers.Default) {
            while (true) {
                delay(1000L)
                val count = msgCounter
                msgCounter = 0
                _messagesPerSecond.value = count
            }
        }
    }

    private fun connectCoinbase() {
        if (activeCryptoSymbols.isEmpty()) return
        coinbaseWs?.close(1000, "Reconnect")
        _coinbaseState.value = WsConnectionState.CONNECTING
        val request = Request.Builder()
            .url("wss://ws-feed.exchange.coinbase.com")
            .build()

        coinbaseWs = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _coinbaseState.value = WsConnectionState.CONNECTED
                sendCoinbaseSubscribe(webSocket, activeCryptoSymbols)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val startNs = System.nanoTime()
                try {
                    val json = JSONObject(text)
                    if (json.optString("type") == "ticker") {
                        val symbol = json.optString("product_id")
                        val price = json.optString("price").toDoubleOrNull() ?: return
                        val bid = json.optString("best_bid").toDoubleOrNull() ?: price
                        val ask = json.optString("best_ask").toDoubleOrNull() ?: price
                        val open24h = json.optString("open_24h").toDoubleOrNull() ?: price
                        val high24h = json.optString("high_24h").toDoubleOrNull() ?: price
                        val low24h = json.optString("low_24h").toDoubleOrNull() ?: price
                        val vol24h = json.optString("volume_24h").toDoubleOrNull() ?: 0.0
                        val change24h = price - open24h
                        val changePct = if (open24h > 0.0) (change24h / open24h) * 100.0 else 0.0
                        val latencyMicros = ((System.nanoTime() - startNs) / 1_000L).coerceAtLeast(1L)

                        val tick = MarketTick(
                            symbol = symbol,
                            assetClass = AssetClass.CRYPTO,
                            price = price,
                            bid = bid,
                            ask = ask,
                            volume24h = vol24h,
                            change24h = change24h,
                            changePercent24h = changePct,
                            high24h = high24h,
                            low24h = low24h,
                            feedStatus = FeedStatus.LIVE_WS,
                            sourceName = "Coinbase Exchange WS",
                            timestampMs = System.currentTimeMillis(),
                            ingestLatencyMicros = latencyMicros
                        )
                        msgCounter++
                        _lastLatencyMicros.value = latencyMicros
                        _ticks.update { it + (symbol to tick) }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Coinbase WS parse warning: ${e.message}")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "Coinbase WS failure: ${t.message}")
                _coinbaseState.value = WsConnectionState.RECONNECTING
                scheduleCoinbaseReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (code != 1000) {
                    _coinbaseState.value = WsConnectionState.RECONNECTING
                    scheduleCoinbaseReconnect()
                } else {
                    _coinbaseState.value = WsConnectionState.DISCONNECTED
                }
            }
        })
    }

    private fun sendCoinbaseSubscribe(ws: WebSocket, symbols: List<String>) {
        if (symbols.isEmpty()) return
        val payload = JSONObject().apply {
            put("type", "subscribe")
            put("product_ids", JSONArray(symbols))
            put("channels", JSONArray(listOf("ticker")))
        }
        ws.send(payload.toString())
    }

    private fun scheduleCoinbaseReconnect() {
        coinbaseReconnectJob?.cancel()
        coinbaseReconnectJob = scope.launch(Dispatchers.IO) {
            delay(3_000L)
            connectCoinbase()
        }
    }

    private fun connectFinnhubIfConfigured() {
        val key = BuildConfig.FINNHUB_API_KEY
        if (key.isBlank() || key.startsWith("CONFIGURE_")) {
            _finnhubState.value = WsConnectionState.DISCONNECTED
            return
        }
        finnhubWs?.close(1000, "Reconnect")
        _finnhubState.value = WsConnectionState.CONNECTING
        val request = Request.Builder()
            .url("wss://ws.finnhub.io?token=$key")
            .build()

        finnhubWs = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _finnhubState.value = WsConnectionState.CONNECTED
                sendFinnhubSubscribe(webSocket, activeEquitySymbols)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val startNs = System.nanoTime()
                try {
                    val json = JSONObject(text)
                    if (json.optString("type") == "trade") {
                        val arr = json.optJSONArray("data") ?: return
                        val updates = mutableMapOf<String, MarketTick>()
                        for (i in 0 until arr.length()) {
                            val item = arr.getJSONObject(i)
                            val sym = item.optString("s")
                            val price = item.optDouble("p", Double.NaN)
                            val vol = item.optDouble("v", 0.0)
                            if (sym.isNotBlank() && !price.isNaN()) {
                                val prev = _ticks.value[sym]
                                val baseOpen = prev?.let { it.price - it.change24h } ?: price
                                val chg = price - baseOpen
                                val chgPct = if (baseOpen > 0) (chg / baseOpen) * 100.0 else 0.0
                                val latencyMicros = ((System.nanoTime() - startNs) / 1_000L).coerceAtLeast(1L)
                                updates[sym] = MarketTick(
                                    symbol = sym,
                                    assetClass = prev?.assetClass ?: AssetClass.STOCK,
                                    price = price,
                                    bid = price,
                                    ask = price,
                                    volume24h = (prev?.volume24h ?: 0.0) + vol,
                                    change24h = chg,
                                    changePercent24h = chgPct,
                                    high24h = maxOf(prev?.high24h ?: price, price),
                                    low24h = minOf(prev?.low24h ?: price, price),
                                    feedStatus = FeedStatus.LIVE_WS,
                                    sourceName = "Finnhub WS",
                                    timestampMs = System.currentTimeMillis(),
                                    ingestLatencyMicros = latencyMicros
                                )
                                msgCounter++
                                _lastLatencyMicros.value = latencyMicros
                            }
                        }
                        if (updates.isNotEmpty()) {
                            _ticks.update { it + updates }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Finnhub WS parse error: ${e.message}")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                _finnhubState.value = WsConnectionState.RECONNECTING
                finnhubReconnectJob?.cancel()
                finnhubReconnectJob = scope.launch(Dispatchers.IO) {
                    delay(5_000L)
                    connectFinnhubIfConfigured()
                }
            }
        })
    }

    private fun sendFinnhubSubscribe(ws: WebSocket, symbols: List<String>) {
        symbols.forEach { sym ->
            val msg = JSONObject().put("type", "subscribe").put("symbol", sym)
            ws.send(msg.toString())
        }
    }

    fun closeAll() {
        coinbaseReconnectJob?.cancel()
        finnhubReconnectJob?.cancel()
        rateCounterJob?.cancel()
        coinbaseWs?.close(1000, "Shutdown")
        finnhubWs?.close(1000, "Shutdown")
        _coinbaseState.value = WsConnectionState.DISCONNECTED
        _finnhubState.value = WsConnectionState.DISCONNECTED
    }
}
