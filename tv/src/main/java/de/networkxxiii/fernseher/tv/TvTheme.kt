package de.networkxxiii.fernseher.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import de.networkxxiii.fernseher.core.ui.FernseherTheme
import de.networkxxiii.fernseher.core.ui.StationColors

/** The station's TV palette: the same roles as on the phone, red, amber and green kept out of controls. */
private val TvColors = darkColorScheme(
    primary = StationColors.Steel,
    onPrimary = StationColors.OnSteel,
    secondary = StationColors.Steel,
    onSecondary = StationColors.OnSteel,
    background = StationColors.Background,
    onBackground = StationColors.Text,
    surface = StationColors.Background,
    onSurface = StationColors.Text,
    surfaceVariant = StationColors.Panel,
    onSurfaceVariant = StationColors.TextMuted,
    border = StationColors.Steel,
    borderVariant = StationColors.Line,
    error = StationColors.Amber,
    onError = StationColors.OnSteel,
)

/** Televisor on the TV: the phone's theme (fonts, colours) plus Compose for TV's, both in station colours. */
@Composable
fun TvTheme(content: @Composable () -> Unit) {
    FernseherTheme {
        MaterialTheme(colorScheme = TvColors, content = content)
    }
}

/**
 * How a focusable thing looks under the remote's focus: square, on the raised panel, with a steel
 * edge seen from the sofa, and a slight lift. No glow; the station has none.
 */
object TvFocus {
    private val Square = RoundedCornerShape(0.dp)

    val shape @Composable get() = ClickableSurfaceDefaults.shape(Square)

    val colors
        @Composable get() = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = StationColors.Text,
            focusedContainerColor = StationColors.Panel,
            focusedContentColor = StationColors.Text,
            pressedContainerColor = StationColors.Panel,
            pressedContentColor = StationColors.Text,
        )

    val border
        @Composable get() = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(3.dp, StationColors.Steel), shape = Square),
            pressedBorder = Border(BorderStroke(3.dp, StationColors.Steel), shape = Square),
        )

    val scale @Composable get() = ClickableSurfaceDefaults.scale(focusedScale = 1.02f)

    val glow @Composable get() = ClickableSurfaceDefaults.glow(glow = Glow.None, focusedGlow = Glow.None, pressedGlow = Glow.None)
}
