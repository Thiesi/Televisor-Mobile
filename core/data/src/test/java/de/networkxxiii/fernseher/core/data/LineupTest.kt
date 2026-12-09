package de.networkxxiii.fernseher.core.data

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LineupTest {
    private val now = Instant.parse("2026-12-09T19:10:00Z")

    private fun p(id: Long, channel: String, start: String, end: String) = Programme(
        id, channel, Instant.parse("2026-12-09T${start}:00Z"), Instant.parse("2026-12-09T${end}:00Z"),
        "P$id", "", "", null, emptySet(), null, false, null,
    )

    private val channels = listOf(
        Channel("das-erste", 1, "Das Erste", listOf(Variant("das-erste", "Das Erste"))),
        Channel("ndr-fs-hh", 2, "NDR Hamburg", listOf(Variant("ndr-fs-hh", "NDR Hamburg"), Variant("ndr-fs-nds", "NDR Niedersachsen"))),
        Channel("empty", 3, "Ohne Varianten", emptyList()),
    )

    @Test
    fun theDefaultLineupUsesEachChannelsDefaultVariant() {
        assertEquals(
            listOf(
                LineupEntry("das-erste", "das-erste", "Das Erste", 1),
                LineupEntry("ndr-fs-hh", "ndr-fs-hh", "NDR Hamburg", 2, channels[1].variants),
            ),
            Lineup.default(channels),
        )
    }

    @Test
    fun nowAndNextPerChannel() {
        val lineup = Lineup.default(channels)
        val rows = nowAndNext(
            lineup,
            listOf(
                p(1, "das-erste", "18:45", "19:00"),
                p(2, "das-erste", "19:00", "19:15"),
                p(3, "das-erste", "19:15", "20:00"),
                p(4, "ndr-fs-hh", "20:00", "21:00"), // a gap until 20:00
                p(5, "ndr-fs-nds", "19:00", "20:00"), // another variant: not in this line-up
            ),
            now,
        )
        assertEquals(2L, rows[0].current?.id)
        assertEquals(3L, rows[0].next?.id)
        assertNull(rows[1].current)
        assertEquals(4L, rows[1].next?.id)
    }

    @Test
    fun aProgrammeEndingNowIsNoLongerOnAir() {
        val rows = nowAndNext(
            Lineup.default(channels).take(1),
            listOf(p(1, "das-erste", "18:10", "19:10"), p(2, "das-erste", "19:10", "20:00")),
            now,
        )
        assertEquals(2L, rows[0].current?.id)
        assertNull(rows[0].next)
    }
}
