package com.example.data.network

import android.util.Log
import android.util.Xml
import com.example.BuildConfig
import com.example.domain.model.AssetClass
import com.example.domain.model.Candle
import com.example.domain.model.EconomicEvent
import com.example.domain.model.FeedStatus
import com.example.domain.model.MarketDepth
import com.example.domain.model.MarketImpact
import com.example.domain.model.MarketTick
import com.example.domain.model.NewsIntelItem
import com.example.domain.model.NewsSentiment
import com.example.domain.model.OrderBookLevel
import com.example.domain.model.Timeframe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val TAG = "MarketRestDataSource"

private data class CachedCoinbaseStats(
    val open24h: Double,
    val high24h: Double,
    val low24h: Double,
    val fetchedAtMs: Long
)

data class CandleFetchResult(
    val candles: List<Candle>,
    val feedStatus: FeedStatus,
    val sourceName: String,
    val note: String? = null,
    val regularMarketPrice: Double? = null,
    val previousClose: Double? = null
)

class MarketRestDataSource(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    private val statsCache = ConcurrentHashMap<String, CachedCoinbaseStats>()
    fun hasFinnhubKey(): Boolean {
        val key = BuildConfig.FINNHUB_API_KEY
        return key.isNotBlank() && !key.startsWith("CONFIGURE_")
    }

    private fun coinbaseExchangeProductId(symbol: String): String? {
        val s = symbol.uppercase()
        return when {
            s == "PAXG-USD" || s == "EURC-USDC" || s == "EURC-USD" -> s
            s.contains("-") && s !in setOf("XAU-USD", "XAG-USD", "XPT-USD", "XPD-USD", "BRK-B") -> s
            else -> null
        }
    }

    private fun coinbaseSpotPair(symbol: String): String? {
        val s = symbol.uppercase()
        return when (s) {
            "XAU-USD", "XAG-USD", "XPT-USD", "XPD-USD" -> s
            "EURUSD=X" -> "EUR-USD"
            "GBPUSD=X" -> "GBP-USD"
            "USDJPY=X" -> "USD-JPY"
            "AUDUSD=X" -> "AUD-USD"
            "USDCAD=X" -> "USD-CAD"
            "USDCHF=X" -> "USD-CHF"
            "EURGBP=X" -> "EUR-GBP"
            else -> if (s.contains("-") && s != "BRK-B") s else null
        }
    }

    private fun swissquotePair(symbol: String): Pair<String, String>? {
        return when (symbol.uppercase()) {
            "XAU-USD" -> "XAU" to "USD"
            "XAG-USD" -> "XAG" to "USD"
            "XPT-USD" -> "XPT" to "USD"
            "XPD-USD" -> "XPD" to "USD"
            "EURUSD=X" -> "EUR" to "USD"
            "GBPUSD=X" -> "GBP" to "USD"
            "USDJPY=X" -> "USD" to "JPY"
            "AUDUSD=X" -> "AUD" to "USD"
            "USDCAD=X" -> "USD" to "CAD"
            "USDCHF=X" -> "USD" to "CHF"
            "EURGBP=X" -> "EUR" to "GBP"
            else -> null
        }
    }

    private fun isSpotMetalSymbol(symbol: String): Boolean =
        symbol.uppercase() in setOf("XAU-USD", "XAG-USD", "XPT-USD", "XPD-USD")

    suspend fun fetchCandles(
        symbol: String,
        assetClass: AssetClass,
        timeframe: Timeframe
    ): CandleFetchResult = withContext(Dispatchers.IO) {
        val upper = symbol.uppercase()
        if (isSpotMetalSymbol(upper)) {
            return@withContext fetchBasisAlignedSpotMetalCandles(upper, assetClass, timeframe)
        }
        val cbProduct = coinbaseExchangeProductId(symbol)
        if (cbProduct != null) {
            val cbResult = fetchCoinbaseCandles(cbProduct, timeframe, displaySymbol = symbol)
            if (cbResult != null && cbResult.candles.isNotEmpty()) {
                return@withContext cbResult
            }
        }
        val yahooResult = fetchYahooCandles(symbol, timeframe, displaySymbol = symbol)
        if (yahooResult != null && yahooResult.candles.isNotEmpty()) {
            val comexCarryNote = if (upper in setOf("GC=F", "SI=F", "PL=F", "PA=F")) {
                val baseSpot = when (upper) {
                    "GC=F" -> "XAU-USD"
                    "SI=F" -> "XAG-USD"
                    "PL=F" -> "XPT-USD"
                    else -> "XPD-USD"
                }
                val suffix = "COMEX/NYMEX Futures (includes futures carry). Select $baseSpot for Interbank Spot."
                listOfNotNull(yahooResult.note, suffix).joinToString(" • ")
            } else {
                yahooResult.note
            }
            return@withContext yahooResult.copy(note = comexCarryNote)
        }
        CandleFetchResult(
            candles = emptyList(),
            feedStatus = FeedStatus.UNAVAILABLE,
            sourceName = "Market Data Unavailable",
            note = "Unable to retrieve OHLCV bars for $symbol. Check network connectivity."
        )
    }

    private suspend fun fetchBasisAlignedSpotMetalCandles(
        symbol: String,
        assetClass: AssetClass,
        timeframe: Timeframe
    ): CandleFetchResult = coroutineScope {
        val spotDef = async(Dispatchers.IO) { fetchRealtimeQuote(symbol, assetClass) }
        val rawResult = when (symbol) {
            "XAU-USD" -> fetchYahooCandles("GC=F", timeframe, displaySymbol = symbol)
                ?.takeIf { it.candles.isNotEmpty() }
                ?: fetchCoinbaseCandles("PAXG-USD", timeframe, displaySymbol = symbol)
            "XAG-USD" -> fetchYahooCandles("SI=F", timeframe, displaySymbol = symbol)
            "XPT-USD" -> fetchYahooCandles("PL=F", timeframe, displaySymbol = symbol)
            "XPD-USD" -> fetchYahooCandles("PA=F", timeframe, displaySymbol = symbol)
            else -> null
        }
        val spotTick = spotDef.await()
        if (rawResult == null || rawResult.candles.isEmpty()) {
            return@coroutineScope CandleFetchResult(
                candles = emptyList(),
                feedStatus = FeedStatus.UNAVAILABLE,
                sourceName = "Market Data Unavailable",
                note = "Unable to retrieve OHLCV bars for $symbol. Check network connectivity."
            )
        }
        if (spotTick == null || spotTick.price <= 0.0) {
            return@coroutineScope rawResult
        }
        val basisShift = spotTick.price - rawResult.candles.last().close
        val shifted = rawResult.candles.mapIndexed { idx, c ->
            val o = (c.open + basisShift).coerceAtLeast(0.0001)
            val h = (c.high + basisShift).coerceAtLeast(0.0001)
            val l = (c.low + basisShift).coerceAtLeast(0.0001)
            val cl = (c.close + basisShift).coerceAtLeast(0.0001)
            if (idx == rawResult.candles.lastIndex) {
                Candle(
                    timestampMs = c.timestampMs,
                    open = o,
                    high = maxOf(h, spotTick.price),
                    low = minOf(l, spotTick.price),
                    close = spotTick.price,
                    volume = c.volume
                )
            } else {
                Candle(
                    timestampMs = c.timestampMs,
                    open = o,
                    high = h,
                    low = l,
                    close = cl,
                    volume = c.volume
                )
            }
        }
        CandleFetchResult(
            candles = shifted,
            feedStatus = spotTick.feedStatus,
            sourceName = "${spotTick.sourceName} + Aligned Bars",
            note = null,
            regularMarketPrice = spotTick.price,
            previousClose = rawResult.previousClose?.plus(basisShift)
        )
    }

    private fun fetchCoinbaseCandles(
        productId: String,
        timeframe: Timeframe,
        displaySymbol: String = productId
    ): CandleFetchResult? {
        return try {
            val nonce = System.currentTimeMillis()
            val url = "https://api.exchange.coinbase.com/products/${URLEncoder.encode(productId, "UTF-8")}/candles?granularity=${timeframe.coinbaseGranularitySec}&_=$nonce"
            val req = Request.Builder()
                .url(url)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("User-Agent", "ApexQuant/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val arr = JSONArray(body)
                val list = mutableListOf<Candle>()
                for (i in 0 until arr.length()) {
                    val bar = arr.getJSONArray(i)
                    // Coinbase format: [ time_sec, low, high, open, close, volume ]
                    if (bar.length() >= 6) {
                        list.add(
                            Candle(
                                timestampMs = bar.getLong(0) * 1000L,
                                low = bar.getDouble(1),
                                high = bar.getDouble(2),
                                open = bar.getDouble(3),
                                close = bar.getDouble(4),
                                volume = bar.getDouble(5)
                            )
                        )
                    }
                }
                val sorted = list.sortedBy { it.timestampMs }.takeLast(200)
                val isProxyGold = displaySymbol.equals("XAU-USD", ignoreCase = true)
                CandleFetchResult(
                    candles = sorted,
                    feedStatus = if (isProxyGold) FeedStatus.REST_POLL else FeedStatus.LIVE_WS,
                    sourceName = if (isProxyGold) "Coinbase Spot Gold (PAXG Bars)" else "Coinbase Exchange REST + WS",
                    regularMarketPrice = sorted.lastOrNull()?.close
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Coinbase candle fetch failed for $productId: ${e.message}")
            null
        }
    }

    private fun fetchYahooCandles(
        symbol: String,
        timeframe: Timeframe,
        displaySymbol: String = symbol
    ): CandleFetchResult? {
        return try {
            val encoded = URLEncoder.encode(symbol, "UTF-8")
            val nonce = System.currentTimeMillis()
            val url = "https://query2.finance.yahoo.com/v8/finance/chart/$encoded?interval=${timeframe.yahooInterval}&range=${timeframe.yahooRange}&includePrePost=true&_=$nonce"
            val req = Request.Builder()
                .url(url)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Cache-Control", "no-cache")
                .header("User-Agent", "Mozilla/5.0 ApexQuant/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val root = JSONObject(body)
                val chart = root.optJSONObject("chart") ?: return null
                val resultArr = chart.optJSONArray("result") ?: return null
                if (resultArr.length() == 0) return null
                val res = resultArr.getJSONObject(0)
                val meta = res.optJSONObject("meta")
                val fulldayPrice = meta?.optDouble("fulldayPrice", Double.NaN)
                    ?.takeIf { !it.isNaN() && it > 0.0 }
                val regPrice = fulldayPrice
                    ?: meta?.optDouble("regularMarketPrice", Double.NaN)
                        ?.takeIf { !it.isNaN() && it > 0.0 }
                val prevClose = meta?.optDouble("chartPreviousClose", Double.NaN)
                    ?.takeIf { !it.isNaN() && it > 0.0 }
                    ?: meta?.optDouble("previousClose", Double.NaN)
                        ?.takeIf { !it.isNaN() && it > 0.0 }
                val delayMinutes = meta?.optInt("exchangeDataDelayedBy", 0) ?: 0

                val timestamps = res.optJSONArray("timestamp") ?: return null
                val indicators = res.optJSONObject("indicators") ?: return null
                val quoteArr = indicators.optJSONArray("quote") ?: return null
                if (quoteArr.length() == 0) return null
                val quote = quoteArr.getJSONObject(0)
                val opens = quote.optJSONArray("open") ?: return null
                val highs = quote.optJSONArray("high") ?: return null
                val lows = quote.optJSONArray("low") ?: return null
                val closes = quote.optJSONArray("close") ?: return null
                val volumes = quote.optJSONArray("volume")

                val list = mutableListOf<Candle>()
                for (i in 0 until timestamps.length()) {
                    if (opens.isNull(i) || highs.isNull(i) || lows.isNull(i) || closes.isNull(i)) continue
                    list.add(
                        Candle(
                            timestampMs = timestamps.getLong(i) * 1000L,
                            open = opens.getDouble(i),
                            high = highs.getDouble(i),
                            low = lows.getDouble(i),
                            close = closes.getDouble(i),
                            volume = if (volumes != null && !volumes.isNull(i)) volumes.optDouble(i, 0.0) else 0.0
                        )
                    )
                }
                if (list.isNotEmpty() && regPrice != null) {
                    val last = list.last()
                    list[list.lastIndex] = last.copy(
                        close = regPrice,
                        high = maxOf(last.high, regPrice),
                        low = minOf(last.low, regPrice)
                    )
                }
                val isCrypto = displaySymbol.endsWith("-USD")
                val isLiveSpot = isCrypto || displaySymbol.endsWith("=X") || delayMinutes == 0
                CandleFetchResult(
                    candles = list.takeLast(200),
                    feedStatus = if (isLiveSpot) FeedStatus.REST_POLL else FeedStatus.DELAYED_15M,
                    sourceName = when {
                        isCrypto -> "Yahoo Historical + Coinbase Spot"
                        delayMinutes == 0 -> "Yahoo Live Market"
                        else -> "Yahoo (${delayMinutes}m Delay)"
                    },
                    note = if (isLiveSpot) null else "Exchange feed delayed by ${delayMinutes}m unless Finnhub key is configured.",
                    regularMarketPrice = regPrice ?: list.lastOrNull()?.close,
                    previousClose = prevClose
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Yahoo candle fetch failed for $symbol: ${e.message}")
            null
        }
    }

    suspend fun fetchOrderBookDepth(symbol: String, assetClass: AssetClass): MarketDepth? =
        withContext(Dispatchers.IO) {
            val bookSym = when {
                symbol.equals("XAU-USD", ignoreCase = true) -> "PAXG-USD"
                else -> coinbaseExchangeProductId(symbol)
            } ?: return@withContext null
            try {
                val url = "https://api.exchange.coinbase.com/products/${URLEncoder.encode(bookSym, "UTF-8")}/book?level=2"
                val req = Request.Builder()
                    .url(url)
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .header("User-Agent", "ApexQuant/1.0")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val body = resp.body?.string() ?: return@withContext null
                    val json = JSONObject(body)
                    val bidsArr = json.optJSONArray("bids") ?: JSONArray()
                    val asksArr = json.optJSONArray("asks") ?: JSONArray()
                    val bids = (0 until minOf(12, bidsArr.length())).mapNotNull { idx ->
                        val row = bidsArr.optJSONArray(idx) ?: return@mapNotNull null
                        val p = row.optString(0).toDoubleOrNull() ?: return@mapNotNull null
                        val s = row.optString(1).toDoubleOrNull() ?: return@mapNotNull null
                        OrderBookLevel(p, s)
                    }
                    val asks = (0 until minOf(12, asksArr.length())).mapNotNull { idx ->
                        val row = asksArr.optJSONArray(idx) ?: return@mapNotNull null
                        val p = row.optString(0).toDoubleOrNull() ?: return@mapNotNull null
                        val s = row.optString(1).toDoubleOrNull() ?: return@mapNotNull null
                        OrderBookLevel(p, s)
                    }
                    MarketDepth(symbol, bids, asks, System.currentTimeMillis())
                }
            } catch (e: Exception) {
                Log.w(TAG, "Orderbook fetch failed for $symbol: ${e.message}")
                null
            }
        }

    suspend fun fetchRealtimeQuote(symbol: String, assetClass: AssetClass): MarketTick? =
        withContext(Dispatchers.IO) {
            // 1. Swissquote Interbank Spot BBO (Live Bid/Ask for XAU-USD, XAG-USD, XPT-USD, XPD-USD & Major FX)
            swissquotePair(symbol)?.let { (base, quote) ->
                fetchSwissquoteQuote(base, quote, symbol, assetClass)?.let { return@withContext it }
            }
            // 2. Coinbase Exchange product ticker (Crypto, PAXG-USD Gold Token, EURC-USDC)
            coinbaseExchangeProductId(symbol)?.let { product ->
                fetchCoinbaseTickerQuote(product, symbol, assetClass)?.let { return@withContext it }
            }
            // 3. Gold-API fallback for Spot Metals (no query params allowed on this endpoint)
            if (isSpotMetalSymbol(symbol)) {
                fetchGoldApiQuote(symbol, assetClass)?.let { return@withContext it }
            }
            // 4. Coinbase v2 Live Spot fallback
            coinbaseSpotPair(symbol)?.let { pair ->
                fetchCoinbaseV2SpotQuote(pair, symbol, assetClass)?.let { return@withContext it }
            }
            // 5. Finnhub Equities/ETFs if key configured
            if (hasFinnhubKey() && (assetClass == AssetClass.STOCK || assetClass == AssetClass.ETF)) {
                fetchFinnhubQuote(symbol, assetClass)?.let { return@withContext it }
            }
            // 6. Yahoo real-time / intraday quote fallback
            fetchYahooRealtimeQuote(symbol, assetClass)
        }

    suspend fun fetchBatchRealtimeQuotes(
        items: List<Pair<String, AssetClass>>,
        concurrency: Int = 8
    ): List<MarketTick> = coroutineScope {
        val semaphore = Semaphore(concurrency)
        items.map { (symbol, assetClass) ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    fetchRealtimeQuote(symbol, assetClass)
                }
            }
        }.awaitAll().filterNotNull()
    }

    suspend fun fetchLatestTickFromRest(symbol: String, assetClass: AssetClass): MarketTick? =
        fetchRealtimeQuote(symbol, assetClass)

    private fun fetchSwissquoteQuote(
        base: String,
        quote: String,
        displaySymbol: String,
        assetClass: AssetClass
    ): MarketTick? {
        return try {
            val nonce = System.currentTimeMillis()
            val url = "https://forex-data-feed.swissquote.com/public-quotes/bboquotes/instrument/$base/$quote?_=$nonce"
            val req = Request.Builder()
                .url(url)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Cache-Control", "no-cache")
                .header("User-Agent", "ApexQuant/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                parseSwissquoteBboResponse(body, displaySymbol, assetClass, System.currentTimeMillis())
            }
        } catch (e: Exception) {
            Log.w(TAG, "Swissquote fetch failed for $base/$quote: ${e.message}")
            null
        }
    }

    private fun fetchGoldApiQuote(displaySymbol: String, assetClass: AssetClass): MarketTick? {
        return try {
            val metalCode = displaySymbol.substringBefore("-").uppercase()
            // Note: Gold-API returns HTTP 404 if query parameters are appended
            val req = Request.Builder()
                .url("https://api.gold-api.com/price/$metalCode")
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("User-Agent", "ApexQuant/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body?.string() ?: return null)
                val price = obj.optDouble("price", Double.NaN)
                if (price.isNaN() || price <= 0.0) return null
                MarketTick(
                    symbol = displaySymbol,
                    assetClass = assetClass,
                    price = price,
                    bid = price,
                    ask = price,
                    volume24h = 0.0,
                    change24h = 0.0,
                    changePercent24h = 0.0,
                    high24h = price,
                    low24h = price,
                    feedStatus = FeedStatus.REST_POLL,
                    sourceName = "Gold-API Spot",
                    timestampMs = System.currentTimeMillis(),
                    ingestLatencyMicros = 0L
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gold-API fetch failed for $displaySymbol: ${e.message}")
            null
        }
    }

    private fun fetchCoinbaseV2SpotQuote(
        pair: String,
        displaySymbol: String,
        assetClass: AssetClass
    ): MarketTick? {
        return try {
            val nonce = System.currentTimeMillis()
            val encoded = URLEncoder.encode(pair, "UTF-8")
            val spotReq = Request.Builder()
                .url("https://api.coinbase.com/v2/prices/$encoded/spot?_=$nonce")
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("User-Agent", "ApexQuant/1.0")
                .build()
            val buyReq = Request.Builder()
                .url("https://api.coinbase.com/v2/prices/$encoded/buy?_=$nonce")
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("User-Agent", "ApexQuant/1.0")
                .build()
            val sellReq = Request.Builder()
                .url("https://api.coinbase.com/v2/prices/$encoded/sell?_=$nonce")
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("User-Agent", "ApexQuant/1.0")
                .build()

            val spotPrice = client.newCall(spotReq).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val obj = JSONObject(resp.body?.string() ?: return null)
                obj.optJSONObject("data")?.optString("amount")?.toDoubleOrNull()
            } ?: return null
            if (spotPrice <= 0.0) return null

            val ask = runCatching {
                client.newCall(buyReq).execute().use { resp ->
                    if (!resp.isSuccessful) null
                    else JSONObject(resp.body?.string() ?: "").optJSONObject("data")?.optString("amount")?.toDoubleOrNull()
                }
            }.getOrNull() ?: spotPrice
            val bid = runCatching {
                client.newCall(sellReq).execute().use { resp ->
                    if (!resp.isSuccessful) null
                    else JSONObject(resp.body?.string() ?: "").optJSONObject("data")?.optString("amount")?.toDoubleOrNull()
                }
            }.getOrNull() ?: spotPrice

            MarketTick(
                symbol = displaySymbol,
                assetClass = assetClass,
                price = spotPrice,
                bid = minOf(bid, ask),
                ask = maxOf(bid, ask),
                volume24h = 0.0,
                change24h = 0.0,
                changePercent24h = 0.0,
                high24h = spotPrice,
                low24h = spotPrice,
                feedStatus = FeedStatus.REST_POLL,
                sourceName = "Coinbase Live Spot",
                timestampMs = System.currentTimeMillis(),
                ingestLatencyMicros = 0L
            )
        } catch (e: Exception) {
            Log.w(TAG, "Coinbase v2 spot failed for $pair: ${e.message}")
            null
        }
    }

    private fun fetchCoinbaseTickerQuote(
        productId: String,
        displaySymbol: String = productId,
        assetClass: AssetClass = AssetClass.CRYPTO
    ): MarketTick? {
        return try {
            val now = System.currentTimeMillis()
            val encoded = URLEncoder.encode(productId, "UTF-8")
            val tickerReq = Request.Builder()
                .url("https://api.exchange.coinbase.com/products/$encoded/ticker?_=$now")
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("User-Agent", "ApexQuant/1.0")
                .build()

            val tickerJson = client.newCall(tickerReq).execute().use { resp ->
                if (!resp.isSuccessful) return null
                JSONObject(resp.body?.string() ?: return null)
            }
            val price = tickerJson.optString("price").toDoubleOrNull() ?: return null
            val bid = tickerJson.optString("bid").toDoubleOrNull() ?: price
            val ask = tickerJson.optString("ask").toDoubleOrNull() ?: price
            val volume = tickerJson.optString("volume").toDoubleOrNull() ?: 0.0

            val cachedStats = statsCache[productId]?.takeIf { (now - it.fetchedAtMs) < 60_000L }
            val resolvedStats = cachedStats ?: runCatching {
                val statsReq = Request.Builder()
                    .url("https://api.exchange.coinbase.com/products/$encoded/stats?_=$now")
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .header("User-Agent", "ApexQuant/1.0")
                    .build()
                client.newCall(statsReq).execute().use { resp ->
                    if (!resp.isSuccessful) null
                    else {
                        val statsJson = JSONObject(resp.body?.string() ?: return@use null)
                        val o = statsJson.optString("open").toDoubleOrNull() ?: price
                        val h = statsJson.optString("high").toDoubleOrNull() ?: price
                        val l = statsJson.optString("low").toDoubleOrNull() ?: price
                        CachedCoinbaseStats(o, h, l, now).also { statsCache[productId] = it }
                    }
                }
            }.getOrNull()

            val open24h = resolvedStats?.open24h ?: price
            val high24h = maxOf(resolvedStats?.high24h ?: price, price)
            val low24h = minOf(resolvedStats?.low24h ?: price, price)
            val chg = price - open24h
            val chgPct = if (open24h > 0.0) (chg / open24h) * 100.0 else 0.0

            MarketTick(
                symbol = displaySymbol,
                assetClass = assetClass,
                price = price,
                bid = bid,
                ask = ask,
                volume24h = volume,
                change24h = chg,
                changePercent24h = chgPct,
                high24h = high24h,
                low24h = low24h,
                feedStatus = FeedStatus.REST_POLL,
                sourceName = "Coinbase Exchange Live",
                timestampMs = now,
                ingestLatencyMicros = 0L
            )
        } catch (e: Exception) {
            Log.w(TAG, "Coinbase ticker fetch failed for $productId: ${e.message}")
            null
        }
    }

    private fun fetchYahooRealtimeQuote(symbol: String, assetClass: AssetClass): MarketTick? {
        return try {
            val encoded = URLEncoder.encode(symbol, "UTF-8")
            val nonce = System.currentTimeMillis()
            val url = "https://query2.finance.yahoo.com/v8/finance/chart/$encoded?interval=1m&range=1d&includePrePost=true&_=$nonce"
            val req = Request.Builder()
                .url(url)
                .cacheControl(CacheControl.FORCE_NETWORK)
                .header("Cache-Control", "no-cache")
                .header("User-Agent", "Mozilla/5.0 ApexQuant/1.0")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                val root = JSONObject(body)
                val chart = root.optJSONObject("chart") ?: return null
                val resultArr = chart.optJSONArray("result") ?: return null
                if (resultArr.length() == 0) return null
                val res = resultArr.getJSONObject(0)
                val meta = res.optJSONObject("meta") ?: return null

                val fulldayPrice = meta.optDouble("fulldayPrice", Double.NaN)
                    .takeIf { !it.isNaN() && it > 0.0 }
                val regPrice = meta.optDouble("regularMarketPrice", Double.NaN)
                    .takeIf { !it.isNaN() && it > 0.0 }
                val closes = res.optJSONObject("indicators")
                    ?.optJSONArray("quote")
                    ?.optJSONObject(0)
                    ?.optJSONArray("close")
                var lastBarClose: Double? = null
                if (closes != null) {
                    for (i in closes.length() - 1 downTo 0) {
                        if (!closes.isNull(i)) {
                            lastBarClose = closes.optDouble(i)
                            break
                        }
                    }
                }
                val price = fulldayPrice ?: regPrice ?: lastBarClose ?: return null
                val prevClose = meta.optDouble("chartPreviousClose", Double.NaN)
                    .takeIf { !it.isNaN() && it > 0.0 }
                    ?: meta.optDouble("previousClose", Double.NaN)
                        .takeIf { !it.isNaN() && it > 0.0 }
                    ?: price
                val bid = meta.optDouble("bid", Double.NaN)
                    .takeIf { !it.isNaN() && it > 0.0 } ?: price
                val ask = meta.optDouble("ask", Double.NaN)
                    .takeIf { !it.isNaN() && it > 0.0 } ?: price
                val high24h = meta.optDouble("regularMarketDayHigh", Double.NaN)
                    .takeIf { !it.isNaN() && it > 0.0 } ?: price
                val low24h = meta.optDouble("regularMarketDayLow", Double.NaN)
                    .takeIf { !it.isNaN() && it > 0.0 } ?: price
                val vol24h = meta.optDouble("regularMarketVolume", 0.0)
                    .takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0
                val delayMinutes = meta.optInt("exchangeDataDelayedBy", 0)
                val chg = price - prevClose
                val chgPct = if (prevClose > 0.0) (chg / prevClose) * 100.0 else 0.0
                val isLiveSpot = assetClass == AssetClass.CRYPTO || assetClass == AssetClass.FOREX || delayMinutes == 0

                MarketTick(
                    symbol = symbol,
                    assetClass = assetClass,
                    price = price,
                    bid = bid,
                    ask = ask,
                    volume24h = vol24h,
                    change24h = chg,
                    changePercent24h = chgPct,
                    high24h = high24h,
                    low24h = low24h,
                    feedStatus = if (isLiveSpot) FeedStatus.REST_POLL else FeedStatus.DELAYED_15M,
                    sourceName = if (isLiveSpot) "Yahoo Live Quote" else "Yahoo (${delayMinutes}m Delay)",
                    timestampMs = System.currentTimeMillis(),
                    ingestLatencyMicros = 0L
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Yahoo quote fetch failed for $symbol: ${e.message}")
            null
        }
    }

    private fun fetchFinnhubQuote(symbol: String, assetClass: AssetClass): MarketTick? {
        return try {
            val encoded = URLEncoder.encode(symbol, "UTF-8")
            val url = "https://finnhub.io/api/v1/quote?symbol=$encoded&token=${BuildConfig.FINNHUB_API_KEY}"
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string() ?: return null)
                val price = json.optDouble("c", 0.0)
                if (price <= 0.0) return null
                val chg = json.optDouble("d", 0.0)
                val chgPct = json.optDouble("dp", 0.0)
                val high = json.optDouble("h", price).let { if (it > 0) it else price }
                val low = json.optDouble("l", price).let { if (it > 0) it else price }
                MarketTick(
                    symbol = symbol,
                    assetClass = assetClass,
                    price = price,
                    bid = price,
                    ask = price,
                    volume24h = 0.0,
                    change24h = chg,
                    changePercent24h = chgPct,
                    high24h = high,
                    low24h = low,
                    feedStatus = FeedStatus.REST_POLL,
                    sourceName = "Finnhub Quote REST",
                    timestampMs = System.currentTimeMillis(),
                    ingestLatencyMicros = 0L
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Finnhub quote fetch failed for $symbol: ${e.message}")
            null
        }
    }

    suspend fun fetchFinancialNews(): List<NewsIntelItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<NewsIntelItem>()
        if (hasFinnhubKey()) {
            items.addAll(fetchFinnhubNews())
        }
        if (items.isEmpty()) {
            items.addAll(
                fetchRssFeed(
                    url = "https://feeds.finance.yahoo.com/rss/2.0/headline?s=^GSPC,BTC-USD,NVDA,AAPL,TSLA&region=US&lang=en-US",
                    defaultSource = "Yahoo Finance RSS",
                    category = "Equities & Macro"
                )
            )
            items.addAll(
                fetchRssFeed(
                    url = "https://www.coindesk.com/arc/outboundfeeds/rss/",
                    defaultSource = "CoinDesk RSS",
                    category = "Crypto Markets"
                )
            )
            items.addAll(
                fetchRssFeed(
                    url = "https://www.federalreserve.gov/feeds/press_all.xml",
                    defaultSource = "Federal Reserve",
                    category = "Central Bank / FOMC"
                )
            )
        }
        items.sortedByDescending { it.publishedAtMs }.take(40)
    }

    private fun fetchFinnhubNews(): List<NewsIntelItem> {
        return try {
            val url = "https://finnhub.io/api/v1/news?category=general&token=${BuildConfig.FINNHUB_API_KEY}"
            val req = Request.Builder().url(url).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val arr = JSONArray(resp.body?.string() ?: return emptyList())
                (0 until minOf(25, arr.length())).map { i ->
                    val obj = arr.getJSONObject(i)
                    val headline = obj.optString("headline")
                    val summary = obj.optString("summary")
                    val sentiment = classifySentiment("$headline $summary")
                    NewsIntelItem(
                        id = obj.optLong("id", i.toLong()).toString(),
                        title = headline,
                        source = obj.optString("source", "Finnhub Wire"),
                        publishedAtMs = obj.optLong("datetime", 0L) * 1000L,
                        summary = summary,
                        symbols = extractRelatedSymbols("$headline $summary ${obj.optString("related")}"),
                        sentiment = sentiment,
                        impact = classifyImpact("$headline $summary"),
                        category = obj.optString("category", "Market Wire"),
                        url = obj.optString("url")
                    )
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Finnhub news error: ${e.message}")
            emptyList()
        }
    }

    private fun fetchRssFeed(url: String, defaultSource: String, category: String): List<NewsIntelItem> {
        return try {
            val req = Request.Builder().url(url).header("User-Agent", "ApexQuant/1.0").build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val xml = resp.body?.string() ?: return emptyList()
                parseRssItems(xml, defaultSource, category)
            }
        } catch (e: Exception) {
            Log.w(TAG, "RSS fetch failed ($defaultSource): ${e.message}")
            emptyList()
        }
    }

    private fun parseRssItems(xml: String, defaultSource: String, category: String): List<NewsIntelItem> {
        val result = mutableListOf<NewsIntelItem>()
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        var eventType = parser.eventType
        var insideItem = false
        var title = ""
        var link = ""
        var desc = ""
        var pubDate = ""
        val rfcDate = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US)

        while (eventType != XmlPullParser.END_DOCUMENT && result.size < 15) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name.lowercase()) {
                        "item", "entry" -> {
                            insideItem = true
                            title = ""; link = ""; desc = ""; pubDate = ""
                        }
                        "title" -> if (insideItem) title = safeNextText(parser)
                        "link" -> if (insideItem) {
                            val href = parser.getAttributeValue(null, "href")
                            link = if (!href.isNullOrBlank()) href else safeNextText(parser)
                        }
                        "description", "summary" -> if (insideItem) desc = safeNextText(parser)
                        "pubdate", "updated", "published" -> if (insideItem) pubDate = safeNextText(parser)
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.lowercase() in setOf("item", "entry") && insideItem) {
                        insideItem = false
                        if (title.isNotBlank()) {
                            val ts = try {
                                rfcDate.parse(pubDate)?.time ?: System.currentTimeMillis()
                            } catch (_: Exception) {
                                System.currentTimeMillis()
                            }
                            val cleanSummary = desc.replace(Regex("<[^>]*>"), "").trim().take(240)
                            val combined = "$title $cleanSummary"
                            result.add(
                                NewsIntelItem(
                                    id = "${defaultSource}_${title.hashCode()}",
                                    title = title.trim(),
                                    source = defaultSource,
                                    publishedAtMs = ts,
                                    summary = cleanSummary.ifBlank { title },
                                    symbols = extractRelatedSymbols(combined),
                                    sentiment = classifySentiment(combined),
                                    impact = classifyImpact(combined),
                                    category = category,
                                    url = link
                                )
                            )
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return result
    }

    private fun safeNextText(parser: XmlPullParser): String {
        return try {
            if (parser.next() == XmlPullParser.TEXT) parser.text.orEmpty() else ""
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun fetchEarningsAndEconomicCalendar(): List<EconomicEvent> = withContext(Dispatchers.IO) {
        val list = mutableListOf<EconomicEvent>()
        if (hasFinnhubKey()) {
            try {
                val url = "https://finnhub.io/api/v1/calendar/earnings?token=${BuildConfig.FINNHUB_API_KEY}"
                val req = Request.Builder().url(url).build()
                client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val root = JSONObject(resp.body?.string() ?: "{}")
                        val arr = root.optJSONArray("earningsCalendar") ?: JSONArray()
                        for (i in 0 until minOf(12, arr.length())) {
                            val e = arr.getJSONObject(i)
                            val sym = e.optString("symbol")
                            list.add(
                                EconomicEvent(
                                    id = "earn_${sym}_$i",
                                    title = "$sym Quarterly Earnings Release",
                                    category = "EARNINGS",
                                    scheduledTime = "${e.optString("date")} (${e.optString("hour", "AMC").uppercase()})",
                                    impact = MarketImpact.HIGH,
                                    previous = "Rev Est: ${e.optString("revenueEstimate", "N/A")}",
                                    forecast = "EPS Est: ${e.optString("epsEstimate", "N/A")}",
                                    relatedSymbols = listOf(sym)
                                )
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Finnhub earnings error: ${e.message}")
            }
        }
        // Always include standard FOMC / US Macro recurring calendar checkpoints clearly categorized as Macro Schedule
        if (list.isEmpty()) {
            list.addAll(
                listOf(
                    EconomicEvent("macro_fomc", "FOMC Federal Funds Rate Decision & Powell Press Conf.", "FED / FOMC", "Scheduled 14:00 ET", MarketImpact.HIGH, "4.25%-4.50%", "Watch Fed Wire", listOf("SPY", "QQQ", "TLT", "BTC-USD")),
                    EconomicEvent("macro_cpi", "US CPI & Core CPI Inflation Release", "MACRO", "Monthly 08:30 ET", MarketImpact.HIGH, "2.7% YoY", "Consensus Pending", listOf("SPY", "GLD", "ES=F", "BTC-USD")),
                    EconomicEvent("macro_nfp", "US Non-Farm Payrolls & Unemployment Rate", "MACRO", "First Friday 08:30 ET", MarketImpact.HIGH, "4.1% Unemp", "Consensus Pending", listOf("EURUSD=X", "USDJPY=X", "NQ=F")),
                    EconomicEvent("macro_earn_tech", "Mega-Cap Tech Earnings Window (Configure FINNHUB_API_KEY for live dates)", "EARNINGS", "Requires Finnhub Key", MarketImpact.MEDIUM, "—", "—", listOf("NVDA", "AAPL", "MSFT", "TSLA"))
                )
            )
        }
        list
    }

    private fun classifySentiment(text: String): NewsSentiment {
        val lower = text.lowercase()
        val bullWords = listOf("surge", "rally", "beat", "bull", "gain", "soar", "upgrade", "rate cut", "inflow", "breakout", "growth", "record high")
        val bearWords = listOf("drop", "plunge", "miss", "bear", "crash", "selloff", "downgrade", "rate hike", "outflow", "inflation", "slump", "sec suit")
        val bullHits = bullWords.count { it in lower }
        val bearHits = bearWords.count { it in lower }
        return when {
            bullHits > bearHits -> NewsSentiment.POSITIVE
            bearHits > bullHits -> NewsSentiment.NEGATIVE
            else -> NewsSentiment.NEUTRAL
        }
    }

    private fun classifyImpact(text: String): MarketImpact {
        val lower = text.lowercase()
        return when {
            listOf("fed", "fomc", "powell", "cpi", "inflation", "earnings", "sec", "etf", "rate").any { it in lower } -> MarketImpact.HIGH
            listOf("bitcoin", "nvidia", "apple", "tesla", "treasury", "payroll").any { it in lower } -> MarketImpact.MEDIUM
            else -> MarketImpact.LOW
        }
    }

    private fun extractRelatedSymbols(text: String): List<String> {
        val upper = text.uppercase()
        val map = listOf(
            "BITCOIN" to "BTC-USD", "BTC" to "BTC-USD",
            "ETHEREUM" to "ETH-USD", "ETH" to "ETH-USD",
            "SOLANA" to "SOL-USD", "SOL" to "SOL-USD",
            "NVIDIA" to "NVDA", "NVDA" to "NVDA",
            "APPLE" to "AAPL", "AAPL" to "AAPL",
            "TESLA" to "TSLA", "TSLA" to "TSLA",
            "MICROSOFT" to "MSFT", "MSFT" to "MSFT",
            "S&P" to "SPY", "SPY" to "SPY",
            "NASDAQ" to "QQQ", "QQQ" to "QQQ",
            "FED" to "TLT", "TREASURY" to "TLT",
            "GOLD" to "GC=F", "XAU" to "GC=F",
            "SILVER" to "SI=F", "XAG" to "SI=F",
            "COPPER" to "HG=F", "PLATINUM" to "PL=F", "PALLADIUM" to "PA=F",
            "BRENT" to "BZ=F", "OIL" to "CL=F", "CRUDE" to "CL=F", "WTI" to "CL=F", "OPEC" to "CL=F",
            "NATURAL GAS" to "NG=F", "LNG" to "NG=F"
        )
        return map.filter { (k, _) -> k in upper }.map { it.second }.distinct().ifEmpty { listOf("SPY", "BTC-USD") }
    }

    companion object {
        internal fun parseSwissquoteBboResponse(
            jsonBody: String,
            displaySymbol: String,
            assetClass: AssetClass,
            timestampMs: Long = System.currentTimeMillis()
        ): MarketTick? {
            return try {
                val arr = JSONArray(jsonBody)
                if (arr.length() == 0) return null
                for (i in 0 until arr.length()) {
                    val serverObj = arr.optJSONObject(i) ?: continue
                    val profiles = serverObj.optJSONArray("spreadProfilePrices") ?: continue
                    if (profiles.length() == 0) continue

                    var chosen: JSONObject? = null
                    for (j in 0 until profiles.length()) {
                        val p = profiles.optJSONObject(j) ?: continue
                        if (p.optString("spreadProfile").equals("elite", ignoreCase = true)) {
                            chosen = p
                            break
                        }
                    }
                    if (chosen == null) {
                        chosen = profiles.optJSONObject(profiles.length() - 1)
                    }
                    if (chosen == null) continue

                    val bid = chosen.optDouble("bid", Double.NaN)
                    val ask = chosen.optDouble("ask", Double.NaN)
                    if (bid.isNaN() || ask.isNaN() || bid <= 0.0 || ask <= 0.0) continue
                    val cleanBid = minOf(bid, ask)
                    val cleanAsk = maxOf(bid, ask)
                    // MetaTrader charts plot Bid as the active bar price, with Ask line shown above Bid
                    return MarketTick(
                        symbol = displaySymbol,
                        assetClass = assetClass,
                        price = cleanBid,
                        bid = cleanBid,
                        ask = cleanAsk,
                        volume24h = 0.0,
                        change24h = 0.0,
                        changePercent24h = 0.0,
                        high24h = cleanBid,
                        low24h = cleanBid,
                        feedStatus = FeedStatus.REST_POLL,
                        sourceName = "Swissquote Interbank Spot",
                        timestampMs = timestampMs,
                        ingestLatencyMicros = 0L
                    )
                }
                null
            } catch (_: Exception) {
                null
            }
        }
    }
}
