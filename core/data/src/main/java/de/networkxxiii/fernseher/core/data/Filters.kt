package de.networkxxiii.fernseher.core.data

import java.text.Normalizer
import java.time.Duration
import java.time.Instant
import java.util.Locale

/**
 * The website's filters, rule for rule (`queries.text_words`, `text_match`, the genre selections in
 * `views.channel`), so the app lists the same programmes.
 */
object Filters {
    private val combining = Regex("""\p{M}+""")
    private val nonWord = Regex("""[^\p{L}\p{N}_]+""")
    private val space = Regex("""\s+""")

    /** The website's `normalize`: case-folded, accents stripped, punctuation removed. */
    fun normalize(s: String): String {
        val folded = s.lowercase(Locale.ROOT).replace("ß", "ss")
        val bare = combining.replace(Normalizer.normalize(folded, Normalizer.Form.NFKD), "")
        return space.replace(nonWord.replace(bare, " "), " ").trim()
    }

    /** The words of a text filter: at most 100 characters, normalised like titles, at most six words. */
    fun words(q: String): List<String> = normalize(q.take(100)).split(' ').filter { it.isNotEmpty() }.take(6)

    /**
     * Every word in the title or the episode title. As on the website, the title is normalised but the
     * episode title is only lower-cased, so "borse" finds "Börse" in a title but not in an episode title.
     */
    fun matches(p: Programme, words: List<String>): Boolean = words.isEmpty() || matches(haystack(p), words)

    /** What the words are looked for in; worth keeping when many filters run over the same programmes. */
    fun haystack(p: Programme): String = "${normalize(p.title)} ${p.subtitle.lowercase(Locale.ROOT)}"

    fun matches(haystack: String, words: List<String>): Boolean = words.all { it in haystack }

    /**
     * The genre filters. A programme whose genre is unknown matches no chosen genre, and is never left
     * out or hidden.
     */
    fun passes(p: Programme, chosen: Set<String>, leftOut: Set<String>): Boolean {
        val g = p.genre
        if (chosen.isNotEmpty() && (g == null || g !in chosen)) return false
        return g == null || g !in leftOut
    }

    /** Hidden genres (a setting) drop programmes; an unknown genre is never hidden. */
    fun hidden(p: Programme, hidden: Set<String>): Boolean = p.genre != null && p.genre in hidden
}

/** A line of a channel's day: a programme, or a stretch without data. */
sealed interface DayItem {
    data class Show(val programme: Programme) : DayItem
    data class Gap(val start: Instant, val end: Instant) : DayItem
}

/** The website's `with_gaps`: a gap wherever 30 minutes or more of [lo, hi) have no programme. */
fun withGaps(programmes: List<Programme>, lo: Instant, hi: Instant): List<DayItem> {
    val min = Duration.ofMinutes(30)
    val out = mutableListOf<DayItem>()
    var t = lo
    for (p in programmes) {
        if (Duration.between(t, p.start) >= min) out += DayItem.Gap(t, p.start)
        out += DayItem.Show(p)
        if (p.end.isAfter(t)) t = p.end
    }
    if (Duration.between(t, hi) >= min) out += DayItem.Gap(t, hi)
    return out
}
