package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.PositionEntity
import com.example.data.local.RiskConfigEntity
import com.example.data.local.TradeJournalEntity
import com.example.data.local.TraderAccountEntity
import com.example.data.local.WatchlistSymbolEntity
import com.example.data.network.WsConnectionState
import com.example.domain.model.AssetClass
import com.example.domain.model.ChartTradeSignal
import com.example.domain.model.ExecutionMode
import com.example.domain.model.MarketTick
import com.example.domain.model.OrderSide
import com.example.domain.model.OrderType
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.Timeframe
import com.example.domain.quant.RiskEngine
import com.example.ui.components.FeedStatusBadge
import com.example.ui.components.FormatUtils
import com.example.ui.components.LiveCandlestickChart
import com.example.ui.components.MetricTile
import com.example.ui.components.OrderBookDepthCard
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.TerminalColors
import com.example.ui.viewmodel.WorkstationUiState
import kotlin.math.abs

@Composable
fun DeskDashboardScreen(
    uiState: WorkstationUiState,
    ticks: Map<String, MarketTick>,
    account: TraderAccountEntity?,
    positions: List<PositionEntity>,
    journal: List<TradeJournalEntity>,
    riskConfig: RiskConfigEntity,
    universe: List<WatchlistSymbolEntity>,
    coinbaseWsState: WsConnectionState,
    latencyMicros: Long,
    messagesPerSecond: Int,
    showEma: Boolean,
    showVwap: Boolean,
    showRsi: Boolean,
    showMacd: Boolean,
    onSelectSymbol: (String, AssetClass, Timeframe) -> Unit,
    onToggleIndicators: (Boolean, Boolean, Boolean, Boolean) -> Unit,
    onScanAllTimeframes: () -> Unit,
    onSubmitOrder: (String, AssetClass, OrderSide, OrderType, Double, Double?, Double, Double, ExecutionMode) -> Unit,
    onClosePosition: (PositionEntity) -> Unit,
    onInspectOpportunity: (TechnicalSnapshot) -> Unit,
    onOpenAgentsTab: () -> Unit,
    onSetSignalInterval: (Int) -> Unit = {},
    onRefreshSignalNow: () -> Unit = {}
) {
    val activeTick = ticks[uiState.selectedSymbol]
    val livePrice = activeTick?.price ?: uiState.candles.lastOrNull()?.close ?: 0.0
    val unrealizedPnl = positions.sumOf { pos ->
        val p = ticks[pos.symbol]?.price ?: pos.averageEntryPrice
        if (pos.side == OrderSide.BUY.name) (p - pos.averageEntryPrice) * pos.quantity
        else (pos.averageEntryPrice - p) * pos.quantity
    }
    val availableCash = account?.availableCash ?: 100_000.0
    val positionsValue = positions.sumOf { it.quantity * (ticks[it.symbol]?.price ?: it.averageEntryPrice) }
    val totalEquity = availableCash + positionsValue
    val exposurePct = if (totalEquity > 0) (positionsValue / totalEquity) * 100.0 else 0.0

    val now = System.currentTimeMillis()
    val dailyPnl = journal.filter { it.closedAtMs >= now - 86_400_000L }.sumOf { it.netPnl } + unrealizedPnl
    val weeklyPnl = journal.filter { it.closedAtMs >= now - 7L * 86_400_000L }.sumOf { it.netPnl } + unrealizedPnl
    val monthlyPnl = journal.filter { it.closedAtMs >= now - 30L * 86_400_000L }.sumOf { it.netPnl } + unrealizedPnl
    val winRate = if (journal.isNotEmpty()) (journal.count { it.netPnl > 0 }.toDouble() / journal.size) * 100.0 else 0.0

    var orderSide by remember { mutableStateOf(OrderSide.BUY) }
    var orderType by remember { mutableStateOf(OrderType.MARKET) }
    var qtyText by remember { mutableStateOf("0.05") }
    var limitPriceText by remember(uiState.selectedSymbol) { mutableStateOf("") }
    var stopLossText by remember(uiState.selectedSymbol) { mutableStateOf("") }
    var takeProfitText by remember(uiState.selectedSymbol) { mutableStateOf("") }
    LaunchedEffect(uiState.selectedSymbol, livePrice > 0.0) {
        if (stopLossText.isBlank() && livePrice > 0.0) {
            stopLossText = FormatUtils.formatPrice(livePrice * 0.985, uiState.selectedSymbol).replace(",", "")
            takeProfitText = FormatUtils.formatPrice(livePrice * 1.03, uiState.selectedSymbol).replace(",", "")
        }
    }
    var executionMode by remember { mutableStateOf(ExecutionMode.PAPER) }
    var deskAssetFilter by remember { mutableStateOf<AssetClass?>(null) }
    var showSignalOverlay by remember { mutableStateOf(true) }
    var showAllTfMatrix by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(TerminalColors.ObsidianBg)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // 1. Portfolio Telemetry Strip
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricTile(
                        label = "Total Portfolio",
                        value = FormatUtils.formatCurrency(totalEquity),
                        subLabel = "Cash ${FormatUtils.formatCurrency(availableCash)}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Daily P&L",
                        value = FormatUtils.formatSignedCurrency(dailyPnl),
                        valueColor = if (dailyPnl >= 0) TerminalColors.BullEmerald else TerminalColors.BearCrimson,
                        subLabel = "Wk ${FormatUtils.formatSignedCurrency(weeklyPnl)} | Mo ${FormatUtils.formatSignedCurrency(monthlyPnl)}",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricTile(
                        label = "Win Rate / Trades",
                        value = "${String.format("%.1f", winRate)}% (${journal.size})",
                        valueColor = TerminalColors.TelemetryCyan,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "Positions / Exp",
                        value = "${positions.size} (${String.format("%.1f", exposurePct)}%)",
                        valueColor = if (exposurePct > riskConfig.maxPortfolioExposurePct * 0.85) TerminalColors.GoldAccent else TerminalColors.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricTile(
                        label = "AI & WS Feed",
                        value = if (riskConfig.emergencyTradingLock) "LOCKED" else coinbaseWsState.label,
                        valueColor = if (riskConfig.emergencyTradingLock) TerminalColors.BearCrimson else TerminalColors.BullEmerald,
                        subLabel = "${latencyMicros}µs | ${messagesPerSecond} msg/s",
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onOpenAgentsTab() }
                    )
                }
            }
        }

        // 2. Quick Symbol Switcher Strip with Energy & Metals Categories
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = deskAssetFilter == null,
                        onClick = { deskAssetFilter = null },
                        label = { Text("All Pairs", style = MaterialTheme.typography.labelSmall) }
                    )
                    AssetClass.entries.forEach { ac ->
                        FilterChip(
                            selected = deskAssetFilter == ac,
                            onClick = { deskAssetFilter = ac },
                            label = { Text(ac.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                val deskUniverse = remember(universe, deskAssetFilter) {
                    val filtered = if (deskAssetFilter == null) universe else universe.filter { it.assetClass == deskAssetFilter?.name }
                    filtered.sortedWith(compareBy<WatchlistSymbolEntity>({ deskPriorityRank(it.symbol) }, { it.symbol })).take(64)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    deskUniverse.forEach { item ->
                        val ac = AssetClass.entries.firstOrNull { it.name == item.assetClass } ?: AssetClass.STOCK
                        val t = ticks[item.symbol]
                        val selected = item.symbol == uiState.selectedSymbol
                        Column(
                            modifier = Modifier
                                .width(156.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) TerminalColors.CharcoalElevated else TerminalColors.CharcoalSurface)
                                .border(
                                    1.dp,
                                    if (selected) TerminalColors.GoldAccent else TerminalColors.TerminalBorder,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { onSelectSymbol(item.symbol, ac, uiState.selectedTimeframe) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = item.symbol,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TerminalColors.TextPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = ac.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TerminalColors.TextMuted,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            if (t != null) {
                                Text(
                                    text = "${FormatUtils.formatPrice(t.price, item.symbol)} (${FormatUtils.formatPct(t.changePercent24h)})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (t.changePercent24h >= 0) TerminalColors.BullEmerald else TerminalColors.BearCrimson,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    text = item.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TerminalColors.TextMuted,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Live Market Chart Card
        item {
            TerminalCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = uiState.selectedSymbol,
                                style = MaterialTheme.typography.headlineSmall,
                                color = TerminalColors.TextPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                            FeedStatusBadge(activeTick?.feedStatus ?: uiState.candlesFeedStatus)
                        }
                        Text(
                            text = "${activeTick?.sourceName ?: uiState.candlesSourceName} • Bid ${FormatUtils.formatPrice(activeTick?.bid ?: livePrice, uiState.selectedSymbol)} / Ask ${FormatUtils.formatPrice(activeTick?.ask ?: livePrice, uiState.selectedSymbol)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TerminalColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (livePrice > 0) FormatUtils.formatPrice(livePrice, uiState.selectedSymbol) else "—",
                            style = MaterialTheme.typography.headlineMedium,
                            color = if ((activeTick?.changePercent24h ?: 0.0) >= 0) TerminalColors.BullEmerald else TerminalColors.BearCrimson,
                            maxLines = 1,
                            softWrap = false
                        )
                        IconButton(
                            onClick = { onSelectSymbol(uiState.selectedSymbol, uiState.selectedAssetClass, uiState.selectedTimeframe) },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Reload Chart", tint = TerminalColors.GoldAccent)
                        }
                    }
                }

                if (!uiState.candlesNote.isNullOrBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = uiState.candlesNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = TerminalColors.GoldAccent
                    )
                }

                if (uiState.isLoadingCandles) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = TerminalColors.GoldAccent,
                        trackColor = TerminalColors.ObsidianBg
                    )
                }

                Spacer(Modifier.height(8.dp))

                // Timeframes (1m, 5m, 15m, 30m, 1h, 4h, 1d)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Timeframe.entries.forEach { tf ->
                        FilterChip(
                            selected = uiState.selectedTimeframe == tf,
                            onClick = { onSelectSymbol(uiState.selectedSymbol, uiState.selectedAssetClass, tf) },
                            label = { Text(tf.label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TerminalColors.GoldDim,
                                selectedLabelColor = TerminalColors.GoldAccent
                            )
                        )
                    }
                }

                // Indicator & Signal Overlays
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = showSignalOverlay,
                        onClick = { showSignalOverlay = !showSignalOverlay },
                        label = { Text("Entry/TP/SL") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TerminalColors.BullEmeraldDim,
                            selectedLabelColor = TerminalColors.BullEmerald
                        )
                    )
                    FilterChip(
                        selected = showAllTfMatrix,
                        onClick = {
                            showAllTfMatrix = !showAllTfMatrix
                            if (showAllTfMatrix && uiState.timeframeSignals.size < Timeframe.entries.size) {
                                onScanAllTimeframes()
                            }
                        },
                        label = { Text(if (uiState.isLoadingAllTimeframeSignals) "Syncing TF..." else "All-TF Matrix") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TerminalColors.TelemetryCyanDim,
                            selectedLabelColor = TerminalColors.TelemetryCyan
                        )
                    )
                    FilterChip(selected = showEma, onClick = { onToggleIndicators(!showEma, showVwap, showRsi, showMacd) }, label = { Text("EMA 9/21") })
                    FilterChip(selected = showVwap, onClick = { onToggleIndicators(showEma, !showVwap, showRsi, showMacd) }, label = { Text("VWAP") })
                    FilterChip(selected = showRsi, onClick = { onToggleIndicators(showEma, showVwap, !showRsi, showMacd) }, label = { Text("RSI(14)") })
                    FilterChip(selected = showMacd, onClick = { onToggleIndicators(showEma, showVwap, showRsi, !showMacd) }, label = { Text("MACD") })
                }

                Spacer(Modifier.height(6.dp))
                LiveCandlestickChart(
                    candles = uiState.candles,
                    showEma = showEma,
                    showVwap = showVwap,
                    showRsi = showRsi,
                    showMacd = showMacd,
                    symbol = uiState.selectedSymbol,
                    chartSignal = uiState.activeChartSignal,
                    showSignalOverlay = showSignalOverlay,
                    liveTick = activeTick,
                    timeframe = uiState.selectedTimeframe
                )

                // Active Timeframe Entry / TP / SL Signal Card (with 5-30m auto-rotation)
                uiState.activeChartSignal?.let { sig ->
                    Spacer(Modifier.height(8.dp))
                    ChartSignalStrip(
                        signal = sig,
                        signalRefreshMinutes = uiState.signalRefreshIntervalMinutes,
                        lastUpdatedAtMs = uiState.lastSignalUpdatedAtMs,
                        nextRefreshAtMs = uiState.nextSignalRefreshAtMs,
                        onSetSignalInterval = onSetSignalInterval,
                        onRefreshSignalNow = onRefreshSignalNow,
                        onStageToTicket = {
                            orderSide = if (sig.leanDirection == SignalDirection.LONG) OrderSide.BUY else OrderSide.SELL
                            stopLossText = FormatUtils.formatPrice(sig.stopLoss, sig.symbol).replace(",", "")
                            takeProfitText = FormatUtils.formatPrice(sig.takeProfit1, sig.symbol).replace(",", "")
                            val sized = RiskEngine.calculatePositionSize(totalEquity, riskConfig.riskPerTradePct, sig.entryPrice, sig.stopLoss)
                            if (sized > 0) qtyText = String.format("%.4f", sized)
                        }
                    )
                }

                // Multi-Timeframe Entry-TP-SL Matrix (1m, 5m, 15m, 30m, 1h, 4h, 1d)
                if (showAllTfMatrix) {
                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(TerminalColors.ObsidianBg)
                            .border(1.dp, TerminalColors.TerminalBorder, RoundedCornerShape(8.dp))
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("ALL TIMEFRAMES — ENTRY / TP / SL", style = MaterialTheme.typography.labelLarge, color = TerminalColors.TelemetryCyan)
                            OutlinedButton(
                                onClick = onScanAllTimeframes,
                                enabled = !uiState.isLoadingAllTimeframeSignals,
                                modifier = Modifier.height(36.dp)
                            ) {
                                Text("Refresh All 7 TF", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        if (uiState.isLoadingAllTimeframeSignals) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = TerminalColors.TelemetryCyan)
                        }
                        Timeframe.entries.forEach { tf ->
                            val tfSig = uiState.timeframeSignals[tf]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (tf == uiState.selectedTimeframe) TerminalColors.CharcoalElevated else TerminalColors.CharcoalSurface)
                                    .clickable { onSelectSymbol(uiState.selectedSymbol, uiState.selectedAssetClass, tf) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(tf.label, style = MaterialTheme.typography.labelLarge, color = TerminalColors.GoldAccent)
                                    if (tfSig != null) {
                                        val dirColor = when (tfSig.direction) {
                                            SignalDirection.LONG -> TerminalColors.BullEmerald
                                            SignalDirection.SHORT -> TerminalColors.BearCrimson
                                            SignalDirection.NEUTRAL -> TerminalColors.TextSecondary
                                        }
                                        StatusPill(tfSig.direction.name, dirColor)
                                    }
                                }
                                if (tfSig != null) {
                                    Text(
                                        text = "E ${FormatUtils.formatPrice(tfSig.entryPrice, uiState.selectedSymbol)} | TP ${FormatUtils.formatPrice(tfSig.takeProfit1, uiState.selectedSymbol)} | SL ${FormatUtils.formatPrice(tfSig.stopLoss, uiState.selectedSymbol)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TerminalColors.TextPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                } else {
                                    Text("Tap to load ${tf.label}", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextMuted)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Level-2 Market Depth
        item {
            OrderBookDepthCard(depth = uiState.marketDepth)
        }

        // 5. Paper & Broker Order Ticket
        item {
            TerminalCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ORDER EXECUTION TICKET", style = MaterialTheme.typography.titleSmall, color = TerminalColors.GoldAccent)
                    StatusPill(executionMode.label, TerminalColors.TelemetryCyan)
                }
                Spacer(Modifier.height(8.dp))

                // Side selector
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            orderSide = OrderSide.BUY
                            if (livePrice > 0) {
                                stopLossText = FormatUtils.formatPrice(livePrice * 0.985, uiState.selectedSymbol).replace(",", "")
                                takeProfitText = FormatUtils.formatPrice(livePrice * 1.03, uiState.selectedSymbol).replace(",", "")
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("order_side_buy"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (orderSide == OrderSide.BUY) TerminalColors.BullEmerald else TerminalColors.CharcoalElevated,
                            contentColor = if (orderSide == OrderSide.BUY) TerminalColors.ObsidianBg else TerminalColors.TextSecondary
                        )
                    ) {
                        Text("BUY / LONG", style = MaterialTheme.typography.labelLarge)
                    }
                    Button(
                        onClick = {
                            orderSide = OrderSide.SELL
                            if (livePrice > 0) {
                                stopLossText = FormatUtils.formatPrice(livePrice * 1.015, uiState.selectedSymbol).replace(",", "")
                                takeProfitText = FormatUtils.formatPrice(livePrice * 0.97, uiState.selectedSymbol).replace(",", "")
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("order_side_sell"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (orderSide == OrderSide.SELL) TerminalColors.BearCrimson else TerminalColors.CharcoalElevated,
                            contentColor = if (orderSide == OrderSide.SELL) TerminalColors.TextPrimary else TerminalColors.TextSecondary
                        )
                    ) {
                        Text("SELL / SHORT", style = MaterialTheme.typography.labelLarge)
                    }
                }
                Spacer(Modifier.height(8.dp))

                // Order Types
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OrderType.entries.forEach { ot ->
                        FilterChip(
                            selected = orderType == ot,
                            onClick = { orderType = ot },
                            label = { Text(ot.label, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("Quantity") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("order_qty_input")
                    )
                    if (orderType != OrderType.MARKET) {
                        OutlinedTextField(
                            value = limitPriceText,
                            onValueChange = { limitPriceText = it },
                            label = { Text("${orderType.label} Price") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = stopLossText,
                        onValueChange = { stopLossText = it },
                        label = { Text("Stop-Loss (Req)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = takeProfitText,
                        onValueChange = { takeProfitText = it },
                        label = { Text("Take-Profit") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val sl = stopLossText.toDoubleOrNull() ?: 0.0
                            val sized = RiskEngine.calculatePositionSize(totalEquity, riskConfig.riskPerTradePct, livePrice, sl)
                            if (sized > 0) qtyText = String.format("%.4f", sized)
                        },
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("Auto-Size (${riskConfig.riskPerTradePct}%)", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = {
                            val qty = qtyText.toDoubleOrNull() ?: 0.0
                            val lim = limitPriceText.toDoubleOrNull()
                            val sl = stopLossText.toDoubleOrNull() ?: 0.0
                            val tp = takeProfitText.toDoubleOrNull() ?: 0.0
                            onSubmitOrder(
                                uiState.selectedSymbol,
                                uiState.selectedAssetClass,
                                orderSide,
                                orderType,
                                qty,
                                lim,
                                sl,
                                tp,
                                executionMode
                            )
                        },
                        enabled = !riskConfig.emergencyTradingLock && livePrice > 0.0,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("submit_order_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TerminalColors.GoldAccent,
                            contentColor = TerminalColors.ObsidianBg
                        )
                    ) {
                        Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("EXECUTE ${orderSide.label}", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // 6. Active Positions
        item {
            TerminalCard(modifier = Modifier.fillMaxWidth()) {
                Text("ACTIVE POSITIONS (${positions.size})", style = MaterialTheme.typography.titleSmall, color = TerminalColors.TextPrimary)
                Spacer(Modifier.height(8.dp))
                if (positions.isEmpty()) {
                    Text(
                        text = "No open positions. Stage an order above or inspect a scanner signal.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TerminalColors.TextMuted
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        positions.forEach { pos ->
                            val mark = ticks[pos.symbol]?.price ?: pos.averageEntryPrice
                            val pnl = if (pos.side == OrderSide.BUY.name) (mark - pos.averageEntryPrice) * pos.quantity
                            else (pos.averageEntryPrice - mark) * pos.quantity
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(TerminalColors.CharcoalElevated)
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(pos.symbol, style = MaterialTheme.typography.titleSmall, color = TerminalColors.TextPrimary)
                                        StatusPill(pos.side, if (pos.side == "BUY") TerminalColors.BullEmerald else TerminalColors.BearCrimson)
                                    }
                                    Text(
                                        text = "Qty ${String.format("%.4f", pos.quantity)} @ ${FormatUtils.formatPrice(pos.averageEntryPrice, pos.symbol)} • Mark ${FormatUtils.formatPrice(mark, pos.symbol)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TerminalColors.TextSecondary,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "SL ${FormatUtils.formatPrice(pos.stopLoss, pos.symbol)} | TP ${FormatUtils.formatPrice(pos.takeProfit, pos.symbol)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TerminalColors.TextMuted,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = FormatUtils.formatSignedCurrency(pnl),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (pnl >= 0) TerminalColors.BullEmerald else TerminalColors.BearCrimson
                                    )
                                    IconButton(onClick = { onClosePosition(pos) }) {
                                        Icon(Icons.Default.Close, contentDescription = "Close Position", tint = TerminalColors.BearCrimson)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 7. Today's Top Scanner Opportunities
        item {
            TerminalCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("TODAY'S OPPORTUNITIES", style = MaterialTheme.typography.titleSmall, color = TerminalColors.GoldAccent)
                    Icon(Icons.Default.TrendingUp, contentDescription = null, tint = TerminalColors.BullEmerald, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.height(8.dp))
                val topOps = uiState.scannerSnapshots.take(4)
                if (topOps.isEmpty()) {
                    Text("Scanning multi-market universe...", style = MaterialTheme.typography.bodySmall, color = TerminalColors.TextMuted)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        topOps.forEach { snap ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(TerminalColors.CharcoalElevated)
                                    .clickable { onInspectOpportunity(snap) }
                                    .padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(snap.symbol, style = MaterialTheme.typography.titleSmall, color = TerminalColors.TextPrimary)
                                        StatusPill(
                                            snap.bias.name,
                                            when (snap.bias.name) {
                                                "LONG" -> TerminalColors.BullEmerald
                                                "SHORT" -> TerminalColors.BearCrimson
                                                else -> TerminalColors.TextSecondary
                                            }
                                        )
                                    }
                                    Text(
                                        text = "${snap.candlestickPattern} • RSI ${String.format("%.1f", snap.rsi14)} • Vol ${String.format("%.2fx", snap.volumeSpikeRatio)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TerminalColors.TextSecondary
                                    )
                                }
                                Text(
                                    text = FormatUtils.formatPrice(snap.currentPrice, snap.symbol),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TerminalColors.TextPrimary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun ChartSignalStrip(
    signal: ChartTradeSignal,
    signalRefreshMinutes: Int,
    lastUpdatedAtMs: Long,
    nextRefreshAtMs: Long,
    onSetSignalInterval: (Int) -> Unit,
    onRefreshSignalNow: () -> Unit,
    onStageToTicket: () -> Unit
) {
    val dirColor = when (signal.direction) {
        SignalDirection.LONG -> TerminalColors.BullEmerald
        SignalDirection.SHORT -> TerminalColors.BearCrimson
        SignalDirection.NEUTRAL -> TerminalColors.GoldAccent
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(TerminalColors.ObsidianBg)
            .border(1.dp, dirColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill("${signal.timeframe.label} ${signal.direction.name}", dirColor)
                StatusPill("${signal.confidenceScore}% CONF", TerminalColors.TelemetryCyan)
                StatusPill("R:R 1:${String.format("%.1f", signal.riskRewardRatio)}", TerminalColors.GoldAccent)
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = "STAGE ORDER",
                style = MaterialTheme.typography.labelSmall,
                color = TerminalColors.GoldAccent,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(TerminalColors.GoldDim)
                    .clickable { onStageToTicket() }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text("ENTRY", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextMuted, maxLines = 1, softWrap = false)
                Text(FormatUtils.formatPrice(signal.entryPrice, signal.symbol), style = MaterialTheme.typography.labelLarge, color = TerminalColors.GoldAccent, maxLines = 1, softWrap = false)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("TP1 (1.8R)", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextMuted, maxLines = 1, softWrap = false)
                Text(FormatUtils.formatPrice(signal.takeProfit1, signal.symbol), style = MaterialTheme.typography.labelLarge, color = TerminalColors.BullEmerald, maxLines = 1, softWrap = false)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("TP2 (3.0R)", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextMuted, maxLines = 1, softWrap = false)
                Text(FormatUtils.formatPrice(signal.takeProfit2, signal.symbol), style = MaterialTheme.typography.labelLarge, color = TerminalColors.BullEmerald, maxLines = 1, softWrap = false)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("STOP LOSS", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextMuted, maxLines = 1, softWrap = false)
                Text(FormatUtils.formatPrice(signal.stopLoss, signal.symbol), style = MaterialTheme.typography.labelLarge, color = TerminalColors.BearCrimson, maxLines = 1, softWrap = false)
            }
        }
        Text(
            text = signal.rationale,
            style = MaterialTheme.typography.labelSmall,
            color = TerminalColors.TextSecondary
        )
        // Auto-Signal Cycle Controls (5–30 min periodic refresh)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Auto Signal (${signalRefreshMinutes}m): ${FormatUtils.formatTime(lastUpdatedAtMs)} -> ${FormatUtils.formatTime(nextRefreshAtMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = TerminalColors.TelemetryCyan,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "NEXT NOW",
                style = MaterialTheme.typography.labelSmall,
                color = TerminalColors.BullEmerald,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(TerminalColors.BullEmeraldDim)
                    .clickable { onRefreshSignalNow() }
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Cycle:", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextMuted)
            listOf(5, 10, 15, 30).forEach { mins ->
                val selected = signalRefreshMinutes == mins
                Text(
                    text = "${mins}m",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) TerminalColors.ObsidianBg else TerminalColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(if (selected) TerminalColors.GoldAccent else TerminalColors.CharcoalElevated)
                        .clickable { onSetSignalInterval(mins) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

internal fun deskPriorityRank(symbol: String): Int = when (symbol.uppercase()) {
    "XAU-USD" -> 0
    "XAG-USD" -> 1
    "XPT-USD" -> 2
    "XPD-USD" -> 3
    "PAXG-USD" -> 4
    "BTC-USD" -> 5
    "ETH-USD" -> 6
    "SOL-USD" -> 7
    "EURUSD=X" -> 8
    "GBPUSD=X" -> 9
    "USDJPY=X" -> 10
    "EURC-USDC" -> 11
    "CL=F" -> 12
    "BZ=F" -> 13
    "NG=F" -> 14
    "ES=F" -> 15
    "NQ=F" -> 16
    "GC=F" -> 30
    "SI=F" -> 31
    "HG=F" -> 32
    "PL=F" -> 33
    "PA=F" -> 34
    else -> 50
}
