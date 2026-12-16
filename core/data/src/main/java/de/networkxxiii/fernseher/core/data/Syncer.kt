package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiChannelList
import de.networkxxiii.fernseher.core.api.ApiDay
import de.networkxxiii.fernseher.core.api.ApiEvent
import de.networkxxiii.fernseher.core.api.ApiException
import de.networkxxiii.fernseher.core.api.ApiGenreList
import de.networkxxiii.fernseher.core.api.FernseherApi
import de.networkxxiii.fernseher.core.api.Fetched
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

sealed interface SyncOutcome {
    /** Every listed day was checked; [fresh] of them had changed. */
    data class Done(val fresh: Int, val unchanged: Int) : SyncOutcome

    /** Stopped early; the days synced before the failure are kept. */
    data class Failed(val error: SyncError, val fresh: Int) : SyncOutcome

    /** Another sync was running; it has finished now. */
    data object Joined : SyncOutcome
}

/**
 * Syncs whole broadcast days (all channels) from the API into the cache, as the plan describes: the days
 * the index lists, nearest first, each with its ETag, so an unchanged day costs a 304. Requests are spaced
 * by [spacing] to stay far below the API's per-IP rate limit. Only one sync runs at a time.
 */
class Syncer(
    private val api: FernseherApi,
    private val db: CacheDatabase,
    private val clock: Clock = Clock.systemUTC(),
    private val spacing: Duration = Duration.ofMillis(250),
    /** Parsing a day (up to 600 KB of JSON) and storing it must never run on the main thread. */
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val dao = db.cache()
    private val mutex = Mutex()
    private val _running = MutableStateFlow(false)
    private val _lastError = MutableStateFlow<SyncError?>(null)

    val running: StateFlow<Boolean> = _running.asStateFlow()

    /** The error of the last sync, or null if it succeeded (or none ran yet in this process). */
    val lastError: StateFlow<SyncError?> = _lastError.asStateFlow()

    /** Syncs unless the last complete sync is younger than [maxAge]. */
    suspend fun syncIfDue(maxAge: Duration): SyncOutcome? {
        val last = dao.sync()?.lastSync?.let(Instant::ofEpochSecond)
        if (last != null && Duration.between(last, clock.instant()) < maxAge) return null
        return sync()
    }

    suspend fun sync(): SyncOutcome {
        if (!mutex.tryLock()) {
            running.first { !it }
            return SyncOutcome.Joined
        }
        _running.value = true
        try {
            val outcome = withContext(dispatcher) { run() }
            _lastError.value = (outcome as? SyncOutcome.Failed)?.error
            return outcome
        } finally {
            _running.value = false
            mutex.unlock()
        }
    }

    private suspend fun run(): SyncOutcome {
        var fresh = 0
        return try {
            val before = dao.sync() ?: SyncRow()
            val complete = before.lastSync != null

            // The index: which days to sync. Unchanged since the last complete sync means the same days.
            val index = api.info(before.infoEtag.takeIf { complete })
            pause()
            val info = (index as? Fetched.Fresh)?.body
            val days = info?.days ?: before.days.split(',').filter { it.isNotEmpty() }.map(LocalDate::parse)

            // The channels and genres are small and everything else rests on them: always read in
            // full, never confirmed as "unchanged". A device once kept a short channel list for good
            // that way, and every line-up it saved then left those channels out of the account.
            val channels = api.channels()
            if (channels is Fetched.Fresh) storeChannels(channels.body)
            pause()
            val genres = LANGUAGES.associateWith { lang ->
                api.genres(lang).also {
                    if (it is Fetched.Fresh) storeGenres(lang, it.body)
                    pause()
                }
            }

            // Which days the index has, and how far the archive reaches, are kept at once: a sync cut
            // off halfway (the first one takes a while) still leaves the days it stored reachable. The
            // ETags and the time of the sync wait for a complete run, so nothing claims freshness.
            if (info != null) {
                dao.putSync(before.copy(days = days.joinToString(","), archiveFirst = info.archiveFirst?.toEpochDay() ?: before.archiveFirst))
            }

            val known = dao.days().associateBy { it.day }
            for (day in nearestFirst(days)) {
                val epochDay = day.toEpochDay()
                when (val fetched = api.day(day, known[epochDay]?.etag)) {
                    is Fetched.Fresh -> {
                        storeDay(fetched.body, fetched.etag)
                        fresh++
                    }
                    Fetched.NotModified -> dao.touchDay(epochDay, now())
                }
                pause()
            }
            if (days.isNotEmpty()) {
                val first = days.min()
                val last = days.max()
                dao.pruneProgrammes(BroadcastDay.start(first).epochSecond, last.toEpochDay())
                dao.pruneDays(first.toEpochDay(), last.toEpochDay())
            }

            dao.putSync(
                SyncRow(
                    infoEtag = (index as? Fetched.Fresh)?.etag ?: before.infoEtag,
                    channelsEtag = (channels as? Fetched.Fresh)?.etag ?: before.channelsEtag,
                    genresEtagDe = (genres["de"] as? Fetched.Fresh)?.etag ?: before.genresEtagDe,
                    genresEtagEn = (genres["en"] as? Fetched.Fresh)?.etag ?: before.genresEtagEn,
                    epgUpdated = info?.epgUpdated?.epochSecond ?: before.epgUpdated,
                    archiveFirst = info?.archiveFirst?.toEpochDay() ?: before.archiveFirst,
                    days = days.joinToString(","),
                    lastSync = now(),
                ),
            )
            SyncOutcome.Done(fresh, days.size - fresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            SyncOutcome.Failed(if (e.status == 429) SyncError.RateLimited else SyncError.Server, fresh)
        } catch (e: IOException) {
            SyncOutcome.Failed(SyncError.Offline, fresh)
        } catch (e: SerializationException) {
            SyncOutcome.Failed(SyncError.Server, fresh)
        }
    }

    /** Today, tomorrow and yesterday first (what Now and the guide open on), then the rest in order. */
    private fun nearestFirst(days: List<LocalDate>): List<LocalDate> {
        val today = BroadcastDay.of(clock.instant())
        fun rank(d: LocalDate) = when (d) {
            today -> 0
            today.plusDays(1) -> 1
            today.minusDays(1) -> 2
            else -> 3
        }
        return days.sortedWith(compareBy<LocalDate>({ rank(it) }, { it }))
    }

    private suspend fun storeChannels(list: ApiChannelList) {
        dao.replaceChannels(
            list.channels.map { ChannelRow(it.key, it.number, it.name) },
            list.channels.flatMap { c ->
                c.variants.mapIndexed { i, v -> VariantRow(v.slug, c.key, v.name, i) }
            },
        )
    }

    private suspend fun storeGenres(lang: String, list: ApiGenreList) {
        dao.replaceGenres(lang, list.genres.mapIndexed { i, g -> GenreRow(lang, g.code, g.label, g.colour, g.filter, i) })
    }

    private suspend fun storeDay(day: ApiDay, etag: String?) {
        val at = now()
        dao.replaceDay(DayRow(day.date.toEpochDay(), etag, fetched = at, checked = at), day.events.map(::row))
    }

    private fun now(): Long = clock.instant().epochSecond

    private suspend fun pause() = delay(spacing.toMillis())

    companion object {
        /** The app's languages; genre labels are kept for both, so switching language needs no sync. */
        val LANGUAGES = listOf("de", "en")
    }
}

internal fun row(e: ApiEvent) = ProgrammeRow(
    id = e.id,
    day = BroadcastDay.of(e.start).toEpochDay(),
    channel = e.channel,
    start = e.start.epochSecond,
    end = e.end.epochSecond,
    title = e.title,
    subtitle = e.subtitle,
    description = e.description,
    genre = e.genre,
    flags = e.flags.joinToString(","),
    minAge = e.minAge,
    mediathek = e.mediathek,
    group = e.group,
)

internal fun ProgrammeRow.toProgramme() = Programme(
    id = id,
    channel = channel,
    start = Instant.ofEpochSecond(start),
    end = Instant.ofEpochSecond(end),
    title = title,
    subtitle = subtitle,
    description = description,
    genre = genre,
    flags = flags.split(',').filter { it.isNotEmpty() }.toSet(),
    minAge = minAge,
    mediathek = mediathek,
    group = group,
)
