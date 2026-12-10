package de.networkxxiii.fernseher.guide

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.role
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.Filters
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.LineupEntry
import de.networkxxiii.fernseher.core.data.Programme
import de.networkxxiii.fernseher.core.ui.ChipTone
import de.networkxxiii.fernseher.core.ui.GenreColors
import de.networkxxiii.fernseher.core.ui.InfoChip
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.OnAirLamp
import de.networkxxiii.fernseher.core.ui.PanelGradient
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.StationFonts
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/** The grid's scale: the website's day view (20 px per five minutes). */
val MinuteWidth: Dp = 4.dp
private val ChannelColumn = 96.dp
private val RulerHeight = 30.dp

/** The programme on air in the grid (`.cell.now`). */
private val OnAirCell = Brush.verticalGradient(listOf(Color(0xFF1C1C21), Color(0xFF151518)))

private val ChannelName = TextStyle(
    fontFamily = StationFonts.Display,
    fontWeight = FontWeight.SemiBold,
    fontSize = 13.sp,
    letterSpacing = 0.04.em,
    lineHeight = 16.sp,
)

/**
 * The grid's horizontal position, in pixels from the start of the broadcast day; shared by the ruler
 * and every row, and read only while laying out and drawing, so scrolling recomposes nothing.
 */
@Stable
class GridScroll(initial: Float) : ScrollableState {
    var offset by mutableFloatStateOf(initial)
        private set
    var max by mutableFloatStateOf(Float.MAX_VALUE)
        private set

    private val inner = ScrollableState { delta ->
        val old = offset
        offset = (old + delta).coerceIn(0f, max)
        offset - old
    }

    fun jumpTo(px: Float) {
        offset = px.coerceIn(0f, max)
    }

    internal fun updateMax(px: Float) {
        max = px.coerceAtLeast(0f)
        if (offset > max) offset = max
    }

    override fun dispatchRawDelta(delta: Float) = inner.dispatchRawDelta(delta)
    override val isScrollInProgress get() = inner.isScrollInProgress
    override suspend fun scroll(
        scrollPriority: androidx.compose.foundation.MutatePriority,
        block: suspend androidx.compose.foundation.gestures.ScrollScope.() -> Unit,
    ) = inner.scroll(scrollPriority, block)

    companion object {
        val Saver: Saver<GridScroll, Float> = Saver({ it.offset }, ::GridScroll)
    }
}

/**
 * Programmes this short draw no text in their cell (see [GridCell]): a row lists those in its visible
 * part in a sheet (the website lists cells of up to two 5-minute slots under the row).
 */
private const val SHORT_MINUTES = 12L

internal fun Programme.isShort() = Duration.between(start, end).toMinutes() < SHORT_MINUTES

/** Where a programme or tick sits on the day's track, in pixels. */
private data class Span(val start: Float, val width: Float)

/**
 * The guide grid: channels down, the broadcast day across (05:00 to 05:00), with a steel line at the
 * current time. Cells are composed only near the visible part of the day.
 */
@Composable
fun GuideGrid(
    day: LocalDate,
    channels: List<ChannelDay>,
    genres: Map<String, Genre>,
    now: Instant,
    scroll: GridScroll,
    modifier: Modifier = Modifier,
    hidden: Set<String> = emptySet(),
    onChannel: (String) -> Unit = {},
    onProgramme: (Long) -> Unit = {},
) {
    val density = LocalDensity.current
    val minutePx = with(density) { MinuteWidth.toPx() }
    val channelPx = with(density) { ChannelColumn.toPx() }
    // Line by line: Android scales large sp values less than small ones, so one 76 sp sum would fall short.
    val rowHeight = with(density) { 22.dp + 18.sp.toDp() * 4 }
    val dayStart = BroadcastDay.start(day)
    val dayMinutes = Duration.between(dayStart, BroadcastDay.end(day)).toMinutes()
    val scope = rememberCoroutineScope()
    val label = stringResource(R.string.guide_grid_label)
    // The sheet of a row's short programmes, as they were when it was opened: the channel's key and
    // the programmes' ids, so it stays open when the screen turns.
    var sheetIds by rememberSaveable(day) { mutableStateOf<List<String>?>(null) }
    val sheet = sheetIds?.let { ids ->
        val row = channels.firstOrNull { it.channel.key == ids.first() } ?: return@let null
        val wanted = ids.drop(1).map(String::toLong).toSet()
        row.channel to row.programmes.filter { it.id in wanted }
    }?.takeIf { it.second.isNotEmpty() }
    fun openSheet(channel: LineupEntry, list: List<Programme>) {
        sheetIds = listOf(channel.key) + list.map { it.id.toString() }
    }

    fun x(t: Instant) = Duration.between(dayStart, t).seconds / 60f * minutePx

    BoxWithConstraints(
        modifier
            .scrollable(scroll, Orientation.Horizontal, reverseDirection = true)
            .semantics {
                contentDescription = label
                horizontalScrollAxisRange = ScrollAxisRange({ scroll.offset }, { scroll.max })
                scrollBy { dx, _ ->
                    scope.launch { scroll.scrollBy(dx) }
                    true
                }
            }
            .testTag(GuideTags.GRID),
    ) {
        val viewportPx = constraints.maxWidth - channelPx
        SideEffect { scroll.updateMax(dayMinutes * minutePx - viewportPx) }

        // Compose what lies within an hour or so of the visible part; move that window an hour at a time.
        val hourPx = 60 * minutePx
        val window by remember(hourPx) { derivedStateOf { (scroll.offset / hourPx).toInt() } }
        val from = (window - 1) * hourPx
        val to = (window + 2) * hourPx + viewportPx

        Column(Modifier.fillMaxSize()) {
            Ruler(dayStart, dayMinutes, minutePx, channelPx, scroll)
            LazyColumn(Modifier.fillMaxSize()) {
                items(channels, key = { it.channel.slug }) { row ->
                    // The short programmes in the row's visible part, without hidden genres; the
                    // count changes only now and then while scrolling, so it recomposes rarely.
                    val shorts by remember(row, hidden, viewportPx, dayStart) {
                        derivedStateOf {
                            val a = scroll.offset
                            val b = a + viewportPx
                            row.programmes.filter { it.isShort() && !Filters.hidden(it, hidden) && x(it.end) > a && x(it.start) < b }
                        }
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(rowHeight)
                            .hairlineBelow(over = true),
                    ) {
                        Track(scroll, channelPx, Modifier.fillMaxSize()) {
                            for (p in row.programmes) {
                                val start = x(p.start)
                                val end = x(p.end)
                                if (end < from || start > to) continue
                                val s = Span(start, end - start)
                                if (Filters.hidden(p, hidden)) {
                                    HiddenCell(Modifier.layoutId(s))
                                } else {
                                    // A cell too narrow to read (or to hit) opens the row's short programmes.
                                    GridCell(
                                        p, genres[p.genre], now, s, scroll,
                                        Modifier.layoutId(s).clickable {
                                            if (p.isShort()) openSheet(row.channel, shorts.ifEmpty { listOf(p) }) else onProgramme(p.id)
                                        },
                                    )
                                }
                            }
                        }
                        ChannelLabel(row.channel, Modifier.width(ChannelColumn).fillMaxHeight()) { onChannel(row.channel.slug) }
                        if (shorts.isNotEmpty()) {
                            Box(Modifier.width(ChannelColumn).fillMaxHeight(), contentAlignment = Alignment.BottomEnd) {
                                ShortToggle(shorts.size, row.channel) { openSheet(row.channel, shorts) }
                            }
                        }
                    }
                }
            }
        }
        sheet?.let { (channel, list) ->
            ShortSheet(channel, list, genres, now, onDismiss = { sheetIds = null }) {
                sheetIds = null
                onProgramme(it)
            }
        }
        val nowX = x(now)
        if (nowX >= 0 && nowX <= dayMinutes * minutePx) {
            Canvas(Modifier.matchParentSize()) {
                val lineX = channelPx + nowX - scroll.offset
                if (lineX >= channelPx && lineX <= size.width) {
                    drawLine(StationColors.Steel, Offset(lineX, 0f), Offset(lineX, size.height), 2.dp.toPx())
                }
            }
        }
    }
}

/** The website's `.more-toggle`: "+n" at the channel cell's lower corner, with a 48 dp target. */
@Composable
private fun ShortToggle(n: Int, channel: LineupEntry, onClick: () -> Unit) {
    val spoken = pluralStringResource(R.plurals.guide_short_show, n, n, channel.name)
    Box(
        Modifier
            .size(48.dp)
            .testTag(GuideTags.shorts(channel.slug))
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
            },
        contentAlignment = Alignment.BottomEnd,
    ) {
        Text(
            "+$n",
            style = MonoSmall,
            color = StationColors.Steel,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier
                .padding(end = 4.dp, bottom = 4.dp)
                .widthIn(min = 30.dp)
                .background(StationColors.BackgroundRaised)
                .border(1.dp, StationColors.Line)
                .padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

/** A row's short programmes, readable: each as a list row that opens its page. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShortSheet(
    channel: LineupEntry,
    list: List<Programme>,
    genres: Map<String, Genre>,
    now: Instant,
    onDismiss: () -> Unit,
    onProgramme: (Long) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = StationColors.Panel,
        contentColor = StationColors.Text,
        dragHandle = { BottomSheetDefaults.DragHandle(color = StationColors.FieldEdge) },
        modifier = Modifier.testTag(GuideTags.SHORT_SHEET),
    ) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp).semantics(mergeDescendants = true) { heading() }) {
            Text(String.format(java.util.Locale.ROOT, "%02d", channel.number) + "  " + channel.name.uppercaseForUi(), style = MonoSmall, color = StationColors.TextMuted)
            Text(stringResource(R.string.guide_short_title), style = MaterialTheme.typography.titleMedium, color = StationColors.Text)
        }
        LazyColumn(Modifier.padding(bottom = 16.dp)) {
            items(list, key = { it.id }) { p ->
                ProgrammeItem(p, genres[p.genre], now, onClick = { onProgramme(p.id) })
            }
        }
    }
}

/** Places children (each with a [Span] as its layout id) along the day, shifted by the scroll. */
@Composable
private fun Track(scroll: GridScroll, leftPx: Float, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier.clipToBounds()) { measurables, constraints ->
        val height = constraints.maxHeight
        val placed = measurables.map { m ->
            val s = m.layoutId as Span
            m.measure(Constraints.fixed(max(1, s.width.roundToInt()), height)) to s
        }
        layout(constraints.maxWidth, height) {
            val off = scroll.offset
            placed.forEach { (p, s) -> p.place((leftPx + s.start - off).roundToInt(), 0) }
        }
    }
}

@Composable
private fun Ruler(dayStart: Instant, dayMinutes: Long, minutePx: Float, channelPx: Float, scroll: GridScroll) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(RulerHeight)
            .background(StationColors.BackgroundRaised)
            .hairlineBelow()
            .semantics { },
    ) {
        Track(scroll, channelPx, Modifier.fillMaxSize()) {
            for (k in 0 until (dayMinutes / 30).toInt()) {
                val s = Span(k * 30 * minutePx, 30 * minutePx)
                Text(
                    Formats.hm(dayStart.plusSeconds(k * 1800L)),
                    style = MonoSmall,
                    color = StationColors.TextMuted,
                    maxLines = 1,
                    modifier = Modifier
                        .layoutId(s)
                        .drawBehind {
                            drawLine(StationColors.Line, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx())
                        }
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                )
            }
        }
        Box(
            Modifier
                .width(ChannelColumn)
                .fillMaxHeight()
                .background(StationColors.BackgroundRaised),
        )
    }
}

@Composable
private fun ChannelLabel(channel: LineupEntry, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .background(StationColors.BackgroundRaised)
            .clickable(role = Role.Button, onClick = onClick)
            .drawBehind {
                val w = 1.dp.toPx()
                drawLine(StationColors.Line, Offset(size.width - w / 2, 0f), Offset(size.width - w / 2, size.height), w)
            }
            .semantics(mergeDescendants = true) { heading() }
            .testTag(GuideTags.channel(channel.slug))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Text(String.format(java.util.Locale.ROOT, "%02d", channel.number), style = MonoSmall, color = StationColors.TextMuted)
        // Long names such as TAGESSCHAU24 shrink rather than break inside the word.
        // One line per word at most, so a long word shrinks instead of breaking (TAGESSCHAU24).
        BasicText(
            channel.name.uppercaseForUi(),
            style = ChannelName.copy(color = StationColors.Text),
            maxLines = channel.name.split(' ').count { it.isNotBlank() }.coerceIn(1, 3),
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = 13.sp, stepSize = 0.5.sp),
        )
    }
}

/**
 * A programme in the grid (`.cell`): start time, title, then the subtitle where there is room; the lamp
 * and Mediathek chip in cells of 25 minutes or more. Its text stays in view while the cell is partly
 * scrolled off to the left.
 */
/** A programme of a hidden genre leaves a gap (the website's `.cell.gap`): a dashed line, nothing to hear. */
@Composable
private fun HiddenCell(modifier: Modifier) {
    Box(
        modifier.drawBehind {
            val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
            drawLine(StationColors.Line, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx(), pathEffect = dash)
        },
    )
}

@Composable
private fun GridCell(p: Programme, genre: Genre?, now: Instant, span: Span, scroll: GridScroll, modifier: Modifier) {
    // Picked programmes carry a ✓; picking itself is on the programme page and in the lists (a corner
    // button would be far below a 48 dp target on a phone).
    val picked = LocalPickActions.current?.picked?.contains(p.id) == true
    val onAir = p.isOnAir(now)
    val past = !p.end.isAfter(now)
    val edge = genre?.colour?.let(GenreColors::colorFromHex)
    val minutes = Duration.between(p.start, p.end).toMinutes()
    val keepPx = with(LocalDensity.current) { 72.dp.toPx() }
    // The website's "◂" before the time of a programme that began left of the visible part.
    val cut by remember(span) { derivedStateOf { scroll.offset > span.start + 0.5f } }
    // TalkBack hears the whole programme, whatever the cell has room to show.
    val spoken = listOfNotNull(
        stringResource(R.string.now_time_range, Formats.hm(p.start), Formats.hm(p.end)),
        if (cut) stringResource(R.string.guide_started_earlier) else null,
        p.title,
        p.subtitle.ifEmpty { null },
        if (onAir) stringResource(de.networkxxiii.fernseher.core.ui.R.string.lamp_on_now) else null,
        genre?.label,
        if (p.mediathek) stringResource(R.string.in_mediathek) else null,
        if (picked) stringResource(R.string.pick_in_planner) else null,
    ).joinToString(", ")
    Box(
        modifier
            .clipToBounds()
            .alpha(if (past) 0.55f else 1f)
            .background(if (onAir) OnAirCell else PanelGradient)
            .drawBehind {
                drawLine(StationColors.Line, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx())
                if (edge != null) drawRect(edge, size = Size(4.dp.toPx(), size.height))
            }
            .testTag(programmeTag(p.id))
            .clearAndSetSemantics { contentDescription = spoken },
    ) {
        // Under twelve minutes there is no room to read anything; TalkBack still hears the programme.
        if (minutes < 12) return@Box
        Column(
            Modifier
                .layout { m, c ->
                    // Only a cell cut by the left edge changes width as the grid scrolls; the others
                    // keep their constraints, so Compose skips measuring their text again.
                    val shift = (scroll.offset - span.start).coerceIn(0f, (span.width - keepPx).coerceAtLeast(0f)).roundToInt()
                    val placeable = m.measure(c.copy(minWidth = 0, maxWidth = (c.maxWidth - shift).coerceAtLeast(0)))
                    layout(c.maxWidth, c.maxHeight) { placeable.place(shift, 0) }
                }
                .padding(start = if (edge != null) 10.dp else 8.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            TimeAndMarks(
                time = { Text((if (cut) "◂ " else "") + Formats.hm(p.start), style = MonoSmall, color = StationColors.TextMuted, maxLines = 1) },
                marks = {
                    if (picked) Text("✓", style = MonoSmall, color = StationColors.Steel, modifier = Modifier.testTag(pickTag(p.id)))
                    if (onAir) OnAirLamp()
                    if (p.mediathek) InfoChip(stringResource(R.string.mediathek), tone = ChipTone.Steel)
                },
            )
            Text(
                p.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, lineHeight = 18.sp),
                color = StationColors.Text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (minutes >= 30 && p.subtitle.isNotEmpty()) {
                Text(
                    p.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = StationColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * The start time, then the lamp and the Mediathek chip, each only if it fits whole: a narrow cell shows
 * the time alone rather than a squeezed lamp.
 */
@Composable
private fun TimeAndMarks(time: @Composable () -> Unit, marks: @Composable () -> Unit) {
    Layout(contents = listOf(time, marks)) { (timeM, markMs), c ->
        val gap = 6.dp.roundToPx()
        val t = timeM.first().measure(c.copy(minWidth = 0, minHeight = 0))
        val shown = mutableListOf<androidx.compose.ui.layout.Placeable>()
        var width = t.width
        for (m in markMs) {
            val p = m.measure(Constraints())
            if (width + gap + p.width > c.maxWidth) break
            shown += p
            width += gap + p.width
        }
        val height = maxOf(t.height, shown.maxOfOrNull { it.height } ?: 0)
        layout(width, height) {
            t.place(0, (height - t.height) / 2)
            var x = t.width
            for (p in shown) {
                x += gap
                p.place(x, (height - p.height) / 2)
                x += p.width
            }
        }
    }
}
