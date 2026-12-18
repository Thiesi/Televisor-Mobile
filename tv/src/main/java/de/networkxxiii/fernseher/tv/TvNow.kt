package de.networkxxiii.fernseher.tv

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Surface
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.LineupEntry
import de.networkxxiii.fernseher.core.data.NowAndNext
import de.networkxxiii.fernseher.core.data.Programme
import de.networkxxiii.fernseher.core.data.SyncError
import de.networkxxiii.fernseher.core.data.nowAndNext
import de.networkxxiii.fernseher.core.ui.GenreColors
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.OnAirLamp
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TestCard
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.genreEdge
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

/** The line-up and the programmes of the next twelve hours, from the cache (as the phone's Now). */
@OptIn(ExperimentalCoroutinesApi::class)
class TvNowViewModel(app: Application) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    private val window = MutableStateFlow(windowStart(data.clock.instant()))

    val lineup: StateFlow<List<LineupEntry>?> =
        data.lineup.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val hidden: StateFlow<Set<String>> = data.settings.hiddenGenres

    /** Ids of the picked programmes: marked in the rows. */
    val picked: StateFlow<Set<Long>> =
        data.planner.picked.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), data.planner.pickedNow())

    val programmes: StateFlow<List<Programme>?> = window
        .flatMapLatest { from -> data.guide.programmes(from, from.plus(WINDOW)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun genres(lang: String): Flow<List<Genre>> = data.guide.genres(lang)

    fun follow(now: Instant) {
        window.value = windowStart(now)
    }

    private fun windowStart(now: Instant) = now.truncatedTo(ChronoUnit.HOURS)

    companion object {
        private val WINDOW: Duration = Duration.ofHours(12)
    }
}

@Composable
fun TvNowScreen(
    status: DataStatus?,
    now: Instant,
    modifier: Modifier = Modifier,
    returnTo: Long? = null,
    takeFocus: Boolean = true,
    onFocused: () -> Unit = {},
    onProgramme: (Long) -> Unit = {},
    list: LazyListState = rememberLazyListState(),
    vm: TvNowViewModel = viewModel(),
) {
    LaunchedEffect(now) { vm.follow(now) }
    val lineup by vm.lineup.collectAsStateWithLifecycle()
    val programmes by vm.programmes.collectAsStateWithLifecycle()
    val hidden by vm.hidden.collectAsStateWithLifecycle()
    val picked by vm.picked.collectAsStateWithLifecycle()
    val lang = tvLanguage()
    val genreFlow = remember(lang) { vm.genres(lang) }
    val genres by genreFlow.collectAsStateWithLifecycle(emptyList())
    val rows = remember(lineup, programmes, now, hidden) {
        lineup?.let { l -> programmes?.let { nowAndNext(l, it, now, hidden) } }
    }
    TvNowContent(rows, genres.associateBy { it.code }, status, now, modifier, returnTo, takeFocus, onFocused, onProgramme, picked, list)
}

/** For every channel of the line-up, what runs now (with the red lamp) and what follows; one row per channel. */
@Composable
fun TvNowContent(
    rows: List<NowAndNext>?,
    genres: Map<String, Genre>,
    status: DataStatus?,
    now: Instant,
    modifier: Modifier = Modifier,
    returnTo: Long? = null,
    takeFocus: Boolean = true,
    onFocused: () -> Unit = {},
    onProgramme: (Long) -> Unit = {},
    picked: Set<Long> = emptySet(),
    list: LazyListState = rememberLazyListState(),
) {
    val first = remember { FocusRequester() }
    // The row a programme page was opened from takes the focus back (the first row if that programme
    // has ended meanwhile); at the start, the first row.
    val back = rows?.indexOfFirst { r -> returnTo != null && (r.current?.id == returnTo || r.next?.id == returnTo) }?.takeIf { it >= 0 }
    val focusAt = back ?: 0
    Column(modifier.fillMaxSize()) {
        TvStaleNotice(status, now)
        when {
            rows == null -> Unit
            rows.all { it.current == null && it.next == null && !it.hiddenNow } -> {
                if (status?.syncing != true) {
                    TestCard(stringResource(R.string.tv_now_empty), Modifier.width(560.dp).testTag(TvTags.NOW_EMPTY))
                }
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxSize().focusRestorer(first).testTag(TvTags.NOW_LIST),
                    state = list,
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(rows, key = { _, r -> r.channel.key }) { i, row ->
                        TvNowRow(row, genres, now, picked, if (i == focusAt) Modifier.focusRequester(first) else Modifier, onProgramme)
                    }
                }
                LaunchedEffect(Unit) {
                    if (takeFocus || returnTo != null) {
                        if (list.layoutInfo.visibleItemsInfo.none { it.index == focusAt }) list.scrollToItem(focusAt)
                        runCatching { first.requestFocus() }
                        onFocused()
                    }
                }
            }
        }
    }
}

@Composable
private fun TvNowRow(
    row: NowAndNext,
    genres: Map<String, Genre>,
    now: Instant,
    picked: Set<Long>,
    modifier: Modifier,
    onProgramme: (Long) -> Unit,
) {
    val current = row.current
    // Picked programmes carry the check mark, as in the guide.
    fun mark(p: Programme) = if (p.id in picked) "✓ " + p.title else p.title
    val genre = current?.genre?.let { genres[it] }
    val edge = genre?.colour?.let(GenreColors::colorFromHex)
    val target = (current ?: row.next)?.id
    val range = current?.let { stringResource(R.string.tv_range, Formats.hm(it.start), Formats.hm(it.end)) }
    Surface(
        onClick = { target?.let(onProgramme) },
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { range?.let { contentDescription = it } }
            .testTag(TvTags.nowRow(row.channel.slug)),
        shape = TvFocus.shape,
        colors = TvFocus.colors,
        border = TvFocus.border,
        scale = TvFocus.scale,
        glow = TvFocus.glow,
    ) {
        Row(
            Modifier.genreEdge(edge).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                row.channel.number.toString(),
                style = TimeText,
                color = StationColors.TextMuted,
                modifier = Modifier.width(40.dp),
            )
            Text(
                row.channel.name,
                style = MaterialTheme.typography.titleMedium,
                color = StationColors.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(170.dp),
            )
            Column(Modifier.weight(1f).padding(end = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (current == null) {
                    Text(
                        stringResource(if (row.hiddenNow) R.string.tv_now_hidden else R.string.tv_now_gap),
                        style = MaterialTheme.typography.bodyLarge,
                        color = StationColors.TextMuted,
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        OnAirLamp()
                        Text(
                            mark(current),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium, fontSize = 20.sp),
                            color = StationColors.Text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val left = Duration.between(now, current.end).toMinutes().toInt().coerceAtLeast(1)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("${Formats.hm(current.start)}–${Formats.hm(current.end)}", style = TimeText, color = StationColors.TextMuted)
                        Text(pluralStringResource(R.plurals.tv_now_left, left, left), style = MonoSmall, color = StationColors.TextMuted)
                    }
                }
            }
            Column(Modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                row.next?.let { next ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.tv_now_next).uppercaseForUi(), style = MonoSmall, color = StationColors.TextMuted)
                        Text(Formats.hm(next.start), style = TimeText, color = StationColors.TextMuted)
                    }
                    Text(
                        mark(next),
                        style = MaterialTheme.typography.bodyMedium,
                        color = StationColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** The website's warning when the data may be out of date (more than six hours since the last grab). */
@Composable
fun TvStaleNotice(status: DataStatus?, now: Instant) {
    if (status == null || !status.isStale(now)) return
    if (status.epgUpdated == null && status.syncing) return
    val lang = tvLanguage()
    val text = buildString {
        append(
            status.epgUpdated?.let { stringResource(R.string.tv_data_stale, Formats.moment(it, lang, now)) }
                ?: stringResource(R.string.tv_data_none),
        )
        if (status.lastError == SyncError.Offline && !status.syncing) append(' ').append(stringResource(R.string.tv_data_offline))
    }
    Notice(text, Modifier.width(720.dp).padding(bottom = 12.dp), warning = true)
}
