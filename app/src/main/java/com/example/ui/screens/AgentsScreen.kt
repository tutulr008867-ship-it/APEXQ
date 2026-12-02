package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.PriceAlertEntity
import com.example.domain.model.AgentRole
import com.example.domain.model.AgentStatus
import com.example.ui.components.AiFirebaseNoticeBanner
import com.example.ui.components.FormatUtils
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.TerminalColors
import com.example.ui.viewmodel.WorkstationUiState

@Composable
fun AgentsScreen(
    uiState: WorkstationUiState,
    alerts: List<PriceAlertEntity>,
    onRunOrchestration: () -> Unit,
    onAddAlert: (String, Double, Boolean) -> Unit,
    onDeleteAlert: (Long) -> Unit
) {
    val consensus = uiState.orchestratorConsensus
    var expandedAgent by remember { mutableStateOf<AgentRole?>(AgentRole.CHART_SCANNER) }
    var alertPriceText by remember(uiState.selectedSymbol) { mutableStateOf("") }
    var alertAbove by remember { mutableStateOf(true) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(TerminalColors.ObsidianBg)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item { AiFirebaseNoticeBanner() }

        // Central Orchestrator Card
        item {
            TerminalCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = TerminalColors.GoldAccent.copy(alpha = 0.55f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("CENTRAL AI ORCHESTRATOR (11 AGENTS)", style = MaterialTheme.typography.titleSmall, color = TerminalColors.GoldAccent)
                        Text(
                            text = consensus?.finalDecision ?: "Initializing 11-agent pipeline...",
                            style = MaterialTheme.typography.titleMedium,
                            color = TerminalColors.TextPrimary
                        )
                    }
                    Button(
                        onClick = onRunOrchestration,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("run_orchestrator_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TerminalColors.GoldAccent,
                            contentColor = TerminalColors.ObsidianBg
                        )
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Run Cycle")
                        Spacer(Modifier.width(4.dp))
                        Text("SYNC", style = MaterialTheme.typography.labelLarge)
                    }
                }
                if (consensus != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Consensus Score: ${consensus.consensusScore}/100 • Focus: ${consensus.symbol} • Updated ${FormatUtils.formatTime(consensus.generatedAtMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TerminalColors.TelemetryCyan
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("Signal Conflict Resolution:", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextSecondary)
                    consensus.conflictingSignalsResolved.forEach { msg ->
                        Text("• $msg", style = MaterialTheme.typography.bodySmall, color = TerminalColors.TextPrimary)
                    }
                }
            }
        }

        // Price Alert Agent Interactive Config
        item {
            TerminalCard(modifier = Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Default.NotificationsActive, contentDescription = null, tint = TerminalColors.GoldAccent)
                    Text("PRICE ALERT AGENT — LIVE WS WATCHLIST", style = MaterialTheme.typography.titleSmall, color = TerminalColors.TextPrimary)
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = alertPriceText,
                        onValueChange = { alertPriceText = it },
                        label = { Text("${uiState.selectedSymbol} Target $") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(selected = alertAbove, onClick = { alertAbove = true }, label = { Text(">=") })
                    FilterChip(selected = !alertAbove, onClick = { alertAbove = false }, label = { Text("<=") })
                    Button(
                        onClick = {
                            val target = alertPriceText.toDoubleOrNull() ?: return@Button
                            onAddAlert(uiState.selectedSymbol, target, alertAbove)
                            alertPriceText = ""
                        },
                        modifier = Modifier.height(48.dp)
                    ) { Text("Arm") }
                }
                if (alerts.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    alerts.take(5).forEach { al ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${al.symbol} ${if (al.conditionAbove) ">=" else "<="} $${FormatUtils.formatPrice(al.targetPrice)} • ${if (al.triggered) "TRIGGERED" else "ARMED"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (al.triggered) TerminalColors.GoldAccent else TerminalColors.BullEmerald
                            )
                            IconButton(onClick = { onDeleteAlert(al.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete Alert", tint = TerminalColors.TextMuted)
                            }
                        }
                    }
                }
            }
        }

        // All 11 Specialized AI Agents
        val reports = consensus?.agentReports ?: emptyList()
        items(reports, key = { it.role.name }) { report ->
            val isExpanded = expandedAgent == report.role
            val statusColor = when (report.status) {
                AgentStatus.ACTIVE_MONITORING, AgentStatus.RUNNING -> TerminalColors.BullEmerald
                AgentStatus.ALERT -> TerminalColors.GoldAccent
                AgentStatus.BLOCKED, AgentStatus.ERROR -> TerminalColors.BearCrimson
                AgentStatus.IDLE -> TerminalColors.TextSecondary
            }

            TerminalCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expandedAgent = if (isExpanded) null else report.role }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            StatusPill(report.role.code, TerminalColors.TelemetryCyan)
                            Text(report.role.title, style = MaterialTheme.typography.titleSmall, color = TerminalColors.TextPrimary)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(report.outputSummary, style = MaterialTheme.typography.bodySmall, color = TerminalColors.TextSecondary)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        StatusPill(report.status.label, statusColor)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "${report.executionTimeMs}ms • ${String.format("%.1f", report.accuracyScore)}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = TerminalColors.TextMuted
                        )
                    }
                }
                if (isExpanded) {
                    Spacer(Modifier.height(8.dp))
                    Text(report.role.responsibility, style = MaterialTheme.typography.labelSmall, color = TerminalColors.GoldAccent)
                    Spacer(Modifier.height(4.dp))
                    Text("Inputs: ${report.inputSummary}", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextSecondary)
                    Text("Bias: ${report.signalBias}", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TelemetryCyan)
                    Spacer(Modifier.height(4.dp))
                    Text("Execution Logs:", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextMuted)
                    report.logs.forEach { logLine ->
                        Text(logLine, style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextPrimary)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
