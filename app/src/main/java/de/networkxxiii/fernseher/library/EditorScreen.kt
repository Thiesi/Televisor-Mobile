package de.networkxxiii.fernseher.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.api.ApiClip
import de.networkxxiii.fernseher.core.data.ClipTimes
import de.networkxxiii.fernseher.core.data.Library
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.Segment
import de.networkxxiii.fernseher.core.ui.SegmentedControl
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.StationTextField
import de.networkxxiii.fernseher.core.ui.TestCard
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.shell.uiLanguage
import kotlinx.coroutines.delay

object EditorTags {
    const val SCREEN = "screen_editor"
    const val BACK = "editor_back"
    const val PLAYER = "editor_player"
    const val PLAY = "editor_play"
    const val REWIND = "editor_rewind"
    const val FORWARD = "editor_forward"
    const val SEEK = "editor_seek"
    const val POSITION = "editor_position"
    const val ADD = "editor_add"
    const val JOINED = "editor_joined"
    const val PER_PART = "editor_per_part"
    const val VIDEO = "editor_video"
    const val AUDIO = "editor_audio"
    const val CUT = "editor_cut"
    const val CANCEL = "editor_cancel"
    const val PROBLEM = "editor_problem"
    const val MISSING = "editor_missing"
    fun start(i: Int) = "editor_start_$i"
    fun end(i: Int) = "editor_end_$i"
    fun startHere(i: Int) = "editor_start_here_$i"
    fun endHere(i: Int) = "editor_end_here_$i"
    fun preview(i: Int) = "editor_preview_$i"
    fun remove(i: Int) = "editor_remove_$i"
}

/** The clip editor: the film from Televisor in a player, the parts to keep, and how to keep them. */
@Composable
fun EditorScreen(onBack: () -> Unit, onCut: () -> Unit, vm: EditorViewModel = viewModel()) {
    val lang = uiLanguage()
    LaunchedEffect(lang) { vm.load(lang) }
    LaunchedEffect(vm) { vm.cut.collect { onCut() } }
    // The film stops when the app goes away (another app, the screen off).
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.player?.pause() }
    val film by vm.film.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val joined by vm.joined.collectAsStateWithLifecycle()
    val kind by vm.kind.collectAsStateWithLifecycle()
    val problem by vm.problem.collectAsStateWithLifecycle()
    val cutting by vm.cutting.collectAsStateWithLifecycle()
    val canSend by vm.canSend.collectAsStateWithLifecycle()
    EditorContent(
        film = film,
        player = if (film is Film.Ready) vm.player else null,
        rows = rows,
        joined = joined,
        kind = kind,
        canSend = canSend,
        problem = problem,
        cutting = cutting,
        onBack = onBack,
        onRetry = { vm.load(lang) },
        onRow = vm::setRow,
        onAdd = vm::addRow,
        onRemove = vm::removeRow,
        onJoined = { vm.joined.value = it },
        onKind = { vm.kind.value = it },
        onCut = { vm.cut(lang) },
    )
}

@Composable
fun EditorContent(
    film: Film,
    player: Player?,
    rows: List<PartRow>,
    joined: Boolean,
    kind: String,
    canSend: Boolean,
    problem: EditorProblem?,
    cutting: Boolean,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onRow: (Int, PartRow) -> Unit,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
    onJoined: (Boolean) -> Unit,
    onKind: (String) -> Unit,
    onCut: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .testTag(EditorTags.SCREEN)
            .padding(start = Spacing.L, end = Spacing.L, top = Spacing.S, bottom = Spacing.Xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.M),
    ) {
        val back = stringResource(R.string.library_back)
        Box(
            Modifier
                .size(48.dp)
                .clickable(role = Role.Button, onClick = onBack)
                .semantics { contentDescription = back }
                .testTag(EditorTags.BACK),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text("◂", style = MaterialTheme.typography.titleLarge, color = StationColors.Steel)
        }
        val download = (film as? Film.Ready)?.download
        if (download != null) {
            val minutes = download.durationS?.let { " · " + Math.round(it / 60.0) + " min" }.orEmpty()
            Text(
                listOf(download.sender, qualityName(download.quality)).filter { it.isNotEmpty() }.joinToString(" · ") + minutes,
                style = MonoSmall,
                color = StationColors.TextMuted,
            )
        }
        Text(
            stringResource(R.string.editor_title, download?.title ?: "").trimEnd(' ', ':').uppercaseForUi(),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        when (film) {
            Film.Loading -> Text("…", style = MonoSmall, color = StationColors.TextMuted)
            Film.Missing -> TestCard(stringResource(R.string.editor_missing), Modifier.fillMaxWidth().testTag(EditorTags.MISSING))
            Film.NotAllowed -> TestCard(stringResource(R.string.library_not_allowed), Modifier.fillMaxWidth().testTag(LibraryTags.NOT_ALLOWED))
            is Film.Failed -> {
                Notice(film.no.text(), Modifier.fillMaxWidth(), warning = true)
                StationButton(stringResource(R.string.library_retry), onRetry, kind = ButtonKind.Secondary)
            }
            is Film.Ready -> Unit
        }
        if (film !is Film.Ready) return@Column

        val clock = remember(player) { PlayerClock() }
        if (player != null) FilmPlayer(player, clock)

        Text(stringResource(R.string.editor_parts).uppercaseForUi(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.editor_times_note), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
        rows.forEachIndexed { i, row -> PartEditor(i, row, rows.size, player, clock, onRow, onRemove) }
        if (rows.size < Library.MAX_PARTS) {
            StationButton("+ " + stringResource(R.string.editor_add), onAdd, Modifier.testTag(EditorTags.ADD), kind = ButtonKind.Ghost)
        }

        Text(stringResource(R.string.editor_files).uppercaseForUi(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        SegmentedControl(
            listOf(
                Segment(stringResource(R.string.editor_per_part), { onJoined(false) }, selected = !joined, tag = EditorTags.PER_PART),
                Segment(stringResource(R.string.editor_joined), { onJoined(true) }, selected = joined, tag = EditorTags.JOINED),
            ),
            choice = true,
            stacked = true,
        )
        Text(stringResource(R.string.editor_keep).uppercaseForUi(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        SegmentedControl(
            listOf(
                Segment(stringResource(R.string.library_kind_video), { onKind(ApiClip.VIDEO) }, selected = kind == ApiClip.VIDEO, tag = EditorTags.VIDEO),
                Segment(stringResource(R.string.library_kind_audio), { onKind(ApiClip.AUDIO) }, selected = kind == ApiClip.AUDIO, tag = EditorTags.AUDIO),
            ),
            choice = true,
            stacked = true,
        )
        if (canSend) Text(stringResource(R.string.editor_audio_note), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)

        problem?.let { Notice(it.text(), Modifier.fillMaxWidth().testTag(EditorTags.PROBLEM), warning = true) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
            StationButton(
                if (cutting) stringResource(R.string.editor_cutting) else "✂ " + stringResource(R.string.editor_cut),
                onCut,
                Modifier.testTag(EditorTags.CUT),
                enabled = !cutting,
            )
            StationButton(stringResource(R.string.editor_cancel), onBack, Modifier.testTag(EditorTags.CANCEL), kind = ButtonKind.Ghost)
        }
        Text(stringResource(R.string.editor_film_stays), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
    }
}

@Composable
private fun EditorProblem.text(): String = when (this) {
    is EditorProblem.NotATime -> stringResource(R.string.editor_bad_time, text)
    EditorProblem.NoParts -> stringResource(R.string.editor_need_part)
    EditorProblem.Incomplete -> stringResource(R.string.editor_incomplete)
    EditorProblem.TooMany -> stringResource(R.string.editor_too_many, Library.MAX_PARTS.toString())
    is EditorProblem.Refused -> no.text()
}

/** Where a preview stops: the end of the part being previewed, in milliseconds, or none. */
private class PlayerClock {
    var stopAt by mutableLongStateOf(-1L)
}

/** The film with the station's own controls: back and forward ten seconds, play and pause, the position. */
// ContentFrame (the surface that keeps the film's aspect) is still marked unstable in Media3 1.11.
@OptIn(UnstableApi::class)
@Composable
private fun FilmPlayer(player: Player, clock: PlayerClock) {
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(player.isPlaying) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(player) {
        while (true) {
            failed = player.playerError != null
            position = player.currentPosition
            duration = player.duration.takeIf { it > 0 } ?: 0L
            playing = player.isPlaying
            if (clock.stopAt >= 0 && position >= clock.stopAt) {
                player.pause()
                clock.stopAt = -1
            }
            delay(200)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black).testTag(EditorTags.PLAYER)) {
            ContentFrame(player, Modifier.fillMaxSize())
        }
        // The film didn't load (no connection, or the link ran out): the times can still be typed.
        if (failed) Notice(stringResource(R.string.editor_player_failed), Modifier.fillMaxWidth(), warning = true)
        val seekLabel = stringResource(R.string.editor_seek)
        Slider(
            value = dragging ?: position.toFloat(),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { player.seekTo(it.toLong()) }
                dragging = null
            },
            valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
            enabled = duration > 0,
            colors = SliderDefaults.colors(
                thumbColor = StationColors.Steel,
                activeTrackColor = StationColors.Steel,
                inactiveTrackColor = StationColors.Line,
            ),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = seekLabel }.testTag(EditorTags.SEEK),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.S)) {
            ControlButton("◂◂", stringResource(R.string.editor_back), EditorTags.REWIND) { player.seekTo((player.currentPosition - 10_000).coerceAtLeast(0)) }
            ControlButton(if (playing) "❚❚" else "▶", stringResource(if (playing) R.string.editor_pause else R.string.editor_play), EditorTags.PLAY) {
                clock.stopAt = -1
                if (player.isPlaying) player.pause() else player.play()
            }
            ControlButton("▸▸", stringResource(R.string.editor_forward), EditorTags.FORWARD) { player.seekTo(player.currentPosition + 10_000) }
            Text(
                stringResource(R.string.editor_position) + " " + ClipTimes.format((dragging?.toLong() ?: position) / 1000.0) +
                    if (duration > 0) " / " + ClipTimes.format(duration / 1000.0) else "",
                style = MonoSmall,
                color = StationColors.TextMuted,
                modifier = Modifier.testTag(EditorTags.POSITION),
            )
        }
    }
}

@Composable
private fun ControlButton(symbol: String, label: String, tag: String, onClick: () -> Unit) {
    StationButton(symbol, onClick, Modifier.semantics { contentDescription = label }.testTag(tag), kind = ButtonKind.Secondary)
}

/** One part: its times typed or taken from the player, a preview, and removing it. */
@Composable
private fun PartEditor(
    index: Int,
    row: PartRow,
    count: Int,
    player: Player?,
    clock: PlayerClock,
    onRow: (Int, PartRow) -> Unit,
    onRemove: (Int) -> Unit,
) {
    val number = index + 1
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
        Text(stringResource(R.string.editor_part, number.toString()).uppercaseForUi(), style = MonoSmall, color = StationColors.TextMuted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.S)) {
            val from = stringResource(R.string.editor_from)
            val to = stringResource(R.string.editor_to)
            Text(from, style = MaterialTheme.typography.bodyMedium)
            StationTextField(
                row.start, { onRow(index, row.copy(start = it)) },
                placeholder = if (index == 0) "45:10" else "",
                label = "$from ($number)",
                modifier = Modifier.weight(1f).testTag(EditorTags.start(index)),
                mono = true,
                imeAction = ImeAction.Next,
            )
            Text(to, style = MaterialTheme.typography.bodyMedium)
            StationTextField(
                row.end, { onRow(index, row.copy(end = it)) },
                placeholder = if (index == 0) "46:20" else "",
                label = "$to ($number)",
                modifier = Modifier.weight(1f).testTag(EditorTags.end(index)),
                mono = true,
                imeAction = ImeAction.Done,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
            if (player != null) {
                StationButton(stringResource(R.string.editor_start_here), {
                    onRow(index, row.copy(start = ClipTimes.format(Math.round(player.currentPosition / 100.0) / 10.0)))
                }, Modifier.testTag(EditorTags.startHere(index)), kind = ButtonKind.Secondary)
                StationButton(stringResource(R.string.editor_end_here), {
                    onRow(index, row.copy(end = ClipTimes.format(Math.round(player.currentPosition / 100.0) / 10.0)))
                }, Modifier.testTag(EditorTags.endHere(index)), kind = ButtonKind.Secondary)
                val start = runCatching { ClipTimes.parse(row.start) }.getOrNull()
                val end = runCatching { ClipTimes.parse(row.end) }.getOrNull()
                if (start != null) {
                    StationButton("▶ " + stringResource(R.string.editor_preview), {
                        player.seekTo((start * 1000).toLong())
                        clock.stopAt = end?.let { (it * 1000).toLong() } ?: -1L
                        player.play()
                    }, Modifier.testTag(EditorTags.preview(index)), kind = ButtonKind.Ghost)
                }
            }
            if (count > 1) {
                val label = stringResource(R.string.editor_remove, number.toString())
                StationButton(
                    "✕",
                    { onRemove(index) },
                    Modifier.semantics { contentDescription = label }.testTag(EditorTags.remove(index)),
                    kind = ButtonKind.Ghost,
                )
            }
        }
    }
}
