package com.example

import com.example.data.local.PositionEntity
import com.example.data.local.RiskConfigEntity
import com.example.data.network.MarketRestDataSource
import com.example.data.network.MarketUniverseSeed
import com.example.data.network.WebSocketMarketStreamClient
import com.example.ui.screens.deskPriorityRank
import com.example.domain.model.AssetClass
import com.example.domain.model.BacktestConfig
import com.example.domain.model.BacktestStrategy
import com.example.domain.model.Candle
import com.example.domain.model.FeedStatus
import com.example.domain.model.MonteCarloConfig
import com.example.domain.model.OrderSide
import com.example.domain.model.SignalDirection
import com.example.domain.model.Timeframe
import com.example.domain.quant.BacktestEngine
import com.example.domain.quant.MonteCarloEngine
import com.example.domain.quant.RiskEngine
import com.example.domain.quant.TechnicalIndicatorEngine
import com.example.ui.components.FormatUtils
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class QuantEnginesUnitTest {

    private fun buildSyntheticBars(count: Int = 120): List<Candle> {
        var price = 100.0
        val baseTs = 1_700_000_000_000L
        return (0 until count).map { i ->
            val drift = 0.25 + sin(i / 4.5) * 1.8
            val open = price
            val close = (open + drift).coerceAtLeast(10.0)
            val high = maxOf(open, close) + 0.9
            val low = minOf(open, close) - 0.8
            price = close
            Candle(
                timestampMs = baseTs + i * 900_000L,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 1_000.0 + (i % 7) * 250.0
            )
        }
    }

    @Test
    fun technicalIndicators_computeValidBoundsAndSnapshot() {
        val bars = buildSyntheticBars(80)
        val closes = bars.map { it.close }
        val rsi = TechnicalIndicatorEngine.rsiSeries(closes, 14)
        assertTrue(rsi.all { it in 0.0..100.0 })

        val macd = TechnicalIndicatorEngine.macdSeries(closes)
        assertEquals(bars.size, macd.histogram.size)

        val snap = TechnicalIndicatorEngine.analyzeSnapshot(
            symbol = "BTC-USD",
            assetClass = AssetClass.CRYPTO,
            candles = bars,
            feedStatus = FeedStatus.LIVE_WS,
            sourceName = "Test"
        )
        assertNotNull(snap)
        assertTrue(snap!!.vwap > 0.0)
        assertTrue(snap.atrPercent >= 0.0)
    }

    @Test
    fun riskEngine_enforcesEmergencyLockAndStopLoss() {
        val configLocked = RiskConfigEntity(emergencyTradingLock = true)
        val lockedResult = RiskEngine.validateOrder(
            symbol = "BTC-USD",
            side = OrderSide.BUY,
            quantity = 1.0,
            entryPrice = 50_000.0,
            stopLossPrice = 49_000.0,
            accountEquity = 100_000.0,
            availableCash = 100_000.0,
            todayRealizedPnl = 0.0,
            todayTradeCount = 0,
            existingPositions = emptyList(),
            riskConfig = configLocked
        )
        assertFalse(lockedResult.allowed)

        val configOpen = RiskConfigEntity(riskPerTradePct = 1.0, emergencyTradingLock = false)
        val missingStop = RiskEngine.validateOrder(
            symbol = "BTC-USD",
            side = OrderSide.BUY,
            quantity = 0.5,
            entryPrice = 50_000.0,
            stopLossPrice = 0.0,
            accountEquity = 100_000.0,
            availableCash = 100_000.0,
            todayRealizedPnl = 0.0,
            todayTradeCount = 0,
            existingPositions = emptyList(),
            riskConfig = configOpen
        )
        assertFalse(missingStop.allowed)

        val sizedQty = RiskEngine.calculatePositionSize(
            accountEquity = 100_000.0,
            riskPerTradePct = 1.0,
            entryPrice = 100.0,
            stopLossPrice = 95.0
        )
        assertEquals(200.0, sizedQty, 0.01)

        val approved = RiskEngine.validateOrder(
            symbol = "NVDA",
            side = OrderSide.BUY,
            quantity = 200.0,
            entryPrice = 100.0,
            stopLossPrice = 95.0,
            accountEquity = 100_000.0,
            availableCash = 100_000.0,
            todayRealizedPnl = 0.0,
            todayTradeCount = 1,
            existingPositions = emptyList<PositionEntity>(),
            riskConfig = configOpen
        )
        assertTrue(approved.allowed)
    }

    @Test
    fun backtestEngine_runsWithFeesAndNoLookAhead() {
        val bars = buildSyntheticBars(140)
        val result = BacktestEngine.runBacktest(
            candles = bars,
            config = BacktestConfig(
                symbol = "ETH-USD",
                timeframe = Timeframe.M15,
                strategy = BacktestStrategy.EMA_CROSS,
                initialCapital = 100_000.0,
                feeBps = 5.0,
                slippageBps = 3.0
            )
        )
        assertTrue(result.lookAheadBiasPrevented)
        assertTrue(result.equityCurve.isNotEmpty())
        assertTrue(result.maxDrawdownPct >= 0.0)
        if (result.totalTrades > 0) {
            assertTrue(result.feesAndSlippageTotal > 0.0)
        }
    }

    @Test
    fun monteCarloEngine_runs10000SimulationsAndNormalizesProbabilities() = runTest {
        val result = MonteCarloEngine.runSimulation(
            config = MonteCarloConfig(
                numSimulations = 10_000,
                tradesPerRun = 40,
                initialCapital = 100_000.0,
                riskPerTradePct = 1.0,
                winProbability = 0.55,
                rewardToRiskRatio = 2.0
            ),
            seed = 42L
        )
        assertEquals(10_000, result.simulationsCount)
        assertTrue(result.isSimulated)
        val probSum = result.targetFirstProbabilityPct +
            result.stopLossFirstProbabilityPct +
            result.neitherProbabilityPct
        assertEquals(100.0, probSum, 0.2)
        assertTrue(result.percentile5Equity <= result.medianFinalEquity)
        assertTrue(result.medianFinalEquity <= result.percentile95Equity)
        assertEquals(10, result.finalEquityHistogram.size)
    }

    @Test
    fun marketUniverse_includesEnergyAndMetalsPairs() {
        val defaults = MarketUniverseSeed.defaultSymbols()
        val energy = defaults.filter { it.assetClass == AssetClass.ENERGY.name }.map { it.symbol }
        val metals = defaults.filter { it.assetClass == AssetClass.METALS.name }.map { it.symbol }

        assertTrue(energy.containsAll(listOf("CL=F", "BZ=F", "NG=F", "RB=F", "HO=F")))
        assertTrue(metals.containsAll(listOf("XAU-USD", "PAXG-USD", "XAG-USD", "XPT-USD", "XPD-USD", "GC=F", "SI=F", "HG=F", "PL=F", "PA=F")))
    }

    @Test
    fun chartSignal_generatesValidEntryTpSlAcrossEveryTimeframe() {
        val bars = buildSyntheticBars(80)
        Timeframe.entries.forEach { tf ->
            val signal = TechnicalIndicatorEngine.generateChartSignal(
                symbol = "GC=F",
                timeframe = tf,
                candles = bars,
                feedStatus = FeedStatus.DELAYED_15M
            )
            assertNotNull("Expected signal for timeframe ${tf.label}", signal)
            val s = signal!!
            assertTrue(s.entryPrice > 0.0)
            assertTrue(s.riskRewardRatio >= 1.5)
            if (s.leanDirection == SignalDirection.LONG) {
                assertTrue(s.stopLoss < s.entryPrice)
                assertTrue(s.takeProfit1 > s.entryPrice)
                assertTrue(s.takeProfit2 > s.takeProfit1)
            } else {
                assertTrue(s.stopLoss > s.entryPrice)
                assertTrue(s.takeProfit1 < s.entryPrice)
                assertTrue(s.takeProfit2 < s.takeProfit1)
            }
        }
    }

    @Test
    fun formatPrice_preservesForexEnergyAndCryptoPrecision() {
        assertEquals("1.08402", FormatUtils.formatPrice(1.08402, "EURUSD=X"))
        assertEquals("1.08290", FormatUtils.formatPrice(1.0829, "EURC-USDC"))
        assertEquals("150.125", FormatUtils.formatPrice(150.125, "USDJPY=X"))
        assertEquals("3,649.802", FormatUtils.formatPrice(3649.802, "XAU-USD"))
        assertEquals("44.271", FormatUtils.formatPrice(44.271, "XAG-USD"))
        assertEquals("3.5190", FormatUtils.formatPrice(3.519, "NG=F"))
        assertEquals("3674.20", FormatUtils.formatPrice(3674.2, "GC=F").replace(",", ""))
        assertEquals("0.34521", FormatUtils.formatPrice(0.34521, "DOGE-USD"))
    }

    @Test
    fun deskPriority_ranksSpotMetalsAndMajorCryptoAheadOfFutures() {
        assertTrue(deskPriorityRank("XAU-USD") < deskPriorityRank("GC=F"))
        assertTrue(deskPriorityRank("XAG-USD") < deskPriorityRank("SI=F"))
        assertTrue(deskPriorityRank("BTC-USD") < deskPriorityRank("GC=F"))
        assertTrue(deskPriorityRank("EURUSD=X") < deskPriorityRank("GC=F"))
    }

    @Test
    fun yahooWsDecoder_parsesRealPricingFrames() {
        val fxTick = WebSocketMarketStreamClient.decodeYahooPricingPayload(
            "CghFVVJVU0Q9WBWKq4o/GMDOwZbHaCoDQ0NZMA44AUXVMxe9ZQDA0bnYAQj1AgDA0bn9AtUzF70="
        )
        assertNotNull(fxTick)
        assertEquals("EURUSD=X", fxTick!!.symbol)
        assertEquals(AssetClass.FOREX, fxTick.assetClass)
        assertEquals(1.08336, fxTick.price, 0.0001)
        assertEquals(FeedStatus.LIVE_WS, fxTick.feedStatus)

        val eqTick = WebSocketMarketStreamClient.decodeYahooPricingPayload(
            "CgROVkRBFWdkFkMYoK/BlsdoKgNOTVMwCDgCRf8KYL9lgPWpv9gBBPUCwOPAwP0CY6F2wA=="
        )
        assertNotNull(eqTick)
        assertEquals("NVDA", eqTick!!.symbol)
        assertEquals(150.39, eqTick.price, 0.05)
    }
}
