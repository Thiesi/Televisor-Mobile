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
    // Bumped by each action: the lists on screen load again at once.
    private val changes = MutableStateFlow(0)

    /** The person's downloads, of the Mediathek entries [media] only if given (the programme page). */
    fun downloads(lang: String, media: List<Long>? = null): Flow<Shelf<ApiDownloadList>> =
        shelf({ token, etag -> api.downloads(token, lang, media, etag) }) { list -> list.downloads.any { it.active } }

    /** The person's clips, and whether they may send to Catbird. */
    fun clips(lang: String): Flow<Shelf<ApiClipList>> =
        shelf({ token, etag -> api.clips(token, lang, etag) }) { list -> list.clips.any { it.active } }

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
    private fun <T> shelf(load: suspend (token: String, etag: String?) -> Fetched<T>, busy: (T) -> Boolean): Flow<Shelf<T>> =
        account.state.map { it is AccountState.SignedIn }.distinctUntilChanged().flatMapLatest { signedIn ->
            if (!signedIn) flowOf<Shelf<T>>(Shelf.SignedOut) else flow<Shelf<T>> {
                emit(Shelf.Loading)
                var last: T? = null
                var etag: String? = null
                while (true) {
                    val seen = changes.value
                    val token = account.token() ?: return@flow emit(Shelf.SignedOut)
                    try {
                        when (val fetched = load(token, etag)) {
                            is Fetched.Fresh -> {
                                last = fetched.body
                                etag = fetched.etag
                                emit(Shelf.Ready(fetched.body))
                            }
                            Fetched.NotModified -> last?.let { emit(Shelf.Ready(it)) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: ApiException) {
                        if (e.status == 401) account.forget()
                        emit(Shelf.Failed(offline = false, message = e.text, last = last))
                    } catch (_: IOException) {
                        emit(Shelf.Failed(offline = true, message = null, last = last))
                    } catch (_: SerializationException) {
                        emit(Shelf.Failed(offline = false, message = null, last = last))
                    }
                    // While something is under way, again in a few seconds; otherwise after the next action.
                    val wait = if (last?.let(busy) == true) every.toMillis() else Long.MAX_VALUE
                    withTimeoutOrNull(wait) { changes.first { it != seen } }
                }
            }
        }

    private suspend fun <T> act(change: Boolean = true, call: suspend (token: String) -> T): Done<T> {
        val token = account.token() ?: return Done.No(offline = false, message = null, code = "signed_out")
        return try {
            Done.Ok(call(token)).also { if (change) changes.value++ }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            if (e.status == 401) account.forget()
            // A refused action may still have changed something (a second delete): the lists look again.
            if (change) changes.value++
            Done.No(offline = false, message = e.text, code = e.code)
        } catch (_: IOException) {
            Done.No(offline = true, message = null, code = null)
        } catch (_: SerializationException) {
            Done.No(offline = false, message = null, code = null)
        }
    }

    companion object {
        /** How often the lists look again while something is under way. */
        val POLL: Duration = Duration.ofSeconds(10)

        /** At most this many parts per clip, as the server takes them. */
        const val MAX_PARTS = 20
    }
}
