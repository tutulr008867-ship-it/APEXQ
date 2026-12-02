package com.example.data.ai

import com.example.data.local.RiskConfigEntity
import com.example.domain.model.NewsIntelItem
import com.example.domain.model.NewsSentiment
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.TradeSignal
import com.example.domain.quant.RiskEngine
import kotlin.math.abs

data class AiSynthesisOutput(
    val tradeSignal: TradeSignal,
    val narrativeSummary: String,
    val isSamplePlaceholder: Boolean = true
)

data class AiTerminalResponse(
    val text: String,
    val isSamplePlaceholder: Boolean = true
)

/**
 * Single AI interface routing all generative reasoning & terminal NLP synthesis.
 */
interface AiRepository {
    val isFirebaseAiConnected: Boolean

    suspend fun synthesizeTradeAnalysis(
        symbol: String,
        snapshot: TechnicalSnapshot,
        relatedNews: List<NewsIntelItem>,
        riskConfig: RiskConfigEntity,
        accountEquity: Double
    ): AiSynthesisOutput

    suspend fun answerTerminalQuery(
        commandOrQuestion: String,
        liveContextSummary: String
    ): AiTerminalResponse
}

/**
 * Placeholder implementation used when Firebase setup was declined.
 * Clearly labels every AI output as a sample placeholder while grounding metrics
 * in real live market ticks, technical indicators, and risk engine math.
 */
class PlaceholderAiRepository : AiRepository {
    override val isFirebaseAiConnected: Boolean = false

    override suspend fun synthesizeTradeAnalysis(
        symbol: String,
        snapshot: TechnicalSnapshot,
        relatedNews: List<NewsIntelItem>,
        riskConfig: RiskConfigEntity,
        accountEquity: Double
    ): AiSynthesisOutput {
        val price = snapshot.currentPrice
        val atrMove = (price * (snapshot.atrPercent / 100.0)).coerceAtLeast(price * 0.008)
        val direction = snapshot.bias

        val (entryLow, entryHigh, stop, t1, t2) = when (direction) {
            SignalDirection.SHORT -> {
                val eLow = price * 0.999
                val eHigh = price * 1.003
                val sl = maxOf(snapshot.resistanceLevel, price + atrMove * 1.35)
                val risk = abs(sl - price).coerceAtLeast(atrMove)
                listOf(eLow, eHigh, sl, price - risk * 1.8, price - risk * 2.8)
            }
            else -> {
                val eLow = minOf(snapshot.vwap, price) * 0.998
                val eHigh = price * 1.001
                val sl = minOf(snapshot.supportLevel, price - atrMove * 1.35)
                val risk = abs(price - sl).coerceAtLeast(atrMove)
                listOf(eLow, eHigh, sl, price + risk * 1.8, price + risk * 2.8)
            }
        }

        val riskDist = abs(price - stop).coerceAtLeast(1e-6)
        val rr = abs(t1 - price) / riskDist
        val qty = RiskEngine.calculatePositionSize(
            accountEquity = accountEquity,
            riskPerTradePct = riskConfig.riskPerTradePct,
            entryPrice = price,
            stopLossPrice = stop
        )

        val bullNews = relatedNews.count { it.sentiment == NewsSentiment.POSITIVE }
        val bearNews = relatedNews.count { it.sentiment == NewsSentiment.NEGATIVE }
        val newsSummary = when {
            relatedNews.isEmpty() -> "No breaking headlines matched $symbol; technical structure carries primary weight."
            bullNews > bearNews -> "Sample Sentiment: Positive ($bullNews bullish vs $bearNews bearish headlines)."
            bearNews > bullNews -> "Sample Sentiment: Cautious/Bearish ($bearNews bearish vs $bullNews bullish headlines)."
            else -> "Sample Sentiment: Mixed ($bullNews positive / $bearNews negative)."
        }

        val avoidReasons = buildList {
            if (snapshot.rsi14 > 70.0 && direction == SignalDirection.LONG) add("RSI(14) overbought (${"%.1f".format(snapshot.rsi14)}) — pullback risk")
            if (snapshot.rsi14 < 30.0 && direction == SignalDirection.SHORT) add("RSI(14) oversold (${"%.1f".format(snapshot.rsi14)}) — short squeeze risk")
            if (snapshot.volumeSpikeRatio < 0.85) add("Below-average volume confirmation (${"%.2f".format(snapshot.volumeSpikeRatio)}x)")
            if (riskConfig.emergencyTradingLock) add("Emergency Trading Lock is currently ACTIVE")
            if (isEmpty()) add("Monitor spread and upcoming macro/FOMC volatility before entry")
        }

        val confidence = buildConfidence(snapshot, bullNews, bearNews)
        val explanation = "[SAMPLE AI ANALYSIS — Firebase AI Logic Required] " +
            "Technical engine detected ${snapshot.candlestickPattern} inside ${snapshot.marketStructure}. " +
            "Price (${"%.2f".format(price)}) vs VWAP (${"%.2f".format(snapshot.vwap)}), " +
            "EMA9/21=${"%.2f".format(snapshot.ema9)}/${"%.2f".format(snapshot.ema21)}, " +
            "RSI=${"%.1f".format(snapshot.rsi14)}, ATR=${"%.2f".format(snapshot.atrPercent)}%."

        val signal = TradeSignal(
            symbol = symbol,
            direction = direction,
            currentPrice = price,
            entryZoneLow = entryLow,
            entryZoneHigh = entryHigh,
            stopLoss = stop,
            target1 = t1,
            target2 = t2,
            riskRewardRatio = rr,
            suggestedPositionSize = qty,
            technicalExplanation = explanation,
            newsSentiment = newsSummary,
            marketTrend = "${snapshot.marketStructure} (Strength ${snapshot.trendStrength.toInt()}/100)",
            confidenceScore = confidence,
            reasonsToAvoid = avoidReasons,
            feedStatus = snapshot.feedStatus,
            isSampleAiAnalysis = true
        )

        return AiSynthesisOutput(
            tradeSignal = signal,
            narrativeSummary = explanation,
            isSamplePlaceholder = true
        )
    }

    override suspend fun answerTerminalQuery(
        commandOrQuestion: String,
        liveContextSummary: String
    ): AiTerminalResponse {
        val text = buildString {
            appendLine("[SAMPLE AI RESPONSE — Enable Firebase to connect Gemini via Firebase AI Logic]")
            appendLine("Query: \"$commandOrQuestion\"")
            appendLine("Live Desk Telemetry:")
            appendLine(liveContextSummary)
            append("Tip: Use structured terminal commands (`scan`, `analyze BTC-USD`, `backtest BTC-USD`, `montecarlo 10000`, `agents`, `risk lock`, `help`) for deterministic live quant execution.")
        }
        return AiTerminalResponse(text = text, isSamplePlaceholder = true)
    }

    private fun buildConfidence(snapshot: TechnicalSnapshot, bullNews: Int, bearNews: Int): Int {
        var score = 52
        if (snapshot.bias != SignalDirection.NEUTRAL) score += 12
        if (snapshot.isBreakout || snapshot.isBreakdown) score += 10
        if (snapshot.volumeSpikeRatio >= 1.25) score += 8
        if (snapshot.bias == SignalDirection.LONG && bullNews > bearNews) score += 7
        if (snapshot.bias == SignalDirection.SHORT && bearNews > bullNews) score += 7
        return score.coerceIn(25, 94)
    }
}
