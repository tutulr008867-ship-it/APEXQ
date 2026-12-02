package com.example.domain.quant

import com.example.domain.model.BacktestConfig
import com.example.domain.model.BacktestResult
import com.example.domain.model.BacktestStrategy
import com.example.domain.model.BacktestTrade
import com.example.domain.model.Candle
import com.example.domain.model.OrderSide
import kotlin.math.max
import kotlin.math.min

object BacktestEngine {

    /**
     * Executes a historical strategy backtest with strict prevention of look-ahead bias.
     * Signals at bar [i] only inspect closed bars [0..i] and execute at bar [i+1] open
     * with realistic slippage (bps) and transaction fees (bps).
     */
    fun runBacktest(candles: List<Candle>, config: BacktestConfig): BacktestResult {
        if (candles.size < 35) {
            return BacktestResult(
                symbol = config.symbol,
                strategy = config.strategy,
                timeframe = config.timeframe,
                initialCapital = config.initialCapital,
                finalCapital = config.initialCapital,
                totalReturnPct = 0.0,
                winRatePct = 0.0,
                profitFactor = 0.0,
                maxDrawdownPct = 0.0,
                totalTrades = 0,
                trades = emptyList(),
                equityCurve = listOf(config.initialCapital),
                feesAndSlippageTotal = 0.0,
                lookAheadBiasPrevented = true
            )
        }

        val start = max(28, config.startIndex)
        val end = min(candles.lastIndex - 1, config.endIndex)
        val closes = candles.map { it.close }
        val ema9 = TechnicalIndicatorEngine.emaSeries(closes, 9)
        val ema21 = TechnicalIndicatorEngine.emaSeries(closes, 21)
        val sma50 = TechnicalIndicatorEngine.smaSeries(closes, min(50, closes.size))
        val rsi14 = TechnicalIndicatorEngine.rsiSeries(closes, 14)
        val macd = TechnicalIndicatorEngine.macdSeries(closes)
        val vwap = TechnicalIndicatorEngine.vwapSeries(candles)

        var capital = config.initialCapital
        var peakCapital = capital
        var maxDrawdownPct = 0.0
        var totalFeesSlippage = 0.0

        val trades = mutableListOf<BacktestTrade>()
        val equityCurve = mutableListOf(capital)

        var inPosition = false
        var activeSide = OrderSide.BUY
        var entryPrice = 0.0
        var entryTimeMs = 0L
        var qty = 0.0
        var stopPrice = 0.0
        var takeProfitPrice = 0.0

        val feeRate = config.feeBps / 10_000.0
        val slipRate = config.slippageBps / 10_000.0

        for (i in start..end) {
            val nextBar = candles[i + 1]

            // 1. If in position, evaluate intra-bar stop-loss / take-profit conservatively (stop-first)
            if (inPosition) {
                var exitRawPrice: Double? = null
                var exitReason = ""
                if (activeSide == OrderSide.BUY) {
                    if (nextBar.low <= stopPrice) {
                        exitRawPrice = stopPrice
                        exitReason = "Stop-Loss"
                    } else if (nextBar.high >= takeProfitPrice) {
                        exitRawPrice = takeProfitPrice
                        exitReason = "Take-Profit"
                    }
                } else {
                    if (nextBar.high >= stopPrice) {
                        exitRawPrice = stopPrice
                        exitReason = "Stop-Loss"
                    } else if (nextBar.low <= takeProfitPrice) {
                        exitRawPrice = takeProfitPrice
                        exitReason = "Take-Profit"
                    }
                }

                if (exitRawPrice != null) {
                    val effectiveExit = if (activeSide == OrderSide.BUY) {
                        exitRawPrice * (1.0 - slipRate)
                    } else {
                        exitRawPrice * (1.0 + slipRate)
                    }
                    val grossPnl = if (activeSide == OrderSide.BUY) {
                        (effectiveExit - entryPrice) * qty
                    } else {
                        (entryPrice - effectiveExit) * qty
                    }
                    val entryFee = entryPrice * qty * feeRate
                    val exitFee = effectiveExit * qty * feeRate
                    val slipCost = (entryPrice * slipRate + exitRawPrice * slipRate) * qty
                    val netPnl = grossPnl - entryFee - exitFee
                    totalFeesSlippage += (entryFee + exitFee + slipCost)
                    capital += netPnl

                    trades.add(
                        BacktestTrade(
                            entryTimeMs = entryTimeMs,
                            exitTimeMs = nextBar.timestampMs,
                            side = activeSide,
                            entryPrice = entryPrice,
                            exitPrice = effectiveExit,
                            quantity = qty,
                            grossPnl = grossPnl,
                            feesAndSlippage = entryFee + exitFee + slipCost,
                            netPnl = netPnl,
                            exitReason = exitReason
                        )
                    )
                    inPosition = false
                    peakCapital = max(peakCapital, capital)
                    val dd = if (peakCapital > 0) (peakCapital - capital) / peakCapital * 100.0 else 0.0
                    maxDrawdownPct = max(maxDrawdownPct, dd)
                    equityCurve.add(capital)
                    continue
                }
            }

            // 2. If flat, check strategy signal strictly on closed bar [i] (no look-ahead)
            if (!inPosition && capital > 0.0) {
                val signalSide = evaluateSignalAtBar(
                    i = i,
                    candles = candles,
                    strategy = config.strategy,
                    ema9 = ema9,
                    ema21 = ema21,
                    sma50 = sma50,
                    rsi14 = rsi14,
                    macdHist = macd.histogram,
                    vwap = vwap
                )
                if (signalSide != null) {
                    // Execute on nextBar.open with slippage
                    val rawEntry = nextBar.open
                    entryPrice = if (signalSide == OrderSide.BUY) {
                        rawEntry * (1.0 + slipRate)
                    } else {
                        rawEntry * (1.0 - slipRate)
                    }
                    val notional = capital * (config.positionSizePct / 100.0)
                    qty = if (entryPrice > 0) notional / entryPrice else 0.0
                    if (qty > 0.0) {
                        activeSide = signalSide
                        entryTimeMs = nextBar.timestampMs
                        stopPrice = if (signalSide == OrderSide.BUY) {
                            entryPrice * (1.0 - config.stopLossPct / 100.0)
                        } else {
                            entryPrice * (1.0 + config.stopLossPct / 100.0)
                        }
                        takeProfitPrice = if (signalSide == OrderSide.BUY) {
                            entryPrice * (1.0 + config.takeProfitPct / 100.0)
                        } else {
                            entryPrice * (1.0 - config.takeProfitPct / 100.0)
                        }
                        inPosition = true
                    }
                }
            }
            equityCurve.add(capital)
        }

        // Close any open trade at the final bar close
        if (inPosition) {
            val lastBar = candles[end + 1]
            val effectiveExit = if (activeSide == OrderSide.BUY) {
                lastBar.close * (1.0 - slipRate)
            } else {
                lastBar.close * (1.0 + slipRate)
            }
            val grossPnl = if (activeSide == OrderSide.BUY) {
                (effectiveExit - entryPrice) * qty
            } else {
                (entryPrice - effectiveExit) * qty
            }
            val fees = (entryPrice + effectiveExit) * qty * feeRate
            val slipCost = (entryPrice + lastBar.close) * slipRate * qty
            val netPnl = grossPnl - fees
            totalFeesSlippage += (fees + slipCost)
            capital += netPnl
            trades.add(
                BacktestTrade(
                    entryTimeMs = entryTimeMs,
                    exitTimeMs = lastBar.timestampMs,
                    side = activeSide,
                    entryPrice = entryPrice,
                    exitPrice = effectiveExit,
                    quantity = qty,
                    grossPnl = grossPnl,
                    feesAndSlippage = fees + slipCost,
                    netPnl = netPnl,
                    exitReason = "End of Window"
                )
            )
            equityCurve.add(capital)
        }

        val wins = trades.filter { it.netPnl > 0.0 }
        val losses = trades.filter { it.netPnl <= 0.0 }
        val winRate = if (trades.isNotEmpty()) (wins.size.toDouble() / trades.size) * 100.0 else 0.0
        val grossWin = wins.sumOf { it.netPnl }
        val grossLoss = losses.sumOf { kotlin.math.abs(it.netPnl) }
        val pf = when {
            grossLoss > 0.0 -> grossWin / grossLoss
            grossWin > 0.0 -> 99.0
            else -> 0.0
        }
        val totalReturnPct = ((capital - config.initialCapital) / config.initialCapital) * 100.0

        return BacktestResult(
            symbol = config.symbol,
            strategy = config.strategy,
            timeframe = config.timeframe,
            initialCapital = config.initialCapital,
            finalCapital = capital,
            totalReturnPct = totalReturnPct,
            winRatePct = winRate,
            profitFactor = pf,
            maxDrawdownPct = maxDrawdownPct,
            totalTrades = trades.size,
            trades = trades,
            equityCurve = equityCurve,
            feesAndSlippageTotal = totalFeesSlippage,
            lookAheadBiasPrevented = true
        )
    }

    private fun evaluateSignalAtBar(
        i: Int,
        candles: List<Candle>,
        strategy: BacktestStrategy,
        ema9: List<Double>,
        ema21: List<Double>,
        sma50: List<Double>,
        rsi14: List<Double>,
        macdHist: List<Double>,
        vwap: List<Double>
    ): OrderSide? {
        if (i < 2) return null
        val close = candles[i].close
        return when (strategy) {
            BacktestStrategy.EMA_CROSS -> {
                if (ema9[i - 1] <= ema21[i - 1] && ema9[i] > ema21[i] && close >= vwap[i]) {
                    OrderSide.BUY
                } else if (ema9[i - 1] >= ema21[i - 1] && ema9[i] < ema21[i] && close <= vwap[i]) {
                    OrderSide.SELL
                } else null
            }
            BacktestStrategy.RSI_MEAN_REVERSION -> {
                if (rsi14[i - 1] < 32.0 && rsi14[i] > rsi14[i - 1]) OrderSide.BUY
                else if (rsi14[i - 1] > 68.0 && rsi14[i] < rsi14[i - 1]) OrderSide.SELL
                else null
            }
            BacktestStrategy.VWAP_BREAKOUT -> {
                val prevHigh = candles.subList(max(0, i - 15), i).maxOf { it.high }
                val prevLow = candles.subList(max(0, i - 15), i).minOf { it.low }
                val avgVol = candles.subList(max(0, i - 15), i).map { it.volume }.average().coerceAtLeast(1.0)
                if (close > prevHigh && close > vwap[i] && candles[i].volume > avgVol * 1.2) OrderSide.BUY
                else if (close < prevLow && close < vwap[i] && candles[i].volume > avgVol * 1.2) OrderSide.SELL
                else null
            }
            BacktestStrategy.MACD_MOMENTUM -> {
                val trendBase = sma50[i].takeIf { !it.isNaN() } ?: close
                if (macdHist[i - 1] <= 0.0 && macdHist[i] > 0.0 && close > trendBase) OrderSide.BUY
                else if (macdHist[i - 1] >= 0.0 && macdHist[i] < 0.0 && close < trendBase) OrderSide.SELL
                else null
            }
        }
    }
}
