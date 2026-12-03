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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    val signalRefreshIntervalMinutes: Int = 15,
    val lastSignalUpdatedAtMs: Long = 0L,
    val nextSignalRefreshAtMs: Long = 0L,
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
    val isFirebaseAiConnected: Boolean get() = repository.aiRepository.isFirebaseAiConnected

    private var replayJob: Job? = null
    private var liveCandleSyncJob: Job? = null
    private var liveRestQuoteLoopJob: Job? = null
    private var watchlistQuoteLoopJob: Job? = null
    private var signalRotationJob: Job? = null
    private var alertMonitorJob: Job? = null

    init {
        viewModelScope.launch {
            repository.ensureSeededDefaults()
            repository.ensureAutoOperatorAccount()
            bootLiveDesk()
        }
    }

    private fun isCoinbaseWsSymbol(symbol: String, assetClass: AssetClass): Boolean {
        val s = symbol.uppercase()
        return assetClass == AssetClass.CRYPTO || s == "PAXG-USD" || s == "EURC-USDC" || s == "EURC-USD"
    }

    private fun bootLiveDesk() {
        viewModelScope.launch {
            val symbols = repository.getEnabledUniverseSync()
            val coinbaseSyms = symbols.mapNotNull { entity ->
                val ac = AssetClass.entries.firstOrNull { it.name == entity.assetClass } ?: AssetClass.STOCK
                if (isCoinbaseWsSymbol(entity.symbol, ac)) entity.symbol to ac else null
            }
            val eqSyms = symbols.filter { it.assetClass == AssetClass.STOCK.name || it.assetClass == AssetClass.ETF.name }.map { it.symbol }
            val yahooSyms = symbols.mapNotNull { entity ->
                val ac = AssetClass.entries.firstOrNull { it.name == entity.assetClass } ?: AssetClass.STOCK
                if (isCoinbaseWsSymbol(entity.symbol, ac) || entity.symbol in setOf("XAU-USD", "XAG-USD", "XPT-USD", "XPD-USD")) {
                    null
                } else {
                    entity.symbol to ac
                }
            }
            repository.wsClient.startStreams(coinbaseSyms, eqSyms, yahooSyms)

            loadSymbolChart(_uiState.value.selectedSymbol, _uiState.value.selectedAssetClass, _uiState.value.selectedTimeframe)
            refreshIntel()
            scanMarketUniverse(maxSymbolsToScan = 60)
            startRealtimeLoops()
        }
    }

    private fun startRealtimeLoops() {
        // Live candle tail updates ONLY for the selected symbol & active timeframe when its price actually changes
        // (Does NOT regenerate SL/TP signal overlay on every tick, preventing chart & UI shake)
        liveCandleSyncJob?.cancel()
        liveCandleSyncJob = viewModelScope.launch(Dispatchers.Default) {
            combine(
                ticks,
                _uiState.map { it.selectedSymbol to it.selectedTimeframe }.distinctUntilChanged()
            ) { tickMap, (sym, tf) ->
                Triple(sym, tf, tickMap[sym])
            }.distinctUntilChanged().collectLatest { (sym, tf, tick) ->
                if (tick == null) return@collectLatest
                val barIntervalMs = tf.coinbaseGranularitySec * 1000L
                _uiState.update { state ->
                    if (state.selectedSymbol != sym || state.candles.isEmpty()) return@update state
                    val last = state.candles.last()
                    val lastBucket = last.timestampMs / barIntervalMs
                    val tickBucket = tick.timestampMs / barIntervalMs
                    if (tickBucket > lastBucket) {
                        val openPrice = last.close
                        val newBar = Candle(
                            timestampMs = tickBucket * barIntervalMs,
                            open = openPrice,
                            high = maxOf(openPrice, tick.price),
                            low = minOf(openPrice, tick.price),
                            close = tick.price,
                            volume = 0.0
                        )
                        return@update state.copy(
                            candles = (state.candles + newBar).takeLast(200),
                            candlesFeedStatus = tick.feedStatus
                        )
                    }
                    if (last.close == tick.price && state.candlesFeedStatus == tick.feedStatus) {
                        return@update state
                    }
                    val updatedLast = last.copy(
                        close = tick.price,
                        high = maxOf(last.high, tick.price),
                        low = minOf(last.low, tick.price)
                    )
                    state.copy(
                        candles = state.candles.dropLast(1) + updatedLast,
                        candlesFeedStatus = tick.feedStatus
                    )
                }
            }
        }

        // Active symbol sub-second live quote poller (keeps Spot Metals/FX/non-WS moving continuously like MetaTrader)
        liveRestQuoteLoopJob?.cancel()
        liveRestQuoteLoopJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                delay(650L)
                val state = _uiState.value
                val sym = state.selectedSymbol
                val ac = state.selectedAssetClass
                val existing = ticks.value[sym]
                val wsFresh = existing != null &&
                    existing.feedStatus == FeedStatus.LIVE_WS &&
                    (System.currentTimeMillis() - existing.timestampMs) < 900L
                if (!wsFresh) {
                    repository.fetchRealtimeQuote(sym, ac)?.let { liveTick ->
                        repository.wsClient.injectRestSnapshotTicks(listOf(liveTick))
                    }
                }
            }
        }

        // All-pairs watchlist live quote poller every 2s (Swissquote Spot + Coinbase Exchange + Yahoo/Finnhub)
        watchlistQuoteLoopJob?.cancel()
        watchlistQuoteLoopJob = viewModelScope.launch(Dispatchers.IO) {
            refreshAllWatchlistQuotes()
            while (true) {
                delay(2_000L)
                refreshAllWatchlistQuotes()
            }
        }

        // Signal rotation loop every 5-30 minutes
        startSignalRotationLoop()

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

    private suspend fun refreshAllWatchlistQuotes() {
        val now = System.currentTimeMillis()
        val currentTicks = ticks.value
        val items = repository.getEnabledUniverseSync()
            .sortedBy { symbolScanPriority(it.symbol) }
            .take(60)
            .mapNotNull { entity ->
                val ac = AssetClass.entries.firstOrNull { it.name == entity.assetClass } ?: AssetClass.STOCK
                val existing = currentTicks[entity.symbol]
                val wsFresh = existing != null &&
                    existing.feedStatus == FeedStatus.LIVE_WS &&
                    (now - existing.timestampMs) < 2_500L
                if (wsFresh) null else entity.symbol to ac
            }
        if (items.isEmpty()) return
        val liveQuotes = repository.fetchBatchRealtimeQuotes(items)
        repository.wsClient.injectRestSnapshotTicks(liveQuotes)
    }

    private fun symbolScanPriority(symbol: String): Int = when (symbol.uppercase()) {
        "XAU-USD" -> 0
        "XAG-USD" -> 1
        "XPT-USD" -> 2
        "XPD-USD" -> 3
        "PAXG-USD" -> 4
        "EURUSD=X" -> 5
        "GBPUSD=X" -> 6
        "USDJPY=X" -> 7
        "EURC-USDC" -> 8
        "BTC-USD" -> 9
        "ETH-USD" -> 10
        "SOL-USD" -> 11
        "CL=F" -> 12
        "BZ=F" -> 13
        "NG=F" -> 14
        "GC=F" -> 15
        "SI=F" -> 16
        else -> 50
    }

    private fun startSignalRotationLoop() {
        signalRotationJob?.cancel()
        signalRotationJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                val intervalMs = _uiState.value.signalRefreshIntervalMinutes.coerceIn(5, 30) * 60_000L
                val nextAt = _uiState.value.nextSignalRefreshAtMs
                val waitMs = if (nextAt > System.currentTimeMillis()) {
                    (nextAt - System.currentTimeMillis()).coerceAtLeast(1_000L)
                } else {
                    intervalMs
                }
                delay(waitMs)
                rotateSignalCycle()
            }
        }
    }

    private suspend fun rotateSignalCycle() {
        val state = _uiState.value
        val sym = state.selectedSymbol
        val ac = state.selectedAssetClass
        val tf = state.selectedTimeframe
        val res = repository.fetchCandles(sym, ac, tf)
        val candlesToUse = if (res.candles.isNotEmpty()) res.candles else state.candles
        val statusToUse = if (res.candles.isNotEmpty()) res.feedStatus else state.candlesFeedStatus
        val sig = TechnicalIndicatorEngine.generateChartSignal(
            symbol = sym,
            timeframe = tf,
            candles = candlesToUse,
            feedStatus = statusToUse
        )
        val now = System.currentTimeMillis()
        val intervalMs = state.signalRefreshIntervalMinutes.coerceIn(5, 30) * 60_000L
        _uiState.update { curr ->
            if (curr.selectedSymbol != sym) return@update curr
            val updatedMap = if (sig != null) curr.timeframeSignals + (tf to sig) else curr.timeframeSignals
            curr.copy(
                candles = if (res.candles.isNotEmpty()) res.candles else curr.candles,
                candlesFeedStatus = statusToUse,
                candlesSourceName = if (res.candles.isNotEmpty()) res.sourceName else curr.candlesSourceName,
                activeChartSignal = sig ?: curr.activeChartSignal,
                timeframeSignals = updatedMap,
                lastSignalUpdatedAtMs = now,
                nextSignalRefreshAtMs = now + intervalMs
            )
        }
        runAgentOrchestration()
    }

    fun setSignalRefreshInterval(minutes: Int) {
        val clamped = minutes.coerceIn(5, 30)
        val now = System.currentTimeMillis()
        _uiState.update {
            it.copy(
                signalRefreshIntervalMinutes = clamped,
                nextSignalRefreshAtMs = now + clamped * 60_000L
            )
        }
        startSignalRotationLoop()
    }

    fun refreshChartSignalNow() {
        viewModelScope.launch(Dispatchers.IO) {
            rotateSignalCycle()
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
            val (result, liveQuote, depth) = coroutineScope {
                val cDef = async { repository.fetchCandles(symbol, assetClass, timeframe) }
                val qDef = async { repository.fetchRealtimeQuote(symbol, assetClass) }
                val dDef = async { repository.fetchOrderBookDepth(symbol, assetClass) }
                Triple(cDef.await(), qDef.await(), dDef.await())
            }
            val existingWsTick = ticks.value[symbol]?.takeIf {
                it.feedStatus == FeedStatus.LIVE_WS && (System.currentTimeMillis() - it.timestampMs) < 5_000L
            }
            val spotPrice = existingWsTick?.price ?: liveQuote?.price
            val effectiveStatus = existingWsTick?.feedStatus ?: liveQuote?.feedStatus ?: result.feedStatus
            val effectiveSource = existingWsTick?.sourceName ?: liveQuote?.sourceName ?: result.sourceName
            val alignedCandles = if (result.candles.isNotEmpty() && spotPrice != null && spotPrice > 0.0) {
                val last = result.candles.last()
                result.candles.dropLast(1) + last.copy(
                    close = spotPrice,
                    high = maxOf(last.high, spotPrice),
                    low = minOf(last.low, spotPrice)
                )
            } else {
                result.candles
            }
            val tfSignal = TechnicalIndicatorEngine.generateChartSignal(
                symbol = symbol,
                timeframe = timeframe,
                candles = alignedCandles,
                feedStatus = effectiveStatus
            )
            val now = System.currentTimeMillis()
            _uiState.update { state ->
                val updatedMap = if (tfSignal != null) {
                    state.timeframeSignals + (timeframe to tfSignal)
                } else state.timeframeSignals
                val intervalMs = state.signalRefreshIntervalMinutes.coerceIn(5, 30) * 60_000L
                state.copy(
                    candles = alignedCandles,
                    candlesFeedStatus = effectiveStatus,
                    candlesSourceName = effectiveSource,
                    candlesNote = result.note,
                    isLoadingCandles = false,
                    activeChartSignal = tfSignal,
                    timeframeSignals = updatedMap,
                    lastSignalUpdatedAtMs = now,
                    nextSignalRefreshAtMs = now + intervalMs,
                    marketDepth = depth,
                    replayState = ReplayState(currentBarIndex = minOf(35, (alignedCandles.size - 1).coerceAtLeast(0)))
                )
            }
            if (liveQuote != null) {
                repository.wsClient.injectRestSnapshotTicks(listOf(liveQuote))
            } else if (alignedCandles.isNotEmpty()) {
                val last = alignedCandles.last()
                val basePrice = result.previousClose ?: alignedCandles.first().open
                val chg = last.close - basePrice
                val pct = if (basePrice > 0) (chg / basePrice) * 100.0 else 0.0
                repository.wsClient.injectRestSnapshotTicks(
                    listOf(
                        MarketTick(
                            symbol = symbol,
                            assetClass = assetClass,
                            price = last.close,
                            bid = last.close,
                            ask = last.close,
                            volume24h = alignedCandles.sumOf { c -> c.volume },
                            change24h = chg,
                            changePercent24h = pct,
                            high24h = alignedCandles.maxOf { c -> c.high },
                            low24h = alignedCandles.minOf { c -> c.low },
                            feedStatus = result.feedStatus,
                            sourceName = result.sourceName,
                            timestampMs = now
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

    fun scanMarketUniverse(maxSymbolsToScan: Int = 60) {
        if (_uiState.value.isScanningUniverse) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(isScanningUniverse = true, scanProgressText = "Scanning live multi-asset universe...") }
            val items = repository.getEnabledUniverseSync()
                .sortedBy { symbolScanPriority(it.symbol) }
                .take(maxSymbolsToScan)
            val semaphore = Semaphore(6)
            val results = coroutineScope {
                items.map { item ->
                    async {
                        semaphore.withPermit {
                            val ac = AssetClass.entries.firstOrNull { it.name == item.assetClass } ?: AssetClass.STOCK
                            val res = repository.fetchCandles(item.symbol, ac, Timeframe.M15)
                            if (res.candles.size < 15) return@withPermit null
                            val snap = TechnicalIndicatorEngine.analyzeSnapshot(
                                symbol = item.symbol,
                                assetClass = ac,
                                candles = res.candles,
                                feedStatus = res.feedStatus,
                                sourceName = res.sourceName
                            )
                            val last = res.candles.last()
                            val basePrice = res.previousClose ?: res.candles.first().open
                            val chg = last.close - basePrice
                            val pct = if (basePrice > 0) (chg / basePrice) * 100.0 else 0.0
                            val tick = MarketTick(
                                symbol = item.symbol,
                                assetClass = ac,
                                price = res.regularMarketPrice ?: last.close,
                                bid = res.regularMarketPrice ?: last.close,
                                ask = res.regularMarketPrice ?: last.close,
                                volume24h = res.candles.sumOf { it.volume },
                                change24h = chg,
                                changePercent24h = pct,
                                high24h = res.candles.maxOf { it.high },
                                low24h = res.candles.minOf { it.low },
                                feedStatus = res.feedStatus,
                                sourceName = res.sourceName,
                                timestampMs = System.currentTimeMillis()
                            )
                            snap to tick
                        }
                    }
                }.awaitAll().filterNotNull()
            }

            val snapshots = results.mapNotNull { it.first }
            val ticksToInject = results.map { it.second }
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
            val coinbaseSyms = all.mapNotNull { entity ->
                val ac = AssetClass.entries.firstOrNull { it.name == entity.assetClass } ?: AssetClass.STOCK
                if (isCoinbaseWsSymbol(entity.symbol, ac)) entity.symbol to ac else null
            }
            val yahooSyms = all.mapNotNull { entity ->
                val ac = AssetClass.entries.firstOrNull { it.name == entity.assetClass } ?: AssetClass.STOCK
                if (isCoinbaseWsSymbol(entity.symbol, ac) || entity.symbol in setOf("XAU-USD", "XAG-USD", "XPT-USD", "XPD-USD")) {
                    null
                } else {
                    entity.symbol to ac
                }
            }
            repository.wsClient.updateSubscriptions(
                coinbaseSyms,
                all.filter { it.assetClass == AssetClass.STOCK.name || it.assetClass == AssetClass.ETF.name }.map { it.symbol },
                yahooSyms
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
