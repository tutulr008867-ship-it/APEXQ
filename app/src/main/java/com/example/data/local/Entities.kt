package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "trader_accounts")
data class TraderAccountEntity(
    @PrimaryKey val accountId: String = "primary_operator",
    val operatorName: String = "Desk Operator",
    val passcodeHash: String = "",
    val startingCapital: Double = 100_000.0,
    val availableCash: Double = 100_000.0,
    val realizedPnlTotal: Double = 0.0,
    val createdAtMs: Long = System.currentTimeMillis(),
    val lastAuthenticatedAtMs: Long = 0L
)

@Entity(tableName = "positions")
data class PositionEntity(
    @PrimaryKey val symbol: String,
    val assetClass: String,
    val side: String,
    val quantity: Double,
    val averageEntryPrice: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val executionMode: String,
    val openedAtMs: Long
)

@Entity(tableName = "orders")
data class OrderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val symbol: String,
    val side: String,
    val orderType: String,
    val quantity: Double,
    val requestedPrice: Double,
    val filledPrice: Double,
    val stopLoss: Double,
    val takeProfit: Double,
    val feePaid: Double,
    val slippageCost: Double,
    val status: String,
    val executionMode: String,
    val brokerOrderId: String? = null,
    val rejectReason: String? = null,
    val createdAtMs: Long
)

@Entity(tableName = "trade_journal")
data class TradeJournalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val symbol: String,
    val side: String,
    val strategyTag: String,
    val entryPrice: Double,
    val exitPrice: Double,
    val quantity: Double,
    val grossPnl: Double,
    val feesAndSlippage: Double,
    val netPnl: Double,
    val riskRewardActual: Double,
    val agentAttribution: String,
    val notes: String,
    val openedAtMs: Long,
    val closedAtMs: Long
)

@Entity(tableName = "risk_config")
data class RiskConfigEntity(
    @PrimaryKey val id: Int = 1,
    val riskPerTradePct: Double = 1.0,
    val maxDailyLossPct: Double = 3.0,
    val maxDrawdownPct: Double = 10.0,
    val maxPortfolioExposurePct: Double = 60.0,
    val maxDailyTrades: Int = 20,
    val maxCorrelationThreshold: Double = 0.80,
    val emergencyTradingLock: Boolean = false,
    val liveTradingAuthorized: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "price_alerts")
data class PriceAlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val symbol: String,
    val targetPrice: Double,
    val conditionAbove: Boolean,
    val triggered: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val triggeredAtMs: Long? = null
)

@Entity(tableName = "watchlist_symbols")
data class WatchlistSymbolEntity(
    @PrimaryKey val symbol: String,
    val displayName: String,
    val assetClass: String,
    val exchange: String,
    val enabled: Boolean = true,
    val addedAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "simulation_runs")
data class SimulationRunEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val runType: String, // "BACKTEST" or "MONTE_CARLO"
    val symbol: String,
    val summaryTitle: String,
    val expectedOrTotalReturnPct: Double,
    val maxDrawdownPct: Double,
    val profitFactor: Double,
    val sampleOrSimCount: Int,
    val createdAtMs: Long = System.currentTimeMillis()
)
