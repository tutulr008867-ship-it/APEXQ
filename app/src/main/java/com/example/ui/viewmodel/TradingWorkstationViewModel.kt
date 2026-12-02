package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.OrderEntity
import com.example.data.local.PositionEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.RiskConfigEntity
import com.example.data.local.SimulationRunEntity
import com.example.data.local.TradeJournalEntity
import com.example.data.local.TraderAccountEntity
import com.example.data.local.TradingRepository
import com.example.data.local.WatchlistSymbolEntity
import com.example.data.network.WsConnectionState
import com.example.domain.agents.MultiAgentOrchestrator
import com.example.domain.model.AssetClass
import com.example.domain.model.BacktestConfig
import com.example.domain.model.BacktestResult
import com.example.domain.model.BacktestStrategy
import com.example.domain.model.Candle
import com.example.domain.model.ChartTradeSignal
import com.example.domain.model.EconomicEvent
import com.example.domain.model.ExecutionMode
import com.example.domain.model.FeedStatus
import com.example.domain.model.MarketDepth
import com.example.domain.model.MarketTick
import com.example.domain.model.MonteCarloConfig
import com.example.domain.model.MonteCarloResult
import com.example.domain.model.NewsIntelItem
import com.example.domain.model.OrchestratorConsensus
import com.example.domain.model.OrderSide
import com.example.domain.model.OrderType
import com.example.domain.model.ScannerFilter
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.TerminalEntry
import com.example.domain.model.Timeframe
import com.example.domain.quant.BacktestEngine
import com.example.domain.quant.MonteCarloEngine
import com.example.domain.quant.RiskEngine
import com.example.domain.quant.TechnicalIndicatorEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class WorkstationTab(val label: String) {
    DESK("Desk"),
    SCANNER("Scanner"),
    AGENTS("Agents"),
    INTEL("Intel"),
    QUANT("Quant Lab"),
    TERMINAL("Risk & Terminal")
}

data class ReplayState(
    val isPlaying: Boolean = false,
    val speedMultiplier: Int = 1,
    val currentBarIndex: Int = 35,
    val replayCash: Double = 100_000.0,
    val replayPositionQty: Double = 0.0,
    val replayPositionEntry: Double = 0.0,
    val replayRealizedPnl: Double = 0.0,
    val replayTradesCount: Int = 0
)

data class WorkstationUiState(
    val isAuthenticated: Boolean = false,
    val hasExistingAccount: Boolean = false,
    val authError: String? = null,
    val activeTab: WorkstationTab = WorkstationTab.DESK,
    val selectedSymbol: String = "BTC-USD",
    val selectedAssetClass: AssetClass = AssetClass.CRYPTO,
    val selectedTimeframe: Timeframe = Timeframe.M15,
    val candles: List<Candle> = emptyList(),
    val candlesFeedStatus: FeedStatus = FeedStatus.OFFLINE,
    val candlesSourceName: String = "Connecting...",
    val candlesNote: String? = null,
    val isLoadingCandles: Boolean = false,
    val activeChartSignal: ChartTradeSignal? = null,
    val timeframeSignals: Map<Timeframe, ChartTradeSignal> = emptyMap(),
    val isLoadingAllTimeframeSignals: Boolean = false,
    val marketDepth: MarketDepth? = null,
    val scannerSnapshots: List<TechnicalSnapshot> = emptyList(),
    val isScanningUniverse: Boolean = false,
    val scanProgressText: String = "",
    val scannerFilter: ScannerFilter = ScannerFilter.ALL,
    val scannerAssetFilter: AssetClass? = null,
    val scannerQuery: String = "",
    val selectedOpportunity: TechnicalSnapshot? = null,
    val orchestratorConsensus: OrchestratorConsensus? = null,
    val newsItems: List<NewsIntelItem> = emptyList(),
    val economicCalendar: List<EconomicEvent> = emptyList(),
    val isLoadingIntel: Boolean = false,
    val backtestResult: BacktestResult? = null,
    val isRunningBacktest: Boolean = false,
    val replayState: ReplayState = ReplayState(),
    val monteCarloResult: MonteCarloResult? = null,
    val isRunningMonteCarlo: Boolean = false,
    val terminalEntries: List<TerminalEntry> = listOf(
        TerminalEntry(
            isUserCommand = false,
            text = "APEXQUANT WORKSTATION TERMINAL v1.0 READY\nType 'help' for live market commands or ask any question (AI queries route via AiRepository)."
        )
    ),
    val statusBanner: String? = null,
    val triggeredAlertBanner: String? = null
)

class TradingWorkstationViewModel @JvmOverloads constructor(
    application: Application
) : AndroidViewModel(application) {

    private val repository = TradingRepository(application, viewModelScope)
    private val orchestrator = MultiAgentOrchestrator(repository.aiRepository)

    private val _uiState = MutableStateFlow(WorkstationUiState())
    val uiState: StateFlow<WorkstationUiState> = _uiState.asStateFlow()

    val ticks: StateFlow<Map<String, MarketTick>> = repository.wsClient.ticks
    val coinbaseWsState: StateFlow<WsConnectionState> = repository.wsClient.coinbaseState
    val finnhubWsState: StateFlow<WsConnectionState> = repository.wsClient.finnhubState
    val lastLatencyMicros: StateFlow<Long> = repository.wsClient.lastLatencyMicros
    val messagesPerSecond: StateFlow<Int> = repository.wsClient.messagesPerSecond

    val account: StateFlow<TraderAccountEntity?> = repository.accountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val positions: StateFlow<List<PositionEntity>> = repository.positionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val orders: StateFlow<List<OrderEntity>> = repository.ordersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val journal: StateFlow<List<TradeJournalEntity>> = repository.journalFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val riskConfig: StateFlow<RiskConfigEntity> = repository.riskConfigFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), RiskConfigEntity())
        .let { flow ->
            val mapped = MutableStateFlow(RiskConfigEntity())
            viewModelScope.launch { flow.collectLatest { if (it != null) mapped.value = it } }
            mapped.asStateFlow()
        }
    val alerts: StateFlow<List<PriceAlertEntity>> = repository.alertsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val universe: StateFlow<List<WatchlistSymbolEntity>> = repository.universeFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val simulationRuns: StateFlow<List<SimulationRunEntity>> = repository.simulationRunsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val showEma = repository.preferences.showEma.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    val showVwap = repository.preferences.showVwap.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    val showRsi = repository.preferences.showRsi.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)
    val showMacd = repository.preferences.showMacd.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val hasFinnhubKey: Boolean get() = repository.restDataSource.hasFinnhubKey()
    val hasAlpacaKeys: Boolean get() = repository.restDataSource.hasAlpacaKeys()
    val isFirebaseAiConnected: Boolean get() = repository.aiRepository.isFirebaseAiConnected

    private var replayJob: Job? = null
    private var liveCandleSyncJob: Job? = null
    private var alertMonitorJob: Job? = null

    init {
        viewModelScope.launch {
            repository.ensureSeededDefaults()
            val existing = repository.getAccountSync()
            _uiState.update { it.copy(hasExistingAccount = existing != null) }
        }
    }

    fun authenticate(operatorName: String, passcode: String) {
        viewModelScope.launch {
            val result = repository.registerOrAuthenticateOperator(operatorName, passcode)
            result.onSuccess {
                _uiState.update { it.copy(isAuthenticated = true, authError = null) }
                bootLiveDesk()
            }.onFailure { err ->
                _uiState.update { it.copy(authError = err.message ?: "Authentication failed.") }
            }
        }
    }

    fun lockTerminalSession() {
        repository.wsClient.closeAll()
        replayJob?.cancel()
        liveCandleSyncJob?.cancel()
        alertMonitorJob?.cancel()
        _uiState.update { it.copy(isAuthenticated = false, authError = null) }
    }

    private fun bootLiveDesk() {
        viewModelScope.launch {
            val symbols = repository.getEnabledUniverseSync()
            val cryptoSyms = symbols.filter { it.assetClass == AssetClass.CRYPTO.name }.map { it.symbol }
            val eqSyms = symbols.filter { it.assetClass == AssetClass.STOCK.name || it.assetClass == AssetClass.ETF.name }.map { it.symbol }
            repository.wsClient.startStreams(cryptoSyms, eqSyms)

            loadSymbolChart(_uiState.value.selectedSymbol, _uiState.value.selectedAssetClass, _uiState.value.selectedTimeframe)
            refreshIntel()
            scanMarketUniverse(maxSymbolsToScan = 28)
            startRealtimeLoops()
        }
    }

    private fun startRealtimeLoops() {
        // Live candle tail updates from WebSocket ticks at 60fps-capable StateFlow rate
        liveCandleSyncJob?.cancel()
        liveCandleSyncJob = viewModelScope.launch(Dispatchers.Default) {
            ticks.collectLatest { tickMap ->
                val sym = _uiState.value.selectedSymbol
                val tick = tickMap[sym] ?: return@collectLatest
                _uiState.update { state ->
                    if (state.candles.isEmpty()) return@update state
                    val last = state.candles.last()
                    val updatedLast = last.copy(
                        close = tick.price,
                        high = maxOf(last.high, tick.price),
                        low = minOf(last.low, tick.price)
                    )
                    val updatedCandles = state.candles.dropLast(1) + updatedLast
                    val updatedSignal = TechnicalIndicatorEngine.generateChartSignal(
                        symbol = sym,
                        timeframe = state.selectedTimeframe,
                        candles = updatedCandles,
                        feedStatus = tick.feedStatus
                    )
                    val updatedMatrix = if (updatedSignal != null) {
                        state.timeframeSignals + (state.selectedTimeframe to updatedSignal)
                    } else {
                        state.timeframeSignals
                    }
                    state.copy(
                        candles = updatedCandles,
                        candlesFeedStatus = tick.feedStatus,
                        activeChartSignal = updatedSignal ?: state.activeChartSignal,
                        timeframeSignals = updatedMatrix
                    )
                }
            }
        }

        // Price Alert Agent monitoring loop
        alertMonitorJob?.cancel()
        alertMonitorJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                delay(1_500L)
                val triggered = repository.evaluateLivePriceAlerts(ticks.value)
                if (triggered.isNotEmpty()) {
                    val first = triggered.first()
                    _uiState.update {
                        it.copy(
                            triggeredAlertBanner = "PRICE ALERT: ${first.symbol} crossed $${"%.2f".format(first.targetPrice)}"
                        )
                    }
                }
            }
        }
    }

    fun selectTab(tab: WorkstationTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun selectSymbolAndTimeframe(symbol: String, assetClass: AssetClass, timeframe: Timeframe) {
        viewModelScope.launch {
            repository.preferences.setSelectedSymbol(symbol)
            repository.preferences.setSelectedTimeframe(timeframe)
        }
        loadSymbolChart(symbol, assetClass, timeframe)
    }

    fun loadSymbolChart(symbol: String, assetClass: AssetClass, timeframe: Timeframe) {
        viewModelScope.launch {
            val switchingSymbol = symbol != _uiState.value.selectedSymbol
            _uiState.update {
                it.copy(
                    selectedSymbol = symbol,
                    selectedAssetClass = assetClass,
                    selectedTimeframe = timeframe,
                    isLoadingCandles = true,
                    candlesNote = null,
                    activeChartSignal = if (switchingSymbol) null else it.activeChartSignal,
                    timeframeSignals = if (switchingSymbol) emptyMap() else it.timeframeSignals
                )
            }
            val result = repository.fetchCandles(symbol, assetClass, timeframe)
            val depth = repository.fetchOrderBookDepth(symbol, assetClass)
            val tfSignal = TechnicalIndicatorEngine.generateChartSignal(
                symbol = symbol,
                timeframe = timeframe,
                candles = result.candles,
                feedStatus = result.feedStatus
            )
            _uiState.update { state ->
                val updatedMap = if (tfSignal != null) {
                    state.timeframeSignals + (timeframe to tfSignal)
                } else state.timeframeSignals
                state.copy(
                    candles = result.candles,
                    candlesFeedStatus = result.feedStatus,
                    candlesSourceName = result.sourceName,
                    candlesNote = result.note,
                    isLoadingCandles = false,
                    activeChartSignal = tfSignal,
                    timeframeSignals = updatedMap,
                    marketDepth = depth,
                    replayState = ReplayState(currentBarIndex = minOf(35, (result.candles.size - 1).coerceAtLeast(0)))
                )
            }
            // Inject snapshot tick if WS doesn't carry this symbol (e.g. Stocks/FX/Futures)
            if (result.candles.isNotEmpty()) {
                val last = result.candles.last()
                val first = result.candles.first()
                val chg = last.close - first.open
                val pct = if (first.open > 0) (chg / first.open) * 100.0 else 0.0
                repository.wsClient.injectRestSnapshotTicks(
                    listOf(
                        MarketTick(
                            symbol = symbol,
                            assetClass = assetClass,
                            price = last.close,
                            bid = last.close,
                            ask = last.close,
                            volume24h = result.candles.sumOf { c -> c.volume },
                            change24h = chg,
                            changePercent24h = pct,
                            high24h = result.candles.maxOf { c -> c.high },
                            low24h = result.candles.minOf { c -> c.low },
                            feedStatus = result.feedStatus,
                            sourceName = result.sourceName,
                            timestampMs = System.currentTimeMillis()
                        )
                    )
                )
            }
            runAgentOrchestration()
        }
    }

    fun toggleIndicators(ema: Boolean, vwap: Boolean, rsi: Boolean, macd: Boolean) {
        viewModelScope.launch {
            repository.preferences.setIndicatorToggles(ema, vwap, rsi, macd)
        }
    }

    fun scanAllTimeframeSignals() {
        val state = _uiState.value
        if (state.isLoadingAllTimeframeSignals) return
        val symbol = state.selectedSymbol
        val assetClass = state.selectedAssetClass
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isLoadingAllTimeframeSignals = true) }
            val results = coroutineScope {
                Timeframe.entries.map { tf ->
                    async {
                        if (tf == state.selectedTimeframe && state.candles.isNotEmpty()) {
                            tf to TechnicalIndicatorEngine.generateChartSignal(symbol, tf, state.candles, state.candlesFeedStatus)
                        } else {
                            val res = repository.fetchCandles(symbol, assetClass, tf)
                            tf to TechnicalIndicatorEngine.generateChartSignal(symbol, tf, res.candles, res.feedStatus)
                        }
                    }
                }.awaitAll()
            }
            val map = results.mapNotNull { (tf, sig) -> sig?.let { tf to it } }.toMap()
            _uiState.update { curr ->
                if (curr.selectedSymbol != symbol) {
                    curr.copy(isLoadingAllTimeframeSignals = false)
                } else {
                    curr.copy(
                        timeframeSignals = curr.timeframeSignals + map,
                        activeChartSignal = map[curr.selectedTimeframe] ?: curr.activeChartSignal,
                        isLoadingAllTimeframeSignals = false
                    )
                }
            }
        }
    }

    fun scanMarketUniverse(maxSymbolsToScan: Int = 35) {
        if (_uiState.value.isScanningUniverse) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isScanningUniverse = true, scanProgressText = "Preparing scanner...") }
            val items = repository.getEnabledUniverseSync().take(maxSymbolsToScan)
            val snapshots = mutableListOf<TechnicalSnapshot>()
            val ticksToInject = mutableListOf<MarketTick>()

            items.forEachIndexed { index, item ->
                val ac = AssetClass.entries.firstOrNull { it.name == item.assetClass } ?: AssetClass.STOCK
                _uiState.update { it.copy(scanProgressText = "Scanning ${item.symbol} (${index + 1}/${items.size})") }
                val res = repository.fetchCandles(item.symbol, ac, Timeframe.M15)
                if (res.candles.size >= 15) {
                    val snap = TechnicalIndicatorEngine.analyzeSnapshot(
                        symbol = item.symbol,
                        assetClass = ac,
                        candles = res.candles,
                        feedStatus = res.feedStatus,
                        sourceName = res.sourceName
                    )
                    if (snap != null) snapshots.add(snap)

                    val last = res.candles.last()
                    val first = res.candles.first()
                    val chg = last.close - first.open
                    val pct = if (first.open > 0) (chg / first.open) * 100.0 else 0.0
                    ticksToInject.add(
                        MarketTick(
                            symbol = item.symbol,
                            assetClass = ac,
                            price = last.close,
                            bid = last.close,
                            ask = last.close,
                            volume24h = res.candles.sumOf { it.volume },
                            change24h = chg,
                            changePercent24h = pct,
                            high24h = res.candles.maxOf { it.high },
                            low24h = res.candles.minOf { it.low },
                            feedStatus = res.feedStatus,
                            sourceName = res.sourceName,
                            timestampMs = System.currentTimeMillis()
                        )
                    )
                }
            }

            repository.wsClient.injectRestSnapshotTicks(ticksToInject)
            _uiState.update {
                it.copy(
                    scannerSnapshots = snapshots.sortedByDescending { s -> s.trendStrength },
                    isScanningUniverse = false,
                    scanProgressText = "Scanned ${snapshots.size} / ${items.size} active instruments"
                )
            }
            runAgentOrchestration()
        }
    }

    fun setScannerFilter(filter: ScannerFilter) {
        _uiState.update { it.copy(scannerFilter = filter) }
    }

    fun setScannerAssetFilter(assetClass: AssetClass?) {
        _uiState.update { it.copy(scannerAssetFilter = assetClass) }
    }

    fun setScannerQuery(query: String) {
        _uiState.update { it.copy(scannerQuery = query) }
    }

    fun addSymbolToUniverse(symbol: String, assetClass: AssetClass) {
        viewModelScope.launch {
            repository.addSymbolToUniverse(symbol, assetClass, symbol)
            val all = repository.getEnabledUniverseSync()
            repository.wsClient.updateSubscriptions(
                all.filter { it.assetClass == AssetClass.CRYPTO.name }.map { it.symbol },
                all.filter { it.assetClass == AssetClass.STOCK.name || it.assetClass == AssetClass.ETF.name }.map { it.symbol }
            )
            _uiState.update { it.copy(statusBanner = "Added ${symbol.uppercase()} to market universe (${all.size}/1000).") }
        }
    }

    fun expandUniverseToInstitutional() {
        viewModelScope.launch {
            val count = repository.expandInstitutionalUniverse()
            _uiState.update { it.copy(statusBanner = "Expanded universe to $count configurable instruments (cap 1,000).") }
        }
    }

    fun inspectOpportunity(snapshot: TechnicalSnapshot?) {
        _uiState.update { it.copy(selectedOpportunity = snapshot) }
        if (snapshot != null) {
            runAgentOrchestration(overrideFocus = snapshot.symbol)
        }
    }

    fun runAgentOrchestration(overrideFocus: String? = null) {
        viewModelScope.launch(Dispatchers.Default) {
            val focus = overrideFocus ?: _uiState.value.selectedSymbol
            val acct = account.value
            val equity = (acct?.availableCash ?: 100_000.0) + positions.value.sumOf { it.quantity * it.averageEntryPrice }
            val consensus = orchestrator.runOrchestrationCycle(
                focusSymbol = focus,
                ticks = ticks.value,
                snapshots = _uiState.value.scannerSnapshots,
                news = _uiState.value.newsItems,
                calendar = _uiState.value.economicCalendar,
                positions = positions.value,
                orders = orders.value,
                journal = journal.value,
                alerts = alerts.value,
                riskConfig = riskConfig.value,
                accountEquity = equity
            )
            _uiState.update { it.copy(orchestratorConsensus = consensus) }
        }
    }

    fun refreshIntel() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingIntel = true) }
            val news = repository.fetchFinancialNews()
            val cal = repository.fetchCalendar()
            _uiState.update { it.copy(newsItems = news, economicCalendar = cal, isLoadingIntel = false) }
            runAgentOrchestration()
        }
    }

    fun submitOrder(
        symbol: String,
        assetClass: AssetClass,
        side: OrderSide,
        orderType: OrderType,
        quantity: Double,
        limitPrice: Double?,
        stopLoss: Double,
        takeProfit: Double,
        executionMode: ExecutionMode
    ) {
        viewModelScope.launch {
            val livePrice = ticks.value[symbol]?.price
                ?: _uiState.value.candles.lastOrNull()?.close
                ?: 0.0
            if (livePrice <= 0.0) {
                _uiState.update { it.copy(statusBanner = "Cannot place order: live price unavailable for $symbol.") }
                return@launch
            }
            val result = repository.executeOrder(
                symbol = symbol,
                assetClass = assetClass,
                side = side,
                orderType = orderType,
                quantity = quantity,
                marketPrice = livePrice,
                limitOrTriggerPrice = limitPrice,
                stopLoss = stopLoss,
                takeProfit = takeProfit,
                executionMode = executionMode
            )
            result.onSuccess { msg ->
                _uiState.update { it.copy(statusBanner = msg) }
                runAgentOrchestration()
            }.onFailure { err ->
                _uiState.update { it.copy(statusBanner = err.message ?: "Order rejected") }
            }
        }
    }

    fun closePosition(position: PositionEntity) {
        viewModelScope.launch {
            val livePrice = ticks.value[position.symbol]?.price ?: position.averageEntryPrice
            val res = repository.closePositionAtMarket(position, livePrice)
            res.onSuccess { msg ->
                _uiState.update { it.copy(statusBanner = msg) }
                runAgentOrchestration()
            }.onFailure { err ->
                _uiState.update { it.copy(statusBanner = err.message ?: "Close failed") }
            }
        }
    }

    fun updateRiskConfig(config: RiskConfigEntity) {
        viewModelScope.launch {
            repository.saveRiskConfig(config)
            _uiState.update {
                it.copy(
                    statusBanner = if (config.emergencyTradingLock) "EMERGENCY TRADING LOCK ENABLED" else "Risk limits updated"
                )
            }
            runAgentOrchestration()
        }
    }

    fun addPriceAlert(symbol: String, targetPrice: Double, above: Boolean) {
        viewModelScope.launch {
            repository.addPriceAlert(symbol, targetPrice, above)
            _uiState.update {
                it.copy(statusBanner = "Alert armed: $symbol ${if (above) ">=" else "<="} $${"%.2f".format(targetPrice)}")
            }
        }
    }

    fun deletePriceAlert(id: Long) {
        viewModelScope.launch { repository.deletePriceAlert(id) }
    }

    fun updateJournalNote(entryId: Long, notes: String) {
        viewModelScope.launch { repository.updateJournalNotes(entryId, notes) }
    }

    fun resetPaperAccount() {
        viewModelScope.launch {
            repository.resetPaperAccount()
            _uiState.update { it.copy(statusBanner = "Paper desk reset to $100,000.00 starting capital.") }
        }
    }

    // --- Time Machine Backtester & Replay ---
    fun runBacktest(strategy: BacktestStrategy, stopLossPct: Double, takeProfitPct: Double, feeBps: Double, slippageBps: Double) {
        viewModelScope.launch(Dispatchers.Default) {
            _uiState.update { it.copy(isRunningBacktest = true) }
            val state = _uiState.value
            val bars = state.candles
            val result = BacktestEngine.runBacktest(
                candles = bars,
                config = BacktestConfig(
                    symbol = state.selectedSymbol,
                    timeframe = state.selectedTimeframe,
                    strategy = strategy,
                    stopLossPct = stopLossPct,
                    takeProfitPct = takeProfitPct,
                    feeBps = feeBps,
                    slippageBps = slippageBps
                )
            )
            repository.saveSimulationRun(
                runType = "BACKTEST",
                symbol = result.symbol,
                summaryTitle = "${result.strategy.label} (${result.timeframe.label})",
                returnPct = result.totalReturnPct,
                maxDrawdownPct = result.maxDrawdownPct,
                profitFactor = result.profitFactor,
                count = result.totalTrades
            )
            _uiState.update { it.copy(backtestResult = result, isRunningBacktest = false) }
        }
    }

    fun toggleReplayPlayPause() {
        val current = _uiState.value.replayState
        if (current.isPlaying) {
            replayJob?.cancel()
            _uiState.update { it.copy(replayState = current.copy(isPlaying = false)) }
        } else {
            val totalBars = _uiState.value.candles.size
            if (totalBars < 5) return
            _uiState.update { it.copy(replayState = current.copy(isPlaying = true)) }
            replayJob?.cancel()
            replayJob = viewModelScope.launch {
                while (_uiState.value.replayState.isPlaying) {
                    val speed = _uiState.value.replayState.speedMultiplier.coerceAtLeast(1)
                    delay(800L / speed)
                    _uiState.update { state ->
                        val nextIdx = state.replayState.currentBarIndex + 1
                        if (nextIdx >= state.candles.size) {
                            state.copy(replayState = state.replayState.copy(isPlaying = false))
                        } else {
                            state.copy(replayState = state.replayState.copy(currentBarIndex = nextIdx))
                        }
                    }
                }
            }
        }
    }

    fun setReplaySpeed(speed: Int) {
        _uiState.update { it.copy(replayState = it.replayState.copy(speedMultiplier = speed)) }
    }

    fun resetReplay() {
        replayJob?.cancel()
        val startIdx = minOf(35, (_uiState.value.candles.size - 1).coerceAtLeast(0))
        _uiState.update { it.copy(replayState = ReplayState(currentBarIndex = startIdx)) }
    }

    fun executeReplaySimulatedTrade(isBuy: Boolean) {
        val state = _uiState.value
        val bar = state.candles.getOrNull(state.replayState.currentBarIndex) ?: return
        val r = state.replayState
        if (r.replayPositionQty == 0.0) {
            val qty = (r.replayCash * 0.25) / bar.close
            _uiState.update {
                it.copy(
                    replayState = r.copy(
                        replayPositionQty = if (isBuy) qty else -qty,
                        replayPositionEntry = bar.close
                    )
                )
            }
        } else {
            val pnl = (bar.close - r.replayPositionEntry) * r.replayPositionQty
            val fee = abs(r.replayPositionQty) * bar.close * 0.0005
            val net = pnl - fee
            _uiState.update {
                it.copy(
                    replayState = r.copy(
                        replayCash = r.replayCash + net,
                        replayPositionQty = 0.0,
                        replayPositionEntry = 0.0,
                        replayRealizedPnl = r.replayRealizedPnl + net,
                        replayTradesCount = r.replayTradesCount + 1
                    )
                )
            }
        }
    }

    // --- Monte Carlo Engine (1,000 to 10,000+ simulations) ---
    fun runMonteCarlo(
        numSimulations: Int,
        winProbability: Double,
        rewardToRisk: Double,
        riskPerTradePct: Double,
        useHistoricalBootstrap: Boolean
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isRunningMonteCarlo = true) }
            val histReturns = if (useHistoricalBootstrap) {
                val trades = _uiState.value.backtestResult?.trades.orEmpty()
                if (trades.isNotEmpty()) {
                    trades.map { (it.netPnl / 100_000.0) * 100.0 }
                } else {
                    journal.value.map { (it.netPnl / 100_000.0) * 100.0 }
                }
            } else emptyList()

            val res = MonteCarloEngine.runSimulation(
                config = MonteCarloConfig(
                    numSimulations = numSimulations,
                    riskPerTradePct = riskPerTradePct,
                    winProbability = winProbability,
                    rewardToRiskRatio = rewardToRisk
                ),
                historicalReturnsPct = histReturns
            )
            repository.saveSimulationRun(
                runType = "MONTE_CARLO",
                symbol = _uiState.value.selectedSymbol,
                summaryTitle = "${res.simulationsCount} Runs (R:R ${"%.1f".format(rewardToRisk)})",
                returnPct = res.expectedReturnPct,
                maxDrawdownPct = res.maxDrawdown95Pct,
                profitFactor = res.profitFactor,
                count = res.simulationsCount
            )
            _uiState.update { it.copy(monteCarloResult = res, isRunningMonteCarlo = false) }
        }
    }

    // --- AI Trading Terminal Command & NLP Handler ---
    fun submitTerminalInput(rawInput: String) {
        val input = rawInput.trim()
        if (input.isBlank()) return
        appendTerminalEntry(TerminalEntry(isUserCommand = true, text = "> $input"))

        val parts = input.split(Regex("\\s+"))
        val cmd = parts.first().lowercase()
        viewModelScope.launch {
            when (cmd) {
                "help" -> {
                    appendTerminalEntry(
                        TerminalEntry(
                            isUserCommand = false,
                            text = """
                                APEXQUANT TERMINAL COMMANDS:
                                • scan                 — Run live multi-market technical scanner
                                • analyze <SYMBOL>     — Load chart & run 11-agent consensus
                                • backtest <EMA|RSI|VWAP|MACD> — Run Time Machine backtest
                                • montecarlo <1000|10000>      — Execute Monte Carlo paths
                                • agents               — Print live status of all 11 AI agents
                                • risk lock | unlock   — Toggle Emergency Trading Lock
                                • alerts               — List armed & triggered price alerts
                                • clear                — Clear terminal scrollback
                                Or enter natural language to query the AI Analyst.
                            """.trimIndent()
                        )
                    )
                }
                "clear" -> _uiState.update { it.copy(terminalEntries = emptyList()) }
                "scan" -> {
                    scanMarketUniverse(25)
                    appendTerminalEntry(TerminalEntry(isUserCommand = false, text = "Dispatched Chart Scanner Agent across active multi-asset universe..."))
                }
                "analyze" -> {
                    val sym = parts.getOrNull(1)?.uppercase() ?: _uiState.value.selectedSymbol
                    val ac = universe.value.firstOrNull { it.symbol == sym }?.let {
                        AssetClass.entries.firstOrNull { e -> e.name == it.assetClass }
                    } ?: if (sym.contains("-")) AssetClass.CRYPTO else AssetClass.STOCK
                    loadSymbolChart(sym, ac, _uiState.value.selectedTimeframe)
                    appendTerminalEntry(TerminalEntry(isUserCommand = false, text = "Loaded $sym ($ac) and triggered 11-Agent Orchestrator."))
                }
                "backtest" -> {
                    val stratArg = parts.getOrNull(1)?.uppercase() ?: "EMA"
                    val strat = when {
                        stratArg.contains("RSI") -> BacktestStrategy.RSI_MEAN_REVERSION
                        stratArg.contains("VWAP") -> BacktestStrategy.VWAP_BREAKOUT
                        stratArg.contains("MACD") -> BacktestStrategy.MACD_MOMENTUM
                        else -> BacktestStrategy.EMA_CROSS
                    }
                    runBacktest(strat, 2.0, 4.0, 5.0, 3.0)
                    appendTerminalEntry(TerminalEntry(isUserCommand = false, text = "Running Time Machine backtest (${strat.label}) on ${_uiState.value.selectedSymbol}..."))
                }
                "montecarlo" -> {
                    val runs = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(1000, 15000) ?: 10_000
                    runMonteCarlo(runs, 0.54, 2.1, riskConfig.value.riskPerTradePct, false)
                    appendTerminalEntry(TerminalEntry(isUserCommand = false, text = "Running $runs Monte Carlo simulations..."))
                }
                "agents" -> {
                    val summary = _uiState.value.orchestratorConsensus?.agentReports?.joinToString("\n") {
                        "[${it.role.code}] ${it.role.title}: ${it.status.label} — ${it.outputSummary}"
                    } ?: "Orchestrator warming up. Run 'analyze' first."
                    appendTerminalEntry(TerminalEntry(isUserCommand = false, text = summary))
                }
                "risk" -> {
                    val arg = parts.getOrNull(1)?.lowercase()
                    val lock = arg != "unlock"
                    updateRiskConfig(riskConfig.value.copy(emergencyTradingLock = lock))
                    appendTerminalEntry(TerminalEntry(isUserCommand = false, text = "Emergency Trading Lock set to: $lock"))
                }
                "alerts" -> {
                    val list = alerts.value
                    val text = if (list.isEmpty()) "No price alerts configured."
                    else list.joinToString("\n") { "${it.symbol} ${if (it.conditionAbove) ">=" else "<="} ${it.targetPrice} [${if (it.triggered) "TRIGGERED" else "ARMED"}]" }
                    appendTerminalEntry(TerminalEntry(isUserCommand = false, text = text))
                }
                else -> {
                    val sym = _uiState.value.selectedSymbol
                    val livePrice = ticks.value[sym]?.price ?: _uiState.value.candles.lastOrNull()?.close ?: 0.0
                    val ctx = "Symbol=$sym Price=${"%.2f".format(livePrice)} OpenPositions=${positions.value.size} " +
                        "RiskLock=${riskConfig.value.emergencyTradingLock} WS=${coinbaseWsState.value.label}"
                    val aiReply = repository.aiRepository.answerTerminalQuery(input, ctx)
                    appendTerminalEntry(
                        TerminalEntry(
                            isUserCommand = false,
                            text = aiReply.text,
                            isSampleAi = aiReply.isSamplePlaceholder
                        )
                    )
                }
            }
        }
    }

    private fun appendTerminalEntry(entry: TerminalEntry) {
        _uiState.update { it.copy(terminalEntries = (it.terminalEntries + entry).takeLast(120)) }
    }

    fun dismissBanners() {
        _uiState.update { it.copy(statusBanner = null, triggeredAlertBanner = null) }
    }
}
