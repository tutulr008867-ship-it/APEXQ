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
import okio.ByteString.Companion.decodeBase64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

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

    private val _yahooState = MutableStateFlow(WsConnectionState.DISCONNECTED)
    val yahooState: StateFlow<WsConnectionState> = _yahooState.asStateFlow()

    private val _lastLatencyMicros = MutableStateFlow(0L)
    val lastLatencyMicros: StateFlow<Long> = _lastLatencyMicros.asStateFlow()

    private val _messagesPerSecond = MutableStateFlow(0)
    val messagesPerSecond: StateFlow<Int> = _messagesPerSecond.asStateFlow()

    private var coinbaseWs: WebSocket? = null
    private var finnhubWs: WebSocket? = null
    private var yahooWs: WebSocket? = null
    private var coinbaseReconnectJob: Job? = null
    private var finnhubReconnectJob: Job? = null
    private var yahooReconnectJob: Job? = null
    private var rateCounterJob: Job? = null
    private var flushJob: Job? = null

    private val pendingWsTicks = ConcurrentHashMap<String, MarketTick>()
    private val symbolAssetMap = ConcurrentHashMap<String, AssetClass>()
    private val latestLatencyMicrosAtomic = AtomicLong(0L)

    @Volatile
    private var msgCounter = 0

    @Volatile
    private var activeCryptoSymbols: List<String> = emptyList()

    @Volatile
    private var activeEquitySymbols: List<String> = emptyList()

    @Volatile
    private var activeYahooSymbols: List<String> = emptyList()

    fun startStreams(
        coinbaseSymbols: List<Pair<String, AssetClass>>,
        equitySymbols: List<String>,
        yahooSymbols: List<Pair<String, AssetClass>> = emptyList()
    ) {
        coinbaseSymbols.forEach { (sym, ac) -> symbolAssetMap[sym] = ac }
        yahooSymbols.forEach { (sym, ac) -> symbolAssetMap[sym] = ac }
        activeCryptoSymbols = coinbaseSymbols.map { it.first }.distinct().take(100)
        activeEquitySymbols = equitySymbols.distinct().take(50)
        activeYahooSymbols = yahooSymbols.map { it.first }.distinct().take(80)
        startRateCounter()
        startTickFlushLoop()
        connectCoinbase()
        connectFinnhubIfConfigured()
        connectYahooStreamer()
    }

    fun updateSubscriptions(
        coinbaseSymbols: List<Pair<String, AssetClass>>,
        equitySymbols: List<String>,
        yahooSymbols: List<Pair<String, AssetClass>> = emptyList()
    ) {
        coinbaseSymbols.forEach { (sym, ac) -> symbolAssetMap[sym] = ac }
        yahooSymbols.forEach { (sym, ac) -> symbolAssetMap[sym] = ac }
        val newCrypto = coinbaseSymbols.map { it.first }.distinct().take(100)
        val newEquities = equitySymbols.distinct().take(50)
        val newYahoo = yahooSymbols.map { it.first }.distinct().take(80)
        if (newCrypto != activeCryptoSymbols) {
            activeCryptoSymbols = newCrypto
            coinbaseWs?.let { sendCoinbaseSubscribe(it, newCrypto) }
        }
        if (newEquities != activeEquitySymbols) {
            activeEquitySymbols = newEquities
            finnhubWs?.let { sendFinnhubSubscribe(it, newEquities) }
        }
        if (newYahoo.isNotEmpty() && newYahoo != activeYahooSymbols) {
            activeYahooSymbols = newYahoo
            yahooWs?.let { sendYahooSubscribe(it, newYahoo) }
        }
    }

    fun injectRestSnapshotTicks(snapshots: List<MarketTick>) {
        if (snapshots.isEmpty()) return
        val now = System.currentTimeMillis()
        _ticks.update { current ->
            val mutable = current.toMutableMap()
            var changed = false
            snapshots.forEach { tick ->
                val existing = mutable[tick.symbol]
                val wsIsFresh = existing != null &&
                    existing.feedStatus == FeedStatus.LIVE_WS &&
                    (now - existing.timestampMs) < 1_500L
                if (!wsIsFresh || tick.feedStatus == FeedStatus.LIVE_WS) {
                    val mergedTick = if (tick.change24h == 0.0 && tick.changePercent24h == 0.0 && existing != null && existing.price > 0.0) {
                        val baseline = existing.price - existing.change24h
                        val chg = if (baseline > 0.0) tick.price - baseline else existing.change24h
                        val pct = if (baseline > 0.0) (chg / baseline) * 100.0 else existing.changePercent24h
                        tick.copy(
                            change24h = chg,
                            changePercent24h = pct,
                            high24h = maxOf(existing.high24h, tick.price),
                            low24h = minOf(existing.low24h.takeIf { it > 0.0 } ?: tick.price, tick.price),
                            volume24h = if (tick.volume24h > 0.0) tick.volume24h else existing.volume24h
                        )
                    } else {
                        tick
                    }
                    if (existing?.price != mergedTick.price ||
                        existing.bid != mergedTick.bid ||
                        existing.ask != mergedTick.ask ||
                        existing.changePercent24h != mergedTick.changePercent24h ||
                        existing.feedStatus != mergedTick.feedStatus
                    ) {
                        mutable[mergedTick.symbol] = mergedTick
                        changed = true
                    }
                }
            }
            if (changed) mutable else current
        }
    }

    private fun startTickFlushLoop() {
        flushJob?.cancel()
        flushJob = scope.launch(Dispatchers.Default) {
            while (true) {
                delay(250L)
                if (pendingWsTicks.isNotEmpty()) {
                    val drained = HashMap<String, MarketTick>(pendingWsTicks.size)
                    val iterator = pendingWsTicks.entries.iterator()
                    while (iterator.hasNext()) {
                        val entry = iterator.next()
                        drained[entry.key] = entry.value
                        iterator.remove()
                    }
                    if (drained.isNotEmpty()) {
                        _ticks.update { current -> current + drained }
                    }
                }
                val lat = latestLatencyMicrosAtomic.get()
                if (lat > 0L && _lastLatencyMicros.value != lat) {
                    _lastLatencyMicros.value = lat
                }
            }
        }
    }

    private fun startRateCounter() {
        rateCounterJob?.cancel()
        rateCounterJob = scope.launch(Dispatchers.Default) {
            while (true) {
                delay(1000L)
                val count = msgCounter
                msgCounter = 0
                if (_messagesPerSecond.value != count) {
                    _messagesPerSecond.value = count
                }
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

                        val resolvedAsset = symbolAssetMap[symbol] ?: when (symbol) {
                            "PAXG-USD" -> AssetClass.METALS
                            "EURC-USDC", "EURC-USD" -> AssetClass.FOREX
                            else -> AssetClass.CRYPTO
                        }
                        val tick = MarketTick(
                            symbol = symbol,
                            assetClass = resolvedAsset,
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
                        latestLatencyMicrosAtomic.set(latencyMicros)
                        pendingWsTicks[symbol] = tick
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
                                latestLatencyMicrosAtomic.set(latencyMicros)
                            }
                        }
                        if (updates.isNotEmpty()) {
                            pendingWsTicks.putAll(updates)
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

    private fun connectYahooStreamer() {
        if (activeYahooSymbols.isEmpty()) return
        yahooWs?.close(1000, "Reconnect")
        _yahooState.value = WsConnectionState.CONNECTING
        val request = Request.Builder()
            .url("wss://streamer.finance.yahoo.com")
            .header("Origin", "https://finance.yahoo.com")
            .header("User-Agent", "Mozilla/5.0 ApexQuant/1.0")
            .build()

        yahooWs = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _yahooState.value = WsConnectionState.CONNECTED
                sendYahooSubscribe(webSocket, activeYahooSymbols)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val startNs = System.nanoTime()
                try {
                    val tick = decodeYahooPricingPayload(text, startNs, symbolAssetMap, _ticks.value, pendingWsTicks) ?: return
                    msgCounter++
                    latestLatencyMicrosAtomic.set(tick.ingestLatencyMicros)
                    pendingWsTicks[tick.symbol] = tick
                } catch (e: Exception) {
                    Log.w(TAG, "Yahoo WS parse warning: ${e.message}")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "Yahoo WS failure: ${t.message}")
                _yahooState.value = WsConnectionState.RECONNECTING
                scheduleYahooReconnect()
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (code != 1000) {
                    _yahooState.value = WsConnectionState.RECONNECTING
                    scheduleYahooReconnect()
                } else {
                    _yahooState.value = WsConnectionState.DISCONNECTED
                }
            }
        })
    }

    private fun sendYahooSubscribe(ws: WebSocket, symbols: List<String>) {
        if (symbols.isEmpty()) return
        val payload = JSONObject().put("subscribe", JSONArray(symbols))
        ws.send(payload.toString())
    }

    private fun scheduleYahooReconnect() {
        yahooReconnectJob?.cancel()
        yahooReconnectJob = scope.launch(Dispatchers.IO) {
            delay(3_000L)
            connectYahooStreamer()
        }
    }

    fun closeAll() {
        coinbaseReconnectJob?.cancel()
        finnhubReconnectJob?.cancel()
        yahooReconnectJob?.cancel()
        rateCounterJob?.cancel()
        flushJob?.cancel()
        pendingWsTicks.clear()
        coinbaseWs?.close(1000, "Shutdown")
        finnhubWs?.close(1000, "Shutdown")
        yahooWs?.close(1000, "Shutdown")
        _coinbaseState.value = WsConnectionState.DISCONNECTED
        _finnhubState.value = WsConnectionState.DISCONNECTED
        _yahooState.value = WsConnectionState.DISCONNECTED
    }

    companion object {
        internal fun decodeYahooPricingPayload(
            base64Payload: String,
            startNs: Long = System.nanoTime(),
            symbolAssetMap: Map<String, AssetClass> = emptyMap(),
            currentTicks: Map<String, MarketTick> = emptyMap(),
            pendingTicks: Map<String, MarketTick> = emptyMap()
        ): MarketTick? {
            val bytes = base64Payload.decodeBase64()?.toByteArray() ?: return null
            var idx = 0
            var symbol = ""
            var price = Double.NaN
            var changePct = Double.NaN
            var changeAbs = Double.NaN
            var dayHigh = Double.NaN
            var dayLow = Double.NaN
            var prevClose = Double.NaN
            var bid = Double.NaN
            var ask = Double.NaN
            var dayVol = 0.0

            fun readVarint(): Long {
                var res = 0L
                var shift = 0
                while (idx < bytes.size) {
                    val b = bytes[idx++].toInt() and 0xFF
                    res = res or ((b.toLong() and 0x7FL) shl shift)
                    if ((b and 0x80) == 0) return res
                    shift += 7
                    if (shift >= 64) break
                }
                return res
            }

            fun readFloatLe(): Double {
                if (idx + 4 > bytes.size) {
                    idx = bytes.size
                    return Double.NaN
                }
                val f = ByteBuffer.wrap(bytes, idx, 4).order(ByteOrder.LITTLE_ENDIAN).float
                idx += 4
                return f.toDouble()
            }

            while (idx < bytes.size) {
                val tag = readVarint()
                val fieldNum = (tag ushr 3).toInt()
                val wireType = (tag and 7L).toInt()
                when (wireType) {
                    0 -> {
                        val raw = readVarint()
                        val signed = (raw ushr 1) xor -(raw and 1L)
                        if (fieldNum == 9) dayVol = signed.toDouble().coerceAtLeast(0.0)
                    }
                    1 -> idx = (idx + 8).coerceAtMost(bytes.size)
                    2 -> {
                        val len = readVarint().toInt().coerceAtLeast(0)
                        val end = (idx + len).coerceAtMost(bytes.size)
                        if (fieldNum == 1) {
                            symbol = String(bytes, idx, end - idx, Charsets.UTF_8)
                        }
                        idx = end
                    }
                    5 -> {
                        val v = readFloatLe()
                        when (fieldNum) {
                            2 -> price = v
                            8 -> changePct = v
                            10 -> dayHigh = v
                            11 -> dayLow = v
                            12 -> changeAbs = v
                            15 -> prevClose = v
                            23 -> bid = v
                            25 -> ask = v
                        }
                    }
                    else -> break
                }
            }

            if (symbol.isBlank() || price.isNaN() || price <= 0.0) return null
            val prev = currentTicks[symbol] ?: pendingTicks[symbol]
            val finalPrevClose = when {
                !prevClose.isNaN() && prevClose > 0.0 -> prevClose
                prev != null && prev.price > 0.0 -> prev.price - prev.change24h
                !changeAbs.isNaN() -> price - changeAbs
                else -> price
            }
            val finalChg = if (!changeAbs.isNaN()) changeAbs else price - finalPrevClose
            val finalPct = if (!changePct.isNaN()) changePct else if (finalPrevClose > 0.0) (finalChg / finalPrevClose) * 100.0 else 0.0
            val assetClass = symbolAssetMap[symbol] ?: prev?.assetClass ?: when {
                symbol.endsWith("=X") -> AssetClass.FOREX
                symbol in setOf("CL=F", "BZ=F", "NG=F", "RB=F", "HO=F") -> AssetClass.ENERGY
                symbol in setOf("GC=F", "SI=F", "HG=F", "PL=F", "PA=F") -> AssetClass.METALS
                symbol.endsWith("=F") -> AssetClass.FUTURES
                symbol.endsWith("-USD") -> AssetClass.CRYPTO
                else -> AssetClass.STOCK
            }
            val latencyMicros = ((System.nanoTime() - startNs) / 1_000L).coerceAtLeast(1L)

            return MarketTick(
                symbol = symbol,
                assetClass = assetClass,
                price = price,
                bid = if (!bid.isNaN() && bid > 0.0) bid else (prev?.bid ?: price),
                ask = if (!ask.isNaN() && ask > 0.0) ask else (prev?.ask ?: price),
                volume24h = if (dayVol > 0.0) dayVol else (prev?.volume24h ?: 0.0),
                change24h = finalChg,
                changePercent24h = finalPct,
                high24h = if (!dayHigh.isNaN() && dayHigh > 0.0) dayHigh else maxOf(prev?.high24h ?: price, price),
                low24h = if (!dayLow.isNaN() && dayLow > 0.0) dayLow else minOf(prev?.low24h ?: price, price),
                feedStatus = FeedStatus.LIVE_WS,
                sourceName = "Yahoo Finance Live WS",
                timestampMs = System.currentTimeMillis(),
                ingestLatencyMicros = latencyMicros
            )
        }
    }
}
