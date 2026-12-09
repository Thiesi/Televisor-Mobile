package de.networkxxiii.fernseher.core.data

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    private val lineup = listOf(
        LineupEntry("das-erste", "das-erste", "Das Erste", 1),
        LineupEntry("zdf", "zdf", "ZDF", 2),
        LineupEntry("ndr-hh", "ndr-hh", "NDR Hamburg", 3, listOf(Variant("ndr-hh", "NDR Hamburg"), Variant("ndr-sh", "NDR Schleswig-Holstein"))),
    )
    private val now = Instant.parse("2026-12-09T12:30:00Z")

    private fun p(id: Long, channel: String, start: String, end: String, title: String = "T$id", genre: String? = null) = Programme(
        id, channel, Instant.parse("2026-12-09T${start}:00Z"), Instant.parse("2026-12-09T${end}:00Z"),
        title, "", "", genre, emptySet(), null, false, null,
    )

    private fun ids(r: SearchResult) = r.programmes.map { it.id }

    @Test
    fun fromNowByStartThenLineUp() {
        val all = listOf(
            p(1, "zdf", "13:00", "14:00"),
            p(2, "das-erste", "13:00", "14:00"),
            p(3, "zdf", "12:00", "12:30"), // ended at now
            p(4, "das-erste", "12:00", "13:00"), // running
            p(5, "arte", "12:45", "13:00"), // not in the line-up
            p(6, "ndr-sh", "13:00", "14:00"), // a regional variant not in use: searched too
            p(7, "ndr-hh", "13:00", "14:00"),
        )
        val r = Search.everything(Search.prepare(all, lineup), now)
        assertEquals(listOf(4L, 2L, 1L, 7L, 6L), ids(r))
        assertEquals(5, r.matching)
        assertFalse(r.more)
    }

    @Test
    fun filtersAsOnTheWebsite() {
        val all = listOf(
            p(1, "zdf", "13:00", "14:00", "Tatort: Borowski", "film"),
            p(2, "zdf", "14:00", "15:00", "heute", "news"),
            p(3, "zdf", "15:00", "16:00", "Unbekannt", null),
            p(4, "zdf", "16:00", "17:00", "Tatort", "docu"),
        )
        val s = Search.prepare(all, lineup)
        assertEquals(listOf(1L, 4L), ids(Search.everything(s, now, words = Filters.words("tatort"))))
        assertEquals(listOf(1L), ids(Search.everything(s, now, chosen = setOf("film"))))
        // An unknown genre is never left out or hidden.
        assertEquals(listOf(1L, 3L, 4L), ids(Search.everything(s, now, leftOut = setOf("news"))))
        val hidden = Search.everything(s, now, hidden = setOf("news", "docu"))
        assertEquals(listOf(1L, 3L), ids(hidden))
        assertEquals(2, hidden.hidden)
    }

    @Test
    fun onlyTheFirstAreListed() {
        val all = (0 until 5).map { p(it.toLong(), "zdf", "1${3 + it}:00", "1${3 + it}:30") }
        val r = Search.everything(Search.prepare(all, lineup), now, cap = 3)
        assertEquals(listOf(0L, 1L, 2L), ids(r))
        assertEquals(5, r.matching)
        assertTrue(r.more)
    }

    @Test
    fun theArchiveKeepsTheServersOrderAndAppliesTheRest() {
        val hits = ArchiveHits(
            listOf(
                p(9, "zdf", "11:00", "11:30", genre = "news"),
                p(8, "arte", "10:30", "11:00"), // not in the line-up
                p(7, "ndr-sh", "10:00", "10:30", genre = "docu"), // a variant of a line-up channel
                p(6, "das-erste", "09:00", "10:00", genre = "sports"),
                p(5, "das-erste", "08:00", "09:00"),
            ),
            more = true,
        )
        val r = Search.archive(hits, lineup, leftOut = setOf("docu"), hidden = setOf("sports"))
        assertEquals(listOf(9L, 5L), ids(r))
        assertEquals(1, r.hidden)
        assertTrue(r.more)
    }
}
