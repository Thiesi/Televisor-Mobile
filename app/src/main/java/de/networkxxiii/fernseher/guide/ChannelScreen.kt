package de.networkxxiii.fernseher.guide

import de.networkxxiii.fernseher.core.data.Variant
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.toRoute
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.Channel
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.DayLoad
import de.networkxxiii.fernseher.core.data.DayItem
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Filters
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.Programme
import de.networkxxiii.fernseher.core.data.withGaps
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.GenreChip
import de.networkxxiii.fernseher.core.ui.GenreColors
import de.networkxxiii.fernseher.core.ui.GenreFilter
import de.networkxxiii.fernseher.core.ui.InfoChip
import de.networkxxiii.fernseher.core.ui.ChipTone
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Segment
import de.networkxxiii.fernseher.core.ui.SegmentedControl
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.StationTextField
import de.networkxxiii.fernseher.core.ui.TestCard
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.shell.ChannelRoute
import de.networkxxiii.fernseher.shell.StaleNotice
import de.networkxxiii.fernseher.shell.uiLanguage
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

object ChannelTags {
    const val SCREEN = "screen_channel"
    const val LIST = "channel_list"
    const val EMPTY = "channel_empty"
    const val NO_MATCH = "channel_no_match"
    const val COUNT = "channel_count"
    const val HIDDEN = "channel_hidden"
    const val FILTER_TEXT = "channel_filter_text"
    const val LEAVE_OUT = "channel_leave_out"
    const val BACK = "channel_back"
    const val DAY_BEFORE = "channel_day_before"
    const val DAY_AFTER = "channel_day_after"
    val FILTER = FilterTags("channel")
    fun choose(code: String) = FILTER.choose(code)
    fun leaveOut(code: String) = FILTER.leaveOut(code)
    fun variant(slug: String) = "channel_variant_$slug"
    fun gap(start: Instant) = "channel_gap_${start.epochSecond}"
}

/** What the channel page lists for a day under a filter (the website's `views.channel`). */
data class ChannelDayView(
    /** The day's programmes, before the filter. */
    val all: Int,
    /** The programmes that pass the filter. */
    val matching: Int,
    /** Programmes and, without a filter, the gaps in the data. */
    val items: List<DayItem>,
    /** The day's programmes left out because their genre is hidden. */
    val gone: Int = 0,
)

/**
 * The website's channel page logic: the day's programmes of [slug]; without a filter, gaps of half an
 * hour or more where data could be, from the start of the day or of the data ([dataStart]) to the end
 * of the data ([dataEnd]); with one, only the programmes that pass. [hidden] genres drop out first.
 */
fun channelDay(
    dayProgrammes: List<Programme>,
    slug: String,
    day: LocalDate,
    dataEnd: Instant?,
    filter: Filter,
    hidden: Set<String> = emptySet(),
    dataStart: Instant? = null,
): ChannelDayView {
    val ofChannel = dayProgrammes.filter { it.channel == slug }.sortedBy { it.start }
    val shown = ofChannel.filterNot { Filters.hidden(it, hidden) }
    // A hidden genre can be neither chosen nor left out (the website drops it from both).
    val f = filter.withoutHidden(hidden)
    val words = f.words
    val passing = shown.filter { Filters.passes(it, f.chosen, f.leftOut) && Filters.matches(it, words) }
    val items = if (!f.active && ofChannel.isNotEmpty() && dataEnd != null) {
        val end = BroadcastDay.end(day).let { if (dataEnd.isBefore(it)) dataEnd else it }
        val keep = passing.map { it.id }.toSet()
        val start = BroadcastDay.start(day).let { if (dataStart != null && dataStart.isAfter(it)) dataStart else it }
        withGaps(ofChannel, start, end).filter { it !is DayItem.Show || it.programme.id in keep }
    } else {
        passing.map(DayItem::Show)
    }
    return ChannelDayView(shown.size, passing.size, items, ofChannel.size - shown.size)
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelViewModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    private val route = handle.toRoute<ChannelRoute>()

    val slug: StateFlow<String> = handle.getStateFlow(SLUG, route.slug)
    val day: StateFlow<LocalDate> = handle.getStateFlow(DAY, route.day)
        .map(LocalDate::ofEpochDay)
        .stateIn(viewModelScope, SharingStarted.Eagerly, LocalDate.ofEpochDay(route.day))
    val filter: StateFlow<Filter> = handle.filterFlow().stateIn(viewModelScope, SharingStarted.Eagerly, Filter())

    /** The channel whose variants include [slug]; null until the cache is read or if it is gone. */
    val channel: StateFlow<Channel?> = combine(data.guide.channels, slug) { list, s ->
        list.firstOrNull { c -> c.variants.any { it.slug == s } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The channel's number in the person's line-up; null for a hidden channel (the website shows none). */
    val number: StateFlow<Int?> = combine(data.lineup, slug) { l, s ->
        l.firstOrNull { e -> e.variants.any { it.slug == s } }?.number
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val hidden: StateFlow<Set<String>> = data.settings.hiddenGenres

    private val attempt = MutableStateFlow(0)

    private val archiveFirst = data.guide.status.map { it.archiveFirst }.distinctUntilChanged()

    /** The day's programmes: from the cache, or for an archive day loading or failed. Null at first. */
    val load: StateFlow<DayLoad?> = combine(day, attempt, ::Pair)
        .flatMapLatest { (d, _) -> data.guide.day(d) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Null until the day's programmes are there. */
    val view: StateFlow<ChannelDayView?> = combine(combine(load, archiveFirst, ::Pair), slug, day, filter, hidden) { (l, a), s, d, f, h ->
        (l as? DayLoad.Ready)?.programmes?.let { list ->
            // The data's ends, as the website takes them: the last programme it holds, and on the
            // archive's first day, its first programme (the day holds every channel's).
            val start = if (d == a) list.minOfOrNull { it.start } else null
            channelDay(list, s, d, list.maxOfOrNull { it.end }, f, h, start)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Tries a failed archive day again. */
    fun retry() {
        attempt.value++
    }

    fun genres(lang: String): Flow<List<Genre>> = data.guide.genres(lang)

    fun show(day: LocalDate) {
        handle[DAY] = day.toEpochDay()
    }

    fun showVariant(slug: String) {
        handle[SLUG] = slug
    }

    fun filter(f: Filter) = handle.setFilter(f)

    private companion object {
        const val SLUG = "variant"
        const val DAY = "d"
    }
}

@Composable
fun ChannelScreen(
    status: DataStatus?,
    now: Instant,
    onBack: () -> Unit,
    onProgramme: (Long) -> Unit = {},
    onSettings: () -> Unit = {},
    vm: ChannelViewModel = viewModel(),
) {
    val slug by vm.slug.collectAsStateWithLifecycle()
    val day by vm.day.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val channel by vm.channel.collectAsStateWithLifecycle()
    val number by vm.number.collectAsStateWithLifecycle()
    val view by vm.view.collectAsStateWithLifecycle()
    val hidden by vm.hidden.collectAsStateWithLifecycle()
    val load by vm.load.collectAsStateWithLifecycle()
    val lang = uiLanguage()
    val genreFlow = remember(lang) { vm.genres(lang) }
    val genres by genreFlow.collectAsStateWithLifecycle(emptyList())
    ChannelContent(
        slug, day, channel, view, filter, genres, status, now,
        onBack = onBack, onDay = vm::show, onVariant = vm::showVariant, onFilter = vm::filter, onProgramme = onProgramme,
        hidden = hidden, onSettings = onSettings, load = load, onRetry = vm::retry, number = number,
    )
}

/** One channel's day with the website's genre and text filters. */
@Composable
fun ChannelContent(
    slug: String,
    day: LocalDate,
    channel: Channel?,
    view: ChannelDayView?,
    filter: Filter,
    genres: List<Genre>,
    status: DataStatus?,
    now: Instant,
    onBack: () -> Unit,
    onDay: (LocalDate) -> Unit,
    onVariant: (String) -> Unit,
    onFilter: (Filter) -> Unit,
    onProgramme: (Long) -> Unit = {},
    hidden: Set<String> = emptySet(),
    onSettings: () -> Unit = {},
    load: DayLoad? = null,
    onRetry: () -> Unit = {},
    number: Int? = channel?.number,
) {
    val lang = uiLanguage()
    val today = BroadcastDay.of(now)
    val days = status?.days.orEmpty()
    val byCode = remember(genres) { genres.associateBy { it.code } }
    val name = channel?.variants?.firstOrNull { it.slug == slug }?.name ?: channel?.name ?: slug
    val filterable = genres.filter { it.filter && it.code !in hidden }
    val shownFilter = filter.withoutHidden(hidden)

    LazyColumn(
        Modifier
            .fillMaxSize()
            .testTag(ChannelTags.SCREEN),
    ) {
        item(key = "head") {
            Column(
                Modifier.padding(start = Spacing.L, end = Spacing.L, top = Spacing.S, bottom = Spacing.M),
                verticalArrangement = Arrangement.spacedBy(Spacing.S),
            ) {
                val back = stringResource(R.string.channel_back)
                Box(
                    Modifier
                        .size(48.dp)
                        .clickable(role = Role.Button, onClick = onBack)
                        .semantics { contentDescription = back }
                        .testTag(ChannelTags.BACK),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text("◂", style = MaterialTheme.typography.titleLarge, color = StationColors.Steel)
                }
                val dayText = Formats.day(day, lang, today)
                Text(
                    number?.let { n ->
                        stringResource(R.string.channel_eyebrow, String.format(java.util.Locale.ROOT, "%02d", n), dayText)
                    }.orEmpty().ifEmpty { dayText }.uppercaseForUi(),
                    style = MonoSmall,
                    color = StationColors.TextMuted,
                )
                Text(
                    name.uppercaseForUi(),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
                )
                if (channel != null && channel.variants.size > 1) {
                    VariantChips(channel.variants, slug, stringResource(R.string.channel_variants), onVariant, ChannelTags::variant)
                }
                val before = day.minusDays(1)
                val after = day.plusDays(1)
                SegmentedControl(
                    listOf(
                        Segment(
                            "◂ " + Formats.day(before, lang, today), { onDay(before) },
                            enabled = firstDay(status)?.let { before >= it } == true,
                            description = stringResource(R.string.guide_day_before) + ", " + Formats.day(before, lang, today),
                            tag = ChannelTags.DAY_BEFORE,
                        ),
                        Segment(
                            Formats.day(after, lang, today) + " ▸", { onDay(after) },
                            enabled = days.isNotEmpty() && after <= days.last(),
                            description = stringResource(R.string.guide_day_after) + ", " + Formats.day(after, lang, today),
                            tag = ChannelTags.DAY_AFTER,
                        ),
                    ),
                )
                StaleNotice(status, now)
                if (view != null && view.all > 0) {
                    FilterPanel(shownFilter, filterable, onFilter, ChannelTags.FILTER)
                }
                if (view != null) HiddenNote(view.gone, hidden, genres, onSettings, Modifier.testTag(ChannelTags.HIDDEN))
                if (view != null && view.all > 0) {
                    if (shownFilter.active) {
                        Text(
                            pluralStringResource(R.plurals.filter_count, view.all, view.matching, view.all),
                            style = MaterialTheme.typography.bodySmall,
                            color = StationColors.TextMuted,
                            modifier = Modifier.testTag(ChannelTags.COUNT),
                        )
                    }
                }
            }
        }
        when {
            view == null -> item(key = "archive") { ArchiveDayState(load, onRetry) }
            view.matching > 0 -> items(
                view.items,
                key = { item ->
                    when (item) {
                        is DayItem.Show -> item.programme.id
                        is DayItem.Gap -> "gap-${item.start.epochSecond}"
                    }
                },
            ) { item ->
                when (item) {
                    is DayItem.Show -> ProgrammeItem(item.programme, byCode[item.programme.genre], now) { onProgramme(item.programme.id) }
                    is DayItem.Gap -> GapRow(item)
                }
            }
            view.gone > 0 && view.all == 0 -> Unit // all of the day is hidden: the note says so
            shownFilter.active && view.all > 0 -> item(key = "no-match") {
                Column(
                    Modifier
                        .padding(horizontal = Spacing.L, vertical = Spacing.M)
                        .testTag(ChannelTags.NO_MATCH),
                    verticalArrangement = Arrangement.spacedBy(Spacing.S),
                ) {
                    Text(stringResource(R.string.filter_none), style = MaterialTheme.typography.bodyLarge)
                    StationButton(stringResource(R.string.filter_show_all), onClick = { onFilter(Filter()) }, kind = ButtonKind.Secondary)
                }
            }
            else -> item(key = "empty") {
                TestCard(
                    stringResource(R.string.guide_nothing),
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.L)
                        .testTag(ChannelTags.EMPTY),
                )
            }
        }
    }
}

/** A stretch without data (`.gap-row`): its times and a muted note. */
@Composable
private fun GapRow(gap: DayItem.Gap) {
    val from = Formats.hm(gap.start)
    val to = Formats.hm(gap.end)
    val spoken = stringResource(R.string.now_time_range, from, to)
    Column(
        Modifier
            .fillMaxWidth()
            .hairlineBelow()
            .semantics(mergeDescendants = true) { }
            .testTag(ChannelTags.gap(gap.start))
            .padding(start = Spacing.M + Spacing.GenreEdge, end = Spacing.L, top = Spacing.M, bottom = Spacing.M),
        verticalArrangement = Arrangement.spacedBy(Spacing.Xxs),
    ) {
        Row(Modifier.semantics { contentDescription = spoken }) {
            Text(from, style = TimeText, color = StationColors.Text)
            Text("–$to", style = TimeText, color = StationColors.TextMuted)
        }
        Text(stringResource(R.string.guide_channel_nothing), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
    }
}

/**
 * A channel's regional variants as a choice of one: TalkBack hears each as selected or not, and every
 * chip has a 48 dp target.
 */
@Composable
fun VariantChips(
    variants: List<Variant>,
    selected: String,
    label: String,
    onSelect: (String) -> Unit,
    tag: (String) -> String,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier
            .selectableGroup()
            .semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(Spacing.S),
    ) {
        variants.forEach { v ->
            val on = v.slug == selected
            Box(
                // The target is the whole 48 dp box, not only the chip drawn inside it.
                Modifier
                    .selectable(selected = on, role = Role.RadioButton) { if (!on) onSelect(v.slug) }
                    .testTag(tag(v.slug))
                    .minimumInteractiveComponentSize(),
                contentAlignment = Alignment.CenterStart,
            ) {
                InfoChip(v.name, tone = if (on) ChipTone.Steel else ChipTone.Plain)
            }
        }
    }
}
