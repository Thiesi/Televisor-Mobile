package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiException
import de.networkxxiii.fernseher.core.api.FernseherApi
import de.networkxxiii.fernseher.core.api.Fetched
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException

/** A broadcast day being shown: from the cache, or for an archive day fetched when asked for. */
sealed interface DayLoad {
    data object Loading : DayLoad
    data class Ready(val programmes: List<Programme>) : DayLoad
    data class Failed(val error: SyncError) : DayLoad
}

/** What an archive search found ([Search] applies the person's filters on the device). */
data class ArchiveHits(val programmes: List<Programme>, val more: Boolean)

/**
 * The archive: days before the synced range (back to the index's `archive_first`) and searches in the
 * past. Neither is stored; the last few days fetched are kept in memory, so going back and forth costs
 * no requests.
 */
class Archive(private val api: FernseherApi) {
    private val lock = Mutex()
    private val days = object : LinkedHashMap<LocalDate, List<Programme>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LocalDate, List<Programme>>?) = size > KEEP
    }

    suspend fun day(day: LocalDate): DayLoad {
        lock.withLock { days[day] }?.let { return DayLoad.Ready(it) }
        return when (val r = call { api.day(day) }) {
            is Result.Ok -> {
                val body = (r.value as? Fetched.Fresh)?.body ?: return DayLoad.Failed(SyncError.Server)
                val list = body.events.map { row(it).toProgramme() }
                lock.withLock { days[day] = list }
                DayLoad.Ready(list)
            }
            is Result.Err -> DayLoad.Failed(r.error)
        }
    }

    /** Programmes in the archive whose title or episode title has every word of [query], newest first. */
    suspend fun search(query: String, genres: Set<String>): kotlin.Result<ArchiveHits> =
        when (val r = call { api.search(query, genres.sorted(), past = true) }) {
            is Result.Ok -> kotlin.Result.success(ArchiveHits(r.value.events.map { row(it).toProgramme() }, r.value.more))
            is Result.Err -> kotlin.Result.failure(ArchiveError(r.error))
        }

    class ArchiveError(val error: SyncError) : Exception(error.name)

    private sealed interface Result<out T> {
        data class Ok<T>(val value: T) : Result<T>
        data class Err(val error: SyncError) : Result<Nothing>
    }

    private suspend fun <T> call(block: suspend () -> T): Result<T> = try {
        Result.Ok(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        Result.Err(if (e.status == 429) SyncError.RateLimited else SyncError.Server)
    } catch (_: IOException) {
        Result.Err(SyncError.Offline)
    } catch (_: SerializationException) {
        Result.Err(SyncError.Server)
    }

    private companion object {
        const val KEEP = 7
    }
}
