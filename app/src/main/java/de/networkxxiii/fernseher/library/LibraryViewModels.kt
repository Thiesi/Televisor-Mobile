package de.networkxxiii.fernseher.library

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.navigation.toRoute
import de.networkxxiii.fernseher.core.api.ApiClip
import de.networkxxiii.fernseher.core.api.ApiClipList
import de.networkxxiii.fernseher.core.api.ApiDownload
import de.networkxxiii.fernseher.core.api.ApiDownloadList
import de.networkxxiii.fernseher.core.data.AccountState
import de.networkxxiii.fernseher.core.data.ClipTimes
import de.networkxxiii.fernseher.core.data.Done
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Library
import de.networkxxiii.fernseher.core.data.Shelf
import de.networkxxiii.fernseher.shell.EditorRoute
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** A stored file to hand to the device once: to a player, or to the download manager. */
sealed interface Handout {
    data class Play(val url: String, val type: String) : Handout
    data class Save(val url: String, val name: String) : Handout
}

/** A refused action, and the item it was about (a download, clip or Mediathek entry; null for the page). */
data class Problem(val about: Long?, val no: Done.No)

/**
 * What the downloads and clips pages and the programme page do with the library: in the view
 * model's scope, so an action outlives a turned screen. A link becomes a [Handout] for the screen.
 */
class LibraryActions(private val scope: CoroutineScope, private val library: Library) {
    private val _problem = MutableStateFlow<Problem?>(null)
    val problem: StateFlow<Problem?> = _problem.asStateFlow()

    private val _busy = MutableStateFlow<Set<Long>>(emptySet())

    /** The items with an action under way: their buttons wait. */
    val busy: StateFlow<Set<Long>> = _busy.asStateFlow()

    private val handoutQueue = Channel<Handout>(Channel.BUFFERED)
    val handouts: Flow<Handout> = handoutQueue.receiveAsFlow()

    fun dismiss() {
        _problem.value = null
    }

    private fun <T> run(about: Long, call: suspend () -> Done<T>, then: suspend (T) -> Unit = {}) {
        if (about in _busy.value) return
        _busy.value += about
        _problem.value = null
        scope.launch {
            try {
                when (val done = call()) {
                    is Done.Ok -> then(done.value)
                    // Refused for want of the grant: no warning, the downloads and clips just go.
                    is Done.No -> if (done.code != Library.NO_DOWNLOADS) _problem.value = Problem(about, done)
                }
            } finally {
                _busy.value -= about
            }
        }
    }

    fun start(lang: String, media: Long, quality: String, event: Long?) = run(mediaKey(media), { library.start(lang, media, quality, event) })

    fun retry(lang: String, download: Long) = run(download, { library.retry(lang, download) })

    fun delete(lang: String, download: Long) = run(download, { library.delete(lang, download) })

    fun play(lang: String, download: ApiDownload) =
        run(download.id, { library.link(lang, download.id, save = false) }) { handoutQueue.send(Handout.Play(it.url, LibraryFiles.VIDEO)) }

    fun save(lang: String, download: ApiDownload) = run(download.id, { library.link(lang, download.id, save = true) }) {
        handoutQueue.send(Handout.Save(it.url, LibraryFiles.name(download.title, download.quality.uppercase(), "mp4")))
    }

    fun retryClip(lang: String, clip: Long) = run(clip, { library.retryClip(lang, clip) })

    fun deleteClip(lang: String, clip: Long) = run(clip, { library.deleteClip(lang, clip) })

    fun send(lang: String, clip: Long) = run(clip, { library.send(lang, clip) })

    fun playClip(lang: String, clip: ApiClip, position: Int) =
        run(clip.id, { library.clipLink(lang, clip.id, position, save = false) }) { handoutQueue.send(Handout.Play(it.url, clip.type())) }

    fun saveClip(lang: String, clip: ApiClip, position: Int) = run(clip.id, { library.clipLink(lang, clip.id, position, save = true) }) {
        val part = clip.files.firstOrNull { it.position == position }?.segments?.let(ClipTimes::parts).orEmpty()
        val ext = if (clip.kind == ApiClip.AUDIO) "m4a" else "mp4"
        handoutQueue.send(Handout.Save(it.url, LibraryFiles.name(clip.title, part.replace(':', '.'), ext)))
    }
}

private fun ApiClip.type() = if (kind == ApiClip.AUDIO) LibraryFiles.AUDIO else LibraryFiles.VIDEO

/**
 * The key of a Mediathek entry in [LibraryActions.busy] and [Problem.about]: negative, apart from
 * the downloads' and clips' own ids, which are keyed as they are.
 */
fun mediaKey(media: Long): Long = -media

/** The downloads and clips pages. */
class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val library = FernseherData.get(app).library
    val actions = LibraryActions(viewModelScope, library)

    // Kept across a turned screen (one list, not a new request and a blank page).
    private val downloadLists = mutableMapOf<String, StateFlow<Shelf<ApiDownloadList>>>()
    private val clipLists = mutableMapOf<String, StateFlow<Shelf<ApiClipList>>>()

    fun downloads(lang: String): StateFlow<Shelf<ApiDownloadList>> = downloadLists.getOrPut(lang) {
        library.downloads(lang).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Shelf.Loading)
    }

    fun clips(lang: String): StateFlow<Shelf<ApiClipList>> = clipLists.getOrPut(lang) {
        library.clips(lang).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Shelf.Loading)
    }

    fun reload() = library.reload()
}

/** A part in the editor, as typed: the times as text. */
data class PartRow(val start: String = "", val end: String = "")

/** Why the editor can't cut yet: the typed parts, or the server's answer. */
sealed interface EditorProblem {
    data class NotATime(val text: String) : EditorProblem
    data object NoParts : EditorProblem
    data object Incomplete : EditorProblem
    data object TooMany : EditorProblem
    data class Refused(val no: Done.No) : EditorProblem
}

/** The film in the editor: being found, gone (or not done), not reachable, or ready to play. */
sealed interface Film {
    data object Loading : Film
    data object Missing : Film

    /** The account may not (any more) use downloads and clips. */
    data object NotAllowed : Film
    data class Failed(val no: Done.No) : Film
    data class Ready(val download: ApiDownload, val url: String) : Film
}

/** The clip editor (the website's `edit.html`): the film in a player and the parts to keep. */
class EditorViewModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val library = FernseherData.get(app).library
    val id = handle.toRoute<EditorRoute>().download

    private val _film = MutableStateFlow<Film>(Film.Loading)
    val film: StateFlow<Film> = _film.asStateFlow()

    private val _canSend = MutableStateFlow(false)

    /** Whether the person may send to Catbird: the note about "Sound only" is for them. */
    val canSend: StateFlow<Boolean> = _canSend.asStateFlow()

    // The typed parts and choices outlive the process (the person may look up times in another app).
    val rows = MutableStateFlow(
        handle.get<ArrayList<String>>(ROWS)?.chunked(2)?.map { PartRow(it[0], it.getOrElse(1) { "" }) }?.ifEmpty { null } ?: listOf(PartRow()),
    )
    val joined: MutableStateFlow<Boolean> = handle.getMutableStateFlow(JOINED, false)
    val kind: MutableStateFlow<String> = handle.getMutableStateFlow(KIND, ApiClip.VIDEO)

    private val _problem = MutableStateFlow<EditorProblem?>(null)
    val problem: StateFlow<EditorProblem?> = _problem.asStateFlow()

    private val _cutting = MutableStateFlow(false)
    val cutting: StateFlow<Boolean> = _cutting.asStateFlow()

    private val cutQueue = Channel<Unit>(Channel.CONFLATED)

    /** Once per cut clip: the page goes on to the clips. */
    val cut: Flow<Unit> = cutQueue.receiveAsFlow()

    private var exo: ExoPlayer? = null

    /** The player, kept while the editor is open (it survives a turned screen with its position). */
    val player: Player?
        get() = exo

    private var loading: Job? = null

    // The language the film was last asked in, to ask again when the grant comes back.
    private var lang: String? = null

    init {
        // The grant taken away while the editor is open: the film stops and goes; back again, it loads.
        viewModelScope.launch {
            library.allowed.collect { allowed ->
                if (!allowed && FernseherData.get(app).account.state.value is AccountState.SignedIn) notAllowed()
                else if (allowed && _film.value is Film.NotAllowed) {
                    _film.value = Film.Loading
                    lang?.let(::load)
                }
            }
        }
    }

    // The sign-in the player's link was given in.
    private var linkGeneration = 0

    private fun notAllowed() {
        loading?.cancel()
        exo?.stop()
        _film.value = Film.NotAllowed
    }

    // A stored file's link refused (403) under the player: without the grant (the only refusal there
    // while the device is signed in); the account is read again to be sure.
    private val refusals = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            val cause = error.cause
            if (cause is HttpDataSource.InvalidResponseCodeException && cause.responseCode == 403) library.fileRefused(linkGeneration)
        }
    }

    /** Finds the film and its link, once: again only after a failure (another language changes nothing here). */
    fun load(lang: String) {
        this.lang = lang
        if (_film.value is Film.Ready || _film.value is Film.Missing || _film.value is Film.NotAllowed || loading?.isActive == true) return
        _film.value = Film.Loading
        loading = viewModelScope.launch {
            val generation = library.generation
            val shelf = library.downloads(lang).first { it !is Shelf.Loading }
            val download = (shelf as? Shelf.Ready)?.value?.downloads?.firstOrNull { it.id == id }
            if (shelf is Shelf.NotAllowed) {
                _film.value = Film.NotAllowed
                return@launch
            }
            if (shelf is Shelf.Failed) {
                _film.value = Film.Failed(Done.No(shelf.offline, shelf.message, null))
                return@launch
            }
            if (download == null || download.status != ApiDownload.DONE) {
                _film.value = Film.Missing
                return@launch
            }
            _film.value = when (val link = library.link(lang, id, save = false)) {
                is Done.Ok -> {
                    val player = exo ?: ExoPlayer.Builder(getApplication()).build().also { exo = it; it.addListener(refusals) }
                    linkGeneration = generation
                    player.setMediaItem(MediaItem.fromUri(link.value.url))
                    player.prepare()
                    Film.Ready(download, link.value.url)
                }
                is Done.No -> if (link.code == Library.NO_DOWNLOADS) Film.NotAllowed
                else if (link.code == "not_downloaded" || link.code == "not_found" || link.code == "file_gone") Film.Missing else Film.Failed(link)
            }
            (library.clips(lang).first { it !is Shelf.Loading } as? Shelf.Ready)?.let { _canSend.value = it.value.canSend }
        }
    }

    private fun keep(list: List<PartRow>) {
        rows.value = list
        handle[ROWS] = ArrayList(list.flatMap { listOf(it.start, it.end) })
    }

    fun setRow(index: Int, row: PartRow) {
        keep(rows.value.toMutableList().also { if (index in it.indices) it[index] = row })
    }

    fun addRow() {
        if (rows.value.size < Library.MAX_PARTS) keep(rows.value + PartRow())
    }

    fun removeRow(index: Int) {
        keep(rows.value.filterIndexed { i, _ -> i != index }.ifEmpty { listOf(PartRow()) })
    }

    fun cut(lang: String) {
        if (_cutting.value) return
        val parts = try {
            parse(rows.value)
        } catch (e: ClipTimes.NotATime) {
            _problem.value = EditorProblem.NotATime(e.text)
            return
        } catch (_: IncompletePart) {
            _problem.value = EditorProblem.Incomplete
            return
        }
        when {
            parts.isEmpty() -> _problem.value = EditorProblem.NoParts
            parts.size > Library.MAX_PARTS -> _problem.value = EditorProblem.TooMany
            else -> {
                _problem.value = null
                _cutting.value = true
                viewModelScope.launch {
                    try {
                        when (val done = library.cut(lang, id, parts, joined.value, kind.value)) {
                            is Done.Ok -> cutQueue.send(Unit)
                            is Done.No -> if (done.code == Library.NO_DOWNLOADS) notAllowed() else _problem.value = EditorProblem.Refused(done)
                        }
                    } finally {
                        _cutting.value = false
                    }
                }
            }
        }
    }

    override fun onCleared() {
        exo?.release()
        exo = null
    }

    private class IncompletePart : Exception()

    private companion object {
        const val ROWS = "rows"
        const val JOINED = "joined"
        const val KIND = "kind"
    }

    /** The website's form rows: empty rows don't count, a row with one time is incomplete; sorted by start. */
    private fun parse(rows: List<PartRow>): List<Pair<Double, Double>> = rows.mapNotNull { row ->
        val start = ClipTimes.parse(row.start)
        val end = ClipTimes.parse(row.end)
        when {
            start == null && end == null -> null
            start == null || end == null -> throw IncompletePart()
            else -> start to end
        }
    }.sortedBy { it.first }
}
