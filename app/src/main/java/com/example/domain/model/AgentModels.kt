package com.example.domain.model

enum class AgentRole(val title: String, val code: String, val responsibility: String) {
    CHART_SCANNER("Chart Scanner Agent", "AGT-01", "Scans multi-market universe for candlestick patterns, RSI, MACD, EMA/SMA, VWAP, and breakouts."),
    NEWS_MONITOR("News Monitor Agent", "AGT-02", "Ingests real-time news, FOMC/macro events, and evaluates sentiment impact on active symbols."),
    ENTRY_FINDER("Entry Finder Agent", "AGT-03", "Pinpoints optimal entry zones using VWAP pullbacks, orderbook liquidity, and structure."),
    EXIT_PLANNER("Exit Planner Agent", "AGT-04", "Computes dynamic T1/T2 take-profit targets at key resistance/support and ATR multiples."),
    RISK_MANAGER("Risk Manager Agent", "AGT-05", "Validates stop-loss distance, max daily loss, drawdown limits, and portfolio exposure."),
    BUDGET_MANAGER("Budget Manager Agent", "AGT-06", "Calculates exact position size and capital allocation per configured risk-per-trade %."),
    ORDER_EXECUTOR("Order Executor Agent", "AGT-07", "Routes validated paper or broker orders with slippage/fee checks and live-trade safeguards."),
    PRICE_ALERT("Price Alert Agent", "AGT-08", "Monitors real-time WebSocket ticks against user thresholds and volatility spikes."),
    EARNINGS_ANALYZER("Earnings Analyzer Agent", "AGT-09", "Evaluates earnings schedules, surprise risk, and fundamental catalysts."),
    MARKET_TREND("Market Trend Agent", "AGT-10", "Classifies macro regime (Trending Bull/Bear, High-Vol Range) across benchmark assets."),
    TRADE_PERFORMANCE("Trade Performance Agent", "AGT-11", "Audits closed trade journal, win rate, profit factor, and execution weaknesses.")
}

enum class AgentStatus(val label: String) {
    IDLE("IDLE"),
    RUNNING("RUNNING"),
    ACTIVE_MONITORING("LIVE"),
    ALERT("ALERT"),
    BLOCKED("BLOCKED"),
    ERROR("ERROR")
}

data class AgentReport(
    val role: AgentRole,
    val status: AgentStatus,
    val lastRunMs: Long,
    val inputSummary: String,
    val outputSummary: String,
    val logs: List<String>,
    val accuracyScore: Double,
    val executionTimeMs: Long,
    val signalBias: String
)

data class OrchestratorConsensus(
    val symbol: String,
    val finalDecision: String,
    val consensusScore: Int,
    val conflictingSignalsResolved: List<String>,
    val tradeSignal: TradeSignal?,
    val agentReports: List<AgentReport>,
    val isSampleAiSynthesis: Boolean = true,
    val generatedAtMs: Long = System.currentTimeMillis()
)
