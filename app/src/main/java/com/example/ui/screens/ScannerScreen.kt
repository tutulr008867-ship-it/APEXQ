package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.WatchlistSymbolEntity
import com.example.domain.model.AssetClass
import com.example.domain.model.ScannerFilter
import com.example.domain.model.SignalDirection
import com.example.domain.model.TechnicalSnapshot
import com.example.domain.model.Timeframe
import com.example.domain.model.TradeSignal
import com.example.ui.components.AiFirebaseNoticeBanner
import com.example.ui.components.FeedStatusBadge
import com.example.ui.components.FormatUtils
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.TerminalColors
import com.example.ui.viewmodel.WorkstationUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScreen(
    uiState: WorkstationUiState,
    universe: List<WatchlistSymbolEntity>,
    onScanNow: (Int) -> Unit,
    onSetFilter: (ScannerFilter) -> Unit,
    onSetAssetFilter: (AssetClass?) -> Unit,
    onSetQuery: (String) -> Unit,
    onAddSymbol: (String, AssetClass) -> Unit,
    onExpandUniverse: () -> Unit,
    onInspectOpportunity: (TechnicalSnapshot?) -> Unit,
    onLoadOnChart: (String, AssetClass) -> Unit
) {
    var showAddDialog by remember { mutableStateOf(false) }

    val filtered = remember(
        uiState.scannerSnapshots,
        uiState.scannerFilter,
        uiState.scannerAssetFilter,
        uiState.scannerQuery
    ) {
        uiState.scannerSnapshots.filter { snap ->
            val matchQuery = uiState.scannerQuery.isBlank() ||
                snap.symbol.contains(uiState.scannerQuery, ignoreCase = true)
            val matchAsset = uiState.scannerAssetFilter == null || snap.assetClass == uiState.scannerAssetFilter
            val matchFilter = when (uiState.scannerFilter) {
                ScannerFilter.ALL -> true
                ScannerFilter.BULLISH -> snap.bias == SignalDirection.LONG
                ScannerFilter.BEARISH -> snap.bias == SignalDirection.SHORT
                ScannerFilter.BREAKOUT -> snap.isBreakout || snap.isBreakdown
                ScannerFilter.REVERSAL -> snap.isReversal
                ScannerFilter.HIGH_VOLUME -> snap.volumeSpikeRatio >= 1.25
            }
            matchQuery && matchAsset && matchFilter
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(TerminalColors.ObsidianBg)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            TerminalCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("1,000-SYMBOL MARKET SCANNER", style = MaterialTheme.typography.titleSmall, color = TerminalColors.GoldAccent)
                        Text(
                            text = "Configured Universe: ${universe.size} / 1,000 symbols • Active Signals: ${uiState.scannerSnapshots.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TerminalColors.TextSecondary
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { showAddDialog = true }, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Default.Add, contentDescription = "Add Symbol", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onScanNow(minOf(universe.size, 60)) },
                        enabled = !uiState.isScanningUniverse,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("run_scanner_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TerminalColors.BullEmerald,
                            contentColor = TerminalColors.ObsidianBg
                        )
                    ) {
                        Text(if (uiState.isScanningUniverse) "SCANNING..." else "SCAN LIVE MARKETS", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = onExpandUniverse,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text("+Expand List", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (uiState.isScanningUniverse || uiState.scanProgressText.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    if (uiState.isScanningUniverse) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = TerminalColors.GoldAccent)
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(uiState.scanProgressText, style = MaterialTheme.typography.labelSmall, color = TerminalColors.TelemetryCyan)
                }
            }
        }

        item {
            OutlinedTextField(
                value = uiState.scannerQuery,
                onValueChange = onSetQuery,
                placeholder = { Text("Filter symbol (BTC-USD, CL=F, GC=F, NVDA, EURUSD=X...)") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Asset Class & Opportunity Filters
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = uiState.scannerAssetFilter == null,
                        onClick = { onSetAssetFilter(null) },
                        label = { Text("All Markets") }
                    )
                    AssetClass.entries.forEach { ac ->
                        FilterChip(
                            selected = uiState.scannerAssetFilter == ac,
                            onClick = { onSetAssetFilter(ac) },
                            label = { Text(ac.label) }
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ScannerFilter.entries.forEach { f ->
                        FilterChip(
                            selected = uiState.scannerFilter == f,
                            onClick = { onSetFilter(f) },
                            label = { Text(f.label) }
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                TerminalCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "No symbols match the current filter. Tap 'SCAN LIVE MARKETS' or switch filters.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TerminalColors.TextMuted
                    )
                }
            }
        } else {
            items(filtered, key = { it.symbol }) { snap ->
                TerminalCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onInspectOpportunity(snap) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(snap.symbol, style = MaterialTheme.typography.titleMedium, color = TerminalColors.TextPrimary)
                            StatusPill(snap.assetClass.label, TerminalColors.TelemetryCyan)
                            FeedStatusBadge(snap.feedStatus)
                        }
                        Text(
                            text = FormatUtils.formatPrice(snap.currentPrice, snap.symbol),
                            style = MaterialTheme.typography.titleSmall,
                            color = TerminalColors.TextPrimary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        StatusPill(
                            snap.bias.name,
                            when (snap.bias) {
                                SignalDirection.LONG -> TerminalColors.BullEmerald
                                SignalDirection.SHORT -> TerminalColors.BearCrimson
                                SignalDirection.NEUTRAL -> TerminalColors.TextSecondary
                            }
                        )
                        Text(
                            text = "RSI ${String.format("%.1f", snap.rsi14)} | MACD ${String.format("%.2f", snap.macdHistogram)} | ATR ${String.format("%.2f%%", snap.atrPercent)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TerminalColors.TextSecondary
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${snap.candlestickPattern} • ${snap.marketStructure}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TerminalColors.GoldAccent
                        )
                        Text(
                            text = "Vol ${String.format("%.2fx", snap.volumeSpikeRatio)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (snap.volumeSpikeRatio >= 1.25) TerminalColors.BullEmerald else TerminalColors.TextMuted
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Sup ${FormatUtils.formatPrice(snap.supportLevel, snap.symbol)} | Res ${FormatUtils.formatPrice(snap.resistanceLevel, snap.symbol)} | VWAP ${FormatUtils.formatPrice(snap.vwap, snap.symbol)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TerminalColors.TextMuted
                    )
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showAddDialog) {
        var newSym by remember { mutableStateOf("") }
        var newAsset by remember { mutableStateOf(AssetClass.STOCK) }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            containerColor = TerminalColors.CharcoalSurface,
            title = { Text("Add Instrument to Scanner", color = TerminalColors.TextPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newSym,
                        onValueChange = { newSym = it },
                        label = { Text("Ticker (e.g. AAPL, BTC-USD, EURUSD=X)") },
                        singleLine = true
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AssetClass.entries.forEach { ac ->
                            FilterChip(
                                selected = newAsset == ac,
                                onClick = { newAsset = ac },
                                label = { Text(ac.label) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (newSym.isNotBlank()) {
                        onAddSymbol(newSym, newAsset)
                        showAddDialog = false
                    }
                }) { Text("Add Symbol") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            }
        )
    }

    // AI Trade Analysis & Signal Sheet
    val selected = uiState.selectedOpportunity
    val signal: TradeSignal? = uiState.orchestratorConsensus?.tradeSignal
    if (selected != null) {
        ModalBottomSheet(
            onDismissRequest = { onInspectOpportunity(null) },
            containerColor = TerminalColors.CharcoalSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${selected.symbol} — TRADE ANALYSIS", style = MaterialTheme.typography.headlineSmall, color = TerminalColors.TextPrimary)
                    FeedStatusBadge(selected.feedStatus)
                }

                AiFirebaseNoticeBanner()

                if (signal != null && signal.symbol == selected.symbol) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StatusPill("DIRECTION: ${signal.direction.name}", if (signal.direction == SignalDirection.LONG) TerminalColors.BullEmerald else TerminalColors.BearCrimson)
                        StatusPill("CONFIDENCE: ${signal.confidenceScore}%", TerminalColors.GoldAccent)
                        StatusPill("R:R ${String.format("%.2f", signal.riskRewardRatio)}", TerminalColors.TelemetryCyan)
                    }
                    TerminalCard(containerColor = TerminalColors.CharcoalElevated) {
                        Text(
                            "Entry Zone: ${FormatUtils.formatPrice(signal.entryZoneLow, selected.symbol)} – ${FormatUtils.formatPrice(signal.entryZoneHigh, selected.symbol)}",
                            style = MaterialTheme.typography.labelLarge,
                            color = TerminalColors.TextPrimary
                        )
                        Text(
                            "Stop-Loss: ${FormatUtils.formatPrice(signal.stopLoss, selected.symbol)}  |  Target 1: ${FormatUtils.formatPrice(signal.target1, selected.symbol)}  |  Target 2: ${FormatUtils.formatPrice(signal.target2, selected.symbol)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TerminalColors.BullEmerald
                        )
                        Text(
                            "Suggested Size: ${String.format("%.4f", signal.suggestedPositionSize)} units",
                            style = MaterialTheme.typography.bodySmall,
                            color = TerminalColors.TelemetryCyan
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(signal.technicalExplanation, style = MaterialTheme.typography.bodySmall, color = TerminalColors.TextSecondary)
                        Spacer(Modifier.height(4.dp))
                        Text("News: ${signal.newsSentiment}", style = MaterialTheme.typography.bodySmall, color = TerminalColors.GoldAccent)
                        Spacer(Modifier.height(4.dp))
                        Text("Market Trend: ${signal.marketTrend}", style = MaterialTheme.typography.bodySmall, color = TerminalColors.TextSecondary)
                        Spacer(Modifier.height(6.dp))
                        Text("Reasons to Avoid / Caution:", style = MaterialTheme.typography.labelSmall, color = TerminalColors.BearCrimson)
                        signal.reasonsToAvoid.forEach { reason ->
                            Text("• $reason", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextSecondary)
                        }
                    }
                }

                Button(
                    onClick = {
                        onLoadOnChart(selected.symbol, selected.assetClass)
                        onInspectOpportunity(null)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TerminalColors.GoldAccent,
                        contentColor = TerminalColors.ObsidianBg
                    )
                ) {
                    Text("LOAD ${selected.symbol} ON LIVE DESK CHART", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
