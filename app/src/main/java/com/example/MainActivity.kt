package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Newspaper
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.model.FeedStatus
import com.example.ui.components.FeedStatusBadge
import com.example.ui.screens.AgentsScreen
import com.example.ui.screens.DeskDashboardScreen
import com.example.ui.screens.IntelScreen
import com.example.ui.screens.QuantLabScreen
import com.example.ui.screens.RiskAndTerminalScreen
import com.example.ui.screens.ScannerScreen
import com.example.ui.theme.ApexQuantTheme
import com.example.ui.theme.TerminalColors
import com.example.ui.viewmodel.TradingWorkstationViewModel
import com.example.ui.viewmodel.WorkstationTab

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ApexQuantTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = TerminalColors.ObsidianBg
                ) {
                    ApexQuantWorkstationRoot()
                }
            }
        }
    }
}

@Composable
fun ApexQuantWorkstationRoot(
    viewModel: TradingWorkstationViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val ticks by viewModel.ticks.collectAsStateWithLifecycle()
    val account by viewModel.account.collectAsStateWithLifecycle()
    val positions by viewModel.positions.collectAsStateWithLifecycle()
    val orders by viewModel.orders.collectAsStateWithLifecycle()
    val journal by viewModel.journal.collectAsStateWithLifecycle()
    val riskConfig by viewModel.riskConfig.collectAsStateWithLifecycle()
    val alerts by viewModel.alerts.collectAsStateWithLifecycle()
    val universe by viewModel.universe.collectAsStateWithLifecycle()
    val simulationRuns by viewModel.simulationRuns.collectAsStateWithLifecycle()
    val coinbaseWsState by viewModel.coinbaseWsState.collectAsStateWithLifecycle()
    val finnhubWsState by viewModel.finnhubWsState.collectAsStateWithLifecycle()
    val latencyMicros by viewModel.lastLatencyMicros.collectAsStateWithLifecycle()
    val msgPerSec by viewModel.messagesPerSecond.collectAsStateWithLifecycle()
    val showEma by viewModel.showEma.collectAsStateWithLifecycle()
    val showVwap by viewModel.showVwap.collectAsStateWithLifecycle()
    val showRsi by viewModel.showRsi.collectAsStateWithLifecycle()
    val showMacd by viewModel.showMacd.collectAsStateWithLifecycle()

    // Navigate back to Desk tab when on secondary tabs
    BackHandler(enabled = uiState.activeTab != WorkstationTab.DESK) {
        viewModel.selectTab(WorkstationTab.DESK)
    }

    val navItems = listOf(
        WorkstationTab.DESK to Icons.Default.CandlestickChart,
        WorkstationTab.SCANNER to Icons.Default.Radar,
        WorkstationTab.AGENTS to Icons.Default.Hub,
        WorkstationTab.INTEL to Icons.Default.Newspaper,
        WorkstationTab.QUANT to Icons.Default.Analytics,
        WorkstationTab.TERMINAL to Icons.Default.Terminal
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = TerminalColors.ObsidianBg,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(TerminalColors.CharcoalSurface)
                        .statusBarsPadding()
                ) {
                    TopWorkstationBar(
                        selectedSymbol = uiState.selectedSymbol,
                        feedStatus = ticks[uiState.selectedSymbol]?.feedStatus ?: uiState.candlesFeedStatus,
                        latencyMicros = latencyMicros,
                        operatorName = account?.operatorName ?: "Operator"
                    )
                    if (riskConfig.emergencyTradingLock) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(TerminalColors.BearCrimson)
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.emergency_lock_active),
                                style = MaterialTheme.typography.labelSmall,
                                color = TerminalColors.TextPrimary
                            )
                        }
                    }
                    val banner = uiState.triggeredAlertBanner ?: uiState.statusBanner
                    if (!banner.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(TerminalColors.GoldDim)
                                .clickable { viewModel.dismissBanners() }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(banner, style = MaterialTheme.typography.labelSmall, color = TerminalColors.GoldAccent, modifier = Modifier.weight(1f))
                            Text("DISMISS", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextPrimary)
                        }
                    }
                }
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = TerminalColors.CharcoalSurface,
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        navItems.forEach { (tab, icon) ->
                            NavigationBarItem(
                                selected = uiState.activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { Icon(icon, contentDescription = tab.label, modifier = Modifier.size(20.dp)) },
                                label = { Text(tab.label.substringBefore(" "), style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = TerminalColors.GoldAccent,
                                    selectedTextColor = TerminalColors.GoldAccent,
                                    indicatorColor = TerminalColors.GoldDim,
                                    unselectedIconColor = TerminalColors.TextMuted,
                                    unselectedTextColor = TerminalColors.TextMuted
                                )
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = TerminalColors.CharcoalSurface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        navItems.forEach { (tab, icon) ->
                            NavigationRailItem(
                                selected = uiState.activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { Icon(icon, contentDescription = tab.label) },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.testTag("nav_rail_${tab.name.lowercase()}"),
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = TerminalColors.GoldAccent,
                                    selectedTextColor = TerminalColors.GoldAccent,
                                    indicatorColor = TerminalColors.GoldDim,
                                    unselectedIconColor = TerminalColors.TextMuted,
                                    unselectedTextColor = TerminalColors.TextMuted
                                )
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (uiState.activeTab) {
                        WorkstationTab.DESK -> DeskDashboardScreen(
                            uiState = uiState,
                            ticks = ticks,
                            account = account,
                            positions = positions,
                            journal = journal,
                            riskConfig = riskConfig,
                            universe = universe,
                            coinbaseWsState = coinbaseWsState,
                            latencyMicros = latencyMicros,
                            messagesPerSecond = msgPerSec,
                            showEma = showEma,
                            showVwap = showVwap,
                            showRsi = showRsi,
                            showMacd = showMacd,
                            onSelectSymbol = viewModel::selectSymbolAndTimeframe,
                            onToggleIndicators = viewModel::toggleIndicators,
                            onScanAllTimeframes = viewModel::scanAllTimeframeSignals,
                            onSetSignalInterval = viewModel::setSignalRefreshInterval,
                            onRefreshSignalNow = viewModel::refreshChartSignalNow,
                            onSubmitOrder = viewModel::submitOrder,
                            onClosePosition = viewModel::closePosition,
                            onInspectOpportunity = { snap ->
                                viewModel.inspectOpportunity(snap)
                                viewModel.selectTab(WorkstationTab.SCANNER)
                            },
                            onOpenAgentsTab = { viewModel.selectTab(WorkstationTab.AGENTS) }
                        )
                        WorkstationTab.SCANNER -> ScannerScreen(
                            uiState = uiState,
                            universe = universe,
                            onScanNow = viewModel::scanMarketUniverse,
                            onSetFilter = viewModel::setScannerFilter,
                            onSetAssetFilter = viewModel::setScannerAssetFilter,
                            onSetQuery = viewModel::setScannerQuery,
                            onAddSymbol = viewModel::addSymbolToUniverse,
                            onExpandUniverse = viewModel::expandUniverseToInstitutional,
                            onInspectOpportunity = viewModel::inspectOpportunity,
                            onLoadOnChart = { sym, ac ->
                                viewModel.selectSymbolAndTimeframe(sym, ac, uiState.selectedTimeframe)
                                viewModel.selectTab(WorkstationTab.DESK)
                            }
                        )
                        WorkstationTab.AGENTS -> AgentsScreen(
                            uiState = uiState,
                            alerts = alerts,
                            onRunOrchestration = { viewModel.runAgentOrchestration() },
                            onAddAlert = viewModel::addPriceAlert,
                            onDeleteAlert = viewModel::deletePriceAlert
                        )
                        WorkstationTab.INTEL -> IntelScreen(
                            uiState = uiState,
                            hasFinnhubKey = viewModel.hasFinnhubKey,
                            onRefreshIntel = viewModel::refreshIntel,
                            onSelectSymbol = { sym, ac ->
                                viewModel.selectSymbolAndTimeframe(sym, ac, uiState.selectedTimeframe)
                                viewModel.selectTab(WorkstationTab.DESK)
                            }
                        )
                        WorkstationTab.QUANT -> QuantLabScreen(
                            uiState = uiState,
                            simulationRuns = simulationRuns,
                            onRunBacktest = viewModel::runBacktest,
                            onToggleReplayPlayPause = viewModel::toggleReplayPlayPause,
                            onSetReplaySpeed = viewModel::setReplaySpeed,
                            onResetReplay = viewModel::resetReplay,
                            onExecuteReplayTrade = viewModel::executeReplaySimulatedTrade,
                            onRunMonteCarlo = viewModel::runMonteCarlo
                        )
                        WorkstationTab.TERMINAL -> RiskAndTerminalScreen(
                            uiState = uiState,
                            riskConfig = riskConfig,
                            orders = orders,
                            journal = journal,
                            coinbaseWsState = coinbaseWsState,
                            finnhubWsState = finnhubWsState,
                            hasFinnhubKey = viewModel.hasFinnhubKey,
                            onTerminalSubmit = viewModel::submitTerminalInput,
                            onUpdateRiskConfig = viewModel::updateRiskConfig,
                            onUpdateJournalNote = viewModel::updateJournalNote,
                            onResetPaperAccount = viewModel::resetPaperAccount
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopWorkstationBar(
    selectedSymbol: String,
    feedStatus: FeedStatus,
    latencyMicros: Long,
    operatorName: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(TerminalColors.CharcoalSurface)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "APEXQUANT",
                style = MaterialTheme.typography.titleMedium,
                color = TerminalColors.GoldAccent,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = "• $selectedSymbol",
                style = MaterialTheme.typography.titleSmall,
                color = TerminalColors.TextPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            FeedStatusBadge(feedStatus)
        }
        Spacer(Modifier.width(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (latencyMicros > 0L) {
                Text(
                    text = "${latencyMicros}µs",
                    style = MaterialTheme.typography.labelSmall,
                    color = TerminalColors.TelemetryCyan,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Text(
                text = operatorName,
                style = MaterialTheme.typography.labelSmall,
                color = TerminalColors.TextSecondary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
