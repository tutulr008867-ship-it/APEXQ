package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.Candle
import com.example.domain.model.ChartTradeSignal
import com.example.domain.model.MarketDepth
import com.example.domain.model.MarketTick
import com.example.domain.model.Timeframe
import com.example.domain.quant.TechnicalIndicatorEngine
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.TerminalColors
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * High-frequency 60fps Jetpack Compose Canvas candlestick chart with EMA(9/21), VWAP,
 * interactive pan & crosshair inspection, volume bars, MetaTrader Bid/Ask lines + bar countdown,
 * and optional RSI/MACD sub-panes.
 */
@Composable
fun LiveCandlestickChart(
    candles: List<Candle>,
    showEma: Boolean,
    showVwap: Boolean,
    showRsi: Boolean,
    showMacd: Boolean,
    modifier: Modifier = Modifier,
    symbol: String? = null,
    visibleCount: Int = 60,
    chartSignal: ChartTradeSignal? = null,
    showSignalOverlay: Boolean = true,
    liveTick: MarketTick? = null,
    timeframe: Timeframe = Timeframe.M15
) {
    val textMeasurer = rememberTextMeasurer()
    var panOffsetBars by remember(candles.size) { mutableFloatStateOf(0f) }
    var crosshairIndex by remember { mutableStateOf<Int?>(null) }

    if (candles.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(240.dp)
                .background(TerminalColors.ObsidianBg),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Awaiting OHLCV bars from market feed...",
                style = MaterialTheme.typography.bodySmall,
                color = TerminalColors.TextMuted
            )
        }
        return
    }

    val closes = remember(candles) { candles.map { it.close } }
    val ema9 = remember(candles, showEma) { if (showEma) TechnicalIndicatorEngine.emaSeries(closes, 9) else emptyList() }
    val ema21 = remember(candles, showEma) { if (showEma) TechnicalIndicatorEngine.emaSeries(closes, 21) else emptyList() }
    val vwap = remember(candles, showVwap) { if (showVwap) TechnicalIndicatorEngine.vwapSeries(candles) else emptyList() }
    val rsi = remember(candles, showRsi) { if (showRsi) TechnicalIndicatorEngine.rsiSeries(closes, 14) else emptyList() }
    val macd = remember(candles, showMacd) { if (showMacd) TechnicalIndicatorEngine.macdSeries(closes) else null }

    val count = min(visibleCount, candles.size)
    val maxPan = (candles.size - count).coerceAtLeast(0)
    val endIdx = (candles.size - panOffsetBars.roundToInt()).coerceIn(count, candles.size)
    val startIdx = (endIdx - count).coerceAtLeast(0)
    val window = candles.subList(startIdx, endIdx)

    var barCountdownText by remember(timeframe) { mutableStateOf(formatBarCountdown(timeframe)) }
    LaunchedEffect(timeframe, candles.isNotEmpty()) {
        while (true) {
            barCountdownText = formatBarCountdown(timeframe)
            delay(1_000L)
        }
    }

    val inspectedCandle = crosshairIndex?.let { localIdx ->
        window.getOrNull(localIdx)
    } ?: window.last()

    Column(modifier = modifier.fillMaxWidth()) {
        // OHLC + FPS Telemetry Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "O:${FormatUtils.formatPrice(inspectedCandle.open, symbol)}  " +
                    "H:${FormatUtils.formatPrice(inspectedCandle.high, symbol)}  " +
                    "L:${FormatUtils.formatPrice(inspectedCandle.low, symbol)}  " +
                    "C:${FormatUtils.formatPrice(inspectedCandle.close, symbol)}",
                style = MaterialTheme.typography.labelSmall,
                color = if (inspectedCandle.close >= inspectedCandle.open) TerminalColors.BullEmerald else TerminalColors.BearCrimson,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            FpsTelemetryBadge()
        }

        // Main Candlestick Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .background(TerminalColors.ObsidianBg)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(candles.size) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val barWidth = size.width / count.toFloat()
                            val deltaBars = dragAmount.x / barWidth
                            panOffsetBars = (panOffsetBars + deltaBars).coerceIn(0f, maxPan.toFloat())
                        }
                    }
                    .pointerInput(window.size) {
                        detectTapGestures { offset ->
                            val barWidth = size.width / window.size.toFloat()
                            val idx = (offset.x / barWidth).toInt().coerceIn(0, window.lastIndex)
                            crosshairIndex = if (crosshairIndex == idx) null else idx
                        }
                    }
            ) {
                val axisGutter = 72.dp.toPx()
                val w = (size.width - axisGutter).coerceAtLeast(100f)
                val h = size.height
                val priceAreaH = h * 0.80f
                val volAreaTop = priceAreaH + 4.dp.toPx()
                val volAreaH = h - volAreaTop

                var minPrice = window.minOf { it.low }
                var maxPrice = window.maxOf { it.high }
                if (liveTick != null && liveTick.bid > 0.0 && liveTick.ask > 0.0) {
                    minPrice = minOf(minPrice, liveTick.bid, liveTick.ask)
                    maxPrice = maxOf(maxPrice, liveTick.bid, liveTick.ask)
                }
                if (showSignalOverlay && chartSignal != null) {
                    minPrice = minOf(minPrice, chartSignal.stopLoss, chartSignal.entryPrice, chartSignal.takeProfit1)
                    maxPrice = maxOf(maxPrice, chartSignal.stopLoss, chartSignal.entryPrice, chartSignal.takeProfit1)
                }
                val pad = ((maxPrice - minPrice) * 0.08).coerceAtLeast(maxPrice * 0.0005)
                minPrice -= pad
                maxPrice += pad
                val priceRange = (maxPrice - minPrice).coerceAtLeast(1e-9)

                fun yForPrice(p: Double): Float {
                    return priceAreaH - ((p - minPrice) / priceRange).toFloat() * priceAreaH
                }

                // Grid lines & right-axis labels
                val gridSteps = 4
                for (step in 0..gridSteps) {
                    val frac = step / gridSteps.toFloat()
                    val y = frac * priceAreaH
                    drawLine(
                        color = TerminalColors.TerminalGridLine,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = 1f
                    )
                    val labelPrice = maxPrice - frac * priceRange
                    drawAxisLabel(textMeasurer, FormatUtils.formatPrice(labelPrice, symbol), w + 4.dp.toPx(), y - 6.dp.toPx(), TerminalColors.TextMuted)
                }

                val maxVol = window.maxOf { it.volume }.coerceAtLeast(1.0)
                val stepX = w / window.size.toFloat()
                val bodyWidth = (stepX * 0.62f).coerceIn(2f, 16f)

                // Candles + Volume
                window.forEachIndexed { i, bar ->
                    val cx = i * stepX + stepX / 2f
                    val isBull = bar.close >= bar.open
                    val color = if (isBull) TerminalColors.BullEmerald else TerminalColors.BearCrimson

                    val yHigh = yForPrice(bar.high)
                    val yLow = yForPrice(bar.low)
                    val yOpen = yForPrice(bar.open)
                    val yClose = yForPrice(bar.close)

                    // Wick
                    drawLine(
                        color = color,
                        start = Offset(cx, yHigh),
                        end = Offset(cx, yLow),
                        strokeWidth = 1.5f
                    )

                    // Body
                    val top = min(yOpen, yClose)
                    val rectH = max(abs(yClose - yOpen), 2f)
                    drawRect(
                        color = color,
                        topLeft = Offset(cx - bodyWidth / 2f, top),
                        size = Size(bodyWidth, rectH)
                    )

                    // Volume Bar
                    val volH = ((bar.volume / maxVol) * volAreaH).toFloat().coerceAtLeast(1f)
                    drawRect(
                        color = color.copy(alpha = 0.35f),
                        topLeft = Offset(cx - bodyWidth / 2f, h - volH),
                        size = Size(bodyWidth, volH)
                    )
                }

                // Indicator Overlays
                if (showEma && ema9.size == candles.size) {
                    drawSeriesLine(ema9.subList(startIdx, endIdx), stepX, ::yForPrice, TerminalColors.TelemetryCyan, 2f)
                    drawSeriesLine(ema21.subList(startIdx, endIdx), stepX, ::yForPrice, TerminalColors.GoldAccent, 2f)
                }
                if (showVwap && vwap.size == candles.size) {
                    drawSeriesLine(vwap.subList(startIdx, endIdx), stepX, ::yForPrice, TerminalColors.VioletQuant, 2.2f)
                }

                // Entry / Take-Profit / Stop-Loss Overlay on Chart
                if (showSignalOverlay && chartSignal != null) {
                    val yEntry = yForPrice(chartSignal.entryPrice).coerceIn(2f, priceAreaH - 2f)
                    val ySl = yForPrice(chartSignal.stopLoss).coerceIn(2f, priceAreaH - 2f)
                    val yTp1 = yForPrice(chartSignal.takeProfit1).coerceIn(2f, priceAreaH - 2f)

                    // Shaded Risk & Reward Zones
                    val rewardTop = min(yEntry, yTp1)
                    val rewardH = abs(yTp1 - yEntry)
                    if (rewardH > 1f) {
                        drawRect(
                            color = TerminalColors.BullEmerald.copy(alpha = 0.09f),
                            topLeft = Offset(0f, rewardTop),
                            size = Size(w, rewardH)
                        )
                    }
                    val riskTop = min(yEntry, ySl)
                    val riskH = abs(ySl - yEntry)
                    if (riskH > 1f) {
                        drawRect(
                            color = TerminalColors.BearCrimson.copy(alpha = 0.09f),
                            topLeft = Offset(0f, riskTop),
                            size = Size(w, riskH)
                        )
                    }

                    // TP2 (draw if within visible price bounds)
                    val yTp2Raw = yForPrice(chartSignal.takeProfit2)
                    if (yTp2Raw in 0f..priceAreaH) {
                        drawSignalLevelLine(
                            textMeasurer = textMeasurer,
                            y = yTp2Raw,
                            chartWidth = w,
                            tagText = "TP2 ${FormatUtils.formatPrice(chartSignal.takeProfit2, symbol)}",
                            color = TerminalColors.BullEmerald.copy(alpha = 0.85f),
                            dashed = true
                        )
                    }

                    // TP1
                    drawSignalLevelLine(
                        textMeasurer = textMeasurer,
                        y = yTp1,
                        chartWidth = w,
                        tagText = "TP1 ${FormatUtils.formatPrice(chartSignal.takeProfit1, symbol)}",
                        color = TerminalColors.BullEmerald,
                        dashed = true
                    )

                    // ENTRY
                    drawSignalLevelLine(
                        textMeasurer = textMeasurer,
                        y = yEntry,
                        chartWidth = w,
                        tagText = "ENTRY ${FormatUtils.formatPrice(chartSignal.entryPrice, symbol)}",
                        color = TerminalColors.GoldAccent,
                        dashed = false
                    )

                    // SL
                    drawSignalLevelLine(
                        textMeasurer = textMeasurer,
                        y = ySl,
                        chartWidth = w,
                        tagText = "SL ${FormatUtils.formatPrice(chartSignal.stopLoss, symbol)}",
                        color = TerminalColors.BearCrimson,
                        dashed = true
                    )
                }

                // Live MetaTrader-style Bid & Ask Lines + Right-Axis Countdown Pill
                val bidPrice = liveTick?.bid?.takeIf { it > 0.0 } ?: window.last().close
                val askPrice = liveTick?.ask?.takeIf { it > 0.0 } ?: bidPrice
                if (askPrice > bidPrice) {
                    val askY = yForPrice(askPrice).coerceIn(2f, priceAreaH - 2f)
                    drawLine(
                        color = TerminalColors.BearCrimson.copy(alpha = 0.85f),
                        start = Offset(0f, askY),
                        end = Offset(w, askY),
                        strokeWidth = 1.2f
                    )
                }
                val lastY = yForPrice(bidPrice).coerceIn(8f, priceAreaH - 12f)
                val lastColor = if (window.last().close >= window.last().open) TerminalColors.BullEmerald else TerminalColors.BearCrimson
                drawLine(
                    color = lastColor.copy(alpha = 0.85f),
                    start = Offset(0f, lastY),
                    end = Offset(w, lastY),
                    strokeWidth = 1.4f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 5f), 0f)
                )
                drawRect(
                    color = lastColor,
                    topLeft = Offset(w + 2.dp.toPx(), lastY - 9.dp.toPx()),
                    size = Size(68.dp.toPx(), 24.dp.toPx())
                )
                drawAxisLabel(textMeasurer, FormatUtils.formatPrice(bidPrice, symbol), w + 4.dp.toPx(), lastY - 8.dp.toPx(), TerminalColors.ObsidianBg)
                drawAxisLabel(textMeasurer, barCountdownText, w + 4.dp.toPx(), lastY + 2.dp.toPx(), TerminalColors.ObsidianBg)

                // Crosshair
                crosshairIndex?.let { idx ->
                    if (idx in window.indices) {
                        val cx = idx * stepX + stepX / 2f
                        drawLine(
                            color = TerminalColors.TextSecondary.copy(alpha = 0.6f),
                            start = Offset(cx, 0f),
                            end = Offset(cx, h),
                            strokeWidth = 1f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
                        )
                    }
                }
            }
        }

        // Optional RSI(14) Sub-Pane
        if (showRsi && rsi.size == candles.size) {
            val rsiWindow = rsi.subList(startIdx, endIdx)
            val latestRsi = rsiWindow.lastOrNull() ?: 50.0
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("RSI(14)", style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextSecondary)
                Text(
                    text = String.format("%.1f", latestRsi),
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        latestRsi >= 70 -> TerminalColors.BearCrimson
                        latestRsi <= 30 -> TerminalColors.BullEmerald
                        else -> TerminalColors.TelemetryCyan
                    }
                )
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(TerminalColors.ObsidianBg)
            ) {
                val w = size.width
                val h = size.height
                val y70 = h * 0.30f
                val y30 = h * 0.70f
                drawLine(TerminalColors.BearCrimson.copy(alpha = 0.35f), Offset(0f, y70), Offset(w, y70), 1f)
                drawLine(TerminalColors.BullEmerald.copy(alpha = 0.35f), Offset(0f, y30), Offset(w, y30), 1f)
                val stepX = w / rsiWindow.size.toFloat()
                drawSeriesLine(rsiWindow, stepX, { valNorm -> h - ((valNorm / 100.0).toFloat() * h) }, TerminalColors.TelemetryCyan, 2f)
            }
        }

        // Optional MACD Sub-Pane
        if (showMacd && macd != null && macd.histogram.size == candles.size) {
            val histW = macd.histogram.subList(startIdx, endIdx)
            val lineW = macd.macdLine.subList(startIdx, endIdx)
            val sigW = macd.signalLine.subList(startIdx, endIdx)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "MACD (12, 26, 9)  Hist: ${String.format("%.3f", histW.lastOrNull() ?: 0.0)}",
                style = MaterialTheme.typography.labelSmall,
                color = TerminalColors.TextSecondary
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .background(TerminalColors.ObsidianBg)
            ) {
                val w = size.width
                val h = size.height
                val midY = h / 2f
                val maxAbs = maxOf(
                    histW.maxOfOrNull { abs(it) } ?: 1.0,
                    lineW.maxOfOrNull { abs(it) } ?: 1.0
                ).coerceAtLeast(1e-6)
                val stepX = w / histW.size.toFloat()
                val bw = (stepX * 0.55f).coerceIn(2f, 10f)
                drawLine(TerminalColors.TerminalGridLine, Offset(0f, midY), Offset(w, midY), 1f)
                histW.forEachIndexed { i, v ->
                    val cx = i * stepX + stepX / 2f
                    val barH = ((abs(v) / maxAbs) * (h * 0.45f)).toFloat()
                    val top = if (v >= 0) midY - barH else midY
                    drawRect(
                        color = if (v >= 0) TerminalColors.BullEmerald.copy(alpha = 0.6f) else TerminalColors.BearCrimson.copy(alpha = 0.6f),
                        topLeft = Offset(cx - bw / 2f, top),
                        size = Size(bw, barH.coerceAtLeast(1f))
                    )
                }
                fun yMacd(v: Double): Float = midY - ((v / maxAbs) * (h * 0.45f)).toFloat()
                drawSeriesLine(lineW, stepX, ::yMacd, TerminalColors.TelemetryCyan, 1.8f)
                drawSeriesLine(sigW, stepX, ::yMacd, TerminalColors.GoldAccent, 1.8f)
            }
        }
    }
}

@Composable
private fun FpsTelemetryBadge() {
    var currentFps by remember { mutableIntStateOf(60) }
    LaunchedEffect(Unit) {
        var frames = 0
        var lastSecondNs = System.nanoTime()
        while (true) {
            withFrameNanos { nowNs ->
                frames++
                if (nowNs - lastSecondNs >= 1_000_000_000L) {
                    currentFps = frames.coerceIn(1, 120)
                    frames = 0
                    lastSecondNs = nowNs
                }
            }
        }
    }
    Text(
        text = "${currentFps} FPS",
        style = MaterialTheme.typography.labelSmall,
        color = TerminalColors.TelemetryCyan,
        maxLines = 1,
        softWrap = false
    )
}

private fun formatBarCountdown(timeframe: Timeframe): String {
    val intervalSec = timeframe.coinbaseGranularitySec.toLong().coerceAtLeast(60L)
    val nowSec = System.currentTimeMillis() / 1000L
    val remSec = (intervalSec - (nowSec % intervalSec)).coerceIn(0L, intervalSec)
    val hrs = remSec / 3600L
    val mins = (remSec % 3600L) / 60L
    val secs = remSec % 60L
    return if (hrs > 0) {
        String.format(java.util.Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSeriesLine(
    values: List<Double>,
    stepX: Float,
    yMapper: (Double) -> Float,
    color: Color,
    strokeWidth: Float
) {
    if (values.size < 2) return
    val path = Path()
    var started = false
    values.forEachIndexed { i, v ->
        if (!v.isNaN()) {
            val x = i * stepX + stepX / 2f
            val y = yMapper(v)
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
        }
    }
    if (started) {
        drawPath(path = path, color = color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSignalLevelLine(
    textMeasurer: TextMeasurer,
    y: Float,
    chartWidth: Float,
    tagText: String,
    color: Color,
    dashed: Boolean
) {
    drawLine(
        color = color,
        start = Offset(0f, y),
        end = Offset(chartWidth, y),
        strokeWidth = 1.6f,
        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f) else null
    )
    val measured = textMeasurer.measure(
        text = tagText,
        style = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 8.5.sp, color = TerminalColors.ObsidianBg)
    )
    val padX = 4.dp.toPx()
    val boxW = measured.size.width + padX * 2f
    val boxH = measured.size.height + 2.dp.toPx()
    val boxY = (y - boxH / 2f).coerceIn(0f, size.height - boxH)
    drawRect(
        color = color,
        topLeft = Offset(4.dp.toPx(), boxY),
        size = Size(boxW, boxH)
    )
    drawText(
        textLayoutResult = measured,
        topLeft = Offset(4.dp.toPx() + padX, boxY + 1.dp.toPx())
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawAxisLabel(
    textMeasurer: TextMeasurer,
    text: String,
    x: Float,
    y: Float,
    color: Color
) {
    val result = textMeasurer.measure(
        text = text,
        style = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 9.sp, color = color)
    )
    drawText(textLayoutResult = result, topLeft = Offset(x, y.coerceIn(0f, size.height - 14f)))
}

@Composable
fun OrderBookDepthCard(
    depth: MarketDepth?,
    modifier: Modifier = Modifier
) {
    TerminalCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("MARKET DEPTH (L2 ORDERBOOK)", style = MaterialTheme.typography.labelLarge, color = TerminalColors.TextPrimary)
            Text(
                text = if (depth != null) "LIVE BOOK" else "N/A",
                style = MaterialTheme.typography.labelSmall,
                color = if (depth != null) TerminalColors.BullEmerald else TerminalColors.TextMuted
            )
        }
        Spacer(Modifier.height(8.dp))
        if (depth == null || (depth.bids.isEmpty() && depth.asks.isEmpty())) {
            Text(
                text = "L2 order book depth is streamed for live Coinbase pairs (Crypto, PAXG-USD, XAU-USD, EURC-USDC); Futures/Equities show Top-of-Book Bid/Ask.",
                style = MaterialTheme.typography.bodySmall,
                color = TerminalColors.TextMuted
            )
        } else {
            val maxSize = max(
                depth.bids.maxOfOrNull { it.size } ?: 1.0,
                depth.asks.maxOfOrNull { it.size } ?: 1.0
            ).coerceAtLeast(1e-6)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("BIDS", style = MaterialTheme.typography.labelSmall, color = TerminalColors.BullEmerald)
                    depth.bids.take(6).forEach { lvl ->
                        DepthBarRow(lvl.price, lvl.size, maxSize, TerminalColors.BullEmerald)
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("ASKS", style = MaterialTheme.typography.labelSmall, color = TerminalColors.BearCrimson)
                    depth.asks.take(6).forEach { lvl ->
                        DepthBarRow(lvl.price, lvl.size, maxSize, TerminalColors.BearCrimson)
                    }
                }
            }
        }
    }
}

@Composable
private fun DepthBarRow(price: Double, size: Double, maxSize: Double, color: Color) {
    val ratio = (size / maxSize).toFloat().coerceIn(0.05f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(20.dp)
            .background(TerminalColors.ObsidianBg)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(ratio)
                .height(20.dp)
                .background(color.copy(alpha = 0.22f))
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(FormatUtils.formatPrice(price), style = MaterialTheme.typography.labelSmall, color = color)
            Text(String.format("%.3f", size), style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextSecondary)
        }
    }
}

@Composable
fun EquityCurveChart(
    values: List<Double>,
    lineColor: Color = TerminalColors.BullEmerald,
    modifier: Modifier = Modifier
) {
    if (values.size < 2) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(140.dp)
                .background(TerminalColors.ObsidianBg),
            contentAlignment = Alignment.Center
        ) {
            Text("Execute trades or run simulation to render equity curve.", style = MaterialTheme.typography.bodySmall, color = TerminalColors.TextMuted)
        }
        return
    }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(140.dp)
            .background(TerminalColors.ObsidianBg)
            .padding(8.dp)
    ) {
        val minV = values.min()
        val maxV = values.max()
        val range = (maxV - minV).coerceAtLeast(1.0)
        val stepX = size.width / (values.size - 1).coerceAtLeast(1)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = i * stepX
            val y = size.height - ((v - minV) / range).toFloat() * size.height
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color = lineColor, style = Stroke(width = 3f, cap = StrokeCap.Round))
    }
}

@Composable
fun MonteCarloFanChart(
    paths: List<List<Double>>,
    initialCapital: Double,
    modifier: Modifier = Modifier
) {
    if (paths.isEmpty()) return
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(160.dp)
            .background(TerminalColors.ObsidianBg)
            .padding(8.dp)
    ) {
        val allVals = paths.flatten()
        val minV = allVals.minOrNull() ?: initialCapital
        val maxV = allVals.maxOrNull() ?: initialCapital
        val range = (maxV - minV).coerceAtLeast(1.0)
        val baseLineY = size.height - ((initialCapital - minV) / range).toFloat() * size.height

        drawLine(
            color = TerminalColors.GoldAccent.copy(alpha = 0.6f),
            start = Offset(0f, baseLineY),
            end = Offset(size.width, baseLineY),
            strokeWidth = 1.5f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        )

        paths.forEach { series ->
            if (series.size >= 2) {
                val stepX = size.width / (series.size - 1).coerceAtLeast(1)
                val path = Path()
                series.forEachIndexed { idx, v ->
                    val x = idx * stepX
                    val y = size.height - ((v - minV) / range).toFloat() * size.height
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                val color = if (series.last() >= initialCapital) {
                    TerminalColors.BullEmerald.copy(alpha = 0.35f)
                } else {
                    TerminalColors.BearCrimson.copy(alpha = 0.35f)
                }
                drawPath(path, color = color, style = Stroke(width = 1.8f))
            }
        }
    }
}

@Composable
fun ProbabilityHistogramChart(
    buckets: List<Pair<String, Int>>,
    modifier: Modifier = Modifier
) {
    if (buckets.isEmpty()) return
    val maxCount = buckets.maxOf { it.second }.coerceAtLeast(1)
    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
                .background(TerminalColors.ObsidianBg)
                .padding(8.dp)
        ) {
            val stepX = size.width / buckets.size.toFloat()
            val bw = stepX * 0.68f
            buckets.forEachIndexed { i, (_, count) ->
                val barH = (count / maxCount.toFloat()) * size.height
                val x = i * stepX + (stepX - bw) / 2f
                drawRect(
                    color = TerminalColors.TelemetryCyan,
                    topLeft = Offset(x, size.height - barH),
                    size = Size(bw, barH.coerceAtLeast(2f))
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(buckets.first().first, style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextMuted)
            Text("FINAL EQUITY DISTRIBUTION (SIMULATED)", style = MaterialTheme.typography.labelSmall, color = TerminalColors.GoldAccent)
            Text(buckets.last().first, style = MaterialTheme.typography.labelSmall, color = TerminalColors.TextMuted)
        }
    }
}
