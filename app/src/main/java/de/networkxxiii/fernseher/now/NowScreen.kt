package de.networkxxiii.fernseher.now

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.Lineup
import de.networkxxiii.fernseher.core.data.LineupEntry
import de.networkxxiii.fernseher.core.data.NowAndNext
import de.networkxxiii.fernseher.core.data.Programme
import de.networkxxiii.fernseher.core.data.nowAndNext
import de.networkxxiii.fernseher.core.ui.GenreColors
import de.networkxxiii.fernseher.core.ui.GenreSwatch
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.OnAirLamp
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TestCard
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.genreEdge
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.shell.StaleNotice
import de.networkxxiii.fernseher.shell.Tab
import de.networkxxiii.fernseher.shell.uiLanguage
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

object NowTags {
    const val LIST = "now_list"
    const val EMPTY = "now_empty"
    fun row(slug: String) = "now_row_$slug"
}

/** Reads the line-up and the programmes of the next twelve hours from the cache. */
@OptIn(ExperimentalCoroutinesApi::class)
class NowViewModel(app: Application) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    private val window = MutableStateFlow(windowStart(data.clock.instant()))

    /** Null until the cache has been read; empty when it holds no channels. */
    val lineup: StateFlow<List<LineupEntry>?> =
        data.guide.channels.map(Lineup::default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val programmes: StateFlow<List<Programme>> = window
        .flatMapLatest { from -> data.guide.programmes(from, from.plus(WINDOW)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun genres(lang: String): Flow<List<Genre>> = data.guide.genres(lang)

    /** Moves the twelve-hour window along with the clock, an hour at a time. */
    fun follow(now: Instant) {
        window.value = windowStart(now)
    }

    private fun windowStart(now: Instant) = now.truncatedTo(ChronoUnit.HOURS)

    companion object {
        private val WINDOW: Duration = Duration.ofHours(12)
    }
}

@Composable
fun NowScreen(status: DataStatus?, now: Instant, onRefresh: () -> Unit, vm: NowViewModel = viewModel()) {
    LaunchedEffect(now) { vm.follow(now) }
    val lineup by vm.lineup.collectAsStateWithLifecycle()
    val programmes by vm.programmes.collectAsStateWithLifecycle()
    val lang = uiLanguage()
    val genreFlow = remember(lang) { vm.genres(lang) }
    val genres by genreFlow.collectAsStateWithLifecycle(emptyList())
    val rows = remember(lineup, programmes, now) { lineup?.let { nowAndNext(it, programmes, now) } }
    NowContent(rows, genres.associateBy { it.code }, status, now, onRefresh)
}

/** The Now view: for every channel of the line-up, what runs now (with the red lamp) and what follows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowContent(
    rows: List<NowAndNext>?,
    genres: Map<String, Genre>,
    status: DataStatus?,
    now: Instant,
    onRefresh: () -> Unit,
) {
    val pull = rememberPullToRefreshState()
    val syncing = status?.syncing == true
    val lang = uiLanguage()
    PullToRefreshBox(
        isRefreshing = syncing,
        onRefresh = onRefresh,
        state = pull,
        modifier = Modifier
            .fillMaxSize()
            .testTag(Tab.Now.screenTag),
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
        LazyColumn(Modifier.fillMaxSize().testTag(NowTags.LIST)) {
            item(key = "head") {
                Column(
                    Modifier.padding(start = Spacing.L, end = Spacing.L, top = Spacing.Xl, bottom = Spacing.M),
                    verticalArrangement = Arrangement.spacedBy(Spacing.S),
                ) {
                    Text(
                        stringResource(R.string.app_name).uppercaseForUi(),
                        style = MonoSmall,
                        color = StationColors.TextMuted,
                    )
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Spacing.M)) {
                        Text(
                            stringResource(R.string.tab_now).uppercaseForUi(),
                            style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            Formats.moment(now, lang, now),
                            style = TimeText,
                            color = StationColors.TextMuted,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    StaleNotice(status, now)
                }
            }
            when {
                rows == null -> Unit // the cache is being read
                rows.isEmpty() || rows.all { it.current == null && it.next == null } -> item(key = "empty") {
                    if (!syncing) {
                        TestCard(
                            stringResource(R.string.now_nothing),
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.L)
                                .testTag(NowTags.EMPTY),
                        )
                    }
                }
                else -> items(rows, key = { it.channel.key }) { row ->
                    NowRow(row, genres, now)
                }
            }
        }
    }
}

@Composable
private fun NowRow(row: NowAndNext, genres: Map<String, Genre>, now: Instant) {
    val current = row.current
    val genre = current?.genre?.let { genres[it] }
    val edge = genre?.colour?.let(GenreColors::colorFromHex)
    Column(
        Modifier
            .fillMaxWidth()
            .hairlineBelow()
            .genreEdge(edge)
            .semantics(mergeDescendants = true) { }
            .padding(start = Spacing.M, end = Spacing.L, top = Spacing.M, bottom = Spacing.M)
            .testTag(NowTags.row(row.channel.slug)),
        verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalAlignment = Alignment.CenterVertically) {
            Text(
                row.channel.number.toString(),
                style = MonoSmall,
                color = StationColors.TextMuted,
                modifier = Modifier.widthIn(min = 20.dp),
            )
            Text(row.channel.name, style = MonoSmall, color = StationColors.Text)
        }
        if (current == null) {
            Text(stringResource(R.string.now_gap), style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
        } else {
            // At large font sizes the pieces wrap as a whole, never inside "noch 15 Min.".
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                TimeRange(current)
                OnAirLamp()
                val left = Duration.between(now, current.end).toMinutes().toInt().coerceAtLeast(1)
                Text(
                    pluralStringResource(R.plurals.now_minutes_left, left, left),
                    style = MonoSmall,
                    color = StationColors.TextMuted,
                    softWrap = false,
                )
            }
            Text(
                current.title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = StationColors.Text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (current.subtitle.isNotEmpty()) {
                Text(
                    current.subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = StationColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (genre != null) GenreTag(genre)
        }
        row.next?.let { next ->
            Row(
                Modifier.padding(top = Spacing.Xxs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.now_next).uppercaseForUi(),
                    style = MonoSmall,
                    color = StationColors.TextMuted,
                )
                Text(Formats.hm(next.start), style = TimeText, color = StationColors.TextMuted)
                Text(
                    next.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = StationColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** "19:00–19:15"; TalkBack hears "19:00 bis 19:15". */
@Composable
private fun TimeRange(p: Programme) {
    val from = Formats.hm(p.start)
    val to = Formats.hm(p.end)
    val spoken = stringResource(R.string.now_time_range, from, to)
    Row(Modifier.semantics { contentDescription = spoken }) {
        Text(from, style = TimeText, color = StationColors.Text)
        Text("–$to", style = TimeText, color = StationColors.TextMuted)
    }
}

/** The website's `.genre-tag`: the genre's swatch (coloured genres only) and its name. */
@Composable
private fun GenreTag(genre: Genre) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Xs), verticalAlignment = Alignment.CenterVertically) {
        GenreSwatch(GenreColors.colorFromHex(genre.colour))
        Text(genre.label, style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
    }
}

private fun Modifier.hairlineBelow(): Modifier = drawBehind {
    val w = 1.dp.toPx()
    drawLine(StationColors.Line, Offset(0f, size.height - w / 2), Offset(size.width, size.height - w / 2), w)
}
