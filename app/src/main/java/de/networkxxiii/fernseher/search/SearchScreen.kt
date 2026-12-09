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

object SearchTags {
    val SCREEN = Tab.Search.screenTag
    const val COUNT = "search_count"
    const val NO_MATCH = "search_no_match"
    const val EMPTY = "search_empty"
    const val HIDDEN = "search_hidden"
    val FILTER = FilterTags("search")
    fun day(d: LocalDate) = "search_day_${d.toEpochDay()}"
}

/** The search's filter (kept across process death) and what it finds in the cache. */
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

    /** Null until the cache has been read. */
    val result: StateFlow<SearchResult?> = combine(prepared, filter, now, hidden) { s, f, t, h ->
        Search.everything(s, t, f.chosen, f.leftOut, f.words, h)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun genres(lang: String): Flow<List<Genre>> = data.guide.genres(lang)

    fun filter(f: Filter) = handle.setFilter(f)

    fun follow(now: Instant) {
        this.now.value = now
    }
}

@Composable
fun SearchScreen(
    status: DataStatus?,
    now: Instant,
    onProgramme: (Long) -> Unit = {},
    onSettings: () -> Unit = {},
    vm: SearchViewModel = viewModel(),
) {
    LaunchedEffect(now) { vm.follow(now) }
    val filter by vm.filter.collectAsStateWithLifecycle()
    val result by vm.result.collectAsStateWithLifecycle()
    val names by vm.names.collectAsStateWithLifecycle()
    val hidden by vm.hidden.collectAsStateWithLifecycle()
    val lang = uiLanguage()
    val genreFlow = remember(lang) { vm.genres(lang) }
    val genres by genreFlow.collectAsStateWithLifecycle(emptyList())
    SearchContent(filter, result, names, genres, status, now, onFilter = vm::filter, onProgramme = onProgramme, hidden = hidden, onSettings = onSettings)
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
                Text(
                    (stringResource(R.string.search_from_now) + if (last != null) " – " + Formats.day(last, lang, today) else "").uppercaseForUi(),
                    style = MonoSmall,
                    color = StationColors.TextMuted,
                )
                Text(
                    stringResource(R.string.tab_search).uppercaseForUi(),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
                )
                StaleNotice(status, now)
                FilterPanel(shownFilter, genres.filter { it.filter && it.code !in hidden }, onFilter, SearchTags.FILTER)
                if (result != null) HiddenNote(result.hidden, hidden, genres, onSettings, Modifier.testTag(SearchTags.HIDDEN))
                if (result != null && result.matching > 0) {
                    val shown = result.programmes.size
                    Text(
                        pluralStringResource(R.plurals.search_count, shown, shown) +
                            if (result.more) " · " + pluralStringResource(R.plurals.search_more, Search.CAP, Search.CAP) else "",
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
            status?.syncing != true -> item(key = "empty") {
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
