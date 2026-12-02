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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.domain.model.AssetClass
import com.example.domain.model.MarketImpact
import com.example.domain.model.NewsSentiment
import com.example.ui.components.FormatUtils
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.TerminalColors
import com.example.ui.viewmodel.WorkstationUiState

@Composable
fun IntelScreen(
    uiState: WorkstationUiState,
    hasFinnhubKey: Boolean,
    onRefreshIntel: () -> Unit,
    onSelectSymbol: (String, AssetClass) -> Unit
) {
    var subTab by remember { mutableIntStateOf(0) }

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
                    Column(modifier = Modifier.weight(1f)) {
                        Text("MARKET NEWS & MACRO INTELLIGENCE", style = MaterialTheme.typography.titleSmall, color = TerminalColors.GoldAccent)
                        Text(
                            text = if (hasFinnhubKey) "Source: Finnhub Real-Time Wire" else "Source: Yahoo Finance, CoinDesk & Federal Reserve Live RSS",
                            style = MaterialTheme.typography.labelSmall,
                            color = TerminalColors.TextSecondary
                        )
                    }
                    IconButton(onClick = onRefreshIntel) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh News", tint = TerminalColors.GoldAccent)
                    }
                }
                if (uiState.isLoadingIntel) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = TerminalColors.GoldAccent)
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = subTab == 0, onClick = { subTab = 0 }, label = { Text("News Wire (${uiState.newsItems.size})") })
                    FilterChip(selected = subTab == 1, onClick = { subTab = 1 }, label = { Text("FOMC & Earnings (${uiState.economicCalendar.size})") })
                }
            }
        }

        if (subTab == 0) {
            if (uiState.newsItems.isEmpty() && !uiState.isLoadingIntel) {
                item {
                    TerminalCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "No news articles retrieved. Tap refresh or configure FINNHUB_API_KEY in AI Studio Secrets for company-specific wires.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TerminalColors.TextMuted
                        )
                    }
                }
            } else {
                items(uiState.newsItems, key = { it.id }) { item ->
                    val sentColor = when (item.sentiment) {
                        NewsSentiment.POSITIVE -> TerminalColors.BullEmerald
                        NewsSentiment.NEGATIVE -> TerminalColors.BearCrimson
                        NewsSentiment.NEUTRAL -> TerminalColors.TextSecondary
                    }
                    val impactColor = when (item.impact) {
                        MarketImpact.HIGH -> TerminalColors.BearCrimson
                        MarketImpact.MEDIUM -> TerminalColors.GoldAccent
                        MarketImpact.LOW -> TerminalColors.TelemetryCyan
                    }
                    TerminalCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                StatusPill(item.sentiment.label, sentColor)
                                StatusPill("IMPACT ${item.impact.label}", impactColor)
                            }
                            Text(
                                text = FormatUtils.formatDateTime(item.publishedAtMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = TerminalColors.TextMuted
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(item.title, style = MaterialTheme.typography.titleMedium, color = TerminalColors.TextPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(item.summary, style = MaterialTheme.typography.bodySmall, color = TerminalColors.TextSecondary)
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Source: ${item.source}", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TelemetryCyan)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item.symbols.take(3).forEach { sym ->
                                    StatusPill(
                                        text = sym,
                                        color = TerminalColors.GoldAccent,
                                        modifier = Modifier.clickable {
                                            val ac = if (sym.contains("-")) AssetClass.CRYPTO else AssetClass.STOCK
                                            onSelectSymbol(sym, ac)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            items(uiState.economicCalendar, key = { it.id }) { ev ->
                TerminalCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(ev.category, TerminalColors.TelemetryCyan)
                        StatusPill(
                            "IMPACT ${ev.impact.label}",
                            if (ev.impact == MarketImpact.HIGH) TerminalColors.BearCrimson else TerminalColors.GoldAccent
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(ev.title, style = MaterialTheme.typography.titleMedium, color = TerminalColors.TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Schedule: ${ev.scheduledTime}  •  Prev: ${ev.previous}  •  Est: ${ev.forecast}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TerminalColors.TextSecondary
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ev.relatedSymbols.forEach { sym ->
                            StatusPill(
                                text = sym,
                                color = TerminalColors.GoldAccent,
                                modifier = Modifier.clickable {
                                    val ac = if (sym.contains("-")) AssetClass.CRYPTO else AssetClass.STOCK
                                    onSelectSymbol(sym, ac)
                                }
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
