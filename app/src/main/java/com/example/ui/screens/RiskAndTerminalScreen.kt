package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.OrderEntity
import com.example.data.local.RiskConfigEntity
import com.example.data.local.TradeJournalEntity
import com.example.data.network.WsConnectionState
import com.example.ui.components.AiFirebaseNoticeBanner
import com.example.ui.components.EquityCurveChart
import com.example.ui.components.FormatUtils
import com.example.ui.components.MetricTile
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.TerminalColors
import com.example.ui.viewmodel.WorkstationUiState
import kotlin.math.abs

@Composable
fun RiskAndTerminalScreen(
    uiState: WorkstationUiState,
    riskConfig: RiskConfigEntity,
    orders: List<OrderEntity>,
    journal: List<TradeJournalEntity>,
    coinbaseWsState: WsConnectionState,
    finnhubWsState: WsConnectionState,
    hasFinnhubKey: Boolean,
    onTerminalSubmit: (String) -> Unit,
    onUpdateRiskConfig: (RiskConfigEntity) -> Unit,
    onUpdateJournalNote: (Long, String) -> Unit,
    onResetPaperAccount: () -> Unit
) {
    var subTab by remember { mutableIntStateOf(0) }
    var terminalInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(TerminalColors.ObsidianBg)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(selected = subTab == 0, onClick = { subTab = 0 }, label = { Text("AI Terminal") })
                FilterChip(selected = subTab == 1, onClick = { subTab = 1 }, label = { Text("Risk Engine") })
                FilterChip(selected = subTab == 2, onClick = { subTab = 2 }, label = { Text("Analytics & Journal") })
                FilterChip(selected = subTab == 3, onClick = { subTab = 3 }, label = { Text("Feeds & Config") })
            }
        }

        when (subTab) {
            0 -> {
                // AI Trading Terminal
                item { AiFirebaseNoticeBanner() }

                item {
                    TerminalCard(modifier = Modifier.fillMaxWidth(), containerColor = TerminalColors.ObsidianBg) {
                        Text("AI TRADING TERMINAL", style = MaterialTheme.typography.titleSmall, color = TerminalColors.GoldAccent)
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("help", "scan", "analyze BTC-USD", "backtest EMA", "montecarlo 10000", "agents", "alerts").forEach { cmd ->
                                FilterChip(
                                    selected = false,
                                    onClick = { onTerminalSubmit(cmd) },
                                    label = { Text(cmd, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(TerminalColors.CharcoalSurface)
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            uiState.terminalEntries.takeLast(18).forEach { entry ->
                                Text(
                                    text = entry.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = when {
                                        entry.isUserCommand -> TerminalColors.GoldAccent
                                        entry.isSampleAi -> TerminalColors.TelemetryCyan
                                        else -> TerminalColors.BullEmerald
                                    }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = terminalInput,
                                onValueChange = { terminalInput = it },
                                placeholder = { Text("Enter command or ask AI analyst...") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("terminal_input")
                            )
                            IconButton(
                                onClick = {
                                    if (terminalInput.isNotBlank()) {
                                        onTerminalSubmit(terminalInput)
                                        terminalInput = ""
                                    }
                                },
                                modifier = Modifier.testTag("terminal_send_button")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Terminal Command", tint = TerminalColors.GoldAccent)
                            }
                        }
                    }
                }
            }

            1 -> {
                // Advanced Risk Management Engine
                item {
                    var riskTradeText by remember(riskConfig) { mutableStateOf(riskConfig.riskPerTradePct.toString()) }
                    var maxDailyLossText by remember(riskConfig) { mutableStateOf(riskConfig.maxDailyLossPct.toString()) }
                    var maxDdText by remember(riskConfig) { mutableStateOf(riskConfig.maxDrawdownPct.toString()) }
                    var maxExpText by remember(riskConfig) { mutableStateOf(riskConfig.maxPortfolioExposurePct.toString()) }
                    var maxTradesText by remember(riskConfig) { mutableStateOf(riskConfig.maxDailyTrades.toString()) }

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TerminalCard(
                            modifier = Modifier.fillMaxWidth(),
                            borderColor = if (riskConfig.emergencyTradingLock) TerminalColors.BearCrimson else TerminalColors.TerminalBorder
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.Warning, contentDescription = null, tint = TerminalColors.BearCrimson)
                                    Column {
                                        Text("EMERGENCY TRADING LOCK", style = MaterialTheme.typography.titleSmall, color = TerminalColors.BearCrimson)
                                        Text("Immediately blocks all simulated Desk orders", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextSecondary)
                                    }
                                }
                                Switch(
                                    checked = riskConfig.emergencyTradingLock,
                                    onCheckedChange = { locked -> onUpdateRiskConfig(riskConfig.copy(emergencyTradingLock = locked)) },
                                    modifier = Modifier.testTag("emergency_lock_switch")
                                )
                            }
                        }

                        TerminalCard(modifier = Modifier.fillMaxWidth()) {
                            Text("INSTITUTIONAL RISK GUARDRAILS", style = MaterialTheme.typography.titleSmall, color = TerminalColors.GoldAccent)
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = riskTradeText, onValueChange = { riskTradeText = it }, label = { Text("Risk/Trade %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                                OutlinedTextField(value = maxDailyLossText, onValueChange = { maxDailyLossText = it }, label = { Text("Max Daily Loss %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = maxDdText, onValueChange = { maxDdText = it }, label = { Text("Max Drawdown %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                                OutlinedTextField(value = maxExpText, onValueChange = { maxExpText = it }, label = { Text("Max Exposure %") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = maxTradesText, onValueChange = { maxTradesText = it }, label = { Text("Daily Trade Limit") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    onUpdateRiskConfig(
                                        riskConfig.copy(
                                            riskPerTradePct = (riskTradeText.toDoubleOrNull() ?: 1.0).coerceIn(0.1, 10.0),
                                            maxDailyLossPct = (maxDailyLossText.toDoubleOrNull() ?: 3.0).coerceIn(0.5, 25.0),
                                            maxDrawdownPct = (maxDdText.toDoubleOrNull() ?: 10.0).coerceIn(1.0, 50.0),
                                            maxPortfolioExposurePct = (maxExpText.toDoubleOrNull() ?: 60.0).coerceIn(5.0, 100.0),
                                            maxDailyTrades = (maxTradesText.toIntOrNull() ?: 20).coerceIn(1, 200)
                                        )
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                            ) {
                                Text("APPLY RISK PARAMETERS")
                            }
                        }
                    }
                }
            }

            2 -> {
                // Analytics, Equity Curve & Trade Journal
                item {
                    val wins = journal.filter { it.netPnl > 0 }
                    val losses = journal.filter { it.netPnl <= 0 }
                    val avgWin = if (wins.isNotEmpty()) wins.map { it.netPnl }.average() else 0.0
                    val avgLoss = if (losses.isNotEmpty()) losses.map { abs(it.netPnl) }.average() else 0.0
                    val winRate = if (journal.isNotEmpty()) (wins.size.toDouble() / journal.size) * 100.0 else 0.0
                    val eqCurve = remember(journal) {
                        var eq = 100_000.0
                        listOf(eq) + journal.reversed().map {
                            eq += it.netPnl
                            eq
                        }
                    }
                    TerminalCard(modifier = Modifier.fillMaxWidth()) {
                        Text("PERFORMANCE ANALYTICS", style = MaterialTheme.typography.titleSmall, color = TerminalColors.GoldAccent)
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile("Wins / Losses", "${wins.size} / ${losses.size}", Modifier.weight(1f))
                            MetricTile("Win Rate", "${String.format("%.1f", winRate)}%", Modifier.weight(1f), TerminalColors.TelemetryCyan)
                            MetricTile("Avg Win / Loss", "${FormatUtils.formatCurrency(avgWin)} / ${FormatUtils.formatCurrency(avgLoss)}", Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        EquityCurveChart(values = eqCurve)
                    }
                }

                item {
                    Text("TRADE JOURNAL (${journal.size})", style = MaterialTheme.typography.titleSmall, color = TerminalColors.TextPrimary)
                }

                if (journal.isEmpty()) {
                    item {
                        TerminalCard(modifier = Modifier.fillMaxWidth()) {
                            Text("No closed trades recorded yet. Close an active Desk position to populate your verified journal.", style = MaterialTheme.typography.bodySmall, color = TerminalColors.TextMuted)
                        }
                    }
                } else {
                    items(journal, key = { it.id }) { entry ->
                        var editingNote by remember(entry.id) { mutableStateOf(false) }
                        var noteDraft by remember(entry.id, entry.notes) { mutableStateOf(entry.notes) }
                        TerminalCard(modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${entry.symbol} (${entry.side})", style = MaterialTheme.typography.titleSmall, color = TerminalColors.TextPrimary)
                                Text(
                                    text = FormatUtils.formatSignedCurrency(entry.netPnl),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (entry.netPnl >= 0) TerminalColors.BullEmerald else TerminalColors.BearCrimson
                                )
                            }
                            Text(
                                text = "Entry ${FormatUtils.formatPrice(entry.entryPrice)} -> Exit ${FormatUtils.formatPrice(entry.exitPrice)} • R:R ${String.format("%.2f", entry.riskRewardActual)} • Fees ${FormatUtils.formatCurrency(entry.feesAndSlippage)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TerminalColors.TextSecondary
                            )
                            Text("Agent: ${entry.agentAttribution} | ${FormatUtils.formatDateTime(entry.closedAtMs)}", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextMuted)
                            if (entry.notes.isNotBlank() && !editingNote) {
                                Spacer(Modifier.height(4.dp))
                                Text("Note: ${entry.notes}", style = MaterialTheme.typography.bodySmall, color = TerminalColors.GoldAccent)
                            }
                            if (editingNote) {
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = noteDraft,
                                    onValueChange = { noteDraft = it },
                                    label = { Text("Execution & Review Note") },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { editingNote = false }) { Text("Cancel") }
                                    TextButton(onClick = {
                                        onUpdateJournalNote(entry.id, noteDraft.trim())
                                        editingNote = false
                                    }) { Text("Save Note") }
                                }
                            } else {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { editingNote = true }) {
                                        Text(if (entry.notes.isBlank()) "Add Note" else "Edit Note")
                                    }
                                }
                            }
                        }
                    }
                }

                item {
                    Text("RECENT ORDER AUDIT LOG (${orders.size})", style = MaterialTheme.typography.titleSmall, color = TerminalColors.TextPrimary)
                }
                items(orders.take(15), key = { it.id }) { ord ->
                    TerminalCard(modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${ord.side} ${ord.orderType} ${ord.symbol}", style = MaterialTheme.typography.labelLarge, color = TerminalColors.TextPrimary)
                            StatusPill(
                                ord.status,
                                when (ord.status) {
                                    "FILLED" -> TerminalColors.BullEmerald
                                    "REJECTED" -> TerminalColors.BearCrimson
                                    else -> TerminalColors.GoldAccent
                                }
                            )
                        }
                        Text(
                            text = "Qty ${String.format("%.4f", ord.quantity)} • Req ${FormatUtils.formatPrice(ord.requestedPrice)} • Fill ${FormatUtils.formatPrice(ord.filledPrice)} • Mode ${ord.executionMode}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TerminalColors.TextSecondary
                        )
                        if (!ord.rejectReason.isNullOrBlank()) {
                            Text("Reason: ${ord.rejectReason}", style = MaterialTheme.typography.labelSmall, color = TerminalColors.BearCrimson)
                        }
                    }
                }
            }

            3 -> {
                // Live Data Feed Diagnostics & Desk Simulator Reset
                item {
                    TerminalCard(modifier = Modifier.fillMaxWidth()) {
                        Text("LIVE MARKET FEED CONNECTIVITY", style = MaterialTheme.typography.titleSmall, color = TerminalColors.GoldAccent)
                        Spacer(Modifier.height(8.dp))
                        Text("• Swissquote Interbank Spot BBO (XAU-USD, XAG-USD, FX): ACTIVE (Zero Key)", style = MaterialTheme.typography.bodySmall, color = TerminalColors.BullEmerald)
                        Text("• Coinbase Exchange WS (Crypto, PAXG-USD, EURC): ${coinbaseWsState.label}", style = MaterialTheme.typography.bodySmall, color = TerminalColors.BullEmerald)
                        Text("• Finnhub / Yahoo Live WS (Equities, Energy, Futures): ${if (hasFinnhubKey) finnhubWsState.label else "Yahoo Live/Intraday active"}", style = MaterialTheme.typography.bodySmall, color = TerminalColors.TextSecondary)
                        Text("• Execution Mode: Built-In Risk-Validated Desk Simulator (No external broker required)", style = MaterialTheme.typography.bodySmall, color = TerminalColors.TelemetryCyan)
                    }
                }

                item {
                    OutlinedButton(
                        onClick = onResetPaperAccount,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("reset_paper_button")
                    ) {
                        Text("Reset Simulated Desk Balance ($100,000.00)")
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
