package de.networkxxiii.fernseher.tv

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.networkxxiii.fernseher.core.api.ApiEventDetail
import de.networkxxiii.fernseher.core.api.ApiMedia
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Programme
import de.networkxxiii.fernseher.core.ui.ChipTone
import de.networkxxiii.fernseher.core.ui.GenreColors
import de.networkxxiii.fernseher.core.ui.InfoChip
import de.networkxxiii.fernseher.core.ui.OnAirLamp
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.genreEdge
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The programme's details from the API: loading, there, or not to be had (offline, or gone). */
sealed interface TvDetails {
    data object Loading : TvDetails
    data class Loaded(val detail: ApiEventDetail) : TvDetails
    data object Missing : TvDetails
}

/** One programme for the TV page: from the cache at once, the Mediathek from the API. */
class TvProgrammeViewModel(app: Application) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    private val id = MutableStateFlow<Long?>(null)

    private val _cached = MutableStateFlow<Programme?>(null)
    val cached: StateFlow<Programme?> = _cached.asStateFlow()

    private val _details = MutableStateFlow<TvDetails>(TvDetails.Loading)
    val details: StateFlow<TvDetails> = _details.asStateFlow()

    /** Channel names by variant slug. */
    val names: StateFlow<Map<String, String>> = data.guide.channels
        .map { list -> list.flatMap { c -> c.variants.map { it.slug to it.name } }.toMap() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val picked: StateFlow<Set<Long>> =
        data.planner.picked.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), data.planner.pickedNow())

    private var loading: Job? = null

    /**
     * Shows [programme]: from the cache at once, then the details from Televisor. A load still under
     * way for another programme is dropped; one that failed (offline) is tried again on reopening.
     */
    fun open(programme: Long) {
        if (id.value == programme && _details.value != TvDetails.Missing) return
        loading?.cancel()
        id.value = programme
        _cached.value = null
        _details.value = TvDetails.Loading
        loading = viewModelScope.launch {
            _cached.value = data.guide.programme(programme)
            _details.value = try {
                TvDetails.Loaded(data.api.event(programme, data.eventToken()))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                TvDetails.Missing
            }
        }
    }

    fun pick(programme: Long, on: Boolean) = data.planner.setPicked(programme, on)

    /** The stream to hand to a player: the all-language one where the broadcaster has it. */
    suspend fun stream(mediaId: Long): Result<String> = try {
        Result.success(data.api.stream(mediaId).url)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IOException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(e)
    }
}

/** The TV's programme page: what it is, Play (the Mediathek, in the TV's player) and Pick. */
@Composable
fun TvProgrammeScreen(
    programme: Long,
    now: Instant,
    modifier: Modifier = Modifier,
    vm: TvProgrammeViewModel = viewModel(),
) {
    LaunchedEffect(programme) { vm.open(programme) }
    val cached by vm.cached.collectAsStateWithLifecycle()
    val details by vm.details.collectAsStateWithLifecycle()
    val names by vm.names.collectAsStateWithLifecycle()
    val picked by vm.picked.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember(programme) { mutableStateOf<Int?>(null) }
    val onPlay: (Long) -> Unit = { media ->
        message = R.string.tv_programme_play_busy
        scope.launch {
            message = vm.stream(media).fold(
                onSuccess = { url -> if (play(context, url)) null else R.string.tv_programme_no_player },
                onFailure = { R.string.tv_programme_play_failed },
            )
        }
    }
    TvProgrammeContent(
        programme, cached, details, names, programme in picked, now, message,
        onPlay = onPlay,
        onPick = { vm.pick(programme, it) },
        modifier = modifier,
    )
}

@Composable
fun TvProgrammeContent(
    id: Long,
    cached: Programme?,
    details: TvDetails,
    names: Map<String, String>,
    picked: Boolean,
    now: Instant,
    message: Int?,
    onPlay: (Long) -> Unit,
    onPick: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val detail = (details as? TvDetails.Loaded)?.detail
    val channel = detail?.channel ?: cached?.channel
    val start = detail?.start ?: cached?.start
    val end = detail?.end ?: cached?.end
    val title = detail?.title ?: cached?.title
    val subtitle = detail?.subtitle ?: cached?.subtitle.orEmpty()
    val description = detail?.description ?: cached?.description.orEmpty()
    val genre = detail?.genre ?: cached?.genre
    val flags = detail?.flags?.toSet() ?: cached?.flags.orEmpty()
    val minAge = detail?.minAge ?: cached?.minAge
    val lang = tvLanguage()
    // The entries with a stream, the one of this airing first, at most six (as on the website).
    val media = detail?.media.orEmpty().filter { it.streams.isNotEmpty() }
        .sortedBy { if (it.kind == "airing") 0 else 1 }.take(6)
    val first = remember(id) { FocusRequester() }
    Column(modifier.fillMaxSize().testTag(TvTags.PROGRAMME), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (title == null || start == null || end == null) {
            if (details is TvDetails.Missing) {
                Text(stringResource(R.string.tv_programme_gone), style = MaterialTheme.typography.bodyLarge, color = StationColors.TextMuted)
            }
            return@Column
        }
        val minutes = Duration.between(start, end).toMinutes().toInt()
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                listOfNotNull(
                    channel?.let { names[it] ?: it },
                    Formats.day(Formats.calendarDay(start), lang, Formats.calendarDay(now)),
                    "${Formats.hm(start)}–${Formats.hm(end)}",
                    pluralStringResource(R.plurals.tv_minutes, minutes, minutes),
                ).joinToString(" · "),
                style = TimeText,
                color = StationColors.TextMuted,
            )
            if (!start.isAfter(now) && end.isAfter(now)) OnAirLamp()
        }
        Column(
            Modifier.genreEdge(GenreColors.forKey(genre)).padding(start = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineMedium, color = StationColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            if (subtitle.isNotEmpty()) {
                Text(subtitle, style = MaterialTheme.typography.titleMedium, color = StationColors.TextMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if ("subtitles" in flags) InfoChip(stringResource(R.string.tv_programme_subtitles))
            minAge?.let { InfoChip(stringResource(R.string.tv_programme_age, it)) }
            if (picked) InfoChip(stringResource(R.string.tv_picked), tone = ChipTone.Steel)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            media.forEachIndexed { i, m ->
                TvButton(
                    if (i == 0) stringResource(R.string.tv_programme_play) else stringResource(R.string.tv_programme_play_entry, m.label()),
                    onClick = { onPlay(m.id) },
                    modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier).testTag(TvTags.play(m.id)),
                )
            }
            TvButton(
                stringResource(if (picked) R.string.tv_programme_unpick else R.string.tv_programme_pick),
                onClick = { onPick(!picked) },
                modifier = (if (media.isEmpty()) Modifier.focusRequester(first) else Modifier).testTag(TvTags.PICK),
            )
        }
        val note = message ?: when {
            details is TvDetails.Loading -> R.string.tv_programme_loading
            details is TvDetails.Missing -> R.string.tv_programme_offline
            media.isEmpty() -> R.string.tv_programme_no_media
            else -> null
        }
        note?.let {
            Text(
                stringResource(it),
                style = MaterialTheme.typography.bodyMedium,
                color = if (it == R.string.tv_programme_no_player || it == R.string.tv_programme_play_failed) StationColors.Amber else StationColors.TextMuted,
                modifier = Modifier.width(760.dp).testTag(TvTags.NOTE),
            )
        }
        TvDescription(
            description.ifEmpty {
                stringResource(if (detail?.withheld == true) de.networkxxiii.fernseher.core.ui.R.string.description_withheld else R.string.tv_programme_no_description)
            },
        )
    }
    // The first button takes the focus once the page has its programme, and again when Play appears.
    LaunchedEffect(id, media.isEmpty(), title != null) { runCatching { first.requestFocus() } }
}

/**
 * The description, scrollable with the remote: once it has the focus, down and up move the text
 * until its end, then the focus moves on.
 */
@Composable
private fun TvDescription(text: String) {
    val scroll = rememberScrollState()
    var focused by remember { mutableStateOf(false) }
    val step = 120
    Column(
        Modifier
            .width(760.dp)
            .heightIn(max = 220.dp)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when {
                    e.key == Key.DirectionDown && scroll.value < scroll.maxValue -> {
                        scroll.dispatchRawDelta(step.toFloat()); true
                    }
                    e.key == Key.DirectionUp && scroll.value > 0 -> {
                        scroll.dispatchRawDelta(-step.toFloat()); true
                    }
                    else -> false
                }
            }
            .focusable()
            .verticalScroll(scroll)
            .testTag(TvTags.DESCRIPTION),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (focused) StationColors.Text else StationColors.TextMuted,
        )
    }
}

private fun ApiMedia.label(): String = listOf(sender, title.ifEmpty { topic }).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { kind }

/** Hands a stream to the TV's video player; false when no app can play it. */
private fun play(context: Context, url: String): Boolean {
    val type = if (url.substringBefore('?').endsWith(".m3u8")) "application/vnd.apple.mpegurl" else "video/mp4"
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(url.toUri(), type)
    if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
