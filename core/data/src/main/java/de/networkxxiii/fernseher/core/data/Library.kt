package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiClip
import de.networkxxiii.fernseher.core.api.ApiClipIn
import de.networkxxiii.fernseher.core.api.ApiClipList
import de.networkxxiii.fernseher.core.api.ApiDownload
import de.networkxxiii.fernseher.core.api.ApiDownloadIn
import de.networkxxiii.fernseher.core.api.ApiDownloadList
import de.networkxxiii.fernseher.core.api.ApiException
import de.networkxxiii.fernseher.core.api.ApiFileLink
import de.networkxxiii.fernseher.core.api.Fetched
import de.networkxxiii.fernseher.core.api.FernseherApi
import java.io.IOException
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException

/** A list from the person's library as a screen shows it. */
sealed interface Shelf<out T> {
    data object SignedOut : Shelf<Nothing>
    data object Loading : Shelf<Nothing>
    data class Ready<T>(val value: T) : Shelf<T>

    /** Not loaded: [offline] without a connection, else the server's [message]; [last] what was shown before. */
    data class Failed<T>(val offline: Boolean, val message: String?, val last: T?) : Shelf<T>
}

/** What an action came to: done with its answer, or not, with the server's sentence (in the asked language) and code. */
sealed interface Done<out T> {
    data class Ok<T>(val value: T) : Done<T>
    data class No(val offline: Boolean, val message: String?, val code: String?) : Done<Nothing>
}

/**
 * Downloads to Televisor and clips (M8.5), the person's own, as on the website's pages: the lists
 * (polled every few seconds while something is being downloaded, cut or sent, as the pages refresh
 * themselves) and what can be done with them. Signed out there is nothing.
 */
class Library(
    private val api: FernseherApi,
    private val account: Account,
    private val every: Duration = POLL,
) {
    // Bumped by each action (and by [reload]): the lists on screen load again at once.
    private val changes = MutableStateFlow(0)

    // The last list seen per request, with its ETag: a page opened again shows it at once (no blank
    // "loading" after coming back from a player) and asks only whether it changed. Dropped on sign-out.
    private class Seen(val value: Any, val etag: String?)
    private val seen = ConcurrentHashMap<String, Seen>()

    /** The person's downloads, of the Mediathek entries [media] only if given (the programme page). */
    fun downloads(lang: String, media: List<Long>? = null): Flow<Shelf<ApiDownloadList>> =
        shelf("downloads|$lang|${media?.joinToString(",")}", { token, etag -> api.downloads(token, lang, media, etag) }) { list ->
            list.downloads.any { it.active }
        }

    /** The person's clips, and whether they may send to Catbird. */
    fun clips(lang: String): Flow<Shelf<ApiClipList>> =
        shelf("clips|$lang", { token, etag -> api.clips(token, lang, etag) }) { list -> list.clips.any { it.active } }

    /** Loads the lists on screen again now (the pages' "Retry"). */
    fun reload() {
        changes.value++
    }

    suspend fun start(lang: String, media: Long, quality: String, event: Long?): Done<ApiDownload> =
        act { api.startDownload(it, lang, ApiDownloadIn(media, quality, event)) }

    suspend fun delete(lang: String, download: Long): Done<Unit> = act { api.deleteDownload(it, lang, download) }

    suspend fun retry(lang: String, download: Long): Done<ApiDownload> = act { api.retryDownload(it, lang, download) }

    suspend fun link(lang: String, download: Long, save: Boolean): Done<ApiFileLink> =
        act(change = false) { api.downloadLink(it, lang, download, save) }

    suspend fun cut(lang: String, download: Long, segments: List<Pair<Double, Double>>, joined: Boolean, kind: String): Done<ApiClip> =
        act { api.makeClip(it, lang, download, ApiClipIn(segments.map { (a, b) -> listOf(a, b) }, joined, kind)) }

    suspend fun deleteClip(lang: String, clip: Long): Done<Unit> = act { api.deleteClip(it, lang, clip) }

    suspend fun retryClip(lang: String, clip: Long): Done<ApiClip> = act { api.retryClip(it, lang, clip) }

    suspend fun send(lang: String, clip: Long): Done<ApiClip> = act { api.sendClip(it, lang, clip) }

    suspend fun clipLink(lang: String, clip: Long, position: Int, save: Boolean): Done<ApiFileLink> =
        act(change = false) { api.clipLink(it, lang, clip, position, save) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T : Any> shelf(key: String, load: suspend (token: String, etag: String?) -> Fetched<T>, busy: (T) -> Boolean): Flow<Shelf<T>> =
        account.state.map { it is AccountState.SignedIn }.distinctUntilChanged().flatMapLatest { signedIn ->
            if (!signedIn) {
                seen.clear()
                flowOf<Shelf<T>>(Shelf.SignedOut)
            } else flow<Shelf<T>> {
                // Per sign-in: another account's lists are never shown, even for a moment.
                val cacheKey = "${account.generation}|$key"
                @Suppress("UNCHECKED_CAST")
                var last: T? = seen[cacheKey]?.value as T?
                var etag: String? = seen[cacheKey]?.etag
                emit(last?.let { Shelf.Ready(it) } ?: Shelf.Loading)
                while (true) {
                    val bumped = changes.value
                    val generation = account.generation
                    val token = account.token() ?: return@flow emit(Shelf.SignedOut)
                    var failed = false
                    try {
                        when (val fetched = load(token, etag)) {
                            is Fetched.Fresh -> {
                                last = fetched.body
                                etag = fetched.etag
                                seen[cacheKey] = Seen(fetched.body, fetched.etag)
                                emit(Shelf.Ready(fetched.body))
                            }
                            Fetched.NotModified -> emit(last?.let { Shelf.Ready(it) } ?: Shelf.Loading)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ApiException) {
                        failed = true
                        refused(e, generation)
                        emit(Shelf.Failed(offline = false, message = e.sentence(), last = last))
                    } catch (_: IOException) {
                        failed = true
                        emit(Shelf.Failed(offline = true, message = null, last = last))
                    } catch (_: SerializationException) {
                        failed = true
                        emit(Shelf.Failed(offline = false, message = null, last = last))
                    }
                    // While something is under way, again in a few seconds; after a failure, in half a
                    // minute; otherwise after the next action.
                    val wait = when {
                        failed -> RETRY.toMillis()
                        last?.let(busy) == true -> every.toMillis()
                        else -> Long.MAX_VALUE
                    }
                    withTimeoutOrNull(wait) { changes.first { it != bumped } }
                }
            }
        }

    private suspend fun <T> act(change: Boolean = true, call: suspend (token: String) -> T): Done<T> {
        val generation = account.generation
        val token = account.token() ?: return Done.No(offline = false, message = null, code = "signed_out")
        return try {
            Done.Ok(call(token)).also { if (change) changes.value++ }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            refused(e, generation)
            // A refused action may still have changed something (a second delete): the lists look again.
            if (change) changes.value++
            Done.No(offline = false, message = e.sentence(), code = e.code)
        } catch (_: IOException) {
            Done.No(offline = true, message = null, code = null)
        } catch (_: SerializationException) {
            Done.No(offline = false, message = null, code = null)
        }
    }

    /** A refused token signs out, unless the person signed in again while the request was out. */
    private fun refused(e: ApiException, generation: Int) {
        if (e.status == 401 && account.generation == generation) account.forget()
    }

    /** The server's own sentence (from its JSON error), in the asked language; a proxy's page says nothing usable. */
    private fun ApiException.sentence(): String? = text.takeIf { code != null }

    companion object {
        /** How often the lists look again while something is under way. */
        val POLL: Duration = Duration.ofSeconds(10)

        /** How soon a list that couldn't be loaded tries again. */
        val RETRY: Duration = Duration.ofSeconds(30)

        /** At most this many parts per clip, as the server takes them. */
        const val MAX_PARTS = 20
    }
}
