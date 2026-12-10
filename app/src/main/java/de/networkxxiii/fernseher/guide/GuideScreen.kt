package de.networkxxiii.fernseher.guide

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.DayLoad
import de.networkxxiii.fernseher.core.data.Filters
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.LineupEntry
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Segment
import de.networkxxiii.fernseher.core.ui.SegmentedControl
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TestCard
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.shell.StaleNotice
import de.networkxxiii.fernseher.shell.Tab
import de.networkxxiii.fernseher.shell.uiLanguage
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

object GuideTags {
    const val GRID = "guide_grid"
    const val LIST = "guide_list"
    const val EMPTY = "guide_empty"
    const val DAY = "guide_day"
    const val DAY_BEFORE = "guide_day_before"
    const val DAY_AFTER = "guide_day_after"
    const val TODAY = "guide_today"
    const val HIDDEN = "guide_hidden"
    const val VIEW_GRID = "guide_view_grid"
    const val VIEW_LIST = "guide_view_list"
    const val SHORT_SHEET = "guide_short_sheet"
    fun channel(slug: String) = "guide_channel_$slug"
    fun shorts(slug: String) = "guide_shorts_$slug"
}

@Composable
fun GuideScreen(
    status: DataStatus?,
    now: Instant,
    onRefresh: () -> Unit,
    onChannel: (String, LocalDate) -> Unit = { _, _ -> },
    onProgramme: (Long) -> Unit = {},
    onSettings: () -> Unit = {},
    vm: GuideViewModel = viewModel(),
) {
    LaunchedEffect(now) { vm.follow(BroadcastDay.of(now)) }
    val day by vm.day.collectAsStateWithLifecycle()
    val view by vm.view.collectAsStateWithLifecycle()
    val channels by vm.channels.collectAsStateWithLifecycle()
    val hidden by vm.hidden.collectAsStateWithLifecycle()
    val load by vm.load.collectAsStateWithLifecycle()
    val lang = uiLanguage()
    val genreFlow = remember(lang) { vm.genres(lang) }
    val genres by genreFlow.collectAsStateWithLifecycle(emptyList())
    GuideContent(
        day = day,
        view = view,
        channels = channels,
        genres = remember(genres) { genres.associateBy { it.code } },
        hidden = hidden,
        load = load,
        onRetry = vm::retry,
        status = status,
        now = now,
        onRefresh = onRefresh,
        onDay = vm::show,
        onView = vm::show,
        onChannel = onChannel,
        onProgramme = onProgramme,
        onSettings = onSettings,
    )
}

/** The guide: a day of every channel, as a grid or as lists, with days back and forward. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuideContent(
    day: LocalDate,
    view: GuideView,
    channels: List<ChannelDay>?,
    genres: Map<String, Genre>,
    hidden: Set<String> = emptySet(),
    load: DayLoad? = null,
    onRetry: () -> Unit = {},
    status: DataStatus?,
    now: Instant,
    onRefresh: () -> Unit,
    onDay: (LocalDate) -> Unit,
    onView: (GuideView) -> Unit,
    onChannel: (String, LocalDate) -> Unit = { _, _ -> },
    onProgramme: (Long) -> Unit = {},
    onSettings: () -> Unit = {},
) {
    val lang = uiLanguage()
    val today = BroadcastDay.of(now)
    val minutePx = with(LocalDensity.current) { MinuteWidth.toPx() }
    // Today opens half an hour before now; another day at the same time of day.
    fun nowPx() = (Duration.between(BroadcastDay.start(today), now).toMinutes() - 30).coerceAtLeast(0) * minutePx
    val scroll = rememberSaveable(saver = GridScroll.Saver) { GridScroll(nowPx()) }
    val days = status?.days.orEmpty()
    val syncing = status?.syncing == true

    Column(
        Modifier
            .fillMaxSize()
            .testTag(Tab.Guide.screenTag),
    ) {
        Column(
            Modifier.padding(start = Spacing.L, end = Spacing.L, top = Spacing.Xl, bottom = Spacing.M),
            verticalArrangement = Arrangement.spacedBy(Spacing.S),
        ) {
            Text(stringResource(R.string.app_name).uppercaseForUi(), style = MonoSmall, color = StationColors.TextMuted)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Spacing.M)) {
                Text(
                    stringResource(R.string.tab_guide).uppercaseForUi(),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    Formats.day(day, lang, today),
                    style = TimeText,
                    color = StationColors.TextMuted,
                    modifier = Modifier
                        .padding(bottom = 4.dp)
                        .testTag(GuideTags.DAY),
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                verticalArrangement = Arrangement.spacedBy(Spacing.S),
            ) {
                SegmentedControl(
                    listOf(
                        Segment(
                            "◂", { onDay(day.minusDays(1)) },
                            enabled = firstDay(status)?.let { day > it } == true,
                            description = stringResource(R.string.guide_day_before),
                            tag = GuideTags.DAY_BEFORE,
                        ),
                        Segment(
                            stringResource(R.string.guide_today),
                            {
                                onDay(today)
                                scroll.jumpTo(nowPx())
                            },
                            tag = GuideTags.TODAY,
                        ),
                        Segment(
                            "▸", { onDay(day.plusDays(1)) },
                            enabled = days.isNotEmpty() && day < days.last(),
                            description = stringResource(R.string.guide_day_after),
                            tag = GuideTags.DAY_AFTER,
                        ),
                    ),
                )
                SegmentedControl(
                    listOf(
                        Segment(
                            stringResource(R.string.guide_grid), { onView(GuideView.Grid) },
                            selected = view == GuideView.Grid, tag = GuideTags.VIEW_GRID,
                        ),
                        Segment(
                            stringResource(R.string.guide_list), { onView(GuideView.List) },
                            selected = view == GuideView.List, tag = GuideTags.VIEW_LIST,
                        ),
                    ),
                    choice = true,
                )
            }
            StaleNotice(status, now)
            // The website's note: what hidden genres left out of the day (a gap in the grid).
            val gone = remember(channels, hidden) {
                channels?.sumOf { c -> c.programmes.count { Filters.hidden(it, hidden) } } ?: 0
            }
            HiddenNote(gone, hidden, genres.values.toList(), onSettings, Modifier.testTag(GuideTags.HIDDEN))
        }

        val pull = rememberPullToRefreshState()
        PullToRefreshBox(
            isRefreshing = syncing,
            onRefresh = onRefresh,
            state = pull,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pull,
                    isRefreshing = syncing,
                    modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = StationColors.Panel,
                    color = StationColors.Steel,
                )
            },
        ) {
            when {
                channels == null -> ArchiveDayState(load, onRetry) // the cache is being read, or an archive day
                channels.all { it.programmes.isEmpty() } -> Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    if (!syncing) {
                        TestCard(
                            stringResource(R.string.guide_nothing),
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.L)
                                .testTag(GuideTags.EMPTY),
                        )
                    }
                }
                view == GuideView.Grid -> GuideGrid(day, channels, genres, now, scroll, Modifier.fillMaxSize(), hidden = hidden, onChannel = { onChannel(it, day) }, onProgramme = onProgramme)
                else -> GuideList(day == today, channels, genres, hidden, now, onChannel = { onChannel(it, day) }, onProgramme = onProgramme)
            }
        }
    }
}

/**
 * The list view: each channel's programmes under its name (the website's `.chan-block`). Today it
 * starts with the programme on air; programmes that have ended are left out.
 */
@Composable
private fun GuideList(
    isToday: Boolean,
    channels: List<ChannelDay>,
    genres: Map<String, Genre>,
    hidden: Set<String>,
    now: Instant,
    onChannel: (String) -> Unit,
    onProgramme: (Long) -> Unit,
) {
    LazyColumn(
        Modifier
            .fillMaxSize()
            .testTag(GuideTags.LIST),
    ) {
        for (c in channels) {
            val shown = c.programmes.filter { (!isToday || it.end.isAfter(now)) && !Filters.hidden(it, hidden) }
            item(key = "h-${c.channel.slug}") { ChannelHeading(c.channel) { onChannel(c.channel.slug) } }
            if (shown.isEmpty()) {
                item(key = "n-${c.channel.slug}") {
                    Text(
                        stringResource(R.string.guide_channel_nothing),
                        style = MaterialTheme.typography.bodyMedium,
                        color = StationColors.TextMuted,
                        modifier = Modifier.padding(horizontal = Spacing.L, vertical = Spacing.S),
                    )
                }
            } else {
                items(shown, key = { it.id }) { p -> ProgrammeItem(p, genres[p.genre], now) { onProgramme(p.id) } }
            }
        }
    }
}

@Composable
private fun ChannelHeading(channel: LineupEntry, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .hairlineBelow()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { heading() }
            .testTag(GuideTags.channel(channel.slug))
            .padding(start = Spacing.L, end = Spacing.L, top = Spacing.Xl, bottom = Spacing.S),
        horizontalArrangement = Arrangement.spacedBy(Spacing.S),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(
            String.format(java.util.Locale.ROOT, "%02d", channel.number),
            style = TimeText,
            color = StationColors.TextMuted,
        )
        Text(channel.name.uppercaseForUi(), style = MaterialTheme.typography.titleMedium, color = StationColors.Text)
    }
}
