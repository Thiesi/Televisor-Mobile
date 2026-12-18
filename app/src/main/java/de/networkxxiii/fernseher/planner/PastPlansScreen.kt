package de.networkxxiii.fernseher.planner

import android.app.Application
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import de.networkxxiii.fernseher.core.api.ApiPastDay
import de.networkxxiii.fernseher.core.api.ApiPastEntry
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Selection
import de.networkxxiii.fernseher.core.data.Shelf
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.ChipTone
import de.networkxxiii.fernseher.core.ui.InfoChip
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.OnAirLamp
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TestCard
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.guide.OnAirRowBackground
import de.networkxxiii.fernseher.guide.hairlineBelow
import de.networkxxiii.fernseher.shell.PastPlansRoute
import de.networkxxiii.fernseher.shell.uiLanguage
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

object PastTags {
    const val SCREEN = "screen_past_plans"
    const val DAY = "past_day"
    const val PREVIOUS = "past_previous"
    const val NEXT = "past_next"
    const val EMPTY = "past_empty"
    const val OFF = "past_off"
    const val SWITCH_ON = "past_switch_on"
    const val SWITCH_OFF = "past_switch_off"
    const val SWITCH_OFF_CONFIRM = "past_switch_off_confirm"
    fun entry(id: Long) = "past_entry_$id"
    fun again(id: Long) = "past_again_$id"
    fun remove(id: Long) = "past_remove_$id"
}

/** Past plans, one broadcast day at a time (the day kept across process death). */
@OptIn(ExperimentalCoroutinesApi::class)
class PastPlansViewModel(app: Application, private val handle: SavedStateHandle) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    private val past = data.pastPlans
    val actions = AccountActions(viewModelScope)

    /** The day shown, as an epoch day; null for the latest with entries. */
    private val day: StateFlow<Long?> = handle.getStateFlow(DAY, handle.toRoute<PastPlansRoute>().day)

    val shelf: StateFlow<Shelf<ApiPastDay>> = day.flatMapLatest { d -> past.day(d?.let(LocalDate::ofEpochDay)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Shelf.Loading)

    val picked: StateFlow<Set<Long>> = data.planner.picked.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), data.planner.pickedNow())

    /** Variant slug to its name. */
    val names: StateFlow<Map<String, String>> = data.guide.channels
        .map { list -> list.flatMap { c -> c.variants.map { it.slug to it.name } }.toMap() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun go(day: LocalDate) {
        handle[DAY] = day.toEpochDay()
    }

    fun reload() = past.reload()

    fun remove(entry: Long) = actions.run(entry, { past.remove(entry) })

    /** "Pick again": back into the planner; false when it is full. */
    fun pickAgain(pick: Long): Boolean {
        val picks = data.planner.picks.value
        if (picks.none { it.event == pick } && picks.size >= Selection.MAX) return false
        data.planner.setPicked(pick, true)
        return true
    }

    fun switch(on: Boolean) = actions.run(SWITCH, { past.setEnabled(on) })

    private companion object {
        const val DAY = "day"
        const val SWITCH = -1L
    }
}

@Composable
fun PastPlansScreen(
    now: Instant,
    onBack: () -> Unit,
    onProgramme: (Long) -> Unit,
    vm: PastPlansViewModel = viewModel(),
) {
    val shelf by vm.shelf.collectAsStateWithLifecycle()
    val picked by vm.picked.collectAsStateWithLifecycle()
    val names by vm.names.collectAsStateWithLifecycle()
    val refusal by vm.actions.refusal.collectAsStateWithLifecycle()
    val busy by vm.actions.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val full = stringResource(R.string.planner_full, Selection.MAX.toString())
    PastPlansContent(
        shelf, picked, names, now, refusal, busy, onBack, onProgramme,
        onDay = vm::go,
        onRemove = vm::remove,
        onPickAgain = { if (!vm.pickAgain(it)) Toast.makeText(context, full, Toast.LENGTH_LONG).show() },
        onSwitch = vm::switch,
        onReload = vm::reload,
    )
}

/** The website's past plans page (`/planner/past`), with its switch from the account page at the end. */
@Composable
fun PastPlansContent(
    shelf: Shelf<ApiPastDay>,
    picked: Set<Long>,
    names: Map<String, String>,
    now: Instant,
    refusal: Refusal?,
    busy: Set<Long>,
    onBack: () -> Unit,
    onProgramme: (Long) -> Unit,
    onDay: (LocalDate) -> Unit,
    onRemove: (Long) -> Unit,
    onPickAgain: (Long) -> Unit,
    onSwitch: (Boolean) -> Unit,
    onReload: () -> Unit = {},
) {
    val lang = uiLanguage()
    val today = Formats.calendarDay(now)
    val page = when (shelf) {
        is Shelf.Ready -> shelf.value
        is Shelf.Failed -> shelf.last
        else -> null
    }
    LazyColumn(Modifier.fillMaxSize().testTag(PastTags.SCREEN)) {
        item(key = "head") {
            PageHead(stringResource(R.string.past_title), onBack) {
                if (page?.enabled == true) {
                    Text(stringResource(R.string.past_intro), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
                }
            }
        }
        item(key = "state") {
            Column(Modifier.padding(horizontal = Spacing.L), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
                refusal?.let { Notice(it.no.say(), Modifier.fillMaxWidth().testTag(AccountPageTags.PROBLEM), warning = true) }
                ShelfLine(shelf, onReload)
                if (page != null && !page.enabled) {
                    TestCard(stringResource(R.string.past_off), Modifier.fillMaxWidth().testTag(PastTags.OFF)) {
                        StationButton(stringResource(R.string.past_switch_on), { onSwitch(true) }, Modifier.testTag(PastTags.SWITCH_ON))
                    }
                }
                if (page != null && page.enabled) DayNavigation(page, lang, today, onDay)
            }
        }
        if (page != null && page.enabled) {
            if (page.entries.isEmpty()) {
                item(key = "empty") {
                    Text(
                        stringResource(if (page.days > 0) R.string.past_none_day else R.string.past_none_yet),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(Spacing.L).testTag(PastTags.EMPTY),
                    )
                }
            }
            items(page.entries, key = { it.id }) { e ->
                PastRow(e, names, now, e.pick in picked, e.id in busy, onProgramme, onRemove, onPickAgain)
            }
            if (page.days > 0) item(key = "switch") { SwitchOff(page.days, onSwitch) }
        }
    }
}

/** Loading, signed out, or why the day couldn't be loaded (with a retry). */
@Composable
fun <T> ShelfLine(shelf: Shelf<T>, onReload: () -> Unit) {
    when (shelf) {
        Shelf.SignedOut -> TestCard(stringResource(R.string.account_sign_in_needed), Modifier.fillMaxWidth().testTag(AccountPageTags.SIGNED_OUT))
        Shelf.Loading -> Text("…", style = MonoSmall, color = StationColors.TextMuted)
        is Shelf.Failed -> {
            Notice(stringResource(if (shelf.offline) R.string.library_offline else R.string.library_failed), Modifier.fillMaxWidth(), warning = true)
            StationButton(stringResource(R.string.library_retry), onReload, Modifier.testTag(AccountPageTags.RELOAD), kind = ButtonKind.Secondary)
        }
        // Past plans and kept searches need no grant beyond the sign-in.
        is Shelf.Ready, Shelf.NotAllowed -> Unit
    }
}

/** ◂ the nearest earlier day with entries, the day shown, the nearest later one ▸. */
@Composable
private fun DayNavigation(page: ApiPastDay, lang: String, today: LocalDate, onDay: (LocalDate) -> Unit) {
    val label = stringResource(R.string.past_days)
    FlowRow(
        Modifier.semantics { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(Spacing.S),
        verticalArrangement = Arrangement.spacedBy(Spacing.S),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        page.previous?.let { d ->
            val text = Formats.day(d, lang, today)
            val spoken = stringResource(R.string.past_previous, text)
            StationButton("◂ $text", { onDay(d) }, Modifier.semantics { contentDescription = spoken }.testTag(PastTags.PREVIOUS), kind = ButtonKind.Ghost)
        }
        page.day?.let { Text(Formats.day(it, lang, today), style = TimeText, color = StationColors.Text, modifier = Modifier.testTag(PastTags.DAY)) }
        page.next?.let { d ->
            val text = Formats.day(d, lang, today)
            val spoken = stringResource(R.string.past_next, text)
            StationButton("$text ▸", { onDay(d) }, Modifier.semantics { contentDescription = spoken }.testTag(PastTags.NEXT), kind = ButtonKind.Ghost)
        }
    }
}

/** One airing the plan scheduled (the website's `.plan-row`): when, what, why; "Pick again" once over, ✕ to remove. */
@Composable
private fun PastRow(
    e: ApiPastEntry,
    names: Map<String, String>,
    now: Instant,
    picked: Boolean,
    busy: Boolean,
    onProgramme: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    onPickAgain: (Long) -> Unit,
) {
    val onAir = !e.start.isAfter(now) && e.end.isAfter(now)
    val ended = !e.end.isAfter(now)
    val ev = e.event
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onAir) Modifier.background(OnAirRowBackground) else Modifier)
            .hairlineBelow()
            .testTag(PastTags.entry(e.id)),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            Modifier.weight(1f).padding(start = Spacing.L, top = Spacing.M, bottom = Spacing.M),
            verticalArrangement = Arrangement.spacedBy(Spacing.Xxs),
        ) {
            Row {
                Text(Formats.hm(e.start), style = TimeText, color = StationColors.Text)
                Text("–" + Formats.hm(e.end), style = TimeText, color = StationColors.TextMuted)
            }
            if (ev != null) {
                Text(
                    ev.title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                    color = StationColors.Text,
                    modifier = Modifier.clickable(role = Role.Button) { onProgramme(ev.id) },
                )
                if (ev.subtitle.isNotEmpty()) Text(ev.subtitle, style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
            } else {
                Text(stringResource(R.string.past_no_channel), style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.S),
                verticalArrangement = Arrangement.spacedBy(Spacing.Xs),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                ev?.let { Text(names[it.channel] ?: it.channel, style = MonoSmall, color = StationColors.TextMuted) }
                if (onAir) OnAirLamp() else if (!ended) InfoChip(stringResource(R.string.past_coming_up), tone = ChipTone.Muted)
                val reason = when (e.reason) {
                    "parallel" -> R.string.planner_reason_parallel
                    "rerun" -> R.string.planner_reason_rerun
                    else -> R.string.planner_reason_as_selected
                }
                InfoChip(stringResource(reason), tone = if (e.reason == "rerun") ChipTone.Steel else ChipTone.Muted)
            }
            if (ended) {
                if (picked) {
                    Text("✓ " + stringResource(R.string.pick_in_planner), style = MaterialTheme.typography.bodySmall, color = StationColors.Steel)
                } else {
                    StationButton(
                        "+ " + stringResource(R.string.past_pick_again), { onPickAgain(e.pick) },
                        Modifier.padding(top = Spacing.Xs).testTag(PastTags.again(e.id)),
                        kind = ButtonKind.Secondary,
                    )
                }
            }
        }
        val label = stringResource(R.string.past_remove) + (ev?.let { ": " + it.title } ?: "")
        Box(
            Modifier
                .padding(end = Spacing.S, top = Spacing.Xs)
                .size(48.dp)
                .clickable(enabled = !busy, role = Role.Button) { onRemove(e.id) }
                .semantics { contentDescription = label }
                .testTag(PastTags.remove(e.id)),
            contentAlignment = Alignment.Center,
        ) {
            Text("✕", style = MaterialTheme.typography.titleMedium, color = if (busy) StationColors.TextMuted else StationColors.Steel)
        }
    }
}

/** The account page's switch: off deletes every entry, so it is asked once more. */
@Composable
private fun SwitchOff(days: Int, onSwitch: (Boolean) -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    StationButton(
        stringResource(R.string.past_switch_off), { asking = true },
        Modifier.padding(Spacing.L).testTag(PastTags.SWITCH_OFF),
        kind = ButtonKind.Secondary,
    )
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.past_switch_off_title)) },
            text = { Text(stringResource(R.string.past_switch_off_text, days.toString())) },
            confirmButton = {
                StationButton(
                    stringResource(R.string.past_switch_off_confirm),
                    {
                        asking = false
                        onSwitch(false)
                    },
                    Modifier.testTag(PastTags.SWITCH_OFF_CONFIRM),
                )
            },
            dismissButton = { StationButton(stringResource(R.string.past_cancel), { asking = false }, kind = ButtonKind.Ghost) },
            containerColor = StationColors.Panel,
            titleContentColor = StationColors.Text,
            textContentColor = StationColors.Text,
        )
    }
}
