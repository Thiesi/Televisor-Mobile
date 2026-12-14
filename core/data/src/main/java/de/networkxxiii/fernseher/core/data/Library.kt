package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiClip
import de.networkxxiii.fernseher.core.api.ApiClipIn
import de.networkxxiii.fernseher.core.api.ApiClipList
import de.networkxxiii.fernseher.core.api.ApiDownload
import de.networkxxiii.fernseher.core.api.ApiDownloadIn
import de.networkxxiii.fernseher.core.api.ApiDownloadList
import de.networkxxiii.fernseher.core.api.ApiFileLink
import de.networkxxiii.fernseher.core.api.Fetched
import de.networkxxiii.fernseher.core.api.FernseherApi
import java.time.Duration
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Downloads to Televisor and clips (M8.5), the person's own, as on the website's pages: the lists
 * (polled every few seconds while something is being downloaded, cut or sent, as the pages refresh
 * themselves) and what can be done with them. Signed out there is nothing, and so without the grant
 * for downloads ([allowed], the account's `downloads`): the lists are [Shelf.NotAllowed] and nothing is
 * asked. When the server refuses for want of it (taken away meanwhile), [refused] is told.
 */
class Library(
    private val api: FernseherApi,
    private val account: Account,
    /** The account's grant for downloads and clips, as last read. */
    val allowed: StateFlow<Boolean>,
    refused: () -> Unit,
    private val every: Duration = POLL,
) {
    private val shelves = Shelves(account, every, Grant(allowed, NO_DOWNLOADS, refused))

    /** The sign-in under way (a count): a player notes it with the link it was given. */
    val generation: Int get() = shelves.generation

    /** A stored file's link, given in sign-in [generation], was refused (403) where only the status is seen: in a player. */
    fun fileRefused(generation: Int) = shelves.refusedNow(generation)

    /** The person's downloads, of the Mediathek entries [media] only if given (the programme page). */
    fun downloads(lang: String, media: List<Long>? = null): Flow<Shelf<ApiDownloadList>> =
        shelf("downloads|$lang|${media?.joinToString(",")}", { token, etag -> api.downloads(token, lang, media, etag) }) { list ->
            list.downloads.any { it.active }
        }

    /** The person's clips, and whether they may send to Catbird. */
    fun clips(lang: String): Flow<Shelf<ApiClipList>> =
        shelf("clips|$lang", { token, etag -> api.clips(token, lang, etag) }) { list -> list.clips.any { it.active } }

    /** Loads the lists on screen again now (the pages' "Retry"). */
    fun reload() = shelves.reload()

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

    private fun <T : Any> shelf(key: String, load: suspend (token: String, etag: String?) -> Fetched<T>, busy: (T) -> Boolean) =
        shelves.shelf(key, load, busy)

    private suspend fun <T> act(change: Boolean = true, call: suspend (token: String) -> T): Done<T> = shelves.act(change, call)

    companion object {
        /** How often the lists look again while something is under way. */
        val POLL: Duration = Duration.ofSeconds(10)

        /** How soon a list that couldn't be loaded tries again. */
        val RETRY: Duration = Shelves.RETRY

        /** The server's code for "this account has no grant for downloads" (403). */
        const val NO_DOWNLOADS = "no_downloads"

        /** At most this many parts per clip, as the server takes them. */
        const val MAX_PARTS = 20
    }
}
