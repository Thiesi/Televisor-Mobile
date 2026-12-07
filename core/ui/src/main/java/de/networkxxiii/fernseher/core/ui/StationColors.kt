package de.networkxxiii.fernseher.core.ui

import androidx.compose.ui.graphics.Color

/**
 * The station palette, from NETWORK XXIII's DESIGN.md and the website's CSS ("Raza", dark only).
 * Each signal colour has one meaning and is used for nothing else.
 */
object StationColors {
    val Background = Color(0xFF09090B)
    val BackgroundRaised = Color(0xFF0E0E11)
    val Panel = Color(0xFF131316)
    val Line = Color(0xFF2A2A30)
    /** Edges of input fields: at least 3:1 on the background and panels (WCAG 1.4.11). */
    val FieldEdge = Color(0xFF6E6E7A)
    val Text = Color(0xFFD4D4D8)
    val TextMuted = Color(0xFF9696A2)

    /** Red: only the "on air now" lamp. */
    val OnAir = Color(0xFFCD2127)
    /** The lit lamp's edge and glow. */
    val OnAirLit = Color(0xFFFF4A50)
    /** Amber: warnings and conflicts. */
    val Amber = Color(0xFFE0B04A)
    /** Steel blue: controls, links and line work. */
    val Steel = Color(0xFF9FB0C4)
    /** Ink on steel blue. */
    val OnSteel = Color(0xFF0A0D12)
    /** Green: only measured readings. */
    val Reading = Color(0xFF5AD0A0)
}
