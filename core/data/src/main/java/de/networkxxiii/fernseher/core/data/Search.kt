package de.networkxxiii.fernseher.core.data

import java.time.Instant

/** A programme with its text-filter haystack, worked out once. */
class Searchable(val programme: Programme) {
    val haystack: String = Filters.haystack(programme)
}

/** What the search lists: the first [Search.CAP] passing programmes, of [matching]. */
data class SearchResult(
    val programmes: List<Programme>,
    /** All programmes that pass the filters. */
    val matching: Int,
    /** Programmes left out because their genre is hidden (a setting). */
    val hidden: Int,
) {
    val more: Boolean get() = matching > programmes.size
}

/**
 * The website's search, its guide list "everything" (`views.guide` with `span=all`): programmes running
 * now or later on every variant of the line-up's channels, by start, that pass the text and genre
 * filters. Hidden genres drop first; only the first [CAP] are listed.
 */
object Search {
    const val CAP = 300

    /**
     * The programmes of the line-up's channels, every variant included, by start. The website breaks ties
     * by its internal channel id, which the API does not give; the app takes the line-up's order.
     */
    fun prepare(programmes: List<Programme>, lineup: List<LineupEntry>): List<Searchable> {
        val order = HashMap<String, Int>()
        lineup.flatMap { it.variants }.forEachIndexed { i, v -> order.putIfAbsent(v.slug, i) }
        return programmes
            .filter { it.channel in order }
            .sortedWith(compareBy<Programme>({ it.start }, { order.getValue(it.channel) }))
            .map(::Searchable)
    }

    fun everything(
        prepared: List<Searchable>,
        now: Instant,
        chosen: Set<String> = emptySet(),
        leftOut: Set<String> = emptySet(),
        words: List<String> = emptyList(),
        hidden: Set<String> = emptySet(),
        cap: Int = CAP,
    ): SearchResult {
        val out = ArrayList<Programme>(minOf(cap, prepared.size))
        var matching = 0
        var gone = 0
        for (s in prepared) {
            val p = s.programme
            if (!p.end.isAfter(now) || !Filters.matches(s.haystack, words)) continue
            // As on the website, the note counts hidden programmes among the text matches.
            if (Filters.hidden(p, hidden)) {
                gone++
                continue
            }
            if (!Filters.passes(p, chosen - hidden, leftOut - hidden)) continue
            if (matching++ < cap) out += p
        }
        return SearchResult(out, matching, gone)
    }
}
