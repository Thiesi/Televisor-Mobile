package de.networkxxiii.fernseher

import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.CacheDao
import de.networkxxiii.fernseher.core.data.ChannelRow
import de.networkxxiii.fernseher.core.data.DayRow
import de.networkxxiii.fernseher.core.data.GenreRow
import de.networkxxiii.fernseher.core.data.ProgrammeRow
import de.networkxxiii.fernseher.core.data.VariantRow
import java.time.Instant
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * A small, invented programme for 9 December 2026 around 13:00 Berlin time (TestDataRule.NOW): six
 * channels, the coloured and uncoloured genres, a gap, and a programme without a genre.
 */
object TestFixtures {
    private val day = TestDataRule.NOW.let(BroadcastDay::of)

    /** A time on the fixture's day, Berlin time. */
    fun at(hhmm: String): Instant = ZonedDateTime.of(day, LocalTime.parse(hhmm), BroadcastDay.BERLIN).toInstant()

    private fun s(hhmm: String): Long = at(hhmm).epochSecond

    private var nextId = 1L

    private fun p(channel: String, from: String, to: String, title: String, genre: String?, subtitle: String = "") =
        ProgrammeRow(
            id = nextId++, day = day.toEpochDay(), channel = channel, start = s(from), end = s(to),
            title = title, subtitle = subtitle, description = "", genre = genre, flags = "subtitles",
            minAge = null, mediathek = false, group = null,
        )

    val CHANNELS = listOf(
        ChannelRow("das-erste", 1, "Das Erste"),
        ChannelRow("zdf", 2, "ZDF"),
        ChannelRow("arte", 3, "arte"),
        ChannelRow("3sat", 4, "3sat"),
        ChannelRow("kika", 5, "KiKA"),
        ChannelRow("one", 6, "ONE"),
    )

    private val GENRES = mapOf(
        "de" to listOf(
            GenreRow("de", "film", "Film & Serie", "#e9609e", true, 0),
            GenreRow("de", "sports", "Sport", "#3e9eef", true, 1),
            GenreRow("de", "news", "Nachrichten", "#918112", true, 2),
            GenreRow("de", "docu", "Doku & Wissen", "#8953ca", true, 3),
            GenreRow("de", "children", "Kinder", "#49e4fc", true, 4),
            GenreRow("de", "culture", "Kultur", null, true, 5),
        ),
        "en" to listOf(
            GenreRow("en", "film", "Film & series", "#e9609e", true, 0),
            GenreRow("en", "sports", "Sport", "#3e9eef", true, 1),
            GenreRow("en", "news", "News", "#918112", true, 2),
            GenreRow("en", "docu", "Docs & science", "#8953ca", true, 3),
            GenreRow("en", "children", "Children", "#49e4fc", true, 4),
            GenreRow("en", "culture", "Culture", null, true, 5),
        ),
    )

    val PROGRAMMES: List<ProgrammeRow> by lazy {
        nextId = 1
        listOf(
            p("das-erste", "12:00", "13:15", "Mittagsmagazin", "news", "Mit Wetter und Börse"),
            p("das-erste", "13:15", "14:00", "Nachrichten am Mittag", "news"),
            p("zdf", "12:10", "13:40", "Ein Fernsehfilm mit einem recht langen Titel über zwei Zeilen", "film", "Folge 3: Der Umweg"),
            p("zdf", "13:40", "14:00", "Kurznachrichten", "news"),
            p("arte", "12:30", "13:25", "Vulkane der Welt", "docu"),
            p("arte", "13:25", "14:20", "Die Reise der Wale", "docu"),
            p("3sat", "14:00", "14:30", "Kulturmagazin", "culture"),
            p("kika", "12:55", "13:20", "Trickfilmzeit", "children"),
            p("kika", "13:20", "13:45", "Wissen für Kinder", "children"),
            p("one", "12:00", "13:30", "Ohne Genre", null),
            p("das-erste", "11:00", "12:00", "Vormittagsprogramm", null), // ended at NOW (13:00)
            p("zdf", "14:00", "14:05", "Kurz", "news"), // too short to read in the grid
        )
    }

    /** Fresh data with the programme above. */
    val WITH_PROGRAMME: suspend CacheDao.() -> Unit = {
        TestDataRule.FRESH(this)
        replaceChannels(CHANNELS, CHANNELS.map { VariantRow(it.key, it.key, it.name, 0) })
        GENRES.forEach { (lang, rows) -> replaceGenres(lang, rows) }
        val now = TestDataRule.NOW.epochSecond
        replaceDay(DayRow(day.toEpochDay(), "\"t\"", now, now), PROGRAMMES)
    }

    /** Channels but no programmes: the test card. */
    val CHANNELS_ONLY: suspend CacheDao.() -> Unit = {
        TestDataRule.FRESH(this)
        replaceChannels(CHANNELS, CHANNELS.map { VariantRow(it.key, it.key, it.name, 0) })
    }
}
