package de.networkxxiii.fernseher.guide

import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.DayItem
import de.networkxxiii.fernseher.core.data.Programme
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

/** The channel page lists what the website's channel page lists (`views.channel`). */
class ChannelDayTest {
    private val day = LocalDate.of(2026, 12, 9)
    private fun at(hhmm: String) = ZonedDateTime.of(day, LocalTime.parse(hhmm), BroadcastDay.BERLIN).toInstant()

    private fun p(id: Long, from: String, to: String, title: String, genre: String?, channel: String = "zdf", subtitle: String = "") =
        Programme(id, channel, at(from), at(to), title, subtitle, "", genre, emptySet(), null, false, null)

    private val programmes = listOf(
        p(1, "06:00", "09:00", "Morgenmagazin", "news"),
        p(2, "09:00", "10:30", "Ein Film", "film", subtitle = "Folge 2"),
        p(3, "11:00", "12:00", "Ohne Genre", null),
        p(4, "12:00", "13:00", "Mittagsmagazin", "news"),
        p(5, "12:00", "23:00", "Anderer Sender", "news", channel = "arte"),
    )
    private val dataEnd = at("23:00")

    private fun kinds(v: ChannelDayView) = v.items.map {
        when (it) {
            is DayItem.Show -> "${it.programme.id}"
            is DayItem.Gap -> "gap ${it.start.atZone(BroadcastDay.BERLIN).toLocalTime()}"
        }
    }

    @Test
    fun withoutAFilterTheGapsShowFromTheStartOfTheDayToTheEndOfTheData() {
        val v = channelDay(programmes, "zdf", day, dataEnd, Filter())
        assertEquals(listOf("gap 05:00", "1", "2", "gap 10:30", "3", "4", "gap 13:00"), kinds(v))
        assertEquals(4, v.all)
        assertEquals(4, v.matching)
    }

    @Test
    fun onTheFirstDayOfTheDataTheGapsStartWhereTheDataStarts() {
        // The website: gaps from max(start of day, first programme it holds).
        val v = channelDay(programmes, "zdf", day, dataEnd, Filter(), dataStart = at("06:00"))
        assertEquals(listOf("1", "2", "gap 10:30", "3", "4", "gap 13:00"), kinds(v))
    }

    @Test
    fun aChosenGenreLeavesOutTheUnknownAndTheGaps() {
        val v = channelDay(programmes, "zdf", day, dataEnd, Filter(chosen = setOf("news")))
        assertEquals(listOf("1", "4"), kinds(v))
        assertEquals(2, v.matching)
        assertEquals(4, v.all)
    }

    @Test
    fun aLeftOutGenreKeepsTheUnknown() {
        val v = channelDay(programmes, "zdf", day, dataEnd, Filter(leftOut = setOf("news", "film")))
        assertEquals(listOf("3"), kinds(v))
    }

    @Test
    fun theTextFilterSearchesTitleAndEpisode() {
        assertEquals(listOf("2"), kinds(channelDay(programmes, "zdf", day, dataEnd, Filter(text = "folge"))))
        assertEquals(listOf("1", "4"), kinds(channelDay(programmes, "zdf", day, dataEnd, Filter(text = "MAGAZIN"))))
    }

    @Test
    fun hiddenGenresDropOutBeforeCountingButLeaveTheGap() {
        val v = channelDay(programmes, "zdf", day, dataEnd, Filter(), hidden = setOf("film"))
        assertEquals(listOf("gap 05:00", "1", "gap 10:30", "3", "4", "gap 13:00"), kinds(v))
        assertEquals(3, v.all)
    }

    @Test
    fun choosingAGenreTakesItOffTheLeftOutOnesAndBack() {
        val f = Filter(leftOut = setOf("film")).choose("film", true)
        assertEquals(setOf("film"), f.chosen)
        assertEquals(emptySet<String>(), f.leftOut)
        val g = f.leaveOut("film", true)
        assertEquals(emptySet<String>(), g.chosen)
        assertEquals(setOf("film"), g.leftOut)
    }
}
