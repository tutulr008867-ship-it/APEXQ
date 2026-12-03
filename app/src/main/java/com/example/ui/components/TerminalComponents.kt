package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.FeedStatus
import com.example.ui.theme.TerminalColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

@Composable
fun TerminalCard(
    modifier: Modifier = Modifier,
    borderColor: Color = TerminalColors.TerminalBorder,
    containerColor: Color = TerminalColors.CharcoalSurface,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            content = content
        )
    }
}

@Composable
fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = TerminalColors.TextPrimary,
    subLabel: String? = null
) {
    TerminalCard(
        modifier = modifier,
        containerColor = TerminalColors.CharcoalElevated
    ) {
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = TerminalColors.TextSecondary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.size(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = valueColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        if (!subLabel.isNullOrBlank()) {
            Spacer(Modifier.size(2.dp))
            Text(
                text = subLabel,
                style = MaterialTheme.typography.labelSmall,
                color = TerminalColors.TextMuted,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun FeedStatusBadge(status: FeedStatus, modifier: Modifier = Modifier) {
    val (bg, fg) = when (status) {
        FeedStatus.LIVE_WS -> TerminalColors.BullEmeraldDim to TerminalColors.BullEmerald
        FeedStatus.REST_POLL -> TerminalColors.TelemetryCyanDim to TerminalColors.TelemetryCyan
        FeedStatus.DELAYED_15M -> TerminalColors.GoldDim to TerminalColors.GoldAccent
        FeedStatus.OFFLINE, FeedStatus.UNAVAILABLE -> TerminalColors.BearCrimsonDim to TerminalColors.BearCrimson
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .border(1.dp, fg.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(fg)
        )
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(color.copy(alpha = 0.16f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun AiFirebaseNoticeBanner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(TerminalColors.GoldDim)
            .border(1.dp, TerminalColors.GoldAccent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Info,
            contentDescription = "AI Notice",
            tint = TerminalColors.GoldAccent,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.ai_firebase_notice),
            style = MaterialTheme.typography.bodySmall,
            color = TerminalColors.GoldAccent
        )
    }
}

object FormatUtils {
    fun formatPrice(price: Double, symbol: String? = null): String {
        if (price == 0.0) return "0.00"
        val sym = symbol?.uppercase().orEmpty()
        return when {
            sym.endsWith("=X") || sym == "EURC-USDC" || sym == "EURC-USD" -> {
                if (sym.contains("JPY")) String.format(Locale.US, "%.3f", price)
                else String.format(Locale.US, "%.5f", price)
            }
            sym == "XAU-USD" -> String.format(Locale.US, "%,.3f", price)
            sym == "XAG-USD" -> String.format(Locale.US, "%.3f", price)
            sym in setOf("NG=F", "RB=F", "HO=F", "HG=F") -> String.format(Locale.US, "%.4f", price)
            abs(price) >= 1000.0 -> String.format(Locale.US, "%,.2f", price)
            abs(price) >= 20.0 -> String.format(Locale.US, "%.2f", price)
            abs(price) >= 0.5 -> String.format(Locale.US, "%.4f", price)
            else -> String.format(Locale.US, "%.5f", price)
        }
    }

    fun formatCurrency(amount: Double): String {
        val sign = if (amount < 0) "-" else ""
        return "$sign$${String.format(Locale.US, "%,.2f", abs(amount))}"
    }

    fun formatSignedCurrency(amount: Double): String {
        val sign = if (amount >= 0) "+" else "-"
        return "$sign$${String.format(Locale.US, "%,.2f", abs(amount))}"
    }

    fun formatPct(pct: Double): String {
        val sign = if (pct >= 0) "+" else ""
        return "$sign${String.format(Locale.US, "%.2f", pct)}%"
    }

    fun formatCompactVol(vol: Double): String {
        return when {
            vol >= 1_000_000_000 -> String.format(Locale.US, "%.2fB", vol / 1_000_000_000.0)
            vol >= 1_000_000 -> String.format(Locale.US, "%.2fM", vol / 1_000_000.0)
            vol >= 1_000 -> String.format(Locale.US, "%.1fK", vol / 1_000.0)
            else -> String.format(Locale.US, "%.1f", vol)
        }
    }

    fun formatTime(tsMs: Long): String {
        if (tsMs <= 0L) return "—"
        return SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(tsMs))
    }

    fun formatDateTime(tsMs: Long): String {
        if (tsMs <= 0L) return "—"
        return SimpleDateFormat("MMM dd HH:mm", Locale.US).format(Date(tsMs))
    }
}
