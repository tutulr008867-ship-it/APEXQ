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
import kotlinx.coroutines.withContext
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
import java.util.concurrent.TimeUnit

private const val TAG = "MarketRestDataSource"

data class CandleFetchResult(
    val candles: List<Candle>,
    val feedStatus: FeedStatus,
    val sourceName: String,
    val note: String? = null
)

data class BrokerOrderResponse(
    val success: Boolean,
    val brokerOrderId: String?,
    val status: String,
    val message: String
)

class MarketRestDataSource(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    fun hasFinnhubKey(): Boolean {
        val key = BuildConfig.FINNHUB_API_KEY
        return key.isNotBlank() && !key.startsWith("CONFIGURE_")
    }

    fun hasAlpacaKeys(): Boolean {
        val k = BuildConfig.ALPACA_API_KEY
        val s = BuildConfig.ALPACA_SECRET_KEY
        return k.isNotBlank() && !k.startsWith("CONFIGURE_") &&
            s.isNotBlank() && !s.startsWith("CONFIGURE_")
    }

    suspend fun fetchCandles(
        symbol: String,
        assetClass: AssetClass,
        timeframe: Timeframe
    ): CandleFetchResult = withContext(Dispatchers.IO) {
        if (assetClass == AssetClass.CRYPTO && symbol.contains("-")) {
            val cbResult = fetchCoinbaseCandles(symbol, timeframe)
            if (cbResult != null && cbResult.candles.isNotEmpty()) {
                return@withContext cbResult
            }
        }
        val yahooResult = fetchYahooCandles(symbol, timeframe)
        if (yahooResult != null && yahooResult.candles.isNotEmpty()) {
            return@withContext yahooResult
        }
        CandleFetchResult(
            candles = emptyList(),
            feedStatus = FeedStatus.UNAVAILABLE,
            sourceName = "Market Data Unavailable",
            note = "Unable to retrieve OHLCV bars for $symbol. Check network connectivity."
        )
    }

    private fun fetchCoinbaseCandles(symbol: String, timeframe: Timeframe): CandleFetchResult? {
        return try {
            val url = "https://api.exchange.coinbase.com/products/${URLEncoder.encode(symbol, "UTF-8")}/candles?granularity=${timeframe.coinbaseGranularitySec}"
            val req = Request.Builder()
                .url(url)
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
                CandleFetchResult(
                    candles = sorted,
                    feedStatus = FeedStatus.LIVE_WS,
                    sourceName = "Coinbase Exchange REST + WS"
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Coinbase candle fetch failed for $symbol: ${e.message}")
            null
        }
    }

    private fun fetchYahooCandles(symbol: String, timeframe: Timeframe): CandleFetchResult? {
        return try {
            val encoded = URLEncoder.encode(symbol, "UTF-8")
            val url = "https://query1.finance.yahoo.com/v8/finance/chart/$encoded?interval=${timeframe.yahooInterval}&range=${timeframe.yahooRange}"
            val req = Request.Builder()
                .url(url)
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
                val isCrypto = symbol.endsWith("-USD")
                CandleFetchResult(
                    candles = list.takeLast(200),
                    feedStatus = if (isCrypto) FeedStatus.REST_POLL else FeedStatus.DELAYED_15M,
                    sourceName = if (isCrypto) "Yahoo Finance Public" else "Yahoo Finance (Delayed 15m)",
                    note = if (isCrypto) null else "Equities/FX/Futures bars delayed up to 15m unless FINNHUB_API_KEY is configured."
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Yahoo candle fetch failed for $symbol: ${e.message}")
            null
        }
    }

    suspend fun fetchOrderBookDepth(symbol: String, assetClass: AssetClass): MarketDepth? =
        withContext(Dispatchers.IO) {
            if (assetClass != AssetClass.CRYPTO || !symbol.contains("-")) return@withContext null
            try {
                val url = "https://api.exchange.coinbase.com/products/${URLEncoder.encode(symbol, "UTF-8")}/book?level=2"
                val req = Request.Builder().url(url).header("User-Agent", "ApexQuant/1.0").build()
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

    suspend fun fetchLatestTickFromRest(symbol: String, assetClass: AssetClass): MarketTick? =
        withContext(Dispatchers.IO) {
            if (hasFinnhubKey() && (assetClass == AssetClass.STOCK || assetClass == AssetClass.ETF)) {
                fetchFinnhubQuote(symbol, assetClass)?.let { return@withContext it }
            }
            val res = fetchCandles(symbol, assetClass, Timeframe.M5)
            val bars = res.candles
            if (bars.isEmpty()) return@withContext null
            val last = bars.last()
            val first = bars.first()
            val chg = last.close - first.open
            val chgPct = if (first.open > 0) (chg / first.open) * 100.0 else 0.0
            MarketTick(
                symbol = symbol,
                assetClass = assetClass,
                price = last.close,
                bid = last.close,
                ask = last.close,
                volume24h = bars.sumOf { it.volume },
                change24h = chg,
                changePercent24h = chgPct,
                high24h = bars.maxOf { it.high },
                low24h = bars.minOf { it.low },
                feedStatus = res.feedStatus,
                sourceName = res.sourceName,
                timestampMs = System.currentTimeMillis(),
                ingestLatencyMicros = 0L
            )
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

    suspend fun submitAlpacaOrder(
        symbol: String,
        qty: Double,
        side: String,
        orderType: String,
        limitPrice: Double?,
        liveMode: Boolean
    ): BrokerOrderResponse = withContext(Dispatchers.IO) {
        if (!hasAlpacaKeys()) {
            return@withContext BrokerOrderResponse(
                success = false,
                brokerOrderId = null,
                status = "NOT_CONFIGURED",
                message = "Alpaca API keys not configured in AI Studio Secrets (ALPACA_API_KEY / ALPACA_SECRET_KEY)."
            )
        }
        val baseUrl = if (liveMode) "https://api.alpaca.markets" else "https://paper-api.alpaca.markets"
        val cleanSym = symbol.replace("-USD", "/USD")
        val payload = JSONObject().apply {
            put("symbol", cleanSym)
            put("qty", qty.toString())
            put("side", side.lowercase())
            put("type", if (orderType == "LIMIT") "limit" else "market")
            put("time_in_force", "gtc")
            if (orderType == "LIMIT" && limitPrice != null) {
                put("limit_price", limitPrice.toString())
            }
        }
        return@withContext try {
            val req = Request.Builder()
                .url("$baseUrl/v2/orders")
                .header("APCA-API-KEY-ID", BuildConfig.ALPACA_API_KEY)
                .header("APCA-API-SECRET-KEY", BuildConfig.ALPACA_SECRET_KEY)
                .post(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    val json = JSONObject(body)
                    BrokerOrderResponse(
                        success = true,
                        brokerOrderId = json.optString("id"),
                        status = json.optString("status", "ACCEPTED").uppercase(),
                        message = "Submitted to ${if (liveMode) "Alpaca LIVE" else "Alpaca PAPER"} broker"
                    )
                } else {
                    BrokerOrderResponse(
                        success = false,
                        brokerOrderId = null,
                        status = "REJECTED",
                        message = "Broker HTTP ${resp.code}: $body"
                    )
                }
            }
        } catch (e: Exception) {
            BrokerOrderResponse(false, null, "ERROR", e.localizedMessage ?: "Broker network error")
        }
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
}
