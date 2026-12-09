package de.networkxxiii.fernseher.core.data

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FiltersTest {
    private fun p(title: String, subtitle: String = "", genre: String? = null, start: String = "12:00", end: String = "13:00") =
        Programme(
            1, "das-erste", Instant.parse("2026-12-09T${start}:00Z"), Instant.parse("2026-12-09T${end}:00Z"),
            title, subtitle, "", genre, emptySet(), null, false, null,
        )

    @Test
    fun normalisingFollowsTheWebsite() {
        assertEquals("strasse der lieder", Filters.normalize("Straße der Lieder!"))
        assertEquals("tatort borowski und der", Filters.normalize("  Tatort: Borowski – und der … "))
        assertEquals("cafe", Filters.normalize("Café"))
        assertEquals("s02 e06", Filters.normalize("(S02/E06)"))
    }

    @Test
    fun atMostSixWords() {
        assertEquals(listOf("a", "b", "c", "d", "e", "f"), Filters.words("a b c d e f g"))
        assertEquals(emptyList<String>(), Filters.words("  – "))
    }

    @Test
    fun everyWordInTheTitleOrTheEpisodeTitle() {
        val show = p("Mittagsmagazin", "Mit Wetter und Börse")
        assertTrue(Filters.matches(show, Filters.words("mittag wetter")))
        assertFalse(Filters.matches(show, Filters.words("mittag sport")))
        // Words are normalised ("borse"); the website only lower-cases the episode title ("börse").
        assertFalse(Filters.matches(show, Filters.words("Börse")))
        assertTrue(Filters.matches(p("Börse vor acht"), Filters.words("Börse")))
    }

    @Test
    fun anUnknownGenreMatchesNoGenreAndIsNeverLeftOut() {
        val unknown = p("X")
        val film = p("Y", genre = "film")
        assertFalse(Filters.passes(unknown, chosen = setOf("film"), leftOut = emptySet()))
        assertTrue(Filters.passes(film, chosen = setOf("film"), leftOut = emptySet()))
        assertTrue(Filters.passes(unknown, chosen = emptySet(), leftOut = setOf("film", "news")))
        assertFalse(Filters.passes(film, chosen = emptySet(), leftOut = setOf("film")))
        assertFalse(Filters.hidden(unknown, setOf("film")))
        assertTrue(Filters.hidden(film, setOf("film")))
    }

    @Test
    fun gapsOfHalfAnHourOrMore() {
        val a = p("A", start = "05:00", end = "06:00")
        val b = p("B", start = "06:29", end = "07:00") // 29 minutes: no gap
        val c = p("C", start = "08:00", end = "09:00")
        val items = withGaps(listOf(a, b, c), Instant.parse("2026-12-09T04:00:00Z"), Instant.parse("2026-12-09T09:30:00Z"))
        assertEquals(
            listOf(
                DayItem.Gap(Instant.parse("2026-12-09T04:00:00Z"), a.start),
                DayItem.Show(a), DayItem.Show(b),
                DayItem.Gap(b.end, c.start),
                DayItem.Show(c),
                DayItem.Gap(c.end, Instant.parse("2026-12-09T09:30:00Z")),
            ),
            items,
        )
    }
}
