package de.networkxxiii.fernseher.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** The website's clip times (media/clips.py parse_time and fmt_time), the same in the app. */
class ClipTimesTest {
    @Test
    fun typedTimesReadAsTheWebsiteReadsThem() {
        assertEquals(5025.0, ClipTimes.parse("1:23:45")!!, 0.0)
        assertEquals(4990.0, ClipTimes.parse("83:10")!!, 0.0)
        assertEquals(2710.5, ClipTimes.parse("45:10,5")!!, 0.0)
        assertEquals(4990.0, ClipTimes.parse("4990")!!, 0.0)
        assertEquals(70.0, ClipTimes.parse(" 1:10 ")!!, 0.0)
        assertNull(ClipTimes.parse("  "))
    }

    @Test
    fun whatIsNotATimeIsSaidSo() {
        // Absurdly long numbers too: they are no time, and nothing overflows.
        for (t in listOf("45:60", "1:60:00", "abc", "1:2:3:4", "-5", "45:", "1:99999999999:00", "99999999999999999999:00")) {
            assertThrows(t, ClipTimes.NotATime::class.java) { ClipTimes.parse(t) }
        }
    }

    @Test
    fun timesAreWrittenAsTheWebsiteWritesThem() {
        assertEquals("1:23:10.5", ClipTimes.format(4990.5))
        assertEquals("1:10", ClipTimes.format(70.0))
        assertEquals("0:05", ClipTimes.format(5.0))
        assertEquals("1:00:00", ClipTimes.format(3600.0))
        assertEquals("45:10–46:20, 1:02:00–1:03:00", ClipTimes.parts(listOf(listOf(2710.0, 2780.0), listOf(3720.0, 3780.0))))
    }
}
