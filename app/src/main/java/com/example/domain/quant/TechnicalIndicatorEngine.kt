package com.example.domain.quant

import com.example.domain.model.AssetClass
import com.example.domain.model.Candle
import com.example.domain.model.ChartTradeSignal
import com.example.domain.model.FeedStatus
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.Timeframe
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object TechnicalIndicatorEngine {

    fun smaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty() || period <= 0) return emptyList()
        val result = MutableList(values.size) { Double.NaN }
        var sum = 0.0
        for (i in values.indices) {
            sum += values[i]
            if (i >= period) sum -= values[i - period]
            if (i >= period - 1) result[i] = sum / period
        }
        return result
    }

    fun emaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty() || period <= 0) return emptyList()
        val result = MutableList(values.size) { Double.NaN }
        val k = 2.0 / (period + 1.0)
        var ema = values[0]
        result[0] = ema
        for (i in 1 until values.size) {
            ema = values[i] * k + ema * (1.0 - k)
            result[i] = ema
        }
        return result
    }

    fun rsiSeries(closes: List<Double>, period: Int = 14): List<Double> {
        if (closes.size <= period) return List(closes.size) { 50.0 }
        val result = MutableList(closes.size) { 50.0 }
        var gainSum = 0.0
        var lossSum = 0.0
        for (i in 1..period) {
            val diff = closes[i] - closes[i - 1]
            if (diff >= 0) gainSum += diff else lossSum -= diff
        }
        var avgGain = gainSum / period
        var avgLoss = lossSum / period
        result[period] = if (avgLoss == 0.0) 100.0 else 100.0 - (100.0 / (1.0 + avgGain / avgLoss))

        for (i in (period + 1) until closes.size) {
            val diff = closes[i] - closes[i - 1]
            val gain = if (diff > 0) diff else 0.0
            val loss = if (diff < 0) -diff else 0.0
            avgGain = (avgGain * (period - 1) + gain) / period
            avgLoss = (avgLoss * (period - 1) + loss) / period
            result[i] = if (avgLoss == 0.0) 100.0 else 100.0 - (100.0 / (1.0 + avgGain / avgLoss))
        }
        return result
    }

    data class MacdSeries(
        val macdLine: List<Double>,
        val signalLine: List<Double>,
        val histogram: List<Double>
    )

    fun macdSeries(closes: List<Double>): MacdSeries {
        if (closes.isEmpty()) return MacdSeries(emptyList(), emptyList(), emptyList())
        val ema12 = emaSeries(closes, 12)
        val ema26 = emaSeries(closes, 26)
        val macdLine = closes.indices.map { i -> ema12[i] - ema26[i] }
        val signal = emaSeries(macdLine, 9)
        val hist = closes.indices.map { i -> macdLine[i] - signal[i] }
        return MacdSeries(macdLine, signal, hist)
    }

    fun vwapSeries(candles: List<Candle>): List<Double> {
        if (candles.isEmpty()) return emptyList()
        val result = MutableList(candles.size) { 0.0 }
        var cumPV = 0.0
        var cumVol = 0.0
        for (i in candles.indices) {
            val c = candles[i]
            val typicalPrice = (c.high + c.low + c.close) / 3.0
            val vol = max(c.volume, 0.0001)
            cumPV += typicalPrice * vol
            cumVol += vol
            result[i] = cumPV / cumVol
        }
        return result
    }

    fun atrPercent(candles: List<Candle>, period: Int = 14): Double {
        if (candles.size < 2) return 0.0
        val trs = mutableListOf<Double>()
        for (i in 1 until candles.size) {
            val curr = candles[i]
            val prev = candles[i - 1]
            val tr = maxOf(
                curr.high - curr.low,
                abs(curr.high - prev.close),
                abs(curr.low - prev.close)
            )
            trs.add(tr)
        }
        val window = trs.takeLast(min(period, trs.size))
        val atr = if (window.isEmpty()) 0.0 else window.average()
        val lastClose = candles.last().close
        return if (lastClose > 0.0) (atr / lastClose) * 100.0 else 0.0
    }

    fun detectCandlestickPattern(candles: List<Candle>): String {
        if (candles.size < 3) return "Insufficient Bars"
        val prev2 = candles[candles.size - 3]
        val prev = candles[candles.size - 2]
        val curr = candles.last()

        val currBody = abs(curr.close - curr.open)
        val currRange = max(curr.high - curr.low, 1e-9)
        val prevBody = abs(prev.close - prev.open)
        val upperWick = curr.high - max(curr.open, curr.close)
        val lowerWick = min(curr.open, curr.close) - curr.low

        val currBull = curr.close > curr.open
        val prevBull = prev.close > prev.open

        return when {
            currBull && !prevBull && curr.close >= prev.open && curr.open <= prev.close && currBody > prevBody ->
                "Bullish Engulfing"
            !currBull && prevBull && curr.open >= prev.close && curr.close <= prev.open && currBody > prevBody ->
                "Bearish Engulfing"
            lowerWick > currBody * 2.2 && upperWick < currBody * 0.5 && currRange > 0 ->
                "Hammer / Pin Bar"
            upperWick > currBody * 2.2 && lowerWick < currBody * 0.5 && currRange > 0 ->
                "Shooting Star"
            currBody <= currRange * 0.12 ->
                "Doji Indecision"
            prev2.close < prev2.open && abs(prev.close - prev.open) < abs(prev2.close - prev2.open) * 0.35 &&
                currBull && curr.close > (prev2.open + prev2.close) / 2.0 ->
                "Morning Star"
            currBull && currBody / currRange > 0.72 ->
                "Bullish Marubozu"
            !currBull && currBody / currRange > 0.72 ->
                "Bearish Marubozu"
            else -> "Balanced Range"
        }
    }

    fun analyzeSnapshot(
        symbol: String,
        assetClass: AssetClass,
        candles: List<Candle>,
        feedStatus: FeedStatus,
        sourceName: String
    ): TechnicalSnapshot? {
        if (candles.size < 15) return null
        val closes = candles.map { it.close }
        val lastPrice = closes.last()
        val rsi = rsiSeries(closes, 14).lastOrNull() ?: 50.0
        val macd = macdSeries(closes)
        val macdLine = macd.macdLine.lastOrNull() ?: 0.0
        val macdSig = macd.signalLine.lastOrNull() ?: 0.0
        val macdHist = macd.histogram.lastOrNull() ?: 0.0
        val ema9 = emaSeries(closes, 9).lastOrNull() ?: lastPrice
        val ema21 = emaSeries(closes, 21).lastOrNull() ?: lastPrice
        val sma50 = smaSeries(closes, min(50, closes.size)).lastOrNull() ?: lastPrice
        val sma200 = smaSeries(closes, min(200, closes.size)).lastOrNull() ?: sma50
        val vwap = vwapSeries(candles).lastOrNull() ?: lastPrice
        val atrPct = atrPercent(candles, 14)

        val recentLookback = candles.dropLast(1).takeLast(20)
        val support = recentLookback.minOfOrNull { it.low } ?: candles.last().low
        val resistance = recentLookback.maxOfOrNull { it.high } ?: candles.last().high

        val avgVol = recentLookback.map { it.volume }.average().takeIf { it > 0.0 } ?: 1.0
        val volSpike = candles.last().volume / avgVol

        val pattern = detectCandlestickPattern(candles)
        val isBreakout = lastPrice > resistance && volSpike >= 1.25
        val isBreakdown = lastPrice < support && volSpike >= 1.25
        val isReversal = (rsi <= 32.0 && pattern in setOf("Bullish Engulfing", "Hammer / Pin Bar", "Morning Star")) ||
            (rsi >= 68.0 && pattern in setOf("Bearish Engulfing", "Shooting Star"))

        val structure = when {
            ema9 > ema21 && lastPrice > sma50 -> "HH / HL Uptrend"
            ema9 < ema21 && lastPrice < sma50 -> "LH / LL Downtrend"
            else -> "Range Compression"
        }

        val spreadEma = if (lastPrice > 0.0) abs(ema9 - ema21) / lastPrice * 100.0 else 0.0
        val trendStrength = (spreadEma * 35.0 + if (macdHist > 0) 20.0 else 10.0).coerceIn(5.0, 99.0)

        var bullScore = 0
        var bearScore = 0
        if (ema9 > ema21) bullScore += 2 else bearScore += 2
        if (lastPrice > vwap) bullScore += 2 else bearScore += 2
        if (macdHist > 0) bullScore += 1 else bearScore += 1
        if (rsi in 50.0..68.0) bullScore += 1
        if (rsi in 32.0..50.0) bearScore += 1
        if (isBreakout) bullScore += 2
        if (isBreakdown) bearScore += 2

        val bias = when {
            bullScore >= bearScore + 2 -> SignalDirection.LONG
            bearScore >= bullScore + 2 -> SignalDirection.SHORT
            else -> SignalDirection.NEUTRAL
        }

        return TechnicalSnapshot(
            symbol = symbol,
            assetClass = assetClass,
            currentPrice = lastPrice,
            rsi14 = rsi,
            macdLine = macdLine,
            macdSignal = macdSig,
            macdHistogram = macdHist,
            ema9 = ema9,
            ema21 = ema21,
            sma50 = sma50,
            sma200 = sma200,
            vwap = vwap,
            atrPercent = atrPct,
            volumeSpikeRatio = volSpike,
            supportLevel = support,
            resistanceLevel = resistance,
            candlestickPattern = pattern,
            marketStructure = structure,
            trendStrength = trendStrength,
            isBreakout = isBreakout,
            isBreakdown = isBreakdown,
            isReversal = isReversal,
            bias = bias,
            feedStatus = feedStatus,
            sourceName = sourceName,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    /**
     * Generates an actionable Entry / TP1 / TP2 / SL overlay signal for ANY active chart timeframe
     * directly from that timeframe's OHLCV bars (never invented prices).
     */
    fun generateChartSignal(
        symbol: String,
        timeframe: Timeframe,
        candles: List<Candle>,
        feedStatus: FeedStatus
    ): ChartTradeSignal? {
        if (candles.size < 5) return null
        val closes = candles.map { it.close }
        val lastPrice = closes.last()
        if (lastPrice <= 0.0) return null

        val ema9 = emaSeries(closes, min(9, closes.size)).lastOrNull() ?: lastPrice
        val ema21 = emaSeries(closes, min(21, closes.size)).lastOrNull() ?: lastPrice
        val vwap = vwapSeries(candles).lastOrNull() ?: lastPrice
        val rsi = rsiSeries(closes, min(14, max(2, closes.size - 1))).lastOrNull() ?: 50.0
        val macdHist = macdSeries(closes).histogram.lastOrNull() ?: 0.0
        val atrPct = atrPercent(candles, min(14, max(2, closes.size - 1)))

        val minStopPct = when (timeframe) {
            Timeframe.M1 -> 0.0020
            Timeframe.M5 -> 0.0030
            Timeframe.M15 -> 0.0045
            Timeframe.M30 -> 0.0060
            Timeframe.H1 -> 0.0080
            Timeframe.H4 -> 0.0120
            Timeframe.D1 -> 0.0200
        }
        val atrAbs = max((atrPct / 100.0) * lastPrice, lastPrice * minStopPct)

        val lookback = candles.dropLast(1).takeLast(min(20, max(3, candles.size - 1)))
        val swingSupport = lookback.minOfOrNull { it.low } ?: (lastPrice - atrAbs)
        val swingResistance = lookback.maxOfOrNull { it.high } ?: (lastPrice + atrAbs)

        var bullScore = 0
        var bearScore = 0
        if (ema9 > ema21) bullScore += 2 else if (ema9 < ema21) bearScore += 2
        if (lastPrice >= vwap) bullScore += 2 else bearScore += 2
        if (macdHist > 0) bullScore += 1 else if (macdHist < 0) bearScore += 1
        if (rsi in 50.0..72.0) bullScore += 1 else if (rsi in 28.0..50.0) bearScore += 1
        if (lastPrice > ema9) bullScore += 1 else bearScore += 1

        val direction = when {
            bullScore >= bearScore + 2 -> SignalDirection.LONG
            bearScore >= bullScore + 2 -> SignalDirection.SHORT
            else -> SignalDirection.NEUTRAL
        }
        val leanDirection = when {
            direction != SignalDirection.NEUTRAL -> direction
            bullScore > bearScore -> SignalDirection.LONG
            bearScore > bullScore -> SignalDirection.SHORT
            lastPrice >= vwap -> SignalDirection.LONG
            else -> SignalDirection.SHORT
        }

        val entryPrice = lastPrice
        val entryZoneLow: Double
        val entryZoneHigh: Double
        val stopLoss: Double
        val takeProfit1: Double
        val takeProfit2: Double

        if (leanDirection == SignalDirection.LONG) {
            entryZoneLow = max(swingSupport, entryPrice - atrAbs * 0.35)
            entryZoneHigh = entryPrice + atrAbs * 0.15
            val rawStop = min(swingSupport * 0.9985, entryPrice - atrAbs * 1.35)
            val riskDist = (entryPrice - rawStop).coerceIn(lastPrice * minStopPct, lastPrice * (minStopPct * 4.5))
            stopLoss = entryPrice - riskDist
            takeProfit1 = entryPrice + riskDist * 1.8
            takeProfit2 = entryPrice + riskDist * 3.0
        } else {
            entryZoneLow = entryPrice - atrAbs * 0.15
            entryZoneHigh = min(swingResistance, entryPrice + atrAbs * 0.35)
            val rawStop = max(swingResistance * 1.0015, entryPrice + atrAbs * 1.35)
            val riskDist = (rawStop - entryPrice).coerceIn(lastPrice * minStopPct, lastPrice * (minStopPct * 4.5))
            stopLoss = entryPrice + riskDist
            takeProfit1 = entryPrice - riskDist * 1.8
            takeProfit2 = entryPrice - riskDist * 3.0
        }

        val risk = abs(entryPrice - stopLoss).coerceAtLeast(1e-8)
        val reward = abs(takeProfit1 - entryPrice)
        val rr = reward / risk
        val scoreDiff = abs(bullScore - bearScore)
        val confidence = when (direction) {
            SignalDirection.NEUTRAL -> (48 + scoreDiff * 4).coerceIn(45, 58)
            else -> (58 + scoreDiff * 6 + if (candles.size >= 30) 6 else 0).coerceIn(55, 92)
        }

        val trendTag = if (ema9 >= ema21) "EMA9>EMA21" else "EMA9<EMA21"
        val vwapTag = if (lastPrice >= vwap) "Above VWAP" else "Below VWAP"
        val dirLabel = if (direction == SignalDirection.NEUTRAL) "NEUTRAL (Lean ${leanDirection.name})" else direction.name

        return ChartTradeSignal(
            symbol = symbol,
            timeframe = timeframe,
            direction = direction,
            leanDirection = leanDirection,
            currentPrice = lastPrice,
            entryPrice = entryPrice,
            entryZoneLow = entryZoneLow,
            entryZoneHigh = entryZoneHigh,
            stopLoss = stopLoss,
            takeProfit1 = takeProfit1,
            takeProfit2 = takeProfit2,
            riskRewardRatio = rr,
            confidenceScore = confidence,
            rationale = "${timeframe.label} $dirLabel • $trendTag • $vwapTag • RSI ${"%.1f".format(rsi)} • ATR ${"%.2f%%".format(atrPct)}",
            feedStatus = feedStatus,
            generatedAtMs = System.currentTimeMillis()
        )
    }
}
