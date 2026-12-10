package de.networkxxiii.fernseher.core.data

import java.util.Locale
import kotlin.math.roundToLong

/** Times in the clip editor as the website writes and reads them: "45:10", "1:28:30", "45:10,5". */
object ClipTimes {
    // At most 5 digits per field: no film is that long, and nothing typed can overflow a number.
    private val TIME = Regex("""^(?:(\d{1,5}):)?(?:(\d{1,5}):)?(\d{1,7}(?:[.,]\d{1,3})?)$""")

    /** Seconds from a typed time; null when empty. A text that is not a time throws [NotATime]. */
    fun parse(text: String): Double? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val m = TIME.matchEntire(t) ?: throw NotATime(t)
        val (a, b, c) = m.destructured
        val parts = listOf(a, b).filter { it.isNotEmpty() }
        val secs = c.replace(',', '.').toDouble()
        if (parts.isNotEmpty() && secs >= 60) throw NotATime(t)
        if (parts.size == 2 && parts[1].toInt() >= 60) throw NotATime(t)
        var total = secs
        parts.reversed().forEachIndexed { k, p -> total += p.toLong() * Math.pow(60.0, (k + 1).toDouble()) }
        return total
    }

    /** "1:23:10.5" for 4990.5 seconds, "1:10" for 70 (tenths only when there are any). */
    fun format(seconds: Double): String {
        val tenths = (seconds * 10).roundToLong()
        val whole = tenths / 10
        val tenth = tenths % 10
        val h = whole / 3600
        val m = whole % 3600 / 60
        val s = whole % 60
        // ASCII digits whatever the device's language: [parse] reads them back.
        val sec = String.format(Locale.ROOT, "%02d", s) + if (tenth != 0L) ".$tenth" else ""
        return if (h > 0) "$h:${String.format(Locale.ROOT, "%02d", m)}:$sec" else "$m:$sec"
    }

    /** "45:10–46:20, 1:02:00–1:03:00": a clip's parts. */
    fun parts(segments: List<List<Double>>): String =
        segments.filter { it.size == 2 }.joinToString(", ") { (a, b) -> format(a) + "–" + format(b) }

    class NotATime(val text: String) : IllegalArgumentException("Not a time: $text")
}
