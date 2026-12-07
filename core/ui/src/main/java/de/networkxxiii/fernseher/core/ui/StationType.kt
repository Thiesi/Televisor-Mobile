package de.networkxxiii.fernseher.core.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** The station fonts, bundled in res/font (SIL Open Font License 1.1); nothing loads from the network. */
object StationFonts {
    /** Headings and controls. */
    val Display = FontFamily(
        Font(R.font.chakra_petch_semibold, FontWeight.SemiBold),
        Font(R.font.chakra_petch_bold, FontWeight.Bold),
    )

    /** Times, dates, durations and channel numbers. */
    val Mono = FontFamily(Font(R.font.share_tech_mono, FontWeight.Normal))

    /** Sentences. Outfit is a variable font; each weight is one instance of it. */
    @OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
    val Body = FontFamily(
        listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold).map { weight ->
            Font(
                R.font.outfit_variable,
                weight,
                variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
            )
        },
    )
}

private val Trimmed = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** Control labels: Chakra Petch, upper case by convention of the caller, wide tracking (`.btn`). */
val ControlLabel = TextStyle(
    fontFamily = StationFonts.Display,
    fontWeight = FontWeight.SemiBold,
    fontSize = 13.sp,
    letterSpacing = 0.06.em,
    lineHeightStyle = Trimmed,
)

/** The lamp's text (`.pill`). */
val LampLabel = TextStyle(
    fontFamily = StationFonts.Display,
    fontWeight = FontWeight.Bold,
    fontSize = 11.sp,
    letterSpacing = 0.12.em,
)

/** Times, dates and durations. */
val TimeText = TextStyle(fontFamily = StationFonts.Mono, fontSize = 14.sp, letterSpacing = 0.02.em)

/** Small mono labels: chips, channel numbers (`.chip`). */
val MonoSmall = TextStyle(fontFamily = StationFonts.Mono, fontSize = 12.sp, letterSpacing = 0.06.em)

private fun display(size: Int, weight: FontWeight = FontWeight.SemiBold, tracking: Double = 0.02) = TextStyle(
    fontFamily = StationFonts.Display,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = (size * 1.25).sp,
    letterSpacing = tracking.em,
)

private fun body(size: Double, lineHeight: Double, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = StationFonts.Body,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
)

/** Material roles: Chakra Petch for display, headline, title and label; Outfit for body text. */
val StationTypography = Typography(
    displayLarge = display(48, FontWeight.Bold),
    displayMedium = display(40, FontWeight.Bold),
    displaySmall = display(32, FontWeight.Bold),
    headlineLarge = display(28, FontWeight.Bold),
    headlineMedium = display(24),
    headlineSmall = display(20),
    titleLarge = display(18),
    titleMedium = display(16, tracking = 0.04),
    titleSmall = display(14, tracking = 0.04),
    labelLarge = display(13, tracking = 0.06),
    labelMedium = display(12, tracking = 0.06),
    labelSmall = display(11, tracking = 0.08),
    bodyLarge = body(16.0, 24.0),
    bodyMedium = body(14.0, 20.0),
    bodySmall = body(12.5, 17.0),
)
