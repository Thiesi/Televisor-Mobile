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
        Channel("ndr-fs-hh", 2, "NDR", listOf(Variant("ndr-fs-hh", "NDR Hamburg"), Variant("ndr-fs-nds", "NDR Niedersachsen"))),
        Channel("empty", 3, "Ohne Varianten", emptyList()),
    )

    @Test
    fun theDefaultLineupUsesEachChannelsDefaultVariant() {
        assertEquals(
            listOf(
                LineupEntry("das-erste", "das-erste", "Das Erste", 1),
                LineupEntry("ndr-fs-hh", "ndr-fs-hh", "NDR", 2, channels[1].variants),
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

    // The website's tests (tests/test_lineup.py), with the same channels.
    private val site = listOf(
        Channel("das-erste", 1, "Das Erste", listOf(Variant("das-erste", "Das Erste"))),
        Channel("zdf", 2, "ZDF", listOf(Variant("zdf", "ZDF"))),
        Channel("ndr-fs-hh", 3, "NDR", listOf(Variant("ndr-fs-hh", "NDR Hamburg"), Variant("ndr-fs-nds", "NDR Niedersachsen"))),
        Channel("br-fernsehen-sued", 4, "BR Fernsehen", listOf(Variant("br-fernsehen-sued", "BR Süd"))),
        Channel("kika", 5, "KiKA", listOf(Variant("kika", "KiKA"))),
        Channel("neu-tv", 6, "Neu TV", listOf(Variant("neu-tv", "Neu TV"))),
    )

    @Test
    fun specRoundTripAndJunk() {
        val items = listOf("zdf" to false, "ndr-fs-nds" to false, "kika" to true)
        assertEquals(items, Lineup.parseSpec(Lineup.encodeSpec(items)))
        assertEquals(listOf("zdf" to false, "kika" to true), Lineup.parseSpec("zdf..!kika.<script>.a b"))
        assertEquals(emptyList<Pair<String, Boolean>>(), Lineup.parseSpec(""))
    }

    @Test
    fun personalOrderHidingAndVariants() {
        val shown = Lineup.personal(site, "zdf.ndr-fs-nds.!das-erste.zdf.unknown")
        assertEquals(listOf("zdf", "ndr-fs-nds", "br-fernsehen-sued", "kika", "neu-tv"), shown.map { it.slug })
        assertEquals(listOf(1, 2, 3, 4, 5), shown.map { it.number })
        assertEquals(listOf("ndr-fs-nds", "ndr-fs-hh"), shown[1].variants.map { it.slug })
        assertEquals("ndr-fs-hh", shown[1].key)
        // The channel's name, as the website's guide shows it; the variant is in the slug.
        assertEquals("NDR", shown[1].name)
        val rows = Lineup.arrange(site, "zdf.!das-erste")
        assertEquals(listOf("zdf" to false, "das-erste" to true, "ndr-fs-hh" to false), rows.take(3).map { it.entry.key to it.hidden })
        assertEquals(Lineup.default(site), Lineup.personal(site, ""))
    }

    @Test
    fun settingsOperationsAsOnTheWebsite() {
        var rows = Lineup.arrange(site, "")
        rows = Lineup.move(rows, "zdf", up = true)
        assertEquals("zdf.das-erste.ndr-fs-hh.br-fernsehen-sued.kika.neu-tv", Lineup.specOf(site, rows))
        rows = Lineup.move(rows, "zdf", up = true) // already first
        rows = Lineup.useVariant(rows, "ndr-fs-hh", "ndr-fs-nds")
        rows = Lineup.show(rows, "kika", shown = false)
        assertEquals("zdf.das-erste.ndr-fs-nds.br-fernsehen-sued.!kika.neu-tv", Lineup.specOf(site, rows))
        // At least one channel stays shown.
        var one = Lineup.arrange(site, "")
        site.drop(1).forEach { one = Lineup.show(one, it.key, shown = false) }
        assertEquals(one, Lineup.show(one, "das-erste", shown = false))
        // Back to the default order and variants: the empty spec.
        assertEquals("", Lineup.specOf(site, Lineup.arrange(site, "")))
    }

    @Test
    fun hiddenGenresDropOutOfNowAndNext() {
        val g = { id: Long, from: String, to: String, genre: String? ->
            p(id, "das-erste", from, to).copy(genre = genre)
        }
        val list = listOf(g(1, "18:45", "19:15", "sports"), g(2, "19:15", "19:30", "sports"), g(3, "19:30", "20:00", null))
        val row = nowAndNext(Lineup.default(channels).take(1), list, now, hidden = setOf("sports")).single()
        assertNull(row.current)
        assertEquals(true, row.hiddenNow)
        // The unknown genre is never hidden.
        assertEquals(3L, row.next?.id)
    }
}
