package de.networkxxiii.fernseher.library

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.api.ApiClip
import de.networkxxiii.fernseher.core.api.ApiClipList
import de.networkxxiii.fernseher.core.api.ApiDownload
import de.networkxxiii.fernseher.core.api.ApiDownloadList
import de.networkxxiii.fernseher.core.data.ClipTimes
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Shelf
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.ChipTone
import de.networkxxiii.fernseher.core.ui.InfoChip
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TestCard
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.shell.uiLanguage
import java.time.Instant
import kotlinx.coroutines.flow.Flow

object LibraryTags {
    const val DOWNLOADS = "screen_downloads"
    const val CLIPS = "screen_clips"
    const val BACK = "library_back"
    const val STORAGE = "library_storage"
    const val EMPTY = "library_empty"
    const val SIGNED_OUT = "library_signed_out"
    const val NOT_ALLOWED = "library_not_allowed"
    const val PROBLEM = "library_problem"
    const val REFRESH = "library_refresh"
    const val RELOAD = "library_reload"
    const val TO_CLIPS = "library_to_clips"
    const val TO_DOWNLOADS = "library_to_downloads"
    fun download(id: Long) = "download_$id"
    fun play(id: Long) = "download_play_$id"
    fun cut(id: Long) = "download_cut_$id"
    fun save(id: Long) = "download_save_$id"
    fun retry(id: Long) = "download_retry_$id"
    fun delete(id: Long) = "download_delete_$id"
    fun clip(id: Long) = "clip_$id"
    fun clipPlay(id: Long, position: Int) = "clip_play_${id}_$position"
    fun clipSave(id: Long, position: Int) = "clip_save_${id}_$position"
    fun clipSend(id: Long) = "clip_send_$id"
    fun clipRetry(id: Long) = "clip_retry_$id"
    fun clipDelete(id: Long) = "clip_delete_$id"
    fun catbird(id: Long) = "clip_catbird_$id"
}

/** Hands the files the actions fetched links for to the device, saying so where nothing can take them. */
@Composable
fun Handouts(handouts: Flow<Handout>) {
    val context = LocalContext.current
    LaunchedEffect(handouts) {
        handouts.collect { handout ->
            when (handout) {
                is Handout.Play -> if (!LibraryFiles.play(context, handout.url, handout.type)) {
                    Toast.makeText(context, R.string.library_no_player, Toast.LENGTH_LONG).show()
                }
                is Handout.Save -> if (LibraryFiles.save(context, handout.url, handout.name)) {
                    Toast.makeText(context, R.string.library_saving, Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

/** The website's downloads page: the person's films in Televisor, their state and what can be done with them. */
@Composable
fun DownloadsScreen(
    now: Instant,
    onBack: () -> Unit,
    onProgramme: (Long) -> Unit,
    onCut: (Long) -> Unit,
    onClips: () -> Unit,
    vm: LibraryViewModel = viewModel(),
) {
    val lang = uiLanguage()
    val flow = remember(lang) { vm.downloads(lang) }
    val shelf by flow.collectAsStateWithLifecycle(Shelf.Loading)
    val problem by vm.actions.problem.collectAsStateWithLifecycle()
    val busy by vm.actions.busy.collectAsStateWithLifecycle()
    Handouts(vm.actions.handouts)
    DownloadsContent(
        shelf, now, problem, busy, onBack, onProgramme, onCut, onClips,
        onReload = vm::reload,
        onPlay = { vm.actions.play(lang, it) },
        onSave = { vm.actions.save(lang, it) },
        onRetry = { vm.actions.retry(lang, it) },
        onDelete = { vm.actions.delete(lang, it) },
    )
}

@Composable
fun DownloadsContent(
    shelf: Shelf<ApiDownloadList>,
    now: Instant,
    problem: Problem?,
    busy: Set<Long>,
    onBack: () -> Unit,
    onProgramme: (Long) -> Unit,
    onCut: (Long) -> Unit,
    onClips: () -> Unit,
    onPlay: (ApiDownload) -> Unit,
    onSave: (ApiDownload) -> Unit,
    onRetry: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onReload: () -> Unit = {},
) {
    val lang = uiLanguage()
    val list = shelf.value()
    LazyColumn(Modifier.fillMaxSize().testTag(LibraryTags.DOWNLOADS)) {
        item(key = "head") {
            Head(stringResource(R.string.library_downloads), onBack) {
                list?.let { Storage(it, lang) }
                if (shelf !is Shelf.NotAllowed) StationButton(stringResource(R.string.library_clips) + " ▸", onClips, Modifier.testTag(LibraryTags.TO_CLIPS), kind = ButtonKind.Ghost)
            }
        }
        val listed = list?.downloads.orEmpty().map { it.id }.toSet()
        item(key = "state") {
            ShelfState(shelf, problem?.takeIf { it.about !in listed }, empty = list?.downloads?.isEmpty() == true, emptyText = R.string.library_no_downloads, onReload)
        }
        items(list?.downloads.orEmpty(), key = { it.id }) { d ->
            DownloadRow(d, lang, now, d.id in busy, problem?.takeIf { it.about == d.id }, onProgramme, onCut, onPlay, onSave, onRetry, onDelete)
        }
        if (list?.downloads?.any { it.active } == true) {
            item(key = "refresh") { RefreshNote(R.string.library_downloads_refresh) }
        }
    }
}

/** The website's clips page: the parts the person cut, their files, and sending them to Catbird. */
@Composable
fun ClipsScreen(
    now: Instant,
    onBack: () -> Unit,
    onProgramme: (Long) -> Unit,
    onDownloads: () -> Unit,
    vm: LibraryViewModel = viewModel(),
) {
    val lang = uiLanguage()
    val context = LocalContext.current
    val flow = remember(lang) { vm.clips(lang) }
    val shelf by flow.collectAsStateWithLifecycle(Shelf.Loading)
    val problem by vm.actions.problem.collectAsStateWithLifecycle()
    val busy by vm.actions.busy.collectAsStateWithLifecycle()
    Handouts(vm.actions.handouts)
    ClipsContent(
        shelf, now, problem, busy, onBack, onProgramme, onDownloads,
        onReload = vm::reload,
        onPlay = { c, p -> vm.actions.playClip(lang, c, p) },
        onSave = { c, p -> vm.actions.saveClip(lang, c, p) },
        onSend = { vm.actions.send(lang, it) },
        onRetry = { vm.actions.retryClip(lang, it) },
        onDelete = { vm.actions.deleteClip(lang, it) },
        onCatbird = { openHttps(context, it) },
    )
}

@Composable
fun ClipsContent(
    shelf: Shelf<ApiClipList>,
    now: Instant,
    problem: Problem?,
    busy: Set<Long>,
    onBack: () -> Unit,
    onProgramme: (Long) -> Unit,
    onDownloads: () -> Unit,
    onPlay: (ApiClip, Int) -> Unit,
    onSave: (ApiClip, Int) -> Unit,
    onSend: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onCatbird: (String) -> Unit,
    onReload: () -> Unit = {},
) {
    val lang = uiLanguage()
    val list = shelf.value()
    LazyColumn(Modifier.fillMaxSize().testTag(LibraryTags.CLIPS)) {
        item(key = "head") {
            Head(stringResource(R.string.library_clips), onBack) {
                if (shelf !is Shelf.NotAllowed) {
                    Text(stringResource(R.string.library_clips_intro), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
                    StationButton(stringResource(R.string.library_downloads) + " ▸", onDownloads, Modifier.testTag(LibraryTags.TO_DOWNLOADS), kind = ButtonKind.Ghost)
                }
            }
        }
        val listed = list?.clips.orEmpty().map { it.id }.toSet()
        item(key = "state") {
            ShelfState(shelf, problem?.takeIf { it.about !in listed }, empty = list?.clips?.isEmpty() == true, emptyText = R.string.library_no_clips, onReload)
        }
        items(list?.clips.orEmpty(), key = { it.id }) { c ->
            ClipRow(
                c, list?.canSend == true, lang, now, c.id in busy, problem?.takeIf { it.about == c.id },
                onProgramme, onPlay, onSave, onSend, onRetry, onDelete, onCatbird,
            )
        }
        if (list?.clips?.any { it.active } == true) {
            item(key = "refresh") { RefreshNote(R.string.library_clips_refresh) }
        }
    }
}

private fun <T> Shelf<T>.value(): T? = when (this) {
    is Shelf.Ready -> value
    is Shelf.Failed -> last
    else -> null
}

@Composable
private fun Head(title: String, onBack: () -> Unit, extra: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.padding(start = Spacing.L, end = Spacing.L, top = Spacing.S, bottom = Spacing.M),
        verticalArrangement = Arrangement.spacedBy(Spacing.S),
    ) {
        val back = stringResource(R.string.library_back)
        Box(
            Modifier
                .size(48.dp)
                .clickable(role = Role.Button, onClick = onBack)
                .semantics { contentDescription = back }
                .testTag(LibraryTags.BACK),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text("◂", style = MaterialTheme.typography.titleLarge, color = StationColors.Steel)
        }
        Text(title.uppercaseForUi(), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        extra()
    }
}

/** "Storage: 1.4 GB / 50 GB · free on disk 120 GB": used and free are readings, in the reading colour; the quota is a limit. */
@Composable
private fun Storage(list: ApiDownloadList, lang: String) {
    val used = LibraryText.size(list.used, lang)
    val quota = LibraryText.size(list.quota, lang)
    val template = stringResource(R.string.library_storage, "\u0001", "\u0002") +
        (list.free?.let { " · " + stringResource(R.string.library_storage_free, "\u0003") } ?: "")
    val readings = mapOf('\u0001' to used, '\u0003' to LibraryText.size(list.free, lang))
    val text = buildAnnotatedString {
        template.forEach { ch ->
            val reading = readings[ch]
            when {
                reading != null -> withStyle(SpanStyle(color = StationColors.Reading)) { append(reading) }
                ch == '\u0002' -> append(quota)
                else -> append(ch)
            }
        }
    }
    Text(text, style = MonoSmall, color = StationColors.TextMuted, modifier = Modifier.testTag(LibraryTags.STORAGE))
}

@Composable
private fun <T> ShelfState(shelf: Shelf<T>, problem: Problem?, empty: Boolean, emptyText: Int, onReload: () -> Unit) {
    Column(Modifier.padding(horizontal = Spacing.L), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
        // A refused action about the whole page (or an item no longer listed).
        problem?.let { Notice(it.no.text(), Modifier.fillMaxWidth().testTag(LibraryTags.PROBLEM), warning = true) }
        when (shelf) {
            Shelf.SignedOut -> TestCard(stringResource(R.string.library_sign_in_needed), Modifier.fillMaxWidth().testTag(LibraryTags.SIGNED_OUT))
            // The grant was taken away while the page was open (it is not offered without it).
            Shelf.NotAllowed -> TestCard(stringResource(R.string.library_not_allowed), Modifier.fillMaxWidth().testTag(LibraryTags.NOT_ALLOWED))
            Shelf.Loading -> Text("…", style = MonoSmall, color = StationColors.TextMuted)
            is Shelf.Failed -> {
                Notice(
                    shelf.message ?: stringResource(if (shelf.offline) R.string.library_offline else R.string.library_failed),
                    Modifier.fillMaxWidth(),
                    warning = true,
                )
                // It tries again by itself in half a minute; this is for now.
                StationButton(stringResource(R.string.library_retry), onReload, Modifier.testTag(LibraryTags.RELOAD), kind = ButtonKind.Secondary)
            }
            is Shelf.Ready -> if (empty) TestCard(stringResource(emptyText), Modifier.fillMaxWidth().testTag(LibraryTags.EMPTY))
        }
        if (shelf !is Shelf.SignedOut && shelf !is Shelf.NotAllowed) Box(Modifier.fillMaxWidth().height(1.dp).background(StationColors.Line))
    }
}

@Composable
private fun RefreshNote(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodySmall,
        color = StationColors.TextMuted,
        modifier = Modifier.padding(Spacing.L).testTag(LibraryTags.REFRESH),
    )
}

/** When it was asked for, as the website's lists: "Do 10.12. 09:15". */
@Composable
private fun Asked(t: Instant?, lang: String, now: Instant) {
    if (t == null) return
    Text(
        Formats.day(Formats.calendarDay(t), lang, Formats.calendarDay(now)) + " " + Formats.hm(t),
        style = MonoSmall,
        color = StationColors.TextMuted,
    )
}

@Composable
private fun Title(text: String, event: Long?, onProgramme: (Long) -> Unit) {
    val style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
    if (event != null) {
        Text(text, style = style, color = StationColors.Steel, modifier = Modifier.clickable(role = Role.Button) { onProgramme(event) })
    } else {
        Text(text, style = style)
    }
}

@Composable
private fun Row(tag: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().testTag(tag),
    ) {
        Column(Modifier.padding(horizontal = Spacing.L, vertical = Spacing.M), verticalArrangement = Arrangement.spacedBy(Spacing.Xs), content = content)
        Box(Modifier.fillMaxWidth().height(1.dp).background(StationColors.Line))
    }
}

private fun tone(status: String) = when (status) {
    ApiDownload.FAILED, ApiDownload.CANCELLED -> ChipTone.Warning
    ApiDownload.DONE -> ChipTone.Steel
    else -> ChipTone.Muted
}

@Composable
private fun DownloadRow(
    d: ApiDownload,
    lang: String,
    now: Instant,
    busy: Boolean,
    problem: Problem?,
    onProgramme: (Long) -> Unit,
    onCut: (Long) -> Unit,
    onPlay: (ApiDownload) -> Unit,
    onSave: (ApiDownload) -> Unit,
    onRetry: (Long) -> Unit,
    onDelete: (Long) -> Unit,
) = Row(LibraryTags.download(d.id)) {
    Asked(d.created, lang, now)
    Title(d.title, d.event, onProgramme)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
        if (d.sender.isNotEmpty()) Text(d.sender, style = MonoSmall, color = StationColors.TextMuted, modifier = Modifier.align(Alignment.CenterVertically))
        if (d.quality.isNotEmpty()) InfoChip(qualityName(d.quality))
        InfoChip(downloadStatusName(d.status), tone = tone(d.status))
        when (d.status) {
            ApiDownload.RUNNING -> Text(
                LibraryText.size(d.bytesDone, lang) + (d.bytesTotal?.let { " / " + LibraryText.size(it, lang) } ?: ""),
                style = MonoSmall,
                color = StationColors.Reading,
                modifier = Modifier.align(Alignment.CenterVertically),
            )
            ApiDownload.DONE -> Text(LibraryText.size(d.bytesDone, lang), style = MonoSmall, color = StationColors.TextMuted, modifier = Modifier.align(Alignment.CenterVertically))
        }
    }
    val total = d.bytesTotal
    if (d.status == ApiDownload.RUNNING && total != null && total > 0) {
        val fraction = (d.bytesDone.toFloat() / total).coerceIn(0f, 1f)
        val percent = stringResource(R.string.library_progress, Math.round(fraction * 100))
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = percent },
            color = StationColors.Reading,
            trackColor = StationColors.Line,
            drawStopIndicator = {},
        )
    }
    d.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = StationColors.Amber) }
    problem?.let { Text(it.no.text(), style = MaterialTheme.typography.bodySmall, color = StationColors.Amber) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
        if (d.status == ApiDownload.DONE) {
            StationButton("▶ " + stringResource(R.string.library_play), { onPlay(d) }, Modifier.testTag(LibraryTags.play(d.id)), enabled = !busy)
            StationButton("✂ " + stringResource(R.string.library_cut), { onCut(d.id) }, Modifier.testTag(LibraryTags.cut(d.id)), kind = ButtonKind.Secondary)
            StationButton(stringResource(R.string.library_save), { onSave(d) }, Modifier.testTag(LibraryTags.save(d.id)), kind = ButtonKind.Secondary, enabled = !busy)
        }
        if (d.status == ApiDownload.FAILED || d.status == ApiDownload.CANCELLED) {
            StationButton(stringResource(R.string.library_retry), { onRetry(d.id) }, Modifier.testTag(LibraryTags.retry(d.id)), kind = ButtonKind.Ghost, enabled = !busy)
        }
        // "Stop" says itself; the ✕ needs words for TalkBack.
        val label = stringResource(if (d.active) R.string.library_stop else R.string.library_delete_download)
        StationButton(
            if (d.active) stringResource(R.string.library_stop) else "✕",
            { onDelete(d.id) },
            Modifier.semantics { contentDescription = label }.testTag(LibraryTags.delete(d.id)),
            kind = ButtonKind.Ghost,
            enabled = !busy,
        )
    }
}

@Composable
private fun ClipRow(
    c: ApiClip,
    canSend: Boolean,
    lang: String,
    now: Instant,
    busy: Boolean,
    problem: Problem?,
    onProgramme: (Long) -> Unit,
    onPlay: (ApiClip, Int) -> Unit,
    onSave: (ApiClip, Int) -> Unit,
    onSend: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onCatbird: (String) -> Unit,
) = Row(LibraryTags.clip(c.id)) {
    Asked(c.created, lang, now)
    Title(c.title, c.event, onProgramme)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
        if (c.sender.isNotEmpty()) Text(c.sender, style = MonoSmall, color = StationColors.TextMuted, modifier = Modifier.align(Alignment.CenterVertically))
        InfoChip(stringResource(if (c.kind == ApiClip.AUDIO) R.string.library_kind_audio else R.string.library_kind_video))
        InfoChip(clipStatusName(c.status), tone = tone(c.status))
        sendStatusName(c.sendStatus)?.let { InfoChip(it, tone = if (c.sendStatus == "failed") ChipTone.Warning else ChipTone.Muted) }
    }
    Text(
        ClipTimes.parts(c.segments) + if (c.joined) " · " + stringResource(R.string.library_joined) else "",
        style = MonoSmall,
        color = StationColors.TextMuted,
    )
    c.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = StationColors.Amber) }
    if (c.sendStatus == "failed") c.sendProblem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = StationColors.Amber) }
    problem?.let { Text(it.no.text(), style = MaterialTheme.typography.bodySmall, color = StationColors.Amber) }
    if (c.status == ApiDownload.DONE) {
        c.files.forEach { f ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                Text(
                    (if (c.files.size > 1) ClipTimes.parts(f.segments) + " · " else "") + LibraryText.size(f.bytes, lang),
                    style = MonoSmall,
                    color = StationColors.TextMuted,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                StationButton("▶ " + stringResource(R.string.library_play), { onPlay(c, f.position) }, Modifier.testTag(LibraryTags.clipPlay(c.id, f.position)), enabled = !busy)
                StationButton(stringResource(R.string.library_save), { onSave(c, f.position) }, Modifier.testTag(LibraryTags.clipSave(c.id, f.position)), kind = ButtonKind.Secondary, enabled = !busy)
            }
        }
    }
    val catbird = c.catbirdUrl
    if (c.sendStatus == "sent" && catbird != null && catbird.startsWith("https://")) {
        StationButton(stringResource(R.string.library_open_catbird) + " ↗", { onCatbird(catbird) }, Modifier.testTag(LibraryTags.catbird(c.id)), kind = ButtonKind.Ghost)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
        if (canSend && c.status == ApiDownload.DONE && c.kind == ApiClip.VIDEO && (c.sendStatus == "" || c.sendStatus == "failed")) {
            StationButton(
                stringResource(if (c.sendStatus == "") R.string.library_send else R.string.library_send_again),
                { onSend(c.id) },
                Modifier.testTag(LibraryTags.clipSend(c.id)),
                kind = ButtonKind.Secondary,
                enabled = !busy,
            )
        }
        if (c.status == ApiDownload.FAILED) {
            StationButton(stringResource(R.string.library_retry), { onRetry(c.id) }, Modifier.testTag(LibraryTags.clipRetry(c.id)), kind = ButtonKind.Ghost, enabled = !busy)
        }
        if (c.status != ApiDownload.RUNNING && c.sendStatus != "sending") {
            val label = stringResource(R.string.library_delete_clip)
            StationButton(
                "✕",
                { onDelete(c.id) },
                Modifier.semantics { contentDescription = label }.testTag(LibraryTags.clipDelete(c.id)),
                kind = ButtonKind.Ghost,
                enabled = !busy,
            )
        }
    }
}

/** Opens an https link (Catbird) in the browser. */
private fun openHttps(context: Context, url: String) {
    if (!url.startsWith("https://")) return
    try {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri())
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
    }
}
