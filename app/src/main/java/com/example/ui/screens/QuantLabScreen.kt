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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.SimulationRunEntity
import com.example.domain.model.BacktestStrategy
import com.example.ui.components.EquityCurveChart
import com.example.ui.components.FormatUtils
import com.example.ui.components.LiveCandlestickChart
import com.example.ui.components.MetricTile
import com.example.ui.components.MonteCarloFanChart
import com.example.ui.components.ProbabilityHistogramChart
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.TerminalColors
import com.example.ui.viewmodel.WorkstationUiState

@Composable
fun QuantLabScreen(
    uiState: WorkstationUiState,
    simulationRuns: List<SimulationRunEntity>,
    onRunBacktest: (BacktestStrategy, Double, Double, Double, Double) -> Unit,
    onToggleReplayPlayPause: () -> Unit,
    onSetReplaySpeed: (Int) -> Unit,
    onResetReplay: () -> Unit,
    onExecuteReplayTrade: (Boolean) -> Unit,
    onRunMonteCarlo: (Int, Double, Double, Double, Boolean) -> Unit
) {
    var subTab by remember { mutableIntStateOf(0) }
    var selectedStrategy by remember { mutableStateOf(BacktestStrategy.EMA_CROSS) }
    var stopLossPctText by remember { mutableStateOf("2.0") }
    var takeProfitPctText by remember { mutableStateOf("4.0") }
    var feeBpsText by remember { mutableStateOf("5.0") }
    var slippageBpsText by remember { mutableStateOf("3.0") }

    var mcRuns by remember { mutableIntStateOf(10_000) }
    var mcWinProbText by remember { mutableStateOf("54") }
    var mcRrText by remember { mutableStateOf("2.1") }
    var mcRiskPctText by remember { mutableStateOf("1.0") }
    var useBootstrap by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(TerminalColors.ObsidianBg)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = subTab == 0, onClick = { subTab = 0 }, label = { Text("Time Machine") })
                FilterChip(selected = subTab == 1, onClick = { subTab = 1 }, label = { Text("Monte Carlo (10k+)") })
                FilterChip(selected = subTab == 2, onClick = { subTab = 2 }, label = { Text("History (${simulationRuns.size})") })
            }
        }

        if (subTab == 0) {
            // Time Machine Interactive Candle Replay
            item {
                val replay = uiState.replayState
                val totalBars = uiState.candles.size
                val visibleBars = if (totalBars > 0) uiState.candles.take((replay.currentBarIndex + 1).coerceIn(1, totalBars)) else emptyList()
                val currentPrice = visibleBars.lastOrNull()?.close ?: 0.0

                TerminalCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("TIME MACHINE REPLAY (${uiState.selectedSymbol} ${uiState.selectedTimeframe.label})", style = MaterialTheme.typography.titleSmall, color = TerminalColors.GoldAccent)
                            Text(
                                text = "Bar ${replay.currentBarIndex + 1}/$totalBars • Price ${FormatUtils.formatPrice(currentPrice)} • Replay PnL ${FormatUtils.formatSignedCurrency(replay.replayRealizedPnl)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TerminalColors.TextSecondary
                            )
                        }
                        StatusPill("NO LOOK-AHEAD", TerminalColors.BullEmerald)
                    }
                    Spacer(Modifier.height(8.dp))
                    LiveCandlestickChart(
                        candles = visibleBars,
                        showEma = true,
                        showVwap = true,
                        showRsi = false,
                        showMacd = false,
                        visibleCount = 45
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onToggleReplayPlayPause,
                            modifier = Modifier.height(48.dp)
                        ) {
                            Icon(if (replay.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = "Play/Pause")
                            Spacer(Modifier.width(4.dp))
                            Text(if (replay.isPlaying) "Pause" else "Play")
                        }
                        listOf(1, 2, 5, 10).forEach { spd ->
                            FilterChip(
                                selected = replay.speedMultiplier == spd,
                                onClick = { onSetReplaySpeed(spd) },
                                label = { Text("${spd}x") }
                            )
                        }
                        OutlinedButton(onClick = onResetReplay, modifier = Modifier.height(48.dp)) {
                            Icon(Icons.Default.Replay, contentDescription = "Reset Replay")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onExecuteReplayTrade(true) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (replay.replayPositionQty == 0.0) TerminalColors.BullEmerald else TerminalColors.GoldAccent,
                                contentColor = TerminalColors.ObsidianBg
                            )
                        ) {
                            Text(if (replay.replayPositionQty == 0.0) "SIM BUY" else "CLOSE SIM POSITION")
                        }
                        if (replay.replayPositionQty == 0.0) {
                            Button(
                                onClick = { onExecuteReplayTrade(false) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TerminalColors.BearCrimson,
                                    contentColor = TerminalColors.TextPrimary
                                )
                            ) {
                                Text("SIM SHORT")
                            }
                        }
                    }
                }
            }

            // Full Historical Strategy Backtester
            item {
                TerminalCard(modifier = Modifier.fillMaxWidth()) {
                    Text("STRATEGY BACKTESTER (REAL FEES & SLIPPAGE)", style = MaterialTheme.typography.titleSmall, color = TerminalColors.GoldAccent)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BacktestStrategy.entries.forEach { strat ->
                            FilterChip(
                                selected = selectedStrategy == strat,
                                onClick = { selectedStrategy = strat },
                                label = { Text(strat.label) }
                            )
                        }
                    }
                    Text(selectedStrategy.description, style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextMuted)
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = stopLossPctText,
                            onValueChange = { stopLossPctText = it },
                            label = { Text("SL %") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = takeProfitPctText,
                            onValueChange = { takeProfitPctText = it },
                            label = { Text("TP %") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = feeBpsText,
                            onValueChange = { feeBpsText = it },
                            label = { Text("Fee bps") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = slippageBpsText,
                            onValueChange = { slippageBpsText = it },
                            label = { Text("Slip bps") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            onRunBacktest(
                                selectedStrategy,
                                stopLossPctText.toDoubleOrNull() ?: 2.0,
                                takeProfitPctText.toDoubleOrNull() ?: 4.0,
                                feeBpsText.toDoubleOrNull() ?: 5.0,
                                slippageBpsText.toDoubleOrNull() ?: 3.0
                            )
                        },
                        enabled = !uiState.isRunningBacktest && uiState.candles.size >= 35,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("run_backtest_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TerminalColors.BullEmerald,
                            contentColor = TerminalColors.ObsidianBg
                        )
                    ) {
                        Text("RUN HISTORICAL BACKTEST ON ${uiState.selectedSymbol}")
                    }
                }
            }

            uiState.backtestResult?.let { bt ->
                item {
                    TerminalCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("HISTORICAL BACKTEST REPORT", style = MaterialTheme.typography.titleSmall, color = TerminalColors.BullEmerald)
                            StatusPill("HISTORICAL DATA", TerminalColors.TelemetryCyan)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile("Return", FormatUtils.formatPct(bt.totalReturnPct), Modifier.weight(1f), if (bt.totalReturnPct >= 0) TerminalColors.BullEmerald else TerminalColors.BearCrimson)
                            MetricTile("Win Rate", "${String.format("%.1f", bt.winRatePct)}%", Modifier.weight(1f))
                            MetricTile("Profit Factor", String.format("%.2f", bt.profitFactor), Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile("Max Drawdown", "-${String.format("%.2f", bt.maxDrawdownPct)}%", Modifier.weight(1f), TerminalColors.BearCrimson)
                            MetricTile("Total Trades", bt.totalTrades.toString(), Modifier.weight(1f))
                            MetricTile("Fees+Slippage", FormatUtils.formatCurrency(bt.feesAndSlippageTotal), Modifier.weight(1f), TerminalColors.GoldAccent)
                        }
                        Spacer(Modifier.height(8.dp))
                        EquityCurveChart(
                            values = bt.equityCurve,
                            lineColor = if (bt.totalReturnPct >= 0) TerminalColors.BullEmerald else TerminalColors.BearCrimson
                        )
                    }
                }
            }
        } else if (subTab == 1) {
            // Monte Carlo Simulation Engine (1,000 - 10,000+ runs)
            item {
                TerminalCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("MONTE CARLO PROBABILITY ENGINE", style = MaterialTheme.typography.titleSmall, color = TerminalColors.GoldAccent)
                        StatusPill("SIMULATED", TerminalColors.GoldAccent)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1000, 5000, 10000).forEach { count ->
                            FilterChip(
                                selected = mcRuns == count,
                                onClick = { mcRuns = count },
                                label = { Text("${count / 1000}k Runs") }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = mcWinProbText,
                            onValueChange = { mcWinProbText = it },
                            label = { Text("Win %") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = mcRrText,
                            onValueChange = { mcRrText = it },
                            label = { Text("R:R Ratio") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = mcRiskPctText,
                            onValueChange = { mcRiskPctText = it },
                            label = { Text("Risk %") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = useBootstrap, onCheckedChange = { useBootstrap = it })
                        Text("Bootstrap from Historical Backtest / Trade Journal returns", style = MaterialTheme.typography.bodySmall, color = TerminalColors.TextSecondary)
                    }
                    Button(
                        onClick = {
                            val winP = ((mcWinProbText.toDoubleOrNull() ?: 54.0) / 100.0).coerceIn(0.1, 0.95)
                            val rr = (mcRrText.toDoubleOrNull() ?: 2.1).coerceIn(0.3, 10.0)
                            val rPct = (mcRiskPctText.toDoubleOrNull() ?: 1.0).coerceIn(0.1, 10.0)
                            onRunMonteCarlo(mcRuns, winP, rr, rPct, useBootstrap)
                        },
                        enabled = !uiState.isRunningMonteCarlo,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("run_montecarlo_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = TerminalColors.GoldAccent,
                            contentColor = TerminalColors.ObsidianBg
                        )
                    ) {
                        Text(if (uiState.isRunningMonteCarlo) "SIMULATING..." else "RUN $mcRuns MONTE CARLO SIMULATIONS")
                    }
                    if (uiState.isRunningMonteCarlo) {
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = TerminalColors.GoldAccent)
                    }
                }
            }

            uiState.monteCarloResult?.let { mc ->
                item {
                    TerminalCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${mc.simulationsCount} SIMULATED PATHS", style = MaterialTheme.typography.titleSmall, color = TerminalColors.TelemetryCyan)
                            StatusPill("SIMULATED PROJECTION", TerminalColors.GoldAccent)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile("Target-First", "${String.format("%.1f", mc.targetFirstProbabilityPct)}%", Modifier.weight(1f), TerminalColors.BullEmerald)
                            MetricTile("Stop-First", "${String.format("%.1f", mc.stopLossFirstProbabilityPct)}%", Modifier.weight(1f), TerminalColors.BearCrimson)
                            MetricTile("Neither", "${String.format("%.1f", mc.neitherProbabilityPct)}%", Modifier.weight(1f), TerminalColors.TextSecondary)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MetricTile("Expected Return", FormatUtils.formatPct(mc.expectedReturnPct), Modifier.weight(1f), if (mc.expectedReturnPct >= 0) TerminalColors.BullEmerald else TerminalColors.BearCrimson)
                            MetricTile("Max DD (95th)", "-${String.format("%.1f", mc.maxDrawdown95Pct)}%", Modifier.weight(1f), TerminalColors.BearCrimson)
                            MetricTile("Risk of Ruin", "${String.format("%.2f", mc.riskOfRuinPct)}%", Modifier.weight(1f), if (mc.riskOfRuinPct > 5.0) TerminalColors.BearCrimson else TerminalColors.BullEmerald)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Median Equity: ${FormatUtils.formatCurrency(mc.medianFinalEquity)} • 5th-95th Pct: ${FormatUtils.formatCurrency(mc.percentile5Equity)} – ${FormatUtils.formatCurrency(mc.percentile95Equity)} • PF ${String.format("%.2f", mc.profitFactor)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TerminalColors.TextSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        MonteCarloFanChart(paths = mc.sampleEquityPaths, initialCapital = 100_000.0)
                        Spacer(Modifier.height(8.dp))
                        ProbabilityHistogramChart(buckets = mc.finalEquityHistogram)
                    }
                }
            }
        } else {
            if (simulationRuns.isEmpty()) {
                item {
                    TerminalCard(modifier = Modifier.fillMaxWidth()) {
                        Text("No saved backtest or Monte Carlo runs yet.", style = MaterialTheme.typography.bodySmall, color = TerminalColors.TextMuted)
                    }
                }
            } else {
                items(simulationRuns, key = { it.id }) { run ->
                    TerminalCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            StatusPill(run.runType, if (run.runType == "BACKTEST") TerminalColors.TelemetryCyan else TerminalColors.GoldAccent)
                            Text(FormatUtils.formatDateTime(run.createdAtMs), style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextMuted)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("${run.symbol} — ${run.summaryTitle}", style = MaterialTheme.typography.titleSmall, color = TerminalColors.TextPrimary)
                        Text(
                            text = "Return ${FormatUtils.formatPct(run.expectedOrTotalReturnPct)} • Max DD -${String.format("%.2f", run.maxDrawdownPct)}% • PF ${String.format("%.2f", run.profitFactor)} • N=${run.sampleOrSimCount}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TerminalColors.TextSecondary
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
