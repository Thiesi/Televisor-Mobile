package de.networkxxiii.fernseher.tv

import android.app.Application
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Surface
import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.DayLoad
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.LineupEntry
import de.networkxxiii.fernseher.core.data.Programme
import de.networkxxiii.fernseher.core.ui.GenreColors
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.OnAirLamp
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.genreEdge
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** One channel's programmes on the chosen day, sorted by start. */
data class TvChannelDay(val channel: LineupEntry, val programmes: List<Programme>)

/** The guide's broadcast day and its programmes, from the cache (only stored days: no archive on the TV yet). */
@OptIn(ExperimentalCoroutinesApi::class)
class TvGuideViewModel(app: Application) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)

    /** The day chosen; null follows today. */
    private val chosen = MutableStateFlow<LocalDate?>(null)

    fun day(now: Instant): LocalDate = chosen.value ?: BroadcastDay.of(now)

    val chosenDay: StateFlow<LocalDate?> = chosen

    fun show(day: LocalDate, now: Instant) {
        chosen.value = day.takeIf { it != BroadcastDay.of(now) }
    }

    /** Today and the stored days after it, at most a week ahead (the days with descriptions). */
    val days: StateFlow<List<LocalDate>> = data.guide.status
        .map { s -> s.days.sorted() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val today = MutableStateFlow(BroadcastDay.of(data.clock.instant()))

    fun follow(now: Instant) {
        today.value = BroadcastDay.of(now)
    }

    val hidden: StateFlow<Set<String>> = data.settings.hiddenGenres

    val picked: StateFlow<Set<Long>> =
        data.planner.picked.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), data.planner.pickedNow())

    /** Null until the day's programmes are there. */
    val channels: StateFlow<List<TvChannelDay>?> = combine(chosen, today, ::Pair)
        .flatMapLatest { (c, t) -> data.guide.day(c ?: t) }
        .let { loads ->
            combine(data.lineup, loads) { entries, load ->
                (load as? DayLoad.Ready)?.programmes?.let { list ->
                    val byChannel = list.groupBy { it.channel }
                    entries.map { TvChannelDay(it, byChannel[it.slug].orEmpty().sortedBy(Programme::start)) }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun genres(lang: String): Flow<List<Genre>> = data.guide.genres(lang)
}

/** Width of one minute in the grid: half an hour is 120 dp, so about three hours fit beside the channels. */
private val MINUTE: Dp = 4.dp
private val ROW: Dp = 60.dp
private val LABEL: Dp = 150.dp

@Composable
fun TvGuideScreen(
    now: Instant,
    modifier: Modifier = Modifier,
    returnTo: Long? = null,
    onFocused: () -> Unit = {},
    onProgramme: (Long) -> Unit = {},
    list: LazyListState = rememberLazyListState(),
    scroll: ScrollState = rememberScrollState(),
    vm: TvGuideViewModel = viewModel(),
) {
    LaunchedEffect(now) { vm.follow(now) }
    val chosen by vm.chosenDay.collectAsStateWithLifecycle()
    val day = chosen ?: BroadcastDay.of(now)
    val stored by vm.days.collectAsStateWithLifecycle()
    val channels by vm.channels.collectAsStateWithLifecycle()
    val hidden by vm.hidden.collectAsStateWithLifecycle()
    val picked by vm.picked.collectAsStateWithLifecycle()
    val lang = tvLanguage()
    val genreFlow = remember(lang) { vm.genres(lang) }
    val genres by genreFlow.collectAsStateWithLifecycle(emptyList())
    val today = BroadcastDay.of(now)
    val days = remember(stored, today) { (listOf(today) + stored.filter { it > today }).distinct().take(8) }
    Column(modifier.fillMaxSize()) {
        TvDayRow(days, day, today, lang) { vm.show(it, now) }
        TvGuideGrid(day, channels, genres.associateBy { it.code }, hidden, picked, now, returnTo, onFocused, onProgramme, list, scroll)
    }
}

@Composable
private fun TvDayRow(days: List<LocalDate>, day: LocalDate, today: LocalDate, lang: String, onDay: (LocalDate) -> Unit) {
    val chosen = remember { FocusRequester() }
    // Down from the sections lands on the chosen day, not on whichever day is nearest.
    LazyRow(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).focusRestorer(chosen),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items(days, key = { it.toEpochDay() }) { d ->
            val label = when (d) {
                today -> stringResource(R.string.tv_guide_today)
                today.plusDays(1) -> stringResource(R.string.tv_guide_tomorrow)
                else -> Formats.day(d, lang, today)
            }
            val selected = d == day
            Surface(
                onClick = { onDay(d) },
                modifier = Modifier
                    .then(if (selected) Modifier.focusRequester(chosen) else Modifier)
                    .semantics { this.selected = selected }
                    .testTag(TvTags.day(d)),
                shape = TvFocus.shape,
                colors = TvFocus.colors,
                border = TvFocus.border,
                scale = TvFocus.scale,
                glow = TvFocus.glow,
            ) {
                Text(
                    label,
                    style = TimeText,
                    color = if (selected) StationColors.Text else StationColors.TextMuted,
                    modifier = Modifier
                        .then(if (selected) Modifier.drawWithContent {
                            drawContent()
                            drawLine(StationColors.Steel, Offset(0f, size.height), Offset(size.width, size.height), 2.dp.toPx())
                        } else Modifier)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/**
 * The grid: channels down the side, the broadcast day (05:00 to 05:00) across. One horizontal scroll
 * shared by every row, moved by the focus: a focused programme is scrolled into view, so the remote
 * alone pages through the day. Up and down move to the programme running at the same time.
 */
@Composable
private fun TvGuideGrid(
    day: LocalDate,
    channels: List<TvChannelDay>?,
    genres: Map<String, Genre>,
    hidden: Set<String>,
    picked: Set<Long>,
    now: Instant,
    returnTo: Long?,
    onFocused: () -> Unit,
    onProgramme: (Long) -> Unit,
    list: LazyListState,
    scroll: ScrollState,
) {
    val start = BroadcastDay.start(day)
    val end = BroadcastDay.end(day)
    val width = MINUTE * Duration.between(start, end).toMinutes().toInt()
    val density = LocalDensity.current
    val focus = remember(day) { FocusRequester() }
    // Where the focus starts: the programme the page was opened from, or what runs now on the first channel.
    val target = remember(channels, day, returnTo) {
        channels?.let { list ->
            val all = list.asSequence().flatMap { it.programmes.asSequence() }
            returnTo?.let { id -> all.firstOrNull { it.id == id } }
                ?: list.firstOrNull()?.programmes?.firstOrNull { it.end.isAfter(if (now.isAfter(start)) now else start) && (it.genre == null || it.genre !in hidden) }
        }
    }
    Column(Modifier.fillMaxSize()) {
        // The time ruler, every half hour, in the rows' scroll.
        Row(Modifier.fillMaxWidth().height(22.dp)) {
            Box(Modifier.width(LABEL))
            Box(Modifier.weight(1f).horizontalScroll(scroll, enabled = false)) {
                Box(Modifier.width(width).fillMaxHeight()) {
                    var t = start
                    while (t.isBefore(end)) {
                        Text(
                            Formats.hm(t),
                            style = MonoSmall,
                            color = StationColors.TextMuted,
                            modifier = Modifier.offset(x = MINUTE * Duration.between(start, t).toMinutes().toInt() + 4.dp),
                        )
                        t = t.plus(Duration.ofMinutes(30))
                    }
                }
            }
        }
        when {
            channels == null -> Text(stringResource(R.string.tv_guide_loading), style = MaterialTheme.typography.bodyLarge, color = StationColors.TextMuted)
            channels.all { it.programmes.isEmpty() } -> Text(stringResource(R.string.tv_guide_empty), style = MaterialTheme.typography.bodyLarge, color = StationColors.TextMuted)
            // Entering the grid from above lands on what runs now on the first channel (or where it was).
            else -> LazyColumn(Modifier.fillMaxSize().focusRestorer(focus).testTag(TvTags.GUIDE), state = list) {
                items(channels, key = { it.channel.key }) { row ->
                    TvGuideRow(row, start, end, width, scroll, genres, hidden, picked, now, target?.id, focus, onProgramme)
                }
            }
        }
    }
    // The grid is placed once per day (and on each return from a programme page), not again when the
    // target falls back to "now" afterwards or a sync changes the first channel: the focus would stay
    // on a cell scrolled out of view.
    var placed by remember(day) { mutableStateOf(false) }
    LaunchedEffect(target) {
        val t = target ?: return@LaunchedEffect
        val back = returnTo != null
        if (back || !placed) {
            // Half an hour before the programme (or now) at the left edge.
            val from = maxOf(t.start, start).minus(Duration.ofMinutes(30))
            with(density) { scroll.scrollTo((MINUTE * Duration.between(start, maxOf(from, start)).toMinutes().toInt()).roundToPx()) }
            placed = true
        }
        if (back) {
            // Back from a programme page: its cell (or, if it is no longer in this day, what runs now)
            // into view and focused.
            val row = channels?.indexOfFirst { c -> c.programmes.any { it.id == t.id } } ?: -1
            if (row >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == row }) list.scrollToItem(row)
            runCatching { focus.requestFocus() }
            onFocused()
        }
    }
}

@Composable
private fun TvGuideRow(
    row: TvChannelDay,
    start: Instant,
    end: Instant,
    width: Dp,
    scroll: ScrollState,
    genres: Map<String, Genre>,
    hidden: Set<String>,
    picked: Set<Long>,
    now: Instant,
    target: Long?,
    focus: FocusRequester,
    onProgramme: (Long) -> Unit,
) {
    Row(Modifier.fillMaxWidth().height(ROW).padding(vertical = 2.dp)) {
        Row(Modifier.width(LABEL).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
            Text(row.channel.number.toString(), style = MonoSmall, color = StationColors.TextMuted, modifier = Modifier.width(30.dp))
            Text(
                row.channel.name,
                style = MaterialTheme.typography.titleSmall,
                color = StationColors.Text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
        val nowX = MINUTE * Duration.between(start, now).toMinutes().toInt()
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(scroll),
        ) {
            Box(
                Modifier
                    .width(width)
                    .fillMaxHeight()
                    .drawWithContent {
                        drawContent()
                        // Now, as a steel line through the rows (red is only the lamp's).
                        if (now.isAfter(start) && now.isBefore(end)) {
                            val x = nowX.toPx()
                            drawLine(StationColors.Steel, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
                        }
                    },
            ) {
                // Hidden genres leave a gap; a programme whose genre is unknown is never hidden.
                for (p in row.programmes) {
                    if (p.genre != null && p.genre in hidden) continue
                    val from = maxOf(p.start, start)
                    val to = minOf(p.end, end)
                    if (!to.isAfter(from)) continue
                    val x = MINUTE * Duration.between(start, from).toMinutes().toInt()
                    val w = MINUTE * Duration.between(from, to).toMinutes().toInt()
                    TvGuideCell(
                        p,
                        genres[p.genre],
                        p.id in picked,
                        now,
                        wide = w >= 160.dp,
                        Modifier
                            .offset(x = x)
                            .width(w)
                            .fillMaxHeight()
                            .padding(end = 2.dp)
                            .then(if (p.id == target) Modifier.focusRequester(focus) else Modifier),
                        onProgramme,
                    )
                }
            }
        }
    }
}

@Composable
private fun TvGuideCell(
    p: Programme,
    genre: Genre?,
    picked: Boolean,
    now: Instant,
    wide: Boolean,
    modifier: Modifier,
    onProgramme: (Long) -> Unit,
) {
    val onAir = p.isOnAir(now)
    val past = !p.end.isAfter(now)
    val range = stringResource(R.string.tv_range, Formats.hm(p.start), Formats.hm(p.end)) +
        (if (onAir && !wide) ", " + stringResource(R.string.tv_on_air) else "")
    Surface(
        onClick = { onProgramme(p.id) },
        modifier = modifier
            .semantics(mergeDescendants = true) { contentDescription = range }
            .testTag(TvTags.cell(p.id)),
        shape = TvFocus.shape,
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = if (onAir) StationColors.Panel else StationColors.BackgroundRaised,
            contentColor = StationColors.Text,
            focusedContainerColor = StationColors.Line,
            focusedContentColor = StationColors.Text,
            pressedContainerColor = StationColors.Line,
            pressedContentColor = StationColors.Text,
        ),
        border = TvFocus.border,
        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1f),
        glow = TvFocus.glow,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .genreEdge(genre?.colour?.let(GenreColors::colorFromHex))
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(Formats.hm(p.start), style = MonoSmall, color = StationColors.TextMuted, maxLines = 1)
                if (picked) Text("✓", style = MonoSmall, color = StationColors.Steel, modifier = Modifier.testTag(TvTags.picked(p.id)))
                // The lamp only where it fits; a narrow cell still says "on now" to TalkBack (below).
                if (onAir && wide) OnAirLamp()
            }
            Text(
                p.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp),
                color = if (past) StationColors.TextMuted else StationColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

