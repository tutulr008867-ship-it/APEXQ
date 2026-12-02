package com.example.domain.quant

import com.example.domain.model.MonteCarloConfig
import com.example.domain.model.MonteCarloResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

object MonteCarloEngine {

    /**
     * Runs 1,000 to 10,000+ randomized trade-sequence and intra-trade path Monte Carlo simulations.
     * Clearly distinguishes simulated output from historical performance.
     */
    suspend fun runSimulation(
        config: MonteCarloConfig,
        historicalReturnsPct: List<Double> = emptyList(),
        seed: Long = System.nanoTime()
    ): MonteCarloResult = withContext(Dispatchers.Default) {
        val sims = config.numSimulations.coerceIn(100, 25_000)
        val tradesPerRun = config.tradesPerRun.coerceIn(10, 500)
        val rng = Random(seed)

        val finalEquities = DoubleArray(sims)
        val maxDrawdowns = DoubleArray(sims)
        var ruinCount = 0
        var totalGrossWin = 0.0
        var totalGrossLoss = 0.0

        var targetFirstCount = 0
        var stopFirstCount = 0
        var neitherCount = 0

        val samplePaths = mutableListOf<List<Double>>()
        val sampleStep = max(1, sims / 25)

        val ruinThresholdEquity = config.initialCapital * (1.0 - config.ruinDrawdownPct / 100.0)
        val riskFrac = config.riskPerTradePct / 100.0
        val winFrac = riskFrac * config.rewardToRiskRatio

        // Path-level target-first / stop-first / neither simulation (barrier hitting)
        val stepSigma = 0.35 / sqrt(config.maxBarsToHorizon.toDouble().coerceAtLeast(1.0))
        val drift = (config.winProbability - 0.5) * 0.04

        for (s in 0 until sims) {
            var equity = config.initialCapital
            var peak = equity
            var maxDdPct = 0.0
            var ruined = false

            val recordPath = (s % sampleStep == 0 && samplePaths.size < 25)
            val path = if (recordPath) ArrayList<Double>(tradesPerRun + 1).apply { add(equity) } else null

            for (t in 0 until tradesPerRun) {
                val pnlDollars = if (historicalReturnsPct.isNotEmpty()) {
                    // Bootstrap resampling from real historical trade return distribution
                    val sampledRet = historicalReturnsPct[rng.nextInt(historicalReturnsPct.size)]
                    equity * (sampledRet / 100.0)
                } else {
                    if (rng.nextDouble() < config.winProbability) {
                        equity * winFrac
                    } else {
                        -equity * riskFrac
                    }
                }

                if (pnlDollars >= 0.0) totalGrossWin += pnlDollars else totalGrossLoss += abs(pnlDollars)
                equity = (equity + pnlDollars).coerceAtLeast(0.0)
                if (equity > peak) peak = equity
                val dd = if (peak > 0.0) ((peak - equity) / peak) * 100.0 else 0.0
                if (dd > maxDdPct) maxDdPct = dd
                if (equity <= ruinThresholdEquity) ruined = true

                path?.add(equity)
            }

            finalEquities[s] = equity
            maxDrawdowns[s] = maxDdPct
            if (ruined) ruinCount++
            if (path != null) samplePaths.add(path)

            // Simulate one single-trade barrier path (Target vs Stop vs Neither within horizon)
            var level = 0.0
            val targetBarrier = config.rewardToRiskRatio
            val stopBarrier = -1.0
            var outcome = 0
            for (bar in 0 until config.maxBarsToHorizon) {
                val z = nextGaussian(rng)
                level += drift + stepSigma * z * sqrt(config.rewardToRiskRatio + 1.0)
                if (level >= targetBarrier) {
                    outcome = 1
                    break
                }
                if (level <= stopBarrier) {
                    outcome = -1
                    break
                }
            }
            when (outcome) {
                1 -> targetFirstCount++
                -1 -> stopFirstCount++
                else -> neitherCount++
            }
        }

        val sortedEquities = finalEquities.sortedArray()
        val sortedDrawdowns = maxDrawdowns.sortedArray()
        val medianEquity = sortedEquities[sims / 2]
        val p5Equity = sortedEquities[(sims * 0.05).toInt().coerceIn(0, sims - 1)]
        val p95Equity = sortedEquities[(sims * 0.95).toInt().coerceIn(0, sims - 1)]
        val meanFinal = finalEquities.average()
        val expectedReturnPct = ((meanFinal - config.initialCapital) / config.initialCapital) * 100.0
        val ddMean = maxDrawdowns.average()
        val dd95 = sortedDrawdowns[(sims * 0.95).toInt().coerceIn(0, sims - 1)]
        val profitFactor = if (totalGrossLoss > 0.0) totalGrossWin / totalGrossLoss else 99.0

        val histogram = buildHistogram(sortedEquities, buckets = 10)

        MonteCarloResult(
            simulationsCount = sims,
            expectedReturnPct = expectedReturnPct,
            medianFinalEquity = medianEquity,
            percentile5Equity = p5Equity,
            percentile95Equity = p95Equity,
            maxDrawdownMeanPct = ddMean,
            maxDrawdown95Pct = dd95,
            profitFactor = profitFactor,
            riskOfRuinPct = (ruinCount.toDouble() / sims) * 100.0,
            targetFirstProbabilityPct = (targetFirstCount.toDouble() / sims) * 100.0,
            stopLossFirstProbabilityPct = (stopFirstCount.toDouble() / sims) * 100.0,
            neitherProbabilityPct = (neitherCount.toDouble() / sims) * 100.0,
            sampleEquityPaths = samplePaths,
            finalEquityHistogram = histogram,
            isSimulated = true
        )
    }

    private fun nextGaussian(rng: Random): Double {
        val u1 = rng.nextDouble().coerceAtLeast(1e-9)
        val u2 = rng.nextDouble()
        return sqrt(-2.0 * kotlin.math.ln(u1)) * kotlin.math.cos(2.0 * Math.PI * u2)
    }

    private fun buildHistogram(sorted: DoubleArray, buckets: Int): List<Pair<String, Int>> {
        if (sorted.isEmpty()) return emptyList()
        val minVal = sorted.first()
        val maxVal = sorted.last()
        if (maxVal <= minVal) return listOf("$${(minVal / 1000).toInt()}k" to sorted.size)
        val step = (maxVal - minVal) / buckets
        val counts = IntArray(buckets)
        for (v in sorted) {
            val idx = ((v - minVal) / step).toInt().coerceIn(0, buckets - 1)
            counts[idx]++
        }
        return (0 until buckets).map { b ->
            val mid = minVal + (b + 0.5) * step
            val label = "${(mid / 1000.0).toInt()}k"
            label to counts[b]
        }
    }
}
