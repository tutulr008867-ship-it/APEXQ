package com.example.data.local

import android.content.Context
import com.example.data.ai.AiRepository
import com.example.data.ai.PlaceholderAiRepository
import com.example.data.network.BrokerOrderResponse
import com.example.data.network.CandleFetchResult
import com.example.data.network.MarketRestDataSource
import com.example.data.network.MarketUniverseSeed
import com.example.data.network.WebSocketMarketStreamClient
import com.example.domain.model.AssetClass
import com.example.domain.model.EconomicEvent
import com.example.domain.model.ExecutionMode
import com.example.domain.model.MarketDepth
import com.example.domain.model.MarketTick
import com.example.domain.model.NewsIntelItem
import com.example.domain.model.OrderSide
import com.example.domain.model.OrderType
import com.example.domain.model.Timeframe
import com.example.domain.quant.RiskEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import kotlin.math.abs

class TradingRepository(
    private val db: AppDatabase,
    val preferences: PreferencesRepository,
    val wsClient: WebSocketMarketStreamClient,
    val restDataSource: MarketRestDataSource,
    val aiRepository: AiRepository
) {
    constructor(context: Context, scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) : this(
        db = AppDatabase.getInstance(context),
        preferences = PreferencesRepository(context),
        wsClient = WebSocketMarketStreamClient(scope = scope),
        restDataSource = MarketRestDataSource(),
        aiRepository = PlaceholderAiRepository()
    )

    val accountFlow: Flow<TraderAccountEntity?> = db.traderAccountDao().observeAccount()
    val positionsFlow: Flow<List<PositionEntity>> = db.positionDao().observePositions()
    val ordersFlow: Flow<List<OrderEntity>> = db.orderDao().observeOrders()
    val journalFlow: Flow<List<TradeJournalEntity>> = db.tradeJournalDao().observeJournal()
    val riskConfigFlow: Flow<RiskConfigEntity?> = db.riskConfigDao().observeRiskConfig()
    val alertsFlow: Flow<List<PriceAlertEntity>> = db.priceAlertDao().observeAlerts()
    val universeFlow: Flow<List<WatchlistSymbolEntity>> = db.watchlistDao().observeUniverse()
    val simulationRunsFlow: Flow<List<SimulationRunEntity>> = db.simulationRunDao().observeRuns()

    suspend fun ensureSeededDefaults() = withContext(Dispatchers.IO) {
        if (db.riskConfigDao().getRiskConfigSync() == null) {
            db.riskConfigDao().upsertRiskConfig(RiskConfigEntity())
        }
        if (db.watchlistDao().countSymbols() == 0) {
            db.watchlistDao().insertSymbols(MarketUniverseSeed.defaultSymbols())
        } else {
            // Ensure Energy & Metal pairs are always present and categorized properly on upgrades
            MarketUniverseSeed.commodityPairs().forEach { db.watchlistDao().upsertSymbol(it) }
        }
    }

    suspend fun getAccountSync(): TraderAccountEntity? = withContext(Dispatchers.IO) {
        db.traderAccountDao().getAccount()
    }

    suspend fun registerOrAuthenticateOperator(operatorName: String, passcode: String): Result<TraderAccountEntity> =
        withContext(Dispatchers.IO) {
            try {
                require(passcode.length >= 4) { "Passcode must be at least 4 characters." }
                val existing = db.traderAccountDao().getAccount()
                val hash = sha256(passcode)
                if (existing == null) {
                    val created = TraderAccountEntity(
                        operatorName = operatorName.ifBlank { "Desk Operator" },
                        passcodeHash = hash,
                        startingCapital = 100_000.0,
                        availableCash = 100_000.0,
                        realizedPnlTotal = 0.0,
                        createdAtMs = System.currentTimeMillis(),
                        lastAuthenticatedAtMs = System.currentTimeMillis()
                    )
                    db.traderAccountDao().upsertAccount(created)
                    Result.success(created)
                } else if (existing.passcodeHash == hash) {
                    db.traderAccountDao().updateLastAuthenticated(System.currentTimeMillis())
                    Result.success(existing.copy(lastAuthenticatedAtMs = System.currentTimeMillis()))
                } else {
                    Result.failure(IllegalArgumentException("Invalid operator passcode."))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun addSymbolToUniverse(symbol: String, assetClass: AssetClass, displayName: String) =
        withContext(Dispatchers.IO) {
            val clean = symbol.trim().uppercase()
            if (clean.isBlank()) return@withContext
            val currentCount = db.watchlistDao().countSymbols()
            if (currentCount >= 1000) return@withContext
            db.watchlistDao().upsertSymbol(
                WatchlistSymbolEntity(
                    symbol = clean,
                    displayName = displayName.ifBlank { clean },
                    assetClass = assetClass.name,
                    exchange = if (assetClass == AssetClass.CRYPTO) "COINBASE WS" else "MULTI-MKT",
                    enabled = true
                )
            )
        }

    suspend fun expandInstitutionalUniverse(): Int = withContext(Dispatchers.IO) {
        val current = db.watchlistDao().countSymbols()
        if (current < 1000) {
            db.watchlistDao().insertSymbols(MarketUniverseSeed.expandedInstitutionalTickers)
        }
        db.watchlistDao().countSymbols()
    }

    suspend fun removeUniverseSymbol(symbol: String) = withContext(Dispatchers.IO) {
        db.watchlistDao().deleteSymbol(symbol)
    }

    suspend fun getEnabledUniverseSync(): List<WatchlistSymbolEntity> = withContext(Dispatchers.IO) {
        db.watchlistDao().getEnabledUniverseSync()
    }

    suspend fun fetchCandles(symbol: String, assetClass: AssetClass, timeframe: Timeframe): CandleFetchResult =
        restDataSource.fetchCandles(symbol, assetClass, timeframe)

    suspend fun fetchOrderBookDepth(symbol: String, assetClass: AssetClass): MarketDepth? =
        restDataSource.fetchOrderBookDepth(symbol, assetClass)

    suspend fun fetchFinancialNews(): List<NewsIntelItem> = restDataSource.fetchFinancialNews()

    suspend fun fetchCalendar(): List<EconomicEvent> = restDataSource.fetchEarningsAndEconomicCalendar()

    suspend fun saveRiskConfig(config: RiskConfigEntity) = withContext(Dispatchers.IO) {
        db.riskConfigDao().upsertRiskConfig(config.copy(updatedAtMs = System.currentTimeMillis()))
    }

    suspend fun addPriceAlert(symbol: String, targetPrice: Double, conditionAbove: Boolean) =
        withContext(Dispatchers.IO) {
            db.priceAlertDao().insertAlert(
                PriceAlertEntity(
                    symbol = symbol,
                    targetPrice = targetPrice,
                    conditionAbove = conditionAbove
                )
            )
        }

    suspend fun deletePriceAlert(id: Long) = withContext(Dispatchers.IO) {
        db.priceAlertDao().deleteAlert(id)
    }

    suspend fun evaluateLivePriceAlerts(ticks: Map<String, MarketTick>): List<PriceAlertEntity> =
        withContext(Dispatchers.IO) {
            val armed = db.priceAlertDao().getActiveAlertsSync()
            val triggeredNow = mutableListOf<PriceAlertEntity>()
            val now = System.currentTimeMillis()
            for (alert in armed) {
                val tick = ticks[alert.symbol] ?: continue
                val hit = if (alert.conditionAbove) tick.price >= alert.targetPrice else tick.price <= alert.targetPrice
                if (hit) {
                    db.priceAlertDao().markTriggered(alert.id, now)
                    triggeredNow.add(alert.copy(triggered = true, triggeredAtMs = now))
                }
            }
            triggeredNow
        }

    suspend fun executeOrder(
        symbol: String,
        assetClass: AssetClass,
        side: OrderSide,
        orderType: OrderType,
        quantity: Double,
        marketPrice: Double,
        limitOrTriggerPrice: Double?,
        stopLoss: Double,
        takeProfit: Double,
        executionMode: ExecutionMode,
        strategyTag: String = "Multi-Agent Desk"
    ): Result<String> = withContext(Dispatchers.IO) {
        val account = db.traderAccountDao().getAccount()
            ?: return@withContext Result.failure(IllegalStateException("Operator not authenticated."))
        val riskConfig = db.riskConfigDao().getRiskConfigSync() ?: RiskConfigEntity()
        val positions = db.positionDao().getPositionsSync()
        val journal = db.tradeJournalDao().getJournalSync()

        if (executionMode == ExecutionMode.LIVE_ALPACA && !riskConfig.liveTradingAuthorized) {
            return@withContext Result.failure(
                SecurityException("Live trading is disabled by default. Authorize Live Trading in Risk & Broker Settings first.")
            )
        }

        val dayStartMs = System.currentTimeMillis() - 86_400_000L
        val todayTrades = db.orderDao().countFilledOrdersSince(dayStartMs)
        val todayPnl = journal.filter { it.closedAtMs >= dayStartMs }.sumOf { it.netPnl }
        val equity = account.availableCash + positions.sumOf { it.quantity * it.averageEntryPrice }
        val effectivePrice = if (orderType == OrderType.LIMIT && limitOrTriggerPrice != null) {
            limitOrTriggerPrice
        } else {
            marketPrice
        }

        val validation = RiskEngine.validateOrder(
            symbol = symbol,
            side = side,
            quantity = quantity,
            entryPrice = effectivePrice,
            stopLossPrice = stopLoss,
            accountEquity = equity,
            availableCash = account.availableCash,
            todayRealizedPnl = todayPnl,
            todayTradeCount = todayTrades,
            existingPositions = positions,
            riskConfig = riskConfig
        )

        if (!validation.allowed) {
            db.orderDao().insertOrder(
                OrderEntity(
                    symbol = symbol,
                    side = side.name,
                    orderType = orderType.name,
                    quantity = quantity,
                    requestedPrice = effectivePrice,
                    filledPrice = 0.0,
                    stopLoss = stopLoss,
                    takeProfit = takeProfit,
                    feePaid = 0.0,
                    slippageCost = 0.0,
                    status = "REJECTED",
                    executionMode = executionMode.name,
                    rejectReason = validation.reason,
                    createdAtMs = System.currentTimeMillis()
                )
            )
            return@withContext Result.failure(IllegalArgumentException(validation.reason))
        }

        // If Alpaca Broker mode selected, route through Alpaca REST API
        var brokerOrderId: String? = null
        if (executionMode == ExecutionMode.LIVE_ALPACA || (restDataSource.hasAlpacaKeys() && executionMode != ExecutionMode.PAPER)) {
            val brokerResp: BrokerOrderResponse = restDataSource.submitAlpacaOrder(
                symbol = symbol,
                qty = quantity,
                side = side.name,
                orderType = orderType.name,
                limitPrice = limitOrTriggerPrice,
                liveMode = executionMode == ExecutionMode.LIVE_ALPACA
            )
            if (!brokerResp.success) {
                return@withContext Result.failure(IllegalStateException(brokerResp.message))
            }
            brokerOrderId = brokerResp.brokerOrderId
        }

        // Apply realistic fee (5 bps) and slippage (2 bps for market)
        val slippageBps = if (orderType == OrderType.MARKET) 0.0002 else 0.0
        val filledPrice = if (side == OrderSide.BUY) effectivePrice * (1.0 + slippageBps) else effectivePrice * (1.0 - slippageBps)
        val notional = filledPrice * quantity
        val fee = notional * 0.0005
        val slipCost = abs(filledPrice - effectivePrice) * quantity

        val status = if (orderType == OrderType.LIMIT && limitOrTriggerPrice != null &&
            ((side == OrderSide.BUY && limitOrTriggerPrice < marketPrice) || (side == OrderSide.SELL && limitOrTriggerPrice > marketPrice))
        ) {
            "OPEN"
        } else {
            "FILLED"
        }

        db.orderDao().insertOrder(
            OrderEntity(
                symbol = symbol,
                side = side.name,
                orderType = orderType.name,
                quantity = quantity,
                requestedPrice = effectivePrice,
                filledPrice = if (status == "FILLED") filledPrice else 0.0,
                stopLoss = stopLoss,
                takeProfit = takeProfit,
                feePaid = if (status == "FILLED") fee else 0.0,
                slippageCost = if (status == "FILLED") slipCost else 0.0,
                status = status,
                executionMode = executionMode.name,
                brokerOrderId = brokerOrderId,
                createdAtMs = System.currentTimeMillis()
            )
        )

        if (status == "FILLED") {
            val existingPos = db.positionDao().getPositionBySymbol(symbol)
            if (existingPos == null) {
                db.positionDao().upsertPosition(
                    PositionEntity(
                        symbol = symbol,
                        assetClass = assetClass.name,
                        side = side.name,
                        quantity = quantity,
                        averageEntryPrice = filledPrice,
                        stopLoss = stopLoss,
                        takeProfit = takeProfit,
                        executionMode = executionMode.name,
                        openedAtMs = System.currentTimeMillis()
                    )
                )
                db.traderAccountDao().updateBalances(
                    cash = (account.availableCash - notional - fee).coerceAtLeast(0.0),
                    realizedPnl = account.realizedPnlTotal - fee
                )
            } else if (existingPos.side == side.name) {
                val newQty = existingPos.quantity + quantity
                val newAvg = ((existingPos.averageEntryPrice * existingPos.quantity) + (filledPrice * quantity)) / newQty
                db.positionDao().upsertPosition(
                    existingPos.copy(quantity = newQty, averageEntryPrice = newAvg, stopLoss = stopLoss, takeProfit = takeProfit)
                )
                db.traderAccountDao().updateBalances(
                    cash = (account.availableCash - notional - fee).coerceAtLeast(0.0),
                    realizedPnl = account.realizedPnlTotal - fee
                )
            } else {
                // Closing / reducing existing opposite position -> record in Trade Journal!
                val closeQty = minOf(existingPos.quantity, quantity)
                val grossPnl = if (existingPos.side == OrderSide.BUY.name) {
                    (filledPrice - existingPos.averageEntryPrice) * closeQty
                } else {
                    (existingPos.averageEntryPrice - filledPrice) * closeQty
                }
                val netPnl = grossPnl - fee
                val riskDist = abs(existingPos.averageEntryPrice - existingPos.stopLoss).coerceAtLeast(1e-6)
                val rrActual = (grossPnl / closeQty) / riskDist
                db.tradeJournalDao().insertTrade(
                    TradeJournalEntity(
                        symbol = symbol,
                        side = existingPos.side,
                        strategyTag = strategyTag,
                        entryPrice = existingPos.averageEntryPrice,
                        exitPrice = filledPrice,
                        quantity = closeQty,
                        grossPnl = grossPnl,
                        feesAndSlippage = fee + slipCost,
                        netPnl = netPnl,
                        riskRewardActual = rrActual,
                        agentAttribution = "Order Executor + Risk Manager",
                        notes = "Closed via ${orderType.label} order",
                        openedAtMs = existingPos.openedAtMs,
                        closedAtMs = System.currentTimeMillis()
                    )
                )
                val remainingQty = existingPos.quantity - closeQty
                if (remainingQty <= 1e-8) {
                    db.positionDao().deletePosition(symbol)
                } else {
                    db.positionDao().upsertPosition(existingPos.copy(quantity = remainingQty))
                }
                val returnedCash = (existingPos.averageEntryPrice * closeQty) + netPnl
                db.traderAccountDao().updateBalances(
                    cash = account.availableCash + returnedCash,
                    realizedPnl = account.realizedPnlTotal + netPnl
                )
            }
        }

        Result.success("$status: ${side.name} ${"%.4f".format(quantity)} $symbol @ $${"%.2f".format(filledPrice)}")
    }

    suspend fun closePositionAtMarket(position: PositionEntity, livePrice: Double): Result<String> {
        val closeSide = if (position.side == OrderSide.BUY.name) OrderSide.SELL else OrderSide.BUY
        val account = db.traderAccountDao().getAccount()
            ?: return Result.failure(IllegalStateException("Not authenticated"))
        val fee = livePrice * position.quantity * 0.0005
        val grossPnl = if (position.side == OrderSide.BUY.name) {
            (livePrice - position.averageEntryPrice) * position.quantity
        } else {
            (position.averageEntryPrice - livePrice) * position.quantity
        }
        val netPnl = grossPnl - fee
        val riskDist = abs(position.averageEntryPrice - position.stopLoss).coerceAtLeast(1e-6)
        val rrActual = (grossPnl / position.quantity) / riskDist

        db.orderDao().insertOrder(
            OrderEntity(
                symbol = position.symbol,
                side = closeSide.name,
                orderType = OrderType.MARKET.name,
                quantity = position.quantity,
                requestedPrice = livePrice,
                filledPrice = livePrice,
                stopLoss = position.stopLoss,
                takeProfit = position.takeProfit,
                feePaid = fee,
                slippageCost = 0.0,
                status = "FILLED",
                executionMode = position.executionMode,
                createdAtMs = System.currentTimeMillis()
            )
        )
        db.tradeJournalDao().insertTrade(
            TradeJournalEntity(
                symbol = position.symbol,
                side = position.side,
                strategyTag = "Desk Close",
                entryPrice = position.averageEntryPrice,
                exitPrice = livePrice,
                quantity = position.quantity,
                grossPnl = grossPnl,
                feesAndSlippage = fee,
                netPnl = netPnl,
                riskRewardActual = rrActual,
                agentAttribution = "Exit Planner + Order Executor",
                notes = "Closed at market",
                openedAtMs = position.openedAtMs,
                closedAtMs = System.currentTimeMillis()
            )
        )
        db.positionDao().deletePosition(position.symbol)
        val returnedCash = (position.averageEntryPrice * position.quantity) + netPnl
        db.traderAccountDao().updateBalances(
            cash = account.availableCash + returnedCash,
            realizedPnl = account.realizedPnlTotal + netPnl
        )
        return Result.success("Closed ${position.symbol} for ${if (netPnl >= 0) "+" else ""}$${"%.2f".format(netPnl)}")
    }

    suspend fun updateJournalNotes(entryId: Long, notes: String) = withContext(Dispatchers.IO) {
        db.tradeJournalDao().updateNotes(entryId, notes)
    }

    suspend fun saveSimulationRun(
        runType: String,
        symbol: String,
        summaryTitle: String,
        returnPct: Double,
        maxDrawdownPct: Double,
        profitFactor: Double,
        count: Int
    ) = withContext(Dispatchers.IO) {
        db.simulationRunDao().insertRun(
            SimulationRunEntity(
                runType = runType,
                symbol = symbol,
                summaryTitle = summaryTitle,
                expectedOrTotalReturnPct = returnPct,
                maxDrawdownPct = maxDrawdownPct,
                profitFactor = profitFactor,
                sampleOrSimCount = count
            )
        )
    }

    suspend fun resetPaperAccount(startingCapital: Double = 100_000.0) = withContext(Dispatchers.IO) {
        db.positionDao().clearAll()
        db.traderAccountDao().updateBalances(cash = startingCapital, realizedPnl = 0.0)
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(("apexquant_salt_$input").toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
