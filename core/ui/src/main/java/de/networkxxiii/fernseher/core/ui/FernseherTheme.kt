package de.networkxxiii.fernseher.core.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.dp

/**
 * Material 3 roles mapped onto the station palette. Components that carry a station meaning (the
 * lamp, warnings, genres, readings) use [StationColors] directly, never a Material role, so that
 * red, amber and green cannot leak into ordinary controls.
 */
private val FernseherColorScheme = darkColorScheme(
    primary = StationColors.Steel,
    onPrimary = StationColors.OnSteel,
    primaryContainer = StationColors.Panel,
    onPrimaryContainer = StationColors.Text,
    secondary = StationColors.Steel,
    onSecondary = StationColors.OnSteel,
    secondaryContainer = StationColors.Panel,
    onSecondaryContainer = StationColors.Text,
    tertiary = StationColors.Steel,
    onTertiary = StationColors.OnSteel,
    background = StationColors.Background,
    onBackground = StationColors.Text,
    surface = StationColors.Background,
    onSurface = StationColors.Text,
    surfaceVariant = StationColors.Panel,
    onSurfaceVariant = StationColors.TextMuted,
    surfaceContainerLowest = StationColors.Background,
    surfaceContainerLow = StationColors.BackgroundRaised,
    surfaceContainer = StationColors.BackgroundRaised,
    surfaceContainerHigh = StationColors.Panel,
    surfaceContainerHighest = StationColors.Panel,
    inverseSurface = StationColors.Text,
    inverseOnSurface = StationColors.Background,
    inversePrimary = StationColors.OnSteel,
    // Errors are warnings in the station's language: amber, never red.
    error = StationColors.Amber,
    onError = StationColors.OnSteel,
    errorContainer = StationColors.BackgroundRaised,
    onErrorContainer = StationColors.Amber,
    outline = StationColors.FieldEdge,
    outlineVariant = StationColors.Line,
    scrim = StationColors.Background,
)

/** The station draws square corners (`--radius: 0`); only the lamp has a 2 dp rounding. */
private val StationShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(0.dp),
    large = RoundedCornerShape(0.dp),
    extraLarge = RoundedCornerShape(0.dp),
)

/** Fernseher's theme. Dark only: there is no light variant and the system setting is ignored. */
@Composable
fun FernseherTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = FernseherColorScheme,
        typography = StationTypography,
        shapes = StationShapes,
    ) {
        // Text outside a Surface still gets the station's text colour, never Material's black.
        CompositionLocalProvider(LocalContentColor provides StationColors.Text, content = content)
    }
}
