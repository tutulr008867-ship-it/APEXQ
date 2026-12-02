package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ApexDarkColorScheme = darkColorScheme(
    primary = TerminalColors.GoldAccent,
    onPrimary = TerminalColors.ObsidianBg,
    primaryContainer = TerminalColors.GoldDim,
    onPrimaryContainer = TerminalColors.GoldAccent,
    secondary = TerminalColors.BullEmerald,
    onSecondary = TerminalColors.ObsidianBg,
    secondaryContainer = TerminalColors.BullEmeraldDim,
    onSecondaryContainer = TerminalColors.BullEmerald,
    tertiary = TerminalColors.TelemetryCyan,
    onTertiary = TerminalColors.ObsidianBg,
    tertiaryContainer = TerminalColors.TelemetryCyanDim,
    onTertiaryContainer = TerminalColors.TelemetryCyan,
    error = TerminalColors.BearCrimson,
    onError = TerminalColors.TextPrimary,
    errorContainer = TerminalColors.BearCrimsonDim,
    onErrorContainer = TerminalColors.BearCrimson,
    background = TerminalColors.ObsidianBg,
    onBackground = TerminalColors.TextPrimary,
    surface = TerminalColors.CharcoalSurface,
    onSurface = TerminalColors.TextPrimary,
    surfaceVariant = TerminalColors.CharcoalElevated,
    onSurfaceVariant = TerminalColors.TextSecondary,
    outline = TerminalColors.TerminalBorder,
    outlineVariant = TerminalColors.TerminalGridLine
)

private val ApexShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp),
    extraLarge = RoundedCornerShape(16.dp)
)

@Composable
fun ApexQuantTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ApexDarkColorScheme,
        typography = ApexTypography,
        shapes = ApexShapes,
        content = content
    )
}
