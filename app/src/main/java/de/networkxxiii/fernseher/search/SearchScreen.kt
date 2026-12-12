package de.networkxxiii.fernseher.search

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.Archive
import de.networkxxiii.fernseher.core.data.ArchiveHits
import de.networkxxiii.fernseher.core.data.SyncError
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.Segment
import de.networkxxiii.fernseher.core.ui.SegmentedControl
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.Programme
import de.networkxxiii.fernseher.core.data.Search
import de.networkxxiii.fernseher.core.data.SearchResult
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TestCard
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.guide.Filter
import de.networkxxiii.fernseher.guide.FilterPanel
import de.networkxxiii.fernseher.guide.FilterTags
import de.networkxxiii.fernseher.guide.HiddenNote
import de.networkxxiii.fernseher.guide.ProgrammeItem
import de.networkxxiii.fernseher.guide.filterFlow
import de.networkxxiii.fernseher.guide.hairlineBelow
import de.networkxxiii.fernseher.guide.setFilter
import de.networkxxiii.fernseher.shell.StaleNotice
import de.networkxxiii.fernseher.shell.Tab
import de.networkxxiii.fernseher.shell.uiLanguage
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import de.networkxxiii.fernseher.core.api.ApiSearch
import de.networkxxiii.fernseher.core.api.ApiSearchMade
import de.networkxxiii.fernseher.core.api.ApiSearches
import de.networkxxiii.fernseher.core.data.AccountState
import de.networkxxiii.fernseher.core.data.Done
import de.networkxxiii.fernseher.core.data.KeptSearches
import de.networkxxiii.fernseher.core.data.Selection
import de.networkxxiii.fernseher.planner.say

object SearchTags {
    val SCREEN = Tab.Search.screenTag
    const val COUNT = "search_count"
    const val NO_MATCH = "search_no_match"
    const val EMPTY = "search_empty"
    const val HIDDEN = "search_hidden"
    const val MODE_ALL = "search_mode_all"
    const val MODE_PAST = "search_mode_past"
    const val ARCHIVE_NOTE = "search_archive_note"
    const val ARCHIVE_LOADING = "search_archive_loading"
    const val ARCHIVE_FAILED = "search_archive_failed"
    const val ARCHIVE_RETRY = "search_archive_retry"
    const val KEEP = "search_keep"
    const val KEEP_BUTTON = "search_keep_button"
    const val KEPT = "search_kept"
    const val KEEP_DONE = "search_keep_done"
    const val KEEP_REFUSED = "search_keep_refused"
    const val TO_KEPT = "search_to_kept"
    val FILTER = FilterTags("search")
    fun day(d: LocalDate) = "search_day_${d.toEpochDay()}"
}

/** The search's filter (kept across process death) and what it finds in the cache. */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    private val now = MutableStateFlow(data.clock.instant())

    val filter: StateFlow<Filter> = handle.filterFlow().stateIn(viewModelScope, SharingStarted.Eagerly, Filter())

    private val lineup = data.lineup

    val hidden: StateFlow<Set<String>> = data.settings.hiddenGenres

    /** Variant slug to its name (the website labels hits with the variant's own name). */
    val names: StateFlow<Map<String, String>> = lineup.map { l -> l.flatMap { it.variants }.associate { it.slug to it.name } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    private val prepared = combine(data.guide.upcoming(now.value), lineup, Search::prepare).flowOn(Dispatchers.Default)

    /** The archive instead of "from now" (the website's `span=past`). */
    val past: StateFlow<Boolean> = handle.getStateFlow(PAST, false)

    private val attempt = MutableStateFlow(0)

    /** The archive search, asked of the API a moment after the words or chosen genres change. */
    val archive: StateFlow<ArchiveSearch?> = combine(
        past,
        combine(filter, hidden) { f, h -> f.words to (f.chosen - h) }.distinctUntilChanged(),
        attempt,
        ::Triple,
    ).flatMapLatest { (p, query, _) ->
        val (words, chosen) = query
        when {
            !p -> flowOf<ArchiveSearch?>(null)
            words.isEmpty() -> flowOf<ArchiveSearch?>(ArchiveSearch.NeedsText)
            else -> flow<ArchiveSearch?> {
                emit(ArchiveSearch.Loading)
                delay(ARCHIVE_DELAY_MS)
                emit(
                    data.archive.search(words.joinToString(" "), chosen).fold(
                        { ArchiveSearch.Found(it) },
                        { ArchiveSearch.Failed((it as? Archive.ArchiveError)?.error ?: SyncError.Server) },
                    ),
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val upcoming = combine(prepared, filter, now, hidden) { s, f, t, h ->
        Search.everything(s, t, f.chosen, f.leftOut, f.words, h)
    }.flowOn(Dispatchers.Default)

    private val archived = combine(archive, lineup, filter, hidden) { a, l, f, h ->
        (a as? ArchiveSearch.Found)?.let { Search.archive(it.hits, l, f.leftOut, h) }
    }

    /** Null until the cache has been read, or while the archive is asked. */
    val result: StateFlow<SearchResult?> = past.flatMapLatest { if (it) archived else upcoming }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun showPast(on: Boolean) {
        handle[PAST] = on
    }

    fun retry() {
        attempt.value++
    }

    val signedIn: StateFlow<Boolean> = data.account.state.map { it is AccountState.SignedIn }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The kept searches as last read: whether this search is kept already. */
    val searches: StateFlow<ApiSearches?> = data.keptSearches.latest

    private val _keeping = MutableStateFlow<Keeping?>(null)

    /** "Keep this search": under way, or what it came to (for the words it was asked for). */
    val keeping: StateFlow<Keeping?> = _keeping.asStateFlow()

    /** Keeps the search as it is now (its words and genres, without hidden ones), adding new matches. */
    fun keep() {
        if (_keeping.value is Keeping.Busy) return
        val f = filter.value.withoutHidden(hidden.value)
        val query = f.text.trim()
        _keeping.value = Keeping.Busy(query)
        viewModelScope.launch {
            _keeping.value = when (val done = data.keptSearches.keep(query, f.chosen, f.leftOut - f.chosen)) {
                is Done.Ok -> Keeping.Made(query, done.value)
                is Done.No -> Keeping.Refused(query, done)
            }
        }
    }

    fun genres(lang: String): Flow<List<Genre>> = data.guide.genres(lang)

    fun filter(f: Filter) = handle.setFilter(f)

    fun follow(now: Instant) {
        this.now.value = now
    }

    private companion object {
        const val PAST = "past"

        /** Typing settles before the API is asked (it allows 120 requests a minute). */
        const val ARCHIVE_DELAY_MS = 400L
    }
}

/** "Keep this search" for the words [query]. */
sealed interface Keeping {
    val query: String
    data class Busy(override val query: String) : Keeping
    data class Made(override val query: String, val made: ApiSearchMade) : Keeping
    data class Refused(override val query: String, val no: Done.No) : Keeping
}

/** The search's "Keep this search" part (signed in or not), as the website has it above the results. */
class KeepSearch(
    val signedIn: Boolean,
    val kept: ApiSearch?,
    val keeping: Keeping?,
    val onKeep: () -> Unit,
    val onKeptSearches: () -> Unit,
)

/** Where an archive search is. */
sealed interface ArchiveSearch {
    /** The archive is searched by title or episode title only. */
    data object NeedsText : ArchiveSearch
    data object Loading : ArchiveSearch
    data class Found(val hits: ArchiveHits) : ArchiveSearch
    data class Failed(val error: SyncError) : ArchiveSearch
}

@Composable
fun SearchScreen(
    status: DataStatus?,
    now: Instant,
    onProgramme: (Long) -> Unit = {},
    onSettings: () -> Unit = {},
    onKeptSearches: () -> Unit = {},
    vm: SearchViewModel = viewModel(),
) {
    val signedIn by vm.signedIn.collectAsStateWithLifecycle()
    val searches by vm.searches.collectAsStateWithLifecycle()
    val keeping by vm.keeping.collectAsStateWithLifecycle()
    LaunchedEffect(now) { vm.follow(now) }
    val filter by vm.filter.collectAsStateWithLifecycle()
    val result by vm.result.collectAsStateWithLifecycle()
    val names by vm.names.collectAsStateWithLifecycle()
    val hidden by vm.hidden.collectAsStateWithLifecycle()
    val past by vm.past.collectAsStateWithLifecycle()
    val archive by vm.archive.collectAsStateWithLifecycle()
    val lang = uiLanguage()
    val genreFlow = remember(lang) { vm.genres(lang) }
    val genres by genreFlow.collectAsStateWithLifecycle(emptyList())
    SearchContent(filter, result, names, genres, status, now, onFilter = vm::filter, onProgramme = onProgramme, hidden = hidden, onSettings = onSettings,
        past = past, onPast = vm::showPast, archive = archive, onRetry = vm::retry,
        keep = KeepSearch(
            signedIn,
            searches?.searches?.let { KeptSearches.same(it, filter.text, filter.chosen - hidden, filter.leftOut - hidden) },
            keeping,
            vm::keep,
            onKeptSearches,
        ),
    )
}

/**
 * The website's search (its guide list "everything"): every channel from now to the end of the data,
 * by day, with the text and genre filters.
 */
@Composable
fun SearchContent(
    filter: Filter,
    result: SearchResult?,
    names: Map<String, String>,
    genres: List<Genre>,
    status: DataStatus?,
    now: Instant,
    onFilter: (Filter) -> Unit,
    onProgramme: (Long) -> Unit = {},
    hidden: Set<String> = emptySet(),
    onSettings: () -> Unit = {},
    past: Boolean = false,
    onPast: (Boolean) -> Unit = {},
    archive: ArchiveSearch? = null,
    onRetry: () -> Unit = {},
    keep: KeepSearch? = null,
) {
    val lang = uiLanguage()
    val shownFilter = filter.withoutHidden(hidden)
    val today = BroadcastDay.of(now)
    val byCode = remember(genres) { genres.associateBy { it.code } }
    val byDay = remember(result) { result?.programmes.orEmpty().groupBy { BroadcastDay.of(it.start) } }
    val last = status?.days?.lastOrNull()

    LazyColumn(
        Modifier
            .fillMaxSize()
            .testTag(SearchTags.SCREEN),
    ) {
        item(key = "head") {
            Column(
                Modifier.padding(start = Spacing.L, end = Spacing.L, top = Spacing.Xl, bottom = Spacing.M),
                verticalArrangement = Arrangement.spacedBy(Spacing.S),
            ) {
                val first = status?.archiveFirst
                Text(
                    if (past) {
                        stringResource(R.string.search_past) + if (first != null) " · " + stringResource(R.string.search_since, Formats.day(first, lang, today)) else ""
                    } else {
                        stringResource(R.string.search_from_now) + if (last != null) " – " + Formats.day(last, lang, today) else ""
                    }.uppercaseForUi(),
                    style = MonoSmall,
                    color = StationColors.TextMuted,
                )
                Text(
                    stringResource(R.string.tab_search).uppercaseForUi(),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
                )
                SegmentedControl(
                    listOf(
                        Segment(stringResource(R.string.search_all), { onPast(false) }, selected = !past, tag = SearchTags.MODE_ALL),
                        Segment(stringResource(R.string.search_past), { onPast(true) }, selected = past, tag = SearchTags.MODE_PAST),
                    ),
                    choice = true,
                )
                StaleNotice(status, now)
                FilterPanel(shownFilter, genres.filter { it.filter && it.code !in hidden }, onFilter, SearchTags.FILTER)
                if (result != null) HiddenNote(result.hidden, hidden, genres, onSettings, Modifier.testTag(SearchTags.HIDDEN))
                if (past) ArchiveSearchState(archive, first, lang, today, onRetry)
                if (!past && keep != null && shownFilter.words.isNotEmpty()) KeepSearchPart(keep, filter.text.trim())
                if (result != null && result.matching > 0) {
                    val shown = result.programmes.size
                    val moreNote = if (past) R.plurals.search_more_past else R.plurals.search_more
                    Text(
                        pluralStringResource(R.plurals.search_count, shown, shown) +
                            if (result.more) " · " + pluralStringResource(moreNote, Search.CAP, Search.CAP) else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = StationColors.TextMuted,
                        modifier = Modifier.testTag(SearchTags.COUNT),
                    )
                }
            }
        }
        when {
            result == null -> Unit
            result.matching > 0 -> byDay.forEach { (day, programmes) ->
                item(key = "d-${day.toEpochDay()}") { DayHeading(day, lang, today) }
                items(programmes, key = Programme::id) { p ->
                    ProgrammeItem(p, byCode[p.genre], now, channel = names[p.channel] ?: p.channel) { onProgramme(p.id) }
                }
            }
            shownFilter.active -> item(key = "no-match") {
                Column(
                    Modifier
                        .padding(horizontal = Spacing.L, vertical = Spacing.M)
                        .testTag(SearchTags.NO_MATCH),
                    verticalArrangement = Arrangement.spacedBy(Spacing.S),
                ) {
                    Text(stringResource(R.string.search_none), style = MaterialTheme.typography.bodyLarge)
                    StationButton(stringResource(R.string.filter_show_all), onClick = { onFilter(Filter()) }, kind = ButtonKind.Secondary)
                }
            }
            result.hidden > 0 -> Unit // everything is of hidden genres: the note says so
            !past && status?.syncing != true -> item(key = "empty") {
                TestCard(
                    stringResource(R.string.now_nothing),
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.L)
                        .testTag(SearchTags.EMPTY),
                )
            }
        }
    }
}

/**
 * The website's `.keep-search` (`web.autopick`): kept already ("✓ Kept search: …"), "Keep this search"
 * with what it would do, or, signed out, that it could be kept. After keeping, what the first check did.
 */
@Composable
private fun KeepSearchPart(keep: KeepSearch, query: String) {
    Column(Modifier.testTag(SearchTags.KEEP), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
        val result = keep.keeping?.takeIf { it.query == query }
        when {
            !keep.signedIn -> Text(stringResource(R.string.kept_keep_signed_out), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
            keep.kept != null -> {
                Text(
                    "✓ " + stringResource(if (keep.kept.mode == ApiSearch.SUGGEST) R.string.kept_is_kept_suggest else R.string.kept_is_kept_add),
                    style = MaterialTheme.typography.bodySmall,
                    color = StationColors.Text,
                    modifier = Modifier.testTag(SearchTags.KEPT),
                )
                StationButton(stringResource(R.string.kept_title) + " ▸", keep.onKeptSearches, Modifier.testTag(SearchTags.TO_KEPT), kind = ButtonKind.Ghost)
            }
            result !is Keeping.Made -> {
                StationButton(
                    stringResource(R.string.kept_keep), keep.onKeep, Modifier.testTag(SearchTags.KEEP_BUTTON),
                    kind = ButtonKind.Secondary, enabled = result !is Keeping.Busy,
                )
                Text(stringResource(R.string.kept_keep_note), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
            }
        }
        when (result) {
            is Keeping.Made -> if (!result.made.existing) {
                val made = result.made
                Notice(
                    stringResource(R.string.kept_made, made.added.toString(), made.offered.toString()) +
                        if (made.full > 0) " " + stringResource(R.string.kept_made_full, Selection.MAX.toString(), made.full.toString()) else "",
                    Modifier.fillMaxWidth().testTag(SearchTags.KEEP_DONE),
                )
            }
            is Keeping.Refused -> Notice(result.no.say(), Modifier.fillMaxWidth().testTag(SearchTags.KEEP_REFUSED), warning = true)
            else -> Unit
        }
    }
}

/** The archive's note before a search, the search under way, or why it failed (with a retry). */
@Composable
private fun ArchiveSearchState(archive: ArchiveSearch?, first: LocalDate?, lang: String, today: LocalDate, onRetry: () -> Unit) {
    when (archive) {
        ArchiveSearch.NeedsText -> Text(
            stringResource(R.string.search_archive_note, first?.let { Formats.day(it, lang, today) } ?: "–"),
            style = MaterialTheme.typography.bodyMedium,
            color = StationColors.TextMuted,
            modifier = Modifier.testTag(SearchTags.ARCHIVE_NOTE),
        )
        ArchiveSearch.Loading -> Text(
            stringResource(R.string.search_archive_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = StationColors.TextMuted,
            modifier = Modifier.testTag(SearchTags.ARCHIVE_LOADING),
        )
        is ArchiveSearch.Failed -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.S), modifier = Modifier.testTag(SearchTags.ARCHIVE_FAILED)) {
            val text = when (archive.error) {
                SyncError.Offline -> R.string.search_archive_offline
                SyncError.RateLimited -> R.string.archive_busy
                SyncError.Server -> R.string.search_archive_failed
            }
            Notice(stringResource(text), Modifier.fillMaxWidth(), warning = archive.error != SyncError.Offline)
            StationButton(stringResource(R.string.programme_retry), onRetry, Modifier.testTag(SearchTags.ARCHIVE_RETRY), kind = ButtonKind.Secondary)
        }
        else -> Unit
    }
}

/** A broadcast day's heading in the list (the website's `.day-head`). */
@Composable
private fun DayHeading(day: LocalDate, lang: String, today: LocalDate) {
    Text(
        Formats.day(day, lang, today).uppercaseForUi(),
        style = MaterialTheme.typography.titleMedium,
        color = StationColors.Text,
        modifier = Modifier
            .fillMaxWidth()
            .hairlineBelow()
            .semantics { heading() }
            .testTag(SearchTags.day(day))
            .padding(start = Spacing.L, end = Spacing.L, top = Spacing.Xl, bottom = Spacing.S),
    )
}
