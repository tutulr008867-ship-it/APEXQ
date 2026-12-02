package com.example.domain.model

enum class AssetClass(val label: String) {
    CRYPTO("Crypto"),
    STOCK("Stocks"),
    ETF("ETFs"),
    FOREX("Forex"),
    ENERGY("Energy"),
    METALS("Metals"),
    FUTURES("Futures")
}

enum class Timeframe(
    val label: String,
    val coinbaseGranularitySec: Int,
    val krakenIntervalMin: Int,
    val yahooInterval: String,
    val yahooRange: String
) {
    M1("1m", 60, 1, "1m", "1d"),
    M5("5m", 300, 5, "5m", "5d"),
    M15("15m", 900, 15, "15m", "5d"),
    M30("30m", 1800, 30, "30m", "1mo"),
    H1("1h", 3600, 60, "1h", "1mo"),
    H4("4h", 14400, 240, "1h", "3mo"),
    D1("1d", 86400, 1440, "1d", "1y")
}

enum class FeedStatus(val label: String) {
    LIVE_WS("LIVE WS"),
    DELAYED_15M("DELAYED 15M"),
    REST_POLL("REST LIVE"),
    OFFLINE("OFFLINE"),
    UNAVAILABLE("UNAVAILABLE")
}

data class MarketTick(
    val symbol: String,
    val assetClass: AssetClass,
    val price: Double,
    val bid: Double,
    val ask: Double,
    val volume24h: Double,
    val change24h: Double,
    val changePercent24h: Double,
    val high24h: Double,
    val low24h: Double,
    val feedStatus: FeedStatus,
    val sourceName: String,
    val timestampMs: Long,
    val ingestLatencyMicros: Long = 0L
)

data class Candle(
    val timestampMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double
)

data class OrderBookLevel(
    val price: Double,
    val size: Double
)

data class MarketDepth(
    val symbol: String,
    val bids: List<OrderBookLevel>,
    val asks: List<OrderBookLevel>,
    val timestampMs: Long
)

enum class ScannerFilter(val label: String) {
    ALL("All"),
    BULLISH("Bullish"),
    BEARISH("Bearish"),
    BREAKOUT("Breakout"),
    REVERSAL("Reversal"),
    HIGH_VOLUME("High Volume")
}

enum class SignalDirection {
    LONG, SHORT, NEUTRAL
}

data class TechnicalSnapshot(
    val symbol: String,
    val assetClass: AssetClass,
    val currentPrice: Double,
    val rsi14: Double,
    val macdLine: Double,
    val macdSignal: Double,
    val macdHistogram: Double,
    val ema9: Double,
    val ema21: Double,
    val sma50: Double,
    val sma200: Double,
    val vwap: Double,
    val atrPercent: Double,
    val volumeSpikeRatio: Double,
    val supportLevel: Double,
    val resistanceLevel: Double,
    val candlestickPattern: String,
    val marketStructure: String,
    val trendStrength: Double,
    val isBreakout: Boolean,
    val isBreakdown: Boolean,
    val isReversal: Boolean,
    val bias: SignalDirection,
    val feedStatus: FeedStatus,
    val sourceName: String,
    val updatedAtMs: Long
)

data class TradeSignal(
    val symbol: String,
    val direction: SignalDirection,
    val currentPrice: Double,
    val entryZoneLow: Double,
    val entryZoneHigh: Double,
    val stopLoss: Double,
    val target1: Double,
    val target2: Double,
    val riskRewardRatio: Double,
    val suggestedPositionSize: Double,
    val technicalExplanation: String,
    val newsSentiment: String,
    val marketTrend: String,
    val confidenceScore: Int,
    val reasonsToAvoid: List<String>,
    val feedStatus: FeedStatus,
    val isSampleAiAnalysis: Boolean = true,
    val generatedAtMs: Long = System.currentTimeMillis()
)

data class ChartTradeSignal(
    val symbol: String,
    val timeframe: Timeframe,
    val direction: SignalDirection,
    val leanDirection: SignalDirection,
    val currentPrice: Double,
    val entryPrice: Double,
    val entryZoneLow: Double,
    val entryZoneHigh: Double,
    val stopLoss: Double,
    val takeProfit1: Double,
    val takeProfit2: Double,
    val riskRewardRatio: Double,
    val confidenceScore: Int,
    val rationale: String,
    val feedStatus: FeedStatus,
    val generatedAtMs: Long = System.currentTimeMillis()
)

enum class NewsSentiment(val label: String) {
    POSITIVE("Bullish"),
    NEGATIVE("Bearish"),
    NEUTRAL("Neutral")
}

enum class MarketImpact(val label: String) {
    HIGH("HIGH"),
    MEDIUM("MED"),
    LOW("LOW")
}

data class NewsIntelItem(
    val id: String,
    val title: String,
    val source: String,
    val publishedAtMs: Long,
    val summary: String,
    val symbols: List<String>,
    val sentiment: NewsSentiment,
    val impact: MarketImpact,
    val category: String,
    val url: String
)

data class EconomicEvent(
    val id: String,
    val title: String,
    val category: String,
    val scheduledTime: String,
    val impact: MarketImpact,
    val previous: String,
    val forecast: String,
    val relatedSymbols: List<String>
)
