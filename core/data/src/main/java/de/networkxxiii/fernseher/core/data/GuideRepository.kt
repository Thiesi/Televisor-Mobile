package de.networkxxiii.fernseher.core.data

import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/** What the screens read: everything comes from the cache, so it works offline after one sync. */
class GuideRepository(db: CacheDatabase, private val syncer: Syncer, private val archive: Archive) {
    private val dao = db.cache()

    val status: Flow<DataStatus> = combine(dao.observeSync(), syncer.running, syncer.lastError) { row, running, error ->
        DataStatus(
            epgUpdated = row?.epgUpdated?.let(Instant::ofEpochSecond),
            lastSync = row?.lastSync?.let(Instant::ofEpochSecond),
            days = row?.days.orEmpty().split(',').filter { it.isNotEmpty() }.map(LocalDate::parse),
            archiveFirst = row?.archiveFirst?.let(LocalDate::ofEpochDay),
            syncing = running,
            lastError = error,
        )
    }

    val channels: Flow<List<Channel>> = combine(dao.observeChannels(), dao.observeVariants()) { channels, variants ->
        val byChannel = variants.groupBy { it.channelKey }
        channels.map { c ->
            Channel(c.key, c.number, c.name, byChannel[c.key].orEmpty().map { Variant(it.slug, it.name) })
        }
    }

    fun genres(lang: String): Flow<List<Genre>> =
        dao.observeGenres(lang).map { rows -> rows.map { Genre(it.code, it.label, it.colour, it.filter) } }

    /** Programmes overlapping [from, to), by channel and start. */
    fun programmes(from: Instant, to: Instant): Flow<List<Programme>> =
        dao.observeProgrammes(from.epochSecond, to.epochSecond).map { rows -> rows.map { it.toProgramme() } }

    /**
     * A broadcast day's programmes: from the cache from the first synced day on, fetched from the
     * archive (and not stored) for an earlier one. Collect it again to retry a failed fetch.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun day(day: LocalDate): Flow<DayLoad> =
        status.map { it.days.firstOrNull() }.distinctUntilChanged().flatMapLatest { first ->
            if (first != null && day < first) {
                flow<DayLoad> {
                    emit(DayLoad.Loading)
                    emit(archive.day(day))
                }
            } else {
                programmes(BroadcastDay.start(day), BroadcastDay.end(day)).map<List<Programme>, DayLoad> { DayLoad.Ready(it) }
            }
        }

    /** Programmes still running at [from] or later, by start; their descriptions are left empty. */
    fun upcoming(from: Instant): Flow<List<Programme>> =
        dao.observeProgrammesFrom(from.epochSecond).map { rows -> rows.map { it.toProgramme() } }

    suspend fun programme(id: Long): Programme? = dao.programme(id)?.toProgramme()

    /** Pull to refresh: a sync now, whatever the age of the data. */
    suspend fun refresh(): SyncOutcome = syncer.sync()
}
