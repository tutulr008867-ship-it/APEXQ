package com.example.domain.model

enum class OrderType(val label: String) {
    MARKET("Market"),
    LIMIT("Limit"),
    STOP_LOSS("Stop-Loss"),
    TAKE_PROFIT("Take-Profit")
}

enum class OrderSide(val label: String) {
    BUY("BUY"),
    SELL("SELL")
}

enum class OrderStatus(val label: String) {
    OPEN("OPEN"),
    FILLED("FILLED"),
    CANCELLED("CANCELLED"),
    REJECTED("REJECTED")
}

enum class ExecutionMode(val label: String) {
    PAPER("Paper Desk"),
    LIVE_ALPACA("Alpaca Live")
}

enum class BacktestStrategy(val label: String, val description: String) {
    EMA_CROSS("EMA 9/21 Crossover", "Long when EMA9 crosses above EMA21 with VWAP confirmation"),
    RSI_MEAN_REVERSION("RSI(14) Mean Reversion", "Enter on oversold <30 / overbought >70 reversal candle"),
    VWAP_BREAKOUT("VWAP + Volume Breakout", "Enter on candle break above resistance + VWAP & >1.5x vol"),
    MACD_MOMENTUM("MACD Histogram Flip", "Trade MACD line/signal cross aligned with SMA50 trend")
}

data class BacktestConfig(
    val symbol: String,
    val timeframe: Timeframe,
    val strategy: BacktestStrategy,
    val initialCapital: Double = 100_000.0,
    val positionSizePct: Double = 10.0,
    val stopLossPct: Double = 2.0,
    val takeProfitPct: Double = 4.0,
    val feeBps: Double = 5.0,
    val slippageBps: Double = 3.0,
    val startIndex: Int = 0,
    val endIndex: Int = Int.MAX_VALUE
)

data class BacktestTrade(
    val entryTimeMs: Long,
    val exitTimeMs: Long,
    val side: OrderSide,
    val entryPrice: Double,
    val exitPrice: Double,
    val quantity: Double,
    val grossPnl: Double,
    val feesAndSlippage: Double,
    val netPnl: Double,
    val exitReason: String
)

data class BacktestResult(
    val symbol: String,
    val strategy: BacktestStrategy,
    val timeframe: Timeframe,
    val initialCapital: Double,
    val finalCapital: Double,
    val totalReturnPct: Double,
    val winRatePct: Double,
    val profitFactor: Double,
    val maxDrawdownPct: Double,
    val totalTrades: Int,
    val trades: List<BacktestTrade>,
    val equityCurve: List<Double>,
    val feesAndSlippageTotal: Double,
    val lookAheadBiasPrevented: Boolean = true
)

data class MonteCarloConfig(
    val numSimulations: Int = 10_000,
    val tradesPerRun: Int = 50,
    val initialCapital: Double = 100_000.0,
    val riskPerTradePct: Double = 1.0,
    val winProbability: Double = 0.54,
    val rewardToRiskRatio: Double = 2.1,
    val ruinDrawdownPct: Double = 25.0,
    val maxBarsToHorizon: Int = 30
)

data class MonteCarloResult(
    val simulationsCount: Int,
    val expectedReturnPct: Double,
    val medianFinalEquity: Double,
    val percentile5Equity: Double,
    val percentile95Equity: Double,
    val maxDrawdownMeanPct: Double,
    val maxDrawdown95Pct: Double,
    val profitFactor: Double,
    val riskOfRuinPct: Double,
    val targetFirstProbabilityPct: Double,
    val stopLossFirstProbabilityPct: Double,
    val neitherProbabilityPct: Double,
    val sampleEquityPaths: List<List<Double>>,
    val finalEquityHistogram: List<Pair<String, Int>>,
    val isSimulated: Boolean = true
)

data class RiskValidationResult(
    val allowed: Boolean,
    val reason: String,
    val maxAllowedPositionValue: Double,
    val calculatedPositionQty: Double,
    val estimatedRiskDollars: Double
)

data class TerminalEntry(
    val id: Long = System.nanoTime(),
    val timestampMs: Long = System.currentTimeMillis(),
    val isUserCommand: Boolean,
    val text: String,
    val isSampleAi: Boolean = false
)
