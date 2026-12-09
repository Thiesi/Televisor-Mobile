package de.networkxxiii.fernseher.core.data

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BroadcastDayTest {
    private fun day(s: String) = LocalDate.parse(s)

    @Test
    fun aDayStartsAtFiveInBerlin() {
        assertEquals(Instant.parse("2026-12-09T04:00:00Z"), BroadcastDay.start(day("2026-12-09")))
        assertEquals(Instant.parse("2026-07-01T03:00:00Z"), BroadcastDay.start(day("2026-07-01")))
        assertEquals(day("2026-12-08"), BroadcastDay.of(Instant.parse("2026-12-09T03:59:59Z")))
        assertEquals(day("2026-12-09"), BroadcastDay.of(Instant.parse("2026-12-09T04:00:00Z")))
    }

    @Test
    fun theDaysAroundTheClockChangesAgreeWithTheWebsite() {
        // Summer time starts on 2027-03-28 at 02:00, inside the broadcast day of the 27th: 23 hours long.
        assertEquals(Instant.parse("2027-03-27T04:00:00Z"), BroadcastDay.start(day("2027-03-27")))
        assertEquals(Instant.parse("2027-03-28T03:00:00Z"), BroadcastDay.end(day("2027-03-27")))
        // 05:30 summer time on 2027-03-28 belongs to that day (the website subtracts 5 hours of wall clock).
        assertEquals(day("2027-03-28"), BroadcastDay.of(Instant.parse("2027-03-28T03:30:00Z")))
        // Winter time returns on 2026-10-25: 05:30 that morning still belongs to the 25th.
        assertEquals(day("2026-10-25"), BroadcastDay.of(Instant.parse("2026-10-25T04:30:00Z")))
    }

    @Test
    fun dataIsStaleSixHoursAfterTheLastGrab() {
        val grab = Instant.parse("2026-12-09T06:00:00Z")
        val status = DataStatus.EMPTY.copy(epgUpdated = grab)
        assertFalse(status.isStale(grab.plusSeconds(6 * 3600)))
        assertTrue(status.isStale(grab.plusSeconds(6 * 3600 + 1)))
        assertTrue("nothing received yet", DataStatus.EMPTY.isStale(grab))
    }
}

class FormatsTest {
    private val today = LocalDate.parse("2026-12-09")

    @Test
    fun timesAreBerlinTimeIn24Hours() {
        assertEquals("05:00", Formats.hm(Instant.parse("2026-12-09T04:00:00Z")))
        assertEquals("21:15", Formats.hm(Instant.parse("2026-07-01T19:15:00Z")))
    }

    @Test
    fun daysAreWrittenLikeOnTheWebsite() {
        assertEquals("Mi 09.12.", Formats.day(today, "de", today))
        assertEquals("Wed 9 Dec", Formats.day(today, "en", today))
        assertEquals("09.12.", Formats.day(today, "de", today, weekday = false))
        assertEquals("Di 09.12.2025", Formats.day(LocalDate.parse("2025-12-09"), "de", today))
        assertEquals("Tue 9 Dec 2025", Formats.day(LocalDate.parse("2025-12-09"), "en", today))
    }

    @Test
    fun aMomentIsDayAndTime() {
        val now = Instant.parse("2026-12-09T12:00:00Z")
        assertEquals("Mi 09.12. 14:05", Formats.moment(Instant.parse("2026-12-09T13:05:00Z"), "de", now))
        assertEquals("Thu 10 Dec 00:30", Formats.moment(Instant.parse("2026-12-09T23:30:00Z"), "en", now))
    }
}
