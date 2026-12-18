package de.networkxxiii.fernseher.planner

import androidx.compose.ui.res.pluralStringResource

import androidx.compose.runtime.setValue

import androidx.compose.runtime.mutableStateOf

import androidx.compose.runtime.saveable.rememberSaveable

import androidx.compose.material3.AlertDialog

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.api.ApiOffer
import de.networkxxiii.fernseher.core.api.ApiSearch
import de.networkxxiii.fernseher.core.api.ApiSearches
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Genre
import de.networkxxiii.fernseher.core.data.Shelf
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.ChipTone
import de.networkxxiii.fernseher.core.ui.InfoChip
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.OnAirLamp
import de.networkxxiii.fernseher.core.ui.Segment
import de.networkxxiii.fernseher.core.ui.SegmentedControl
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TestCard
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.guide.hairlineBelow
import de.networkxxiii.fernseher.shell.uiLanguage
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

object KeptTags {
    const val SCREEN = "screen_kept_searches"
    const val NONE = "kept_none"
    const val TO_SEARCH = "kept_to_search"
    const val SUGGESTIONS = "kept_suggestions"
    const val ADDED = "kept_added"
    fun search(id: Long) = "kept_search_$id"
    fun mode(id: Long, mode: String) = "kept_mode_${id}_$mode"
    fun stop(id: Long) = "kept_stop_$id"
    fun removePicks(id: Long) = "kept_remove_picks_$id"
    const val REMOVE_PICKS_CONFIRM = "kept_remove_picks_confirm"
    fun offer(id: Long) = "kept_offer_$id"
    fun take(id: Long) = "kept_take_$id"
    fun dismiss(id: Long) = "kept_dismiss_$id"
}

/** Kept searches: opening the page counts what it shows as seen, here and on the website. */
class KeptSearchesViewModel(app: Application) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    private val kept = data.keptSearches
    val actions = AccountActions(viewModelScope)

    val shelf: StateFlow<Shelf<ApiSearches>> = kept.page().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Shelf.Loading)

    /** Variant slug to its name. */
    val names: StateFlow<Map<String, String>> = data.guide.channels
        .map { list -> list.flatMap { c -> c.variants.map { it.slug to it.name } }.toMap() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun genres(lang: String): Flow<List<Genre>> = data.guide.genres(lang)

    /** What is in the planner now: a search's additions still there can be taken out together. */
    val picked: StateFlow<Set<Long>> = data.planner.picked.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), data.planner.pickedNow())

    fun removePicks(events: Set<Long>) = data.planner.removeAll(events)

    init {
        // As the website's page: what it shows the first time is marked "new", then counts as seen.
        viewModelScope.launch {
            shelf.filterIsInstance<Shelf.Ready<ApiSearches>>().first()
            KeptSearchNotifications.cancel(app)
            kept.seen()
        }
    }

    fun reload() = kept.reload()

    fun setMode(search: Long, mode: String) = actions.run(-search, { kept.setMode(search, mode) })

    fun stop(search: Long) = actions.run(-search, { kept.delete(search) })

    fun take(offer: Long) = actions.run(offer, { kept.take(offer) })

    fun dismiss(offer: Long) = actions.run(offer, { kept.dismiss(offer) })
}

@Composable
fun KeptSearchesScreen(
    now: Instant,
    onBack: () -> Unit,
    onProgramme: (Long) -> Unit,
    onSearch: () -> Unit,
    vm: KeptSearchesViewModel = viewModel(),
) {
    val shelf by vm.shelf.collectAsStateWithLifecycle()
    val names by vm.names.collectAsStateWithLifecycle()
    val refusal by vm.actions.refusal.collectAsStateWithLifecycle()
    val busy by vm.actions.busy.collectAsStateWithLifecycle()
    val picked by vm.picked.collectAsStateWithLifecycle()
    val lang = uiLanguage()
    val genreFlow = remember(lang) { vm.genres(lang) }
    val genres by genreFlow.collectAsStateWithLifecycle(emptyList())
    KeptSearchesContent(
        shelf, names, genres.associate { it.code to it.label }, now, refusal, busy, onBack, onProgramme, onSearch,
        onMode = vm::setMode, onStop = vm::stop, onTake = vm::take, onDismiss = vm::dismiss, onReload = vm::reload,
        picked = picked, onRemovePicks = vm::removePicks,
    )
}

/** The website's kept-searches page (`/planner/searches`). */
@Composable
fun KeptSearchesContent(
    shelf: Shelf<ApiSearches>,
    names: Map<String, String>,
    genreNames: Map<String, String>,
    now: Instant,
    refusal: Refusal?,
    busy: Set<Long>,
    onBack: () -> Unit,
    onProgramme: (Long) -> Unit,
    onSearch: () -> Unit,
    onMode: (Long, String) -> Unit,
    onStop: (Long) -> Unit,
    onTake: (Long) -> Unit,
    onDismiss: (Long) -> Unit,
    onReload: () -> Unit = {},
    picked: Set<Long> = emptySet(),
    onRemovePicks: (Set<Long>) -> Unit = {},
) {
    val page = when (shelf) {
        is Shelf.Ready -> shelf.value
        is Shelf.Failed -> shelf.last
        else -> null
    }
    LazyColumn(Modifier.fillMaxSize().testTag(KeptTags.SCREEN)) {
        item(key = "head") {
            PageHead(stringResource(R.string.kept_title), onBack) {
                Text(stringResource(R.string.kept_intro), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
            }
        }
        item(key = "state") {
            Column(Modifier.padding(horizontal = Spacing.L), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
                refusal?.let { Notice(it.no.say(), Modifier.fillMaxWidth().testTag(AccountPageTags.PROBLEM), warning = true) }
                ShelfLine(shelf, onReload)
                if (page != null && page.searches.isEmpty()) {
                    TestCard(stringResource(R.string.kept_none), Modifier.fillMaxWidth().testTag(KeptTags.NONE)) {
                        StationButton(stringResource(R.string.kept_to_search), onSearch, Modifier.testTag(KeptTags.TO_SEARCH), kind = ButtonKind.Secondary)
                    }
                }
            }
        }
        if (page == null) return@LazyColumn
        if (page.searches.isNotEmpty()) {
            item(key = "h-searches") { Heading(stringResource(R.string.kept_searches)) }
            items(page.searches, key = { "s${it.id}" }) { s ->
                // What this search added that is still in the planner here.
                val its = page.added.filter { it.search == s.id && it.event.id in picked }.map { it.event.id }.toSet()
                SearchRow(s, genreNames, -s.id in busy, onMode, onStop, its, onRemovePicks)
            }
        }
        if (page.suggestions.isNotEmpty()) {
            item(key = "h-suggestions") { Heading(stringResource(R.string.kept_suggestions), Modifier.testTag(KeptTags.SUGGESTIONS)) }
            items(page.suggestions, key = { "o${it.id}" }) { o -> OfferRow(o, names, now, o.id in busy, onProgramme, onTake, onDismiss) }
        }
        if (page.added.isNotEmpty()) {
            item(key = "h-added") { Heading(stringResource(R.string.kept_added), Modifier.testTag(KeptTags.ADDED)) }
            items(page.added, key = { "a${it.id}" }) { o -> OfferRow(o, names, now, o.id in busy, onProgramme, null, null) }
        }
    }
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercaseForUi(),
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier
            .fillMaxWidth()
            .hairlineBelow()
            .semantics { heading() }
            .padding(start = Spacing.L, end = Spacing.L, top = Spacing.Xl, bottom = Spacing.S),
    )
}

/** A kept search: what it looks for, what it does with new matches, and ✕ to stop keeping it. */
@Composable
private fun SearchRow(
    s: ApiSearch,
    genreNames: Map<String, String>,
    busy: Boolean,
    onMode: (Long, String) -> Unit,
    onStop: (Long) -> Unit,
    inPlanner: Set<Long> = emptySet(),
    onRemovePicks: (Set<Long>) -> Unit = {},
) {
    fun labels(codes: String) = codes.split(',').filter { it.isNotEmpty() }.joinToString(", ") { genreNames[it] ?: it }
    Row(Modifier.fillMaxWidth().hairlineBelow().testTag(KeptTags.search(s.id)), verticalAlignment = Alignment.Top) {
        Column(
            Modifier.weight(1f).padding(start = Spacing.L, top = Spacing.M, bottom = Spacing.M),
            verticalArrangement = Arrangement.spacedBy(Spacing.S),
        ) {
            Text(
                stringResource(R.string.kept_query, s.query),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = StationColors.Text,
            )
            val meta = s.genres.isNotEmpty() || s.leaveOut.isNotEmpty() || s.checked != null
            if (meta) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                    verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    if (s.genres.isNotEmpty()) InfoChip(labels(s.genres), tone = ChipTone.Muted)
                    if (s.leaveOut.isNotEmpty()) InfoChip(stringResource(R.string.kept_without, labels(s.leaveOut)), tone = ChipTone.Muted)
                    s.checked?.let { Text(stringResource(R.string.kept_checked, Formats.hm(it)), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted) }
                }
            }
            val label = stringResource(R.string.kept_mode)
            Box(Modifier.semantics { contentDescription = label }) {
                SegmentedControl(
                    listOf(
                        Segment(stringResource(R.string.kept_mode_add), { onMode(s.id, ApiSearch.ADD) }, selected = s.mode == ApiSearch.ADD, enabled = !busy, tag = KeptTags.mode(s.id, ApiSearch.ADD)),
                        Segment(stringResource(R.string.kept_mode_suggest), { onMode(s.id, ApiSearch.SUGGEST) }, selected = s.mode == ApiSearch.SUGGEST, enabled = !busy, tag = KeptTags.mode(s.id, ApiSearch.SUGGEST)),
                    ),
                    choice = true,
                    // Two long labels: one above the other, as at small widths elsewhere.
                    stacked = true,
                )
            }
            if (inPlanner.isNotEmpty()) RemovePicks(s, inPlanner, onRemovePicks)
        }
        Cross(stringResource(R.string.kept_stop) + ": " + s.query, busy, KeptTags.stop(s.id)) { onStop(s.id) }
    }
}

/**
 * A programme a kept search found: when, what, from which search; a suggestion with "+ Plan" and
 * ✕ "Not interested" ([onTake] and [onDismiss]; null for an addition, which is in the planner already).
 */
@Composable
private fun OfferRow(
    o: ApiOffer,
    names: Map<String, String>,
    now: Instant,
    busy: Boolean,
    onProgramme: (Long) -> Unit,
    onTake: ((Long) -> Unit)?,
    onDismiss: ((Long) -> Unit)?,
) {
    val lang = uiLanguage()
    val ev = o.event
    val onAir = !ev.start.isAfter(now) && ev.end.isAfter(now)
    Row(Modifier.fillMaxWidth().hairlineBelow().testTag(KeptTags.offer(o.id)), verticalAlignment = Alignment.Top) {
        Column(
            Modifier.weight(1f).padding(start = Spacing.L, top = Spacing.M, bottom = Spacing.M),
            verticalArrangement = Arrangement.spacedBy(Spacing.Xxs),
        ) {
            Text(
                Formats.day(Formats.calendarDay(ev.start), lang, Formats.calendarDay(now)) + " " + Formats.hm(ev.start) + "–" + Formats.hm(ev.end),
                style = TimeText,
                color = StationColors.TextMuted,
            )
            Text(
                ev.title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = StationColors.Text,
                modifier = Modifier.clickable(role = Role.Button) { onProgramme(ev.id) },
            )
            if (ev.subtitle.isNotEmpty()) Text(ev.subtitle, style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(names[ev.channel] ?: ev.channel, style = MonoSmall, color = StationColors.TextMuted)
                if (onAir) OnAirLamp()
                InfoChip(stringResource(R.string.kept_from, o.query), tone = ChipTone.Muted)
                if (o.new) InfoChip(stringResource(R.string.kept_new))
                if (o.state == ApiOffer.FULL) Text(stringResource(R.string.kept_was_full), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
                if (o.state == ApiOffer.ADDED && !o.inPlan) Text(stringResource(R.string.kept_removed), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
            }
            if (onTake != null) {
                StationButton(
                    "+ " + stringResource(R.string.kept_take), { onTake(o.id) },
                    Modifier.padding(top = Spacing.Xs).testTag(KeptTags.take(o.id)),
                    kind = ButtonKind.Secondary,
                    enabled = !busy,
                )
            }
        }
        if (onDismiss != null) Cross(stringResource(R.string.kept_dismiss) + ": " + ev.title, busy, KeptTags.dismiss(o.id)) { onDismiss(o.id) }
    }
}

/** The website's ✕ at a row's end, with a 48 dp target and what it does for TalkBack. */
@Composable
private fun Cross(label: String, busy: Boolean, tag: String, onClick: () -> Unit) {
    Box(
        Modifier
            .padding(end = Spacing.S, top = Spacing.Xs)
            .size(48.dp)
            .clickable(enabled = !busy, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text("✕", style = MaterialTheme.typography.titleMedium, color = if (busy) StationColors.TextMuted else StationColors.Steel)
    }
}

/** "Remove from planner (n)": the picks this search added that are still there, asked once more. */
@Composable
private fun RemovePicks(s: ApiSearch, events: Set<Long>, onRemove: (Set<Long>) -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    StationButton(
        stringResource(R.string.kept_remove_picks, events.size.toString()),
        { asking = true },
        Modifier.testTag(KeptTags.removePicks(s.id)),
        kind = ButtonKind.Ghost,
    )
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(pluralStringResource(R.plurals.kept_remove_picks_title, events.size, events.size, s.query)) },
            confirmButton = {
                StationButton(
                    stringResource(R.string.planner_clear_confirm),
                    {
                        asking = false
                        onRemove(events)
                    },
                    Modifier.testTag(KeptTags.REMOVE_PICKS_CONFIRM),
                )
            },
            dismissButton = { StationButton(stringResource(R.string.planner_clear_cancel), { asking = false }, kind = ButtonKind.Ghost) },
            containerColor = StationColors.Panel,
            titleContentColor = StationColors.Text,
        )
    }
}
