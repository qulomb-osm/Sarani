package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ColorAlphaOutline = SubtleBorder.copy(alpha = 0.55f)

private val TacticalDarkColorScheme = darkColorScheme(
    primary = TelemetryCyan,
    onPrimary = ObsidianBg,
    primaryContainer = TelemetryCyanContainer,
    onPrimaryContainer = TelemetryCyan,
    secondary = CartographicEmerald,
    onSecondary = ObsidianBg,
    secondaryContainer = CartographicEmeraldContainer,
    onSecondaryContainer = CartographicEmerald,
    tertiary = WaypointAmber,
    onTertiary = ObsidianBg,
    tertiaryContainer = WaypointAmberContainer,
    onTertiaryContainer = WaypointAmber,
    error = SignalCoral,
    onError = TextPrimary,
    errorContainer = SignalCoralContainer,
    onErrorContainer = SignalCoral,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = InstrumentSurface,
    onSurface = TextPrimary,
    surfaceVariant = CardSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = InstrumentSurface,
    surfaceContainer = CardSurface,
    surfaceContainerHigh = ElevatedSurface,
    surfaceContainerHighest = ElevatedSurface,
    outline = SubtleBorder,
    outlineVariant = ColorAlphaOutline
)

val StreetMapperShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun StreetMapperTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = TacticalDarkColorScheme,
        typography = StreetMapperTypography,
        shapes = StreetMapperShapes,
        content = content
    )
}
