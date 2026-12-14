package de.networkxxiii.fernseher.programme

import de.networkxxiii.fernseher.core.api.ApiDownload
import de.networkxxiii.fernseher.core.api.ApiDownloadList
import de.networkxxiii.fernseher.core.data.AccountState
import de.networkxxiii.fernseher.core.data.Shelf
import de.networkxxiii.fernseher.core.ui.Segment
import de.networkxxiii.fernseher.core.ui.SegmentedControl
import de.networkxxiii.fernseher.library.Handouts
import de.networkxxiii.fernseher.library.LibraryActions
import de.networkxxiii.fernseher.library.LibraryText
import de.networkxxiii.fernseher.library.Problem
import de.networkxxiii.fernseher.library.downloadStatusName
import de.networkxxiii.fernseher.library.mediaKey
import de.networkxxiii.fernseher.library.qualityName
import de.networkxxiii.fernseher.library.text
import kotlinx.coroutines.flow.flowOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import android.widget.Toast
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.semantics.toggleableState
import de.networkxxiii.fernseher.core.data.Pick
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.toRoute
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.api.ApiAiring
import de.networkxxiii.fernseher.core.api.ApiEventDetail
import de.networkxxiii.fernseher.core.api.ApiException
import de.networkxxiii.fernseher.core.api.ApiMedia
import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.Programme
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.InfoChip
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.OnAirLamp
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import androidx.compose.foundation.layout.Spacer
import de.networkxxiii.fernseher.shell.Share
import de.networkxxiii.fernseher.core.ui.StationCard
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.guide.FlagChips
import de.networkxxiii.fernseher.guide.AgainIcon
import de.networkxxiii.fernseher.guide.plannedBefore
import androidx.compose.material3.Icon
import de.networkxxiii.fernseher.shell.ProgrammeRoute
import de.networkxxiii.fernseher.shell.uiLanguage
import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

object ProgrammeTags {
    const val SCREEN = "screen_programme"
    const val BACK = "programme_back"
    const val TITLE = "programme_title"
    const val PLANNED_BEFORE = "programme_planned_before"
    const val STATUS = "programme_status"
    const val RETRY = "programme_retry"
    const val MEDIA = "programme_media"
    const val AIRINGS = "programme_airings"
    const val SHARE = "programme_share"
    fun play(media: Long) = "programme_play_$media"
    fun open(media: Long) = "programme_open_$media"
    fun download(media: Long) = "programme_download_$media"
    fun quality(media: Long, quality: String) = "programme_quality_${media}_$quality"
    fun downloading(media: Long) = "programme_downloading_$media"
    fun downloadPlay(id: Long) = "programme_download_play_$id"
    fun downloadSave(id: Long) = "programme_download_save_$id"
    const val SIGN_IN_FOR_DOWNLOADS = "programme_sign_in_for_downloads"
    const val EARLIER = "programme_earlier"
    const val PICK = "programme_pick"
    const val IMPORTANT = "programme_important"
    const val TO_PLANNER = "programme_to_planner"
    const val CHANNEL = "programme_channel"
    fun airing(event: Long) = "programme_airing_$event"
    fun review(site: String) = "programme_review_$site"
}

/** The website shows the newest ten earlier airings; the API sends up to fifty. */
private const val EARLIER_SHOWN = 10
private const val EARLIER_CAP = 50

/** Why the details from the server are missing. */
enum class DetailError { Offline, NotFound, RateLimited, Server }

/** The details: loading, loaded, or missing for a reason. */
sealed interface Details {
    data object Loading : Details
    data class Loaded(val detail: ApiEventDetail) : Details
    data class Missing(val error: DetailError) : Details
}

private fun Throwable.toDetailError(): DetailError = when (this) {
    is ApiException -> when (status) {
        404 -> DetailError.NotFound
        429 -> DetailError.RateLimited
        else -> DetailError.Server
    }
    is SerializationException -> DetailError.Server
    else -> DetailError.Offline
}

/** The programme from the cache at once, then its details (Mediathek, airings, reviews) from the API. */
class ProgrammeViewModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    private val route = handle.toRoute<ProgrammeRoute>()
    val id = route.id

    /** Opened to play the Mediathek (from a reminder), and not played yet; survives rotation. */
    private var autoplay: Boolean
        get() = route.play && handle.get<Boolean>(AUTOPLAYED) != true
        set(value) {
            handle[AUTOPLAYED] = !value
        }

    /** What to play, once, when the page was opened to play: [media] null when no entry has a stream (yet). */
    class Autoplay(val media: Long?)

    /** The Mediathek entry to play now, once: when the page was opened to play and the details are in. */
    fun takeAutoplay(details: Details): Autoplay? {
        if (!autoplay) return null
        val media = (details as? Details.Loaded)?.detail?.media ?: return null
        autoplay = false
        // As the page's "Play": an entry with streams, the one matched to this airing first.
        val playable = media.filter { it.streams.isNotEmpty() }
        return Autoplay((playable.firstOrNull { it.kind == "airing" } ?: playable.firstOrNull())?.id)
    }

    val cached: StateFlow<Programme?> = flow { emit(data.guide.programme(id)) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _details = MutableStateFlow<Details>(Details.Loading)
    val details: StateFlow<Details> = _details.asStateFlow()

    /** Channel names by variant slug, for the airings and the parallel channels. */
    val names: StateFlow<Map<String, String>> = data.guide.channels
        .map { list -> list.flatMap { c -> c.variants.map { it.slug to it.name } }.toMap() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    init {
        load()
    }

    fun load() {
        _details.value = Details.Loading
        viewModelScope.launch {
            _details.value = try {
                Details.Loaded(data.api.event(id))
            } catch (e: IOException) {
                Details.Missing(e.toDetailError())
            } catch (e: SerializationException) {
                Details.Missing(e.toDetailError())
            }
        }
    }

    fun genres(lang: String): Flow<List<Genre>> = data.guide.genres(lang)

    /** This programme's pick, if it is picked. */
    val pick: StateFlow<Pick?> = data.planner.picks.map { list -> list.firstOrNull { it.event == id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun pick(on: Boolean) = data.planner.setPicked(id, on)

    fun important(on: Boolean) = data.planner.setImportant(id, on)

    /** Downloads to Televisor of this programme's Mediathek entries (M8.5), signed in. */
    val actions = LibraryActions(viewModelScope, data.library)

    /** Whether the account may download to Televisor (its grant), as last read. */
    val downloadsAllowed: StateFlow<Boolean> = data.library.allowed

    val signedIn: StateFlow<Boolean> = data.account.state.map { it is AccountState.SignedIn }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), data.account.state.value is AccountState.SignedIn)

    private val downloadLists = mutableMapOf<String, StateFlow<Shelf<ApiDownloadList>>>()

    /** The person's downloads of these entries, kept across a turned screen. */
    fun downloads(lang: String, media: List<Long>): StateFlow<Shelf<ApiDownloadList>> = downloadLists.getOrPut("$lang|$media") {
        data.library.downloads(lang, media).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Shelf.Loading)
    }

    private companion object {
        const val AUTOPLAYED = "autoplayed"
    }

    /** The stream to hand to a player: the all-language one where the broadcaster has it. */
    suspend fun stream(mediaId: Long): Result<String> = try {
        Result.success(data.api.stream(mediaId).url)
    } catch (e: IOException) {
        Result.failure(e)
    } catch (e: SerializationException) {
        Result.failure(e)
    }
}

/** What the page shows of a programme: from the details when they are there, else from the cache. */
/** "Tatort · So 13.12. 20:15 · Das Erste" and the programme's website link, for the share sheet. */
private fun shareText(b: Basics, names: Map<String, String>, lang: String, now: Instant): String {
    val line = listOf(
        b.title,
        Formats.day(Formats.calendarDay(b.start), lang, Formats.calendarDay(now)) + " " + Formats.hm(b.start),
        names[b.channel] ?: b.channel,
    ).joinToString(" · ")
    return line + "\n" + Share.programmeUrl(b.programme.id)
}

private data class Basics(
    val channel: String,
    val start: Instant,
    val end: Instant,
    val title: String,
    val subtitle: String,
    val description: String,
    val genre: String?,
    val programme: Programme,
)

private fun ApiEventDetail.basics() = Basics(
    channel, start, end, title, subtitle, description, genre,
    Programme(id, channel, start, end, title, subtitle, description, genre, flags.toSet(), minAge, mediathek, group),
)

private fun Programme.basics() = Basics(channel, start, end, title, subtitle, description, genre, this)

@Composable
fun ProgrammeScreen(
    now: Instant,
    onBack: () -> Unit,
    onProgramme: (Long) -> Unit,
    onChannel: (String, java.time.LocalDate) -> Unit,
    onPlanner: () -> Unit = {},
    onDownloads: () -> Unit = {},
    onPast: (java.time.LocalDate) -> Unit = {},
    vm: ProgrammeViewModel = viewModel(),
) {
    val cached by vm.cached.collectAsStateWithLifecycle()
    val pick by vm.pick.collectAsStateWithLifecycle()
    val details by vm.details.collectAsStateWithLifecycle()
    val names by vm.names.collectAsStateWithLifecycle()
    val lang = uiLanguage()
    val genreFlow = remember(lang) { vm.genres(lang) }
    val genres by genreFlow.collectAsStateWithLifecycle(emptyList())
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Per Mediathek entry: fetching, or the last message about it.
    val playing = remember { mutableStateMapOf<Long, Int?>() }
    val onPlay: (Long) -> Unit = { mediaId ->
        playing[mediaId] = R.string.programme_play_busy
        scope.launch {
            playing[mediaId] = vm.stream(mediaId).fold(
                onSuccess = { url -> if (play(context, url)) null else R.string.programme_no_player },
                onFailure = { R.string.programme_play_failed },
            )
        }
    }
    // Opened from a reminder's "Play in the Mediathek": play as soon as the entries are known.
    LaunchedEffect(details) {
        val autoplay = vm.takeAutoplay(details) ?: return@LaunchedEffect
        // Not online yet (the reminder only expects it): say so rather than do nothing.
        autoplay.media?.let(onPlay) ?: Toast.makeText(context, R.string.programme_autoplay_missing, Toast.LENGTH_LONG).show()
    }
    // The person's downloads of these Mediathek entries, while signed in (they look again while one runs).
    val signedIn by vm.signedIn.collectAsStateWithLifecycle()
    // Signed in without the grant for downloads: nothing of them on the page (not even the sign-in note).
    val allowed by vm.downloadsAllowed.collectAsStateWithLifecycle()
    val mediaIds = (details as? Details.Loaded)?.detail?.media.orEmpty().take(6).map { it.id }
    val downloadFlow = remember(lang, mediaIds, signedIn) {
        if (signedIn && mediaIds.isNotEmpty()) vm.downloads(lang, mediaIds) else flowOf(Shelf.SignedOut)
    }
    val downloadShelf by downloadFlow.collectAsStateWithLifecycle(Shelf.Loading)
    val downloadProblem by vm.actions.problem.collectAsStateWithLifecycle()
    val downloadBusy by vm.actions.busy.collectAsStateWithLifecycle()
    Handouts(vm.actions.handouts)
    val have = when (val s = downloadShelf) {
        is Shelf.Ready -> s.value.downloads
        is Shelf.Failed -> s.last?.downloads.orEmpty()
        else -> emptyList()
    }.groupBy { it.media }
    ProgrammeContent(
        downloads = if (signedIn && !allowed) null else MediaDownloads(
            signedIn = signedIn,
            have = have,
            busy = downloadBusy,
            problem = downloadProblem,
            onStart = { media, quality -> vm.actions.start(lang, media, quality, vm.id) },
            onPlay = { vm.actions.play(lang, it) },
            onSave = { vm.actions.save(lang, it) },
            onList = onDownloads,
        ),
        cached = cached,
        details = details,
        names = names,
        genres = genres.associateBy { it.code },
        now = now,
        playState = playing,
        onBack = onBack,
        onRetry = vm::load,
        onProgramme = onProgramme,
        onChannel = onChannel,
        pick = pick,
        onPick = vm::pick,
        onImportant = vm::important,
        onPlanner = onPlanner,
        onPast = onPast,
        onOpen = { url -> openLink(context, url) },
        onPlay = onPlay,
        onShare = { text, subject -> Share.send(context, text, subject) },
    )
}

/** Hands a stream to a video player; false when no app on the device can play it. */
private fun play(context: Context, url: String): Boolean {
    val type = if (url.substringBefore('?').endsWith(".m3u8")) "application/vnd.apple.mpegurl" else "video/mp4"
    // In the app's own task when started from the activity, so Back from the player returns here.
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(url.toUri(), type)
    if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}

/** Opens an https link (Mediathek page, review) in the browser. */
private fun openLink(context: Context, url: String) {
    if (!url.startsWith("https://")) return
    try {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri())
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No browser: nothing to open it with.
    }
}

/** The programme page (the website's `event.html`). */
@Composable
fun ProgrammeContent(
    cached: Programme?,
    details: Details,
    names: Map<String, String>,
    genres: Map<String, Genre>,
    now: Instant,
    playState: Map<Long, Int?>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onProgramme: (Long) -> Unit,
    onChannel: (String, java.time.LocalDate) -> Unit,
    onOpen: (String) -> Unit,
    onPlay: (Long) -> Unit,
    pick: Pick? = null,
    onPick: ((Boolean) -> Unit)? = null,
    onImportant: (Boolean) -> Unit = {},
    onPlanner: () -> Unit = {},
    onShare: ((text: String, subject: String) -> Unit)? = null,
    downloads: MediaDownloads? = null,
    onPast: (java.time.LocalDate) -> Unit = {},
) {
    val lang = uiLanguage()
    val today = BroadcastDay.of(now)
    val detail = (details as? Details.Loaded)?.detail
    val basics = detail?.basics() ?: cached?.basics()
    // Shown dates are calendar days in Berlin, as on the website (00:30 on Thursday says Thursday);
    // the broadcast day only picks the channel page's day.
    fun moment(t: Instant) = Formats.moment(t, lang, now)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .testTag(ProgrammeTags.SCREEN)
            .padding(start = Spacing.L, end = Spacing.L, top = Spacing.S, bottom = Spacing.Xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.M),
    ) {
        val back = stringResource(R.string.channel_back)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(48.dp)
                    .clickable(role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = back }
                    .testTag(ProgrammeTags.BACK),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text("◂", style = MaterialTheme.typography.titleLarge, color = StationColors.Steel)
            }
            Spacer(Modifier.weight(1f))
            // A website link: it opens the app where it is installed, the website everywhere else.
            if (basics != null && onShare != null) {
                val shareLabel = stringResource(R.string.programme_share_label, basics.title)
                val text = shareText(basics, names, lang, now)
                StationButton(
                    stringResource(R.string.programme_share),
                    onClick = { onShare(text, basics.title) },
                    Modifier
                        .semantics { contentDescription = shareLabel }
                        .testTag(ProgrammeTags.SHARE),
                    kind = ButtonKind.Ghost,
                )
            }
        }

        if (basics != null) {
            val p = basics.programme
            val minutes = Duration.between(basics.start, basics.end).toMinutes().toInt()
            val day = BroadcastDay.of(basics.start)
            Text(
                listOf(
                    names[basics.channel] ?: basics.channel,
                    Formats.day(Formats.calendarDay(basics.start), lang, Formats.calendarDay(now)),
                    Formats.hm(basics.start) + "–" + Formats.hm(basics.end),
                    pluralStringResource(R.plurals.programme_minutes, minutes, minutes),
                ).joinToString(" · ").uppercaseForUi(),
                style = MonoSmall,
                color = StationColors.Steel,
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .clickable(role = Role.Button) { onChannel(basics.channel, day) }
                    .testTag(ProgrammeTags.CHANNEL)
                    .padding(vertical = Spacing.Xs),
            )
            Text(
                basics.title,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier
                    .semantics { heading() }
                    .testTag(ProgrammeTags.TITLE),
            )
            if (basics.subtitle.isNotEmpty()) {
                Text(basics.subtitle, style = MaterialTheme.typography.titleMedium, color = StationColors.TextMuted)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (p.isOnAir(now)) OnAirLamp()
                FlagChips(p.copy(mediathek = detail?.media?.isNotEmpty() ?: p.mediathek))
                basics.genre?.let { genres[it] }?.let { InfoChip(it.label) }
                p.minAge?.let { age ->
                    val spoken = stringResource(R.string.programme_min_age_label, age)
                    InfoChip(stringResource(R.string.programme_min_age, age), Modifier.semantics { contentDescription = spoken })
                }
            }
        }

        if (detail != null) {
            val removed = detail.removed
            val confirmed = detail.lastConfirmed
            when {
                removed != null -> Notice(stringResource(R.string.programme_removed, moment(removed)), warning = true)
                !detail.end.isAfter(now) && confirmed != null &&
                    confirmed.isBefore(detail.start.minus(DataStatus.STALE_AFTER)) ->
                    Notice(stringResource(R.string.programme_unconfirmed, moment(confirmed)), warning = true)
                !detail.end.isAfter(now) && confirmed != null -> Text(
                    stringResource(R.string.programme_confirmed, moment(confirmed)),
                    style = MaterialTheme.typography.bodySmall,
                    color = StationColors.TextMuted,
                )
            }
            if (detail.parallel.isNotEmpty()) {
                Text(
                    stringResource(R.string.programme_parallel) + " " + detail.parallel.joinToString(", ") { names[it] ?: it },
                    style = MaterialTheme.typography.bodySmall,
                    color = StationColors.TextMuted,
                )
            }
        }

        // The website's planner buttons, while the programme has not ended.
        if (basics != null && onPick != null && basics.end.isAfter(now)) {
            PickRow(pick, onPick, onImportant, onPlanner)
        }

        // The website's note under the planner buttons: when the same programme was planned before
        // (signed in, from past plans); it opens that day of past plans.
        (detail?.id ?: cached?.id)?.let { id -> plannedBefore(id) }?.let { seen ->
            Row(
                Modifier
                    .clickable(role = Role.Button) { onPast(BroadcastDay.of(seen)) }
                    .padding(vertical = Spacing.Xs)
                    .testTag(ProgrammeTags.PLANNED_BEFORE),
                horizontalArrangement = Arrangement.spacedBy(Spacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AgainIcon, contentDescription = null, tint = StationColors.TextMuted, modifier = Modifier.size(12.dp))
                Text(
                    stringResource(R.string.planned_before_line, moment(seen)),
                    style = MaterialTheme.typography.bodySmall,
                    color = StationColors.Steel,
                )
            }
        }

        if (basics != null) {
            if (basics.description.isNotEmpty()) {
                Text(basics.description, style = MaterialTheme.typography.bodyLarge, color = StationColors.Text)
            } else if (detail != null) {
                Text(stringResource(R.string.programme_no_description), style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
            }
        }

        when (details) {
            Details.Loading -> Text(
                stringResource(R.string.programme_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = StationColors.TextMuted,
                modifier = Modifier.testTag(ProgrammeTags.STATUS),
            )
            is Details.Missing -> Column(
                Modifier.testTag(ProgrammeTags.STATUS),
                verticalArrangement = Arrangement.spacedBy(Spacing.S),
            ) {
                val text = when (details.error) {
                    DetailError.Offline -> R.string.programme_offline
                    DetailError.NotFound -> R.string.programme_gone
                    DetailError.RateLimited, DetailError.Server -> R.string.programme_failed
                }
                Notice(stringResource(text), warning = details.error != DetailError.Offline)
                if (details.error != DetailError.NotFound) {
                    StationButton(
                        stringResource(R.string.programme_retry),
                        onClick = onRetry,
                        kind = ButtonKind.Secondary,
                        modifier = Modifier.testTag(ProgrammeTags.RETRY),
                    )
                }
            }
            is Details.Loaded -> {
                MediaCard(details.detail.media, playState, onOpen, onPlay, downloads)
                if (details.detail.reviews.isNotEmpty()) {
                    StationCard(Modifier.fillMaxWidth()) {
                        CardHeading(stringResource(R.string.programme_reviews))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S)) {
                            details.detail.reviews.forEach { r ->
                                StationButton("${r.site} ↗", onClick = { onOpen(r.url) }, Modifier.testTag(ProgrammeTags.review(r.site)), kind = ButtonKind.Ghost)
                            }
                        }
                        Text(stringResource(R.string.programme_reviews_note), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
                    }
                }
                AiringsCard(
                    stringResource(R.string.programme_other_airings),
                    details.detail.otherAirings,
                    empty = stringResource(
                        if (details.detail.earlierAirings.isEmpty()) R.string.programme_no_other_airing else R.string.programme_no_later_airing,
                    ),
                    names = names,
                    moment = ::moment,
                    onProgramme = onProgramme,
                    modifier = Modifier.testTag(ProgrammeTags.AIRINGS),
                )
                val earlier = details.detail.earlierAirings
                if (earlier.isNotEmpty()) {
                    AiringsCard(
                        stringResource(R.string.programme_earlier_airings),
                        earlier.take(EARLIER_SHOWN),
                        empty = "",
                        names = names,
                        moment = ::moment,
                        onProgramme = onProgramme,
                        modifier = Modifier.testTag(ProgrammeTags.EARLIER),
                        // The website's note; the API sends at most EARLIER_CAP, so beyond that "50+".
                        note = if (earlier.size > EARLIER_SHOWN) {
                            stringResource(
                                R.string.programme_earlier_newest,
                                EARLIER_SHOWN.toString(),
                                if (earlier.size >= EARLIER_CAP) "$EARLIER_CAP+" else earlier.size.toString(),
                            )
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}

/** "+ Plan" / "✓ In the planner"; once picked, the ★ and the way to the planner. */
@Composable
private fun PickRow(pick: Pick?, onPick: (Boolean) -> Unit, onImportant: (Boolean) -> Unit, onPlanner: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
        val picked = pick != null
        StationButton(
            if (picked) "✓ " + stringResource(R.string.pick_in_planner) else "+ " + stringResource(R.string.pick_plan),
            onClick = { onPick(!picked) },
            Modifier
                .toggleableState(picked)
                .testTag(ProgrammeTags.PICK),
            kind = if (picked) ButtonKind.Primary else ButtonKind.Secondary,
        )
        if (pick != null) {
            StationButton(
                if (pick.important) "★ " + stringResource(R.string.pick_important) else "☆ " + stringResource(R.string.pick_mark_important),
                onClick = { onImportant(!pick.important) },
                Modifier
                    .toggleableState(pick.important)
                    .testTag(ProgrammeTags.IMPORTANT),
                kind = if (pick.important) ButtonKind.Secondary else ButtonKind.Ghost,
            )
            StationButton(stringResource(R.string.pick_to_planner) + " ▸", onClick = onPlanner, Modifier.testTag(ProgrammeTags.TO_PLANNER), kind = ButtonKind.Ghost)
        }
    }
}

/** The website's `aria-pressed`: TalkBack hears the button as on or off. */
private fun Modifier.toggleableState(on: Boolean) = semantics {
    toggleableState = if (on) androidx.compose.ui.state.ToggleableState.On else androidx.compose.ui.state.ToggleableState.Off
}

@Composable
private fun CardHeading(text: String) {
    Text(text.uppercaseForUi(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
}

/** The Mediathek entries (at most six, as on the website): play the stream or open the page. */
@Composable
private fun MediaCard(
    media: List<ApiMedia>,
    playState: Map<Long, Int?>,
    onOpen: (String) -> Unit,
    onPlay: (Long) -> Unit,
    downloads: MediaDownloads? = null,
) {
    StationCard(Modifier.fillMaxWidth().testTag(ProgrammeTags.MEDIA)) {
        CardHeading(stringResource(R.string.mediathek))
        if (media.isEmpty()) {
            Text(stringResource(R.string.programme_no_media), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
        }
        media.take(6).forEachIndexed { i, m ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(StationColors.Line))
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                val minutes = m.durationS?.let { Math.round(it / 60.0).toInt() }
                Text(
                    listOfNotNull(m.sender.ifEmpty { null }, minutes?.let { pluralStringResource(R.plurals.programme_minutes, it, it) }).joinToString(" · "),
                    style = MonoSmall,
                    color = StationColors.TextMuted,
                )
                val title = if (m.topic.isNotEmpty() && m.title.isNotEmpty() && m.title != m.topic) "${m.topic} – ${m.title}" else m.topic.ifEmpty { m.title }
                Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
                if (m.flags.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                        m.flags.forEach { f -> InfoChip(MEDIA_FLAGS[f]?.let { stringResource(it) } ?: SHORT_FLAGS[f] ?: f) }
                    }
                }
                if (m.kind != "airing") {
                    Text(stringResource(R.string.programme_media_other_airing), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
                }
                if (m.geo != null) {
                    Text(stringResource(R.string.programme_geo, m.geo!!.replace("-", ", ")), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                    val state = playState[m.id]
                    if (m.streams.isNotEmpty()) {
                        StationButton(
                            "▶ " + stringResource(R.string.programme_play),
                            onClick = { onPlay(m.id) },
                            enabled = state != R.string.programme_play_busy,
                            modifier = Modifier.testTag(ProgrammeTags.play(m.id)),
                        )
                    }
                    if (m.website.startsWith("https://")) {
                        StationButton(
                            stringResource(R.string.programme_open_mediathek) + " ↗",
                            onClick = { onOpen(m.website) },
                            kind = ButtonKind.Secondary,
                            modifier = Modifier.testTag(ProgrammeTags.open(m.id)),
                        )
                    }
                }
                playState[m.id]?.let { msg ->
                    if (msg == R.string.programme_play_busy) {
                        Text(stringResource(msg), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
                    } else {
                        Notice(stringResource(msg), warning = true)
                    }
                }
                if (downloads != null && downloads.signedIn) MediaDownloadRow(m, downloads)
            }
        }
        if (downloads != null && !downloads.signedIn && media.take(6).any { it.downloads.isNotEmpty() }) {
            Text(
                stringResource(R.string.library_sign_in_needed),
                style = MaterialTheme.typography.bodySmall,
                color = StationColors.TextMuted,
                modifier = Modifier.testTag(ProgrammeTags.SIGN_IN_FOR_DOWNLOADS),
            )
        }
    }
}

/** The person's downloads of the page's Mediathek entries, and what can be done with them (M8.5). */
class MediaDownloads(
    val signedIn: Boolean,
    val have: Map<Long?, List<ApiDownload>>,
    val busy: Set<Long>,
    val problem: Problem?,
    val onStart: (media: Long, quality: String) -> Unit,
    val onPlay: (ApiDownload) -> Unit,
    val onSave: (ApiDownload) -> Unit,
    val onList: () -> Unit,
)

/** As on the website's programme page: a finished download to play or save, one under way, or the choice of quality. */
@Composable
private fun MediaDownloadRow(m: ApiMedia, downloads: MediaDownloads) {
    val lang = uiLanguage()
    val have = downloads.have[m.id].orEmpty()
    have.forEach { d ->
        if (d.status == ApiDownload.DONE) {
            // Apart from the stream's "Play" above: this is the copy in Televisor.
            Text(
                (stringResource(R.string.library_in_televisor) + " · " + qualityName(d.quality) + " · " + LibraryText.size(d.bytesDone, lang)).uppercaseForUi(),
                style = MonoSmall,
                color = StationColors.TextMuted,
                modifier = Modifier.padding(top = Spacing.Xs),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                StationButton("▶ " + stringResource(R.string.library_play), { downloads.onPlay(d) }, Modifier.testTag(ProgrammeTags.downloadPlay(d.id)), kind = ButtonKind.Secondary, enabled = d.id !in downloads.busy)
                StationButton(stringResource(R.string.library_save), { downloads.onSave(d) }, Modifier.testTag(ProgrammeTags.downloadSave(d.id)), kind = ButtonKind.Secondary, enabled = d.id !in downloads.busy)
            }
        } else {
            val text = if (d.active) stringResource(R.string.library_downloading, qualityName(d.quality))
            else qualityName(d.quality) + ": " + downloadStatusName(d.status)
            Text(
                "$text ▸",
                style = MaterialTheme.typography.bodySmall,
                color = if (d.active) StationColors.Steel else StationColors.Amber,
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = downloads.onList)
                    .padding(vertical = Spacing.Xs)
                    .testTag(ProgrammeTags.downloading(m.id)),
            )
        }
    }
    if (have.isEmpty() && m.downloads.isNotEmpty()) {
        var quality by rememberSaveable(m.id) { mutableStateOf(m.downloads.first()) }
        if (quality !in m.downloads) quality = m.downloads.first()
        if (m.downloads.size > 1) {
            SegmentedControl(
                m.downloads.map { q ->
                    Segment(
                        qualityName(q), { quality = q }, selected = q == quality,
                        description = stringResource(R.string.library_quality) + ": " + qualityName(q),
                        tag = ProgrammeTags.quality(m.id, q),
                    )
                },
                choice = true,
            )
        }
        val label = stringResource(R.string.library_download_quality, qualityName(quality))
        StationButton(
            "↓ " + stringResource(R.string.library_download_to),
            { downloads.onStart(m.id, quality) },
            Modifier
                .semantics { contentDescription = label }
                .testTag(ProgrammeTags.download(m.id)),
            kind = ButtonKind.Secondary,
            enabled = mediaKey(m.id) !in downloads.busy,
        )
    } else if (have.isEmpty() && m.streams.isNotEmpty()) {
        Text(stringResource(R.string.library_stream_only), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
    }
    downloads.problem?.takeIf { it.about == mediaKey(m.id) || have.any { d -> d.id == it.about } }?.let {
        Text(it.no.text(), style = MaterialTheme.typography.bodySmall, color = StationColors.Amber)
    }
}

private val SHORT_FLAGS = mapOf("audio_description" to "AD", "sign_language" to "DGS", "subtitles" to "UT", "original_version" to "OV")
private val MEDIA_FLAGS = mapOf("clear_speech" to R.string.flag_clear_speech)

@Composable
private fun AiringsCard(
    heading: String,
    airings: List<ApiAiring>,
    empty: String,
    names: Map<String, String>,
    moment: (Instant) -> String,
    onProgramme: (Long) -> Unit,
    modifier: Modifier = Modifier,
    note: String? = null,
) {
    StationCard(modifier.fillMaxWidth()) {
        CardHeading(heading)
        if (airings.isEmpty()) {
            Text(empty, style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
        }
        airings.forEach { a ->
            val first = a.events.firstOrNull() ?: return@forEach
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button) { onProgramme(first) }
                    .semantics(mergeDescendants = true) { }
                    .testTag(ProgrammeTags.airing(first)),
                horizontalArrangement = Arrangement.spacedBy(Spacing.M),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(moment(a.start), style = TimeText, color = StationColors.Steel)
                val channel = a.channels.firstOrNull()?.let { names[it] ?: it }.orEmpty()
                Text(channel, style = MaterialTheme.typography.bodyMedium, color = StationColors.Text)
                if (a.channels.size > 1) {
                    Text(
                        stringResource(R.string.programme_more_channels, a.channels.size - 1),
                        style = MaterialTheme.typography.bodySmall,
                        color = StationColors.TextMuted,
                    )
                }
            }
        }
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
    }
}
