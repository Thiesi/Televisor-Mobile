package de.networkxxiii.fernseher.core.ui

import androidx.compose.ui.graphics.Color

/**
 * Genre colours. Only five genres are coloured; every other genre, and a programme whose genre is
 * unknown, stays uncoloured. These are the website's values (fernseher.css); once the app reads the
 * API's `genres` endpoint, the colours it reports take precedence (see [colorFromHex]).
 */
object GenreColors {
    val Film = Color(0xFFE9609E)
    val Sports = Color(0xFF3E9EEF)
    val News = Color(0xFF918112)
    val Docu = Color(0xFF8953CA)
    val Children = Color(0xFF49E4FC)

    private val byKey = mapOf(
        "film" to Film,
        "sports" to Sports,
        "news" to News,
        "docu" to Docu,
        "children" to Children,
    )

    /** The colour for a genre key from the API, or null when the genre is uncoloured or unknown. */
    fun forKey(key: String?): Color? = key?.let { byKey[it] }

    /** Parses a CSS hex colour such as `#e9609e`; null for anything else, so bad data stays uncoloured. */
    fun colorFromHex(hex: String?): Color? {
        val digits = hex?.removePrefix("#") ?: return null
        if (digits.length != 6 || digits.any { it !in '0'..'9' && it.lowercaseChar() !in 'a'..'f' }) return null
        return Color(0xFF000000 or digits.toLong(16))
    }
}
