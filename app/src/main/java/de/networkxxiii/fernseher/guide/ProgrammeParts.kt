package de.networkxxiii.fernseher.guide

import androidx.compose.foundation.background
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.Programme
import de.networkxxiii.fernseher.core.ui.ChipTone
import de.networkxxiii.fernseher.core.ui.GenreColors
import de.networkxxiii.fernseher.core.ui.GenreSwatch
import de.networkxxiii.fernseher.core.ui.InfoChip
import de.networkxxiii.fernseher.core.ui.OnAirLamp
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.genreEdge
import java.time.Instant

/** The background of the programme on air in a list (`.ev-row.now`: panel mixed 70 % with line). */
val OnAirRowBackground: Color = StationColors.Line.copy(alpha = 0.3f).compositeOver(StationColors.Panel)

fun programmeTag(id: Long) = "programme_$id"

/** "19:00–19:15", the end muted; TalkBack hears "19:00 bis 19:15". */
@Composable
fun TimeRange(p: Programme) {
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
fun GenreTag(genre: Genre) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Xs), verticalAlignment = Alignment.CenterVertically) {
        GenreSwatch(GenreColors.colorFromHex(genre.colour))
        Text(genre.label, style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
    }
}

/** The website's flag chips: Mediathek, UT, AD, DGS, Klare Sprache; TalkBack reads the full words. */
@Composable
fun FlagChips(p: Programme) {
    if (p.mediathek) {
        val label = stringResource(R.string.in_mediathek)
        InfoChip(stringResource(R.string.mediathek), Modifier.semantics { contentDescription = label }, tone = ChipTone.Steel)
    }
    for ((flag, short, label) in FLAG_CHIPS) {
        if (flag !in p.flags) continue
        val spoken = stringResource(label)
        InfoChip(short ?: spoken, Modifier.semantics { contentDescription = spoken })
    }
}

private val FLAG_CHIPS = listOf(
    Triple("subtitles", "UT", R.string.flag_subtitles),
    Triple("audio_description", "AD", R.string.flag_audio_description),
    Triple("sign_language", "DGS", R.string.flag_sign_language),
    Triple("clear_speech", null, R.string.flag_clear_speech),
)

/**
 * The "Planned before" marks (M9), signed in: what is known, and [want] to ask for the programmes on
 * screen. Absent signed out: no marks.
 */
class PlannedBeforeMarks(val marks: Map<Long, Instant>, val want: (Collection<Long>) -> Unit)

val LocalPlannedBefore = compositionLocalOf<PlannedBeforeMarks?> { null }

fun plannedBeforeTag(id: Long) = "planned_before_$id"

/** The website's `↺` (`again_icon`): an open circle with its arrow head, in the text's colour. */
val AgainIcon: ImageVector by lazy {
    ImageVector.Builder("again", 16.dp, 16.dp, 16f, 16f).apply {
        listOf("M3 8a5 5 0 1 0 1.5-3.5", "M4.5 1.5v3h3").forEach { d ->
            addPath(
                PathParser().parsePathString(d).toNodes(),
                stroke = SolidColor(Color.White),
                strokeLineWidth = 1.7f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()
}

/**
 * The website's `.chip.seen`: "↺ Planned before: Mon 30 Nov", muted (information, not a warning);
 * TalkBack hears "In your past plans" with it.
 */
@Composable
fun PlannedBeforeChip(at: Instant, now: Instant, modifier: Modifier = Modifier) {
    val lang = de.networkxxiii.fernseher.shell.uiLanguage()
    val text = stringResource(R.string.planned_before, Formats.day(Formats.calendarDay(at), lang, Formats.calendarDay(now)))
    val spoken = stringResource(R.string.planned_before_spoken) + ": " + text
    Row(
        modifier
            .background(StationColors.BackgroundRaised)
            .border(1.dp, StationColors.Line)
            .padding(horizontal = Spacing.S, vertical = Spacing.Xxs)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(Spacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AgainIcon, contentDescription = null, tint = StationColors.TextMuted, modifier = Modifier.size(12.dp))
        Text(text, style = MonoSmall, color = StationColors.TextMuted)
    }
}

/** The mark of [id] if known; asks for it while shown. */
@Composable
fun plannedBefore(id: Long): Instant? {
    val before = LocalPlannedBefore.current ?: return null
    val want = before.want
    LaunchedEffect(id, want) { want(listOf(id)) }
    return before.marks[id]
}

/** The picks, for the "+ Plan" toggles in lists and the marks in the grid. Absent: no toggles. */
class PickActions(val picked: Set<Long>, val onPick: (Long, Boolean) -> Unit)

val LocalPickActions = compositionLocalOf<PickActions?> { null }

fun pickTag(id: Long) = "pick_$id"

/**
 * The website's "+ Plan" / "✓ In the planner" of a list row, as a square toggle with a 48 dp target:
 * steel when the programme is picked.
 */
@Composable
fun PickToggle(id: Long, title: String, picked: Boolean, onPick: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(if (picked) R.string.pick_in_planner else R.string.pick_plan) + ": " + title
    Box(
        modifier
            .size(48.dp)
            .toggleable(value = picked, role = Role.Checkbox, onValueChange = onPick)
            .semantics { contentDescription = label }
            .testTag(pickTag(id)),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(32.dp)
                .then(if (picked) Modifier.background(StationColors.Steel) else Modifier.border(1.dp, StationColors.FieldEdge)),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (picked) "✓" else "+", style = MaterialTheme.typography.titleMedium, color = if (picked) StationColors.OnSteel else StationColors.Steel)
        }
    }
}

/**
 * A programme in a list (the website's `.ev-row`, narrow layout): time, title, subtitle, then the
 * lamp, genre and flags; with [LocalPickActions], the "+ Plan" toggle while it has not ended. The
 * programme on air is lighter; one that has ended is dimmed.
 */
@Composable
fun ProgrammeItem(
    p: Programme,
    genre: Genre?,
    now: Instant,
    modifier: Modifier = Modifier,
    channel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val onAir = p.isOnAir(now)
    val past = !p.end.isAfter(now)
    val picks = LocalPickActions.current
    Row(
        modifier
            .fillMaxWidth()
            .then(if (onAir) Modifier.background(OnAirRowBackground) else Modifier)
            .hairlineBelow(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProgrammeItemText(p, genre, now, onAir, past, channel, onClick, Modifier.weight(1f))
        if (picks != null && !past) {
            PickToggle(p.id, p.title, p.id in picks.picked, { picks.onPick(p.id, it) }, Modifier.padding(end = Spacing.S))
        }
    }
}

@Composable
private fun ProgrammeItemText(
    p: Programme,
    genre: Genre?,
    now: Instant,
    onAir: Boolean,
    past: Boolean,
    channel: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier,
) {
    Column(
        modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .genreEdge(genre?.colour?.let(GenreColors::colorFromHex))
            .semantics(mergeDescendants = true) { }
            .testTag(programmeTag(p.id))
            .alpha(if (past) 0.6f else 1f)
            .padding(start = Spacing.M, end = Spacing.L, top = Spacing.M, bottom = Spacing.M),
        verticalArrangement = Arrangement.spacedBy(Spacing.Xxs),
    ) {
        TimeRange(p)
        Text(
            p.title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = StationColors.Text,
        )
        if (p.subtitle.isNotEmpty()) {
            Text(p.subtitle, style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
        }
        val seen = plannedBefore(p.id)
        val hasMeta = channel != null || onAir || genre != null || p.mediathek || seen != null || p.flags.any { f -> FLAG_CHIPS.any { it.first == f } }
        if (hasMeta) {
            FlowRow(
                Modifier.padding(top = Spacing.Xxs),
                horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                // The website's `.chan`: which channel, in lists across channels.
                if (channel != null) Text(channel, style = MonoSmall, color = StationColors.TextMuted)
                if (onAir) OnAirLamp()
                if (genre != null) GenreTag(genre)
                FlagChips(p)
                if (seen != null) PlannedBeforeChip(seen, now, Modifier.testTag(plannedBeforeTag(p.id)))
            }
        }
    }
}

/** A line along the bottom edge; [over] draws it over the content (grid rows, whose cells fill them). */
fun Modifier.hairlineBelow(over: Boolean = false): Modifier = drawWithContent {
    if (over) drawContent()
    val w = 1.dp.toPx()
    drawLine(StationColors.Line, Offset(0f, size.height - w / 2), Offset(size.width, size.height - w / 2), w)
    if (!over) drawContent()
}
