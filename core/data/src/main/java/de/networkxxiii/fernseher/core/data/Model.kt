package de.networkxxiii.fernseher.core.data

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** One programme, as the API describes it. [genre] is null when it isn't reliably known. */
data class Programme(
    val id: Long,
    val channel: String,
    val start: Instant,
    val end: Instant,
    val title: String,
    val subtitle: String,
    val description: String,
    val genre: String?,
    val flags: Set<String>,
    val minAge: Int?,
    val mediathek: Boolean,
    val group: Long?,
) {
    fun isOnAir(now: Instant): Boolean = !start.isAfter(now) && end.isAfter(now)
}

data class Variant(val slug: String, val name: String)

/** An entry of the default line-up; [variants] are its regional variants, the default first. */
data class Channel(val key: String, val number: Int, val name: String, val variants: List<Variant>)

/** A genre with its label in one language; [colour] is null for the uncoloured genres. */
data class Genre(val code: String, val label: String, val colour: String?, val filter: Boolean)

enum class SyncError { Offline, RateLimited, Server }

/** What the device holds and how fresh it is. */
data class DataStatus(
    /** The last EPG grab on the server, as of the last complete sync. */
    val epgUpdated: Instant?,
    val lastSync: Instant?,
    val days: List<LocalDate>,
    val archiveFirst: LocalDate?,
    val syncing: Boolean,
    val lastError: SyncError?,
) {
    /** The website's rule: the data may be out of date when the last grab is more than 6 hours old. */
    fun isStale(now: Instant): Boolean = epgUpdated == null || Duration.between(epgUpdated, now) > STALE_AFTER

    companion object {
        val STALE_AFTER: Duration = Duration.ofHours(6)
        val EMPTY = DataStatus(null, null, emptyList(), null, syncing = false, lastError = null)
    }
}

/** Broadcast days: Berlin dates that start at 05:00, as on the website and in the API. */
object BroadcastDay {
    val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")
    private val START: LocalTime = LocalTime.of(5, 0)

    /** The broadcast day [t] falls in. Wall-clock arithmetic, like the website, so DST days agree. */
    fun of(t: Instant): LocalDate = LocalDateTime.ofInstant(t, BERLIN).minusHours(START.hour.toLong()).toLocalDate()

    fun start(day: LocalDate): Instant = LocalDateTime.of(day, START).atZone(BERLIN).toInstant()

    fun end(day: LocalDate): Instant = start(day.plusDays(1))
}
