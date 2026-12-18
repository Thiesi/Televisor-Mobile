package de.networkxxiii.fernseher.planner

import androidx.compose.ui.layout.onSizeChanged
import de.networkxxiii.fernseher.shell.Share
import androidx.compose.ui.platform.LocalResources
import android.widget.Toast
import android.app.Application
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import de.networkxxiii.fernseher.R
import kotlinx.coroutines.launch
import de.networkxxiii.fernseher.core.data.PlanChange
import de.networkxxiii.fernseher.core.api.ApiAssignment
import de.networkxxiii.fernseher.core.api.ApiPlanOption
import de.networkxxiii.fernseher.core.api.ApiPlanResult
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Pick
import de.networkxxiii.fernseher.core.data.PlanMode
import de.networkxxiii.fernseher.core.data.PlanState
import de.networkxxiii.fernseher.core.data.SavedPlan
import de.networkxxiii.fernseher.core.data.Selection
import de.networkxxiii.fernseher.core.data.SyncError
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
import de.networkxxiii.fernseher.core.ui.StationCard
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TestCard
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.guide.OnAirRowBackground
import de.networkxxiii.fernseher.guide.PlannedBeforeChip
import de.networkxxiii.fernseher.guide.plannedBefore
import de.networkxxiii.fernseher.guide.plannedBeforeTag
import de.networkxxiii.fernseher.core.api.ApiSearches
import de.networkxxiii.fernseher.core.data.AccountState
import androidx.compose.ui.res.pluralStringResource
import de.networkxxiii.fernseher.guide.hairlineBelow
import de.networkxxiii.fernseher.reminders.ReminderSection
import de.networkxxiii.fernseher.shell.OpenRequest
import de.networkxxiii.fernseher.shell.SharedPlanRoute
import de.networkxxiii.fernseher.shell.Tab
import de.networkxxiii.fernseher.shell.uiLanguage
import java.time.Instant
import androidx.navigation.toRoute
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

object PlannerTags {
    val SCREEN = Tab.Planner.screenTag
    const val COUNT = "planner_count"
    const val EMPTY = "planner_empty"
    const val TO_GUIDE = "planner_to_guide"
    const val CONFLICTS = "planner_conflicts"
    const val SHARED = "planner_shared"
    const val SHARED_USE = "planner_shared_use"
    const val SHARED_ADD = "planner_shared_add"
    const val TV = "planner_tv"
    const val ONLINE = "planner_online"
    const val LOST = "planner_lost"
    const val WORKING = "planner_working"
    const val FAILED = "planner_failed"
    const val RETRY = "planner_retry"
    const val SHARE = "planner_share"
    const val SHARE_LINK = "planner_share_link"
    const val CLEAR = "planner_clear"
    const val CLEAR_CONFIRM = "planner_clear_confirm"
    const val CHANGES = "planner_changes"
    const val CHANGES_SEEN = "planner_changes_seen"
    const val TO_PAST = "planner_to_past"
    const val TO_SEARCHES = "planner_to_searches"
    const val NEW_FINDS = "planner_new_finds"
    const val DROPPED = "planner_dropped"
    const val DROPPED_SEEN = "planner_dropped_seen"
    fun fromSearch(event: Long) = "planner_from_search_$event"
    fun change(event: Long) = "planner_change_$event"
    fun mode(mode: PlanMode) = "planner_mode_${mode.code}"
    fun row(event: Long) = "planner_row_$event"
    fun remove(event: Long) = "planner_remove_$event"
    const val SELECT = "planner_select"
    const val SELECT_BAR = "planner_select_bar"
    const val SELECT_REMOVE = "planner_select_remove"
    const val SELECT_ALL = "planner_select_all"
    const val SELECT_CANCEL = "planner_select_cancel"
    fun check(event: Long) = "planner_check_$event"
}

/** The website's planner link for a selection. */
fun shareUrl(picks: List<Pick>) = "https://${OpenRequest.HOST}/planner?p=" + Selection.encode(picks)

/**
 * The planner's account parts (M9), signed in: which picks a kept search made, new finds not yet
 * seen, picks of this device that no longer fitted, and the ways to past plans and kept searches.
 */
class PlannerAccount(
    val fromSearch: Map<Long, String> = emptyMap(),
    val newFinds: Int = 0,
    val dropped: Int = 0,
    val onPast: () -> Unit = {},
    val onKeptSearches: () -> Unit = {},
    val onDroppedSeen: () -> Unit = {},
)

/** A shared selection being looked at: how many own picks it would replace, and taking it over. */
class SharedView(val ownCount: Int, val onUse: () -> Unit, val onAdd: () -> Unit = {})

/** The planner page for a shared selection (`?p=`): its plan, and "Use this selection". */
class SharedPlanViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    private val planner = data.planner

    val picks: List<Pick> = Selection.decode(handle.toRoute<SharedPlanRoute>().code)
    val own: StateFlow<List<Pick>> = planner.picks
    val mode: StateFlow<PlanMode> = planner.mode

    /** The website shows the own planner when the link holds the own selection. */
    val isOwn: StateFlow<Boolean> = planner.picks.map { Selection.encode(it) == Selection.encode(picks) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val state: StateFlow<PlanState?> = planner.sharedState(picks).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val names: StateFlow<Map<String, String>> = data.guide.channels
        .map { list -> list.flatMap { c -> c.variants.map { it.slug to it.name } }.toMap() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun setMode(mode: PlanMode) = planner.setMode(mode)

    fun use() = planner.adopt(picks)

    /** Adds the shared picks to the own ones; how many didn't fit. */
    fun add(): Int = planner.add(picks)

    fun retry() = planner.retry()
}

/** A shared selection; taking it over (or a link holding the own selection) leads to the own planner via [onOwn]. */
@Composable
fun SharedPlanScreen(
    now: Instant,
    onProgramme: (Long) -> Unit,
    onGuide: () -> Unit,
    onOwn: () -> Unit,
    vm: SharedPlanViewModel = viewModel(),
) {
    val own by vm.own.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val names by vm.names.collectAsStateWithLifecycle()
    val isOwn by vm.isOwn.collectAsStateWithLifecycle()
    // To the own planner once only: adding may also make the own picks equal the shared ones.
    var left by rememberSaveable { mutableStateOf(false) }
    val leave = {
        if (!left) {
            left = true
            onOwn()
        }
    }
    LaunchedEffect(isOwn) { if (isOwn) leave() }
    val context = LocalContext.current
    val res = LocalResources.current
    PlannerContent(
        vm.picks, mode, state, names, now,
        onMode = vm::setMode, onRetry = vm::retry,
        onProgramme = onProgramme, onGuide = onGuide, onShare = { share(context, it) },
        shared = SharedView(own.size, vm::use) {
            val dropped = vm.add()
            if (dropped > 0) {
                Toast.makeText(context, res.getQuantityString(R.plurals.planner_shared_dropped, dropped, dropped, Selection.MAX), Toast.LENGTH_LONG).show()
            }
            leave()
        },
    )
}

class PlannerViewModel(app: Application) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    private val planner = data.planner

    val picks: StateFlow<List<Pick>> = planner.picks
    val mode: StateFlow<PlanMode> = planner.mode

    /** Null until the planner has looked at the picks. */
    val state: StateFlow<PlanState?> = planner.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Variant slug to its name (the website's `lineup.label`). */
    val names: StateFlow<Map<String, String>> = data.guide.channels
        .map { list -> list.flatMap { c -> c.variants.map { it.slug to it.name } }.toMap() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    fun setMode(mode: PlanMode) = planner.setMode(mode)

    /** Airings that new programme data moved or dropped, until the person has seen them. */
    val changes: StateFlow<List<PlanChange>> = planner.changes.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun changesSeen() {
        PlanChangeNotifications.cancel(getApplication())
        viewModelScope.launch { planner.dismissChanges() }
    }

    fun remove(event: Long) = planner.setPicked(event, false)

    fun clear() = planner.clear()

    fun removeAll(events: Set<Long>) = planner.removeAll(events)

    val signedIn: StateFlow<Boolean> = data.account.state.map { it is AccountState.SignedIn }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The kept searches as last read: which picks they made, and the new finds. */
    val searches: StateFlow<ApiSearches?> = data.keptSearches.latest

    /** Picks of this device that no longer fitted when the account's came in. */
    val dropped: StateFlow<List<Long>> = data.accountSync.dropped

    fun droppedSeen() = data.accountSync.droppedSeen()

    fun retry() = planner.retry()
}

@Composable
fun PlannerScreen(
    now: Instant,
    onProgramme: (Long) -> Unit,
    onGuide: () -> Unit,
    onPast: () -> Unit = {},
    onKeptSearches: () -> Unit = {},
    vm: PlannerViewModel = viewModel(),
) {
    val signedIn by vm.signedIn.collectAsStateWithLifecycle()
    val searches by vm.searches.collectAsStateWithLifecycle()
    val dropped by vm.dropped.collectAsStateWithLifecycle()
    val account = if (!signedIn) null else PlannerAccount(
        fromSearch = searches?.fromSearch.orEmpty().mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap(),
        newFinds = searches?.new ?: 0,
        dropped = dropped.size,
        onPast = onPast,
        onKeptSearches = onKeptSearches,
        onDroppedSeen = vm::droppedSeen,
    )
    val picks by vm.picks.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val names by vm.names.collectAsStateWithLifecycle()
    val changes by vm.changes.collectAsStateWithLifecycle()
    val context = LocalContext.current
    PlannerContent(
        picks, mode, state, names, now,
        onMode = vm::setMode, onRemove = vm::remove, onRemoveMany = vm::removeAll, onClear = vm::clear, onRetry = vm::retry,
        onProgramme = onProgramme, onGuide = onGuide, onShare = { share(context, it) },
        reminders = { ReminderSection(it) },
        changes = changes,
        onChangesSeen = vm::changesSeen,
        account = account,
    )
}

/** The website's planner page: the plan of the picks, by where to watch them. */
@Composable
fun PlannerContent(
    picks: List<Pick>,
    mode: PlanMode,
    state: PlanState?,
    names: Map<String, String>,
    now: Instant,
    onMode: (PlanMode) -> Unit = {},
    onRemove: (Long) -> Unit = {},
    onRemoveMany: (Set<Long>) -> Unit = {},
    onClear: () -> Unit = {},
    onRetry: () -> Unit = {},
    onProgramme: (Long) -> Unit = {},
    onGuide: () -> Unit = {},
    onShare: (String) -> Unit = {},
    reminders: @Composable (Modifier) -> Unit = {},
    shared: SharedView? = null,
    changes: List<PlanChange> = emptyList(),
    onChangesSeen: () -> Unit = {},
    account: PlannerAccount? = null,
) {
    // A shared selection is only looked at: nothing to remove, clear or be reminded of.
    val remove = onRemove.takeIf { shared == null }
    val clear = onClear.takeIf { shared == null }
    val remind: @Composable (Modifier) -> Unit = if (shared == null) reminders else { _ -> }
    val fromSearch = account?.fromSearch.takeIf { shared == null }.orEmpty()
    val picked = picks.map { it.event }.toSet()

    // Several picks chosen to go at once: started by "Select" or a long press on a row.
    var selecting by rememberSaveable { mutableStateOf(false) }
    var chosenIds by rememberSaveable { mutableStateOf(longArrayOf()) }
    val chosen = chosenIds.toSet() intersect picked
    val stopSelecting = {
        selecting = false
        chosenIds = longArrayOf()
    }
    val choice = if (remove == null || shared != null) null else PickChoice(
        active = selecting,
        chosen = chosen,
        onToggle = { e -> chosenIds = (if (e in chosen) chosen - e else chosen + e).toLongArray() },
        onStart = { e ->
            selecting = true
            chosenIds = longArrayOf(e)
        },
    )
    BackHandler(enabled = selecting, onBack = stopSelecting)
    LaunchedEffect(picked.isEmpty()) { if (picked.isEmpty()) stopSelecting() }

    // While picks taken out are being planned again, the last plan stays in place without them: the
    // page keeps its length, so it stays where it was scrolled to. Any other change shows no old plan.
    val shown = when (state) {
        is PlanState.Loading -> state.last ?: state.kept?.without(picked)
        is PlanState.Failed -> state.last ?: state.kept?.without(picked)
        else -> null
    }

    // The bar's measured height: with large text or a narrow screen its buttons wrap and it grows.
    val density = androidx.compose.ui.platform.LocalDensity.current
    var barRoom by remember { mutableStateOf(0.dp) }
    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .testTag(PlannerTags.SCREEN)
            .padding(top = Spacing.L, bottom = if (selecting) maxOf(barRoom + Spacing.L, SELECT_BAR_ROOM) else Spacing.Xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.M),
    ) {
        Column(Modifier.padding(horizontal = Spacing.L), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
            Text(
                stringResource(R.string.planner_count, picks.size.toString(), Selection.MAX.toString()).uppercaseForUi(),
                style = MonoSmall,
                color = StationColors.TextMuted,
                modifier = Modifier.testTag(PlannerTags.COUNT),
            )
            Text(
                stringResource(R.string.tab_planner).uppercaseForUi(),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            ModeChoice(mode, onMode)
            if (shared == null && account != null) AccountLinks(account)
            if (choice != null && !selecting && picks.size > 1) {
                StationButton(
                    stringResource(R.string.planner_select),
                    {
                        selecting = true
                        chosenIds = longArrayOf()
                    },
                    Modifier.testTag(PlannerTags.SELECT),
                    kind = ButtonKind.Ghost,
                )
            }
        }
        shared?.let { SharedNotice(picks.size, it, Modifier.padding(horizontal = Spacing.L)) }
        if (shared == null && account != null) AccountNotices(account, Modifier.padding(horizontal = Spacing.L))
        if (shared == null && changes.isNotEmpty()) {
            PlanChangesNotice(changes, names, uiLanguage(), now, onProgramme, onChangesSeen, Modifier.padding(horizontal = Spacing.L))
        }

        when (state) {
            null -> Unit
            PlanState.Empty -> TestCard(
                stringResource(R.string.planner_empty),
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.L)
                    .testTag(PlannerTags.EMPTY),
            ) {
                StationButton(stringResource(R.string.planner_to_guide), onGuide, Modifier.testTag(PlannerTags.TO_GUIDE))
            }
            is PlanState.Loading -> {
                Working(Modifier.padding(horizontal = Spacing.L))
                shown?.let { Plan(it, picks, names, now, remove, onProgramme, onShare, clear, remind, fromSearch, choice) }
            }
            is PlanState.Ready -> Plan(state.plan, picks, names, now, remove, onProgramme, onShare, clear, remind, fromSearch, choice)
            is PlanState.Failed -> {
                Failed(state.error, state.last ?: state.kept, now, onRetry, Modifier.padding(horizontal = Spacing.L))
                shown?.let { Plan(it, picks, names, now, remove, onProgramme, onShare, clear, remind, fromSearch, choice) }
            }
        }
    }
    if (selecting) {
        SelectBar(
            chosen.size,
            all = chosen.size == picked.size,
            onAll = { chosenIds = picked.toLongArray() },
            onRemove = {
                onRemoveMany(chosen)
                stopSelecting()
            },
            onCancel = stopSelecting,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { barRoom = with(density) { it.height.toDp() } },
        )
    }
    }
}

/** Room below the plan for the selection's bar before it is measured, so the last rows can be scrolled above it. */
private val SELECT_BAR_ROOM = 160.dp

/** The plan without the picks taken out since (their rows and conflicts go). */
private fun SavedPlan.without(picked: Set<Long>): SavedPlan? {
    val rows = result.assignments.filter { it.event in picked }
    if (rows.isEmpty()) return null
    return copy(result = result.copy(assignments = rows, conflicts = result.conflicts.filter { c -> c.all { it in picked } }))
}

/** Choosing several picks to remove at once. */
private class PickChoice(
    val active: Boolean,
    val chosen: Set<Long>,
    val onToggle: (Long) -> Unit,
    val onStart: (Long) -> Unit,
)

/** The bar while choosing: how many, remove them, all, cancel. */
@Composable
private fun SelectBar(count: Int, all: Boolean, onAll: () -> Unit, onRemove: () -> Unit, onCancel: () -> Unit, modifier: Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .background(StationColors.Panel)
            .drawBehind { drawLine(StationColors.Line, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
            .padding(horizontal = Spacing.L, vertical = Spacing.M)
            .testTag(PlannerTags.SELECT_BAR),
        verticalArrangement = Arrangement.spacedBy(Spacing.S),
    ) {
        Text(
            pluralStringResource(R.plurals.planner_selected, count, count),
            style = MonoSmall,
            color = StationColors.TextMuted,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
            StationButton(
                stringResource(R.string.planner_select_remove, count.toString()),
                onRemove,
                Modifier.testTag(PlannerTags.SELECT_REMOVE),
                enabled = count > 0,
            )
            if (!all) StationButton(stringResource(R.string.planner_select_all), onAll, Modifier.testTag(PlannerTags.SELECT_ALL), kind = ButtonKind.Secondary)
            StationButton(stringResource(R.string.planner_clear_cancel), onCancel, Modifier.testTag(PlannerTags.SELECT_CANCEL), kind = ButtonKind.Ghost)
        }
    }
}

/** The website's planning preference: side by side where it fits, else one above the other. */
@Composable
private fun ModeChoice(mode: PlanMode, onMode: (PlanMode) -> Unit) {
    val labels = mapOf(
        PlanMode.Balanced to stringResource(R.string.planner_mode_balanced),
        PlanMode.Live to stringResource(R.string.planner_mode_live),
        PlanMode.Mediathek to stringResource(R.string.planner_mode_mediathek),
    )
    val label = stringResource(R.string.planner_mode)
    BoxWithConstraints(Modifier.semantics { contentDescription = label }) {
        SegmentedControl(
            PlanMode.entries.map { m -> Segment(labels.getValue(m), { onMode(m) }, selected = m == mode, tag = PlannerTags.mode(m)) },
            choice = true,
            stacked = maxWidth < 560.dp,
        )
    }
}

@Composable
private fun Working(modifier: Modifier) {
    Text(
        stringResource(R.string.planner_working),
        style = MaterialTheme.typography.bodyMedium,
        color = StationColors.TextMuted,
        modifier = modifier.testTag(PlannerTags.WORKING),
    )
}

@Composable
private fun Failed(error: SyncError, last: SavedPlan?, now: Instant, onRetry: () -> Unit, modifier: Modifier) {
    val lang = uiLanguage()
    Column(modifier.testTag(PlannerTags.FAILED), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
        val why = stringResource(
            when (error) {
                SyncError.Offline -> R.string.planner_offline
                SyncError.RateLimited -> R.string.archive_busy
                SyncError.Server -> R.string.planner_failed
            },
        )
        val shown = if (last != null) " " + stringResource(R.string.planner_last, Formats.moment(last.time, lang, now)) else ""
        Notice(why + shown, Modifier.fillMaxWidth(), warning = error != SyncError.Offline)
        StationButton(stringResource(R.string.programme_retry), onRetry, Modifier.testTag(PlannerTags.RETRY), kind = ButtonKind.Secondary)
    }
}

@Composable
private fun Plan(
    plan: SavedPlan,
    picks: List<Pick>,
    names: Map<String, String>,
    now: Instant,
    onRemove: ((Long) -> Unit)?,
    onProgramme: (Long) -> Unit,
    onShare: (String) -> Unit,
    onClear: (() -> Unit)?,
    reminders: @Composable (Modifier) -> Unit,
    fromSearch: Map<Long, String> = emptyMap(),
    choice: PickChoice? = null,
) {
    val result = plan.result
    val titles = result.assignments.associate { it.event to it.title }
    val important = picks.filter { it.important }.map { it.event }.toSet()
    // The website's sections: on TV by time, in the Mediathek, and what cannot be planned.
    val timed = result.assignments.filter { it.option?.kind == LIVE }.sortedBy { it.option?.start }
    val online = result.assignments.filter { it.option != null && it.option?.kind != LIVE }
    val lost = result.assignments.filter { it.option == null }
    val row = PlanRowContext(titles, important, names, now, onRemove, onProgramme, fromSearch, choice)

    if (result.conflicts.isNotEmpty()) {
        Notice(
            stringResource(R.string.planner_conflicts, result.conflicts.size.toString()),
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.L)
                .testTag(PlannerTags.CONFLICTS),
            warning = true,
        )
    }
    Section(stringResource(R.string.planner_watch_tv), timed, PlannerTags.TV) { TvRow(it, row) }
    Section(stringResource(R.string.planner_watch_online), online, PlannerTags.ONLINE) { OnlineRow(it, row) }
    Section(stringResource(R.string.planner_lost), lost, PlannerTags.LOST) { LostRow(it, row) }
    if (choice?.active == true) return
    reminders(Modifier.padding(horizontal = Spacing.L))
    ShareCard(picks, result, onShare)
    onClear?.let { ClearButton(picks.size, it) }
}

/** The website's notice on a shared selection, with "Use this selection". */
@Composable
private fun SharedNotice(count: Int, shared: SharedView, modifier: Modifier) {
    Column(modifier.testTag(PlannerTags.SHARED), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
        Notice(stringResource(R.string.planner_shared, count.toString(), shared.ownCount.toString()), Modifier.fillMaxWidth())
        // Nothing to take over from an empty selection (it would only clear the own picks).
        if (count > 0) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
                StationButton(stringResource(R.string.planner_shared_use), shared.onUse, Modifier.testTag(PlannerTags.SHARED_USE))
                // Only when there are own picks to add to: otherwise it is the same as "use".
                if (shared.ownCount > 0) {
                    StationButton(
                        stringResource(R.string.planner_shared_add), shared.onAdd, Modifier.testTag(PlannerTags.SHARED_ADD),
                        kind = ButtonKind.Secondary,
                    )
                }
            }
        }
    }
}

private const val LIVE = "live"

private class PlanRowContext(
    val titles: Map<Long, String>,
    val important: Set<Long>,
    val names: Map<String, String>,
    val now: Instant,
    val onRemove: ((Long) -> Unit)?,
    val onProgramme: (Long) -> Unit,
    val fromSearch: Map<Long, String> = emptyMap(),
    val choice: PickChoice? = null,
)

@Composable
private fun Section(heading: String, items: List<ApiAssignment>, tag: String, row: @Composable (ApiAssignment) -> Unit) {
    if (items.isEmpty()) return
    Column(Modifier.testTag(tag)) {
        Text(
            heading.uppercaseForUi(),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .padding(horizontal = Spacing.L, vertical = Spacing.S)
                .semantics { heading() },
        )
        items.forEach { row(it) }
    }
}

/**
 * A row of the plan (the website's `.plan-row`): when, what, why, and ✕ to remove the pick. A long
 * press chooses it for removing several at once; while choosing, a tap chooses or unchooses it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlanRow(a: ApiAssignment, ctx: PlanRowContext, onAir: Boolean = false, target: Long = a.event, content: @Composable () -> Unit) {
    val choice = ctx.choice
    val choosing = choice?.active == true
    val chosen = choice != null && a.event in choice.chosen
    val startLabel = stringResource(R.string.planner_select_this)
    Row(
        Modifier
            .fillMaxWidth()
            .then(
                when {
                    chosen -> Modifier.background(ChosenRowBackground)
                    onAir -> Modifier.background(OnAirRowBackground)
                    else -> Modifier
                },
            )
            .then(
                when {
                    choice == null -> Modifier
                    choosing -> Modifier.toggleable(chosen, role = Role.Checkbox) { choice.onToggle(a.event) }
                    else -> Modifier.combinedClickable(
                        onClickLabel = null,
                        onLongClickLabel = startLabel,
                        onLongClick = { choice.onStart(a.event) },
                        onClick = { ctx.onProgramme(target) },
                    )
                },
            )
            .hairlineBelow()
            .testTag(PlannerTags.row(a.event)),
        verticalAlignment = Alignment.Top,
    ) {
        Column(
            Modifier
                .weight(1f)
                .padding(start = Spacing.L, top = Spacing.M, bottom = Spacing.M),
            verticalArrangement = Arrangement.spacedBy(Spacing.Xxs),
        ) { content() }
        if (choosing) {
            CheckMark(chosen, Modifier.padding(end = Spacing.S, top = Spacing.Xs).testTag(PlannerTags.check(a.event)))
            return@Row
        }
        val remove = ctx.onRemove ?: return@Row
        val label = stringResource(R.string.planner_remove) + ": " + a.title
        Box(
            Modifier
                .padding(end = Spacing.S, top = Spacing.Xs)
                .size(48.dp)
                .clickable(role = Role.Button) { remove(a.event) }
                .semantics { contentDescription = label }
                .testTag(PlannerTags.remove(a.event)),
            contentAlignment = Alignment.Center,
        ) {
            Text("✕", style = MaterialTheme.typography.titleMedium, color = StationColors.Steel)
        }
    }
}

@Composable
private fun TvRow(a: ApiAssignment, ctx: PlanRowContext) {
    val o = a.option ?: return
    val start = o.start ?: return
    val end = o.end ?: return
    val lang = uiLanguage()
    val onAir = !start.isAfter(ctx.now) && end.isAfter(ctx.now)
    PlanRow(a, ctx, onAir, target = o.event ?: a.event) {
        Text(
            Formats.day(Formats.calendarDay(start), lang, Formats.calendarDay(ctx.now)) + " " + Formats.hm(start) + "–" + Formats.hm(end),
            style = TimeText,
            color = StationColors.TextMuted,
        )
        Title(a, o.event ?: a.event, ctx)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs), itemVerticalAlignment = Alignment.CenterVertically) {
            o.channels.firstOrNull()?.let { Text(ctx.names[it] ?: it, style = MonoSmall, color = StationColors.TextMuted) }
            if (onAir) OnAirLamp()
            ReasonChip(a.reason)
            if (a.event in ctx.important || a.important) InfoChip("★ " + stringResource(R.string.pick_important))
            AccountChips(a, ctx)
        }
        Why(a, ctx)
    }
}

@Composable
private fun OnlineRow(a: ApiAssignment, ctx: PlanRowContext) {
    val o = a.option ?: return
    val lang = uiLanguage()
    PlanRow(a, ctx) {
        Text(
            if (o.certainty >= 1.0) stringResource(R.string.planner_now) else "~" + Math.round(o.certainty * 100) + " %",
            style = TimeText,
            color = StationColors.TextMuted,
        )
        Title(a, a.event, ctx)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs), itemVerticalAlignment = Alignment.CenterVertically) {
            ReasonChip(a.reason)
            if (a.event in ctx.important || a.important) InfoChip("★ " + stringResource(R.string.pick_important))
            AccountChips(a, ctx)
        }
        val from = o.availableFrom
        if (o.certainty < 1.0 && from != null) {
            Text(
                stringResource(R.string.planner_expected, Formats.moment(from, lang, ctx.now)),
                style = MaterialTheme.typography.bodySmall,
                color = StationColors.TextMuted,
            )
        }
        Why(a, ctx)
    }
}

@Composable
private fun LostRow(a: ApiAssignment, ctx: PlanRowContext) {
    PlanRow(a, ctx) {
        Text("–", style = TimeText, color = StationColors.Amber)
        Title(a, a.event, ctx)
        Text(stringResource(R.string.planner_lost_note), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) { AccountChips(a, ctx) }
        Why(a, ctx)
    }
}

/** The website's chips of a pick, signed in: the kept search that made it, and when it was planned before. */
@Composable
private fun AccountChips(a: ApiAssignment, ctx: PlanRowContext) {
    ctx.fromSearch[a.event]?.let { q ->
        val spoken = stringResource(R.string.kept_from_spoken)
        val text = stringResource(R.string.kept_from, q)
        InfoChip(text, Modifier.semantics { contentDescription = "$spoken: $text" }.testTag(PlannerTags.fromSearch(a.event)), tone = ChipTone.Muted)
    }
    plannedBefore(a.event)?.let { PlannedBeforeChip(it, ctx.now, Modifier.testTag(plannedBeforeTag(a.event))) }
}

/** Signed in: the ways to past plans and kept searches (the website's eyebrow links). */
@Composable
private fun AccountLinks(account: PlannerAccount) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
        StationButton(stringResource(R.string.planner_to_past) + " ▸", account.onPast, Modifier.testTag(PlannerTags.TO_PAST), kind = ButtonKind.Ghost)
        StationButton(stringResource(R.string.planner_to_searches) + " ▸", account.onKeptSearches, Modifier.testTag(PlannerTags.TO_SEARCHES), kind = ButtonKind.Ghost)
    }
}

/**
 * The website's notice of new finds from kept searches (steel: news, not a warning), and the
 * planner's own when picks of this device no longer fitted (amber, until seen).
 */
@Composable
private fun AccountNotices(account: PlannerAccount, modifier: Modifier) {
    if (account.newFinds > 0) {
        Column(modifier.testTag(PlannerTags.NEW_FINDS), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
            Notice(stringResource(R.string.planner_new_finds, account.newFinds.toString()), Modifier.fillMaxWidth())
            StationButton(stringResource(R.string.planner_new_finds_show) + " ▸", account.onKeptSearches, kind = ButtonKind.Secondary)
        }
    }
    if (account.dropped > 0) {
        Column(modifier.testTag(PlannerTags.DROPPED), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
            Notice(
                pluralStringResource(R.plurals.planner_dropped, account.dropped, account.dropped, Selection.MAX),
                Modifier.fillMaxWidth(),
                warning = true,
            )
            StationButton(stringResource(R.string.planner_dropped_seen), account.onDroppedSeen, Modifier.testTag(PlannerTags.DROPPED_SEEN), kind = ButtonKind.Secondary)
        }
    }
}

@Composable
private fun Title(a: ApiAssignment, target: Long, ctx: PlanRowContext) {
    Text(
        a.title,
        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
        color = StationColors.Text,
        modifier = if (ctx.choice?.active == true) Modifier else Modifier.clickable(role = Role.Button) { ctx.onProgramme(target) },
    )
    if (a.subtitle.isNotEmpty()) Text(a.subtitle, style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
}

/** The website's reason chip: muted as picked, steel where the plan found another way, amber where none. */
@Composable
private fun ReasonChip(reason: String) {
    val (text, tone) = when (reason) {
        "as_selected" -> R.string.planner_reason_as_selected to ChipTone.Muted
        "parallel" -> R.string.planner_reason_parallel to ChipTone.Muted
        "rerun" -> R.string.planner_reason_rerun to ChipTone.Steel
        "mediathek" -> R.string.planner_reason_mediathek to ChipTone.Steel
        "mediathek_expected" -> R.string.planner_reason_mediathek_expected to ChipTone.Steel
        else -> R.string.planner_reason_unplanned to ChipTone.Warning
    }
    InfoChip(stringResource(text), tone = tone)
}

/** Why the plan has it so: a busy time, the picks it gave way to, and live fallbacks (links to them). */
@Composable
private fun Why(a: ApiAssignment, ctx: PlanRowContext) {
    val lang = uiLanguage()
    val links = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
    if (a.busy) Text(stringResource(R.string.planner_busy), style = MaterialTheme.typography.bodySmall, color = StationColors.Amber)
    if (a.movedBy.isNotEmpty()) {
        val lead = stringResource(R.string.planner_moved_by)
        Text(
            buildAnnotatedString {
                append("$lead ")
                a.movedBy.forEachIndexed { i, id ->
                    if (i > 0) append(", ")
                    withLink(LinkAnnotation.Clickable("moved_$id", links) { ctx.onProgramme(id) }) { append(ctx.titles[id] ?: "…") }
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = StationColors.Amber,
        )
    }
    if (a.backups.isNotEmpty()) {
        val lead = stringResource(R.string.planner_backups)
        Text(
            buildAnnotatedString {
                append("$lead ")
                a.backups.forEachIndexed { i, b ->
                    if (i > 0) append("; ")
                    backup(b, lang, ctx, links)
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = StationColors.TextMuted,
        )
    }
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.backup(b: ApiPlanOption, lang: String, ctx: PlanRowContext, links: TextLinkStyles) {
    val start = b.start ?: return
    val id = b.event
    val text = Formats.moment(start, lang, ctx.now)
    if (id != null) withLink(LinkAnnotation.Clickable("backup_$id", links) { ctx.onProgramme(id) }) { append(text) } else append(text)
    b.channels.firstOrNull()?.let { append(" " + (ctx.names[it] ?: it)) }
}

@Composable
private fun ShareCard(picks: List<Pick>, result: ApiPlanResult, onShare: (String) -> Unit) {
    val url = shareUrl(picks)
    StationCard(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.L)
            .testTag(PlannerTags.SHARE),
    ) {
        Text(
            stringResource(R.string.planner_share).uppercaseForUi(),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.planner_share_note), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
        Text(url, style = MonoSmall, color = StationColors.Text, modifier = Modifier.testTag(PlannerTags.SHARE_LINK))
        StationButton(stringResource(R.string.planner_share_button), { onShare(url) }, kind = ButtonKind.Secondary)
        if (!result.optimal) {
            Text(stringResource(R.string.planner_not_optimal), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
        }
    }
}

/** "Remove all picks", asked once more: there is no undo. */
@Composable
private fun ClearButton(count: Int, onClear: () -> Unit) {
    var asking by rememberSaveable { mutableStateOf(false) }
    StationButton(
        stringResource(R.string.planner_clear),
        { asking = true },
        Modifier
            .padding(horizontal = Spacing.L)
            .testTag(PlannerTags.CLEAR),
        kind = ButtonKind.Secondary,
    )
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.planner_clear_title, count.toString())) },
            confirmButton = {
                StationButton(
                    stringResource(R.string.planner_clear_confirm),
                    {
                        asking = false
                        onClear()
                    },
                    Modifier.testTag(PlannerTags.CLEAR_CONFIRM),
                )
            },
            dismissButton = { StationButton(stringResource(R.string.planner_clear_cancel), { asking = false }, kind = ButtonKind.Ghost) },
            containerColor = StationColors.Panel,
            titleContentColor = StationColors.Text,
        )
    }
}

/** A chosen row: steel, faint (the controls' colour, as a selected segment). */
private val ChosenRowBackground = StationColors.Steel.copy(alpha = 0.14f)

/** The box in place of ✕ while choosing: empty, or steel with a check. */
@Composable
private fun CheckMark(on: Boolean, modifier: Modifier) {
    Box(modifier.size(48.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(22.dp)
                .background(if (on) StationColors.Steel else StationColors.Background)
                .border(1.dp, if (on) StationColors.Steel else StationColors.FieldEdge),
            contentAlignment = Alignment.Center,
        ) {
            if (on) Text("✓", style = MaterialTheme.typography.titleSmall, color = StationColors.OnSteel)
        }
    }
}

/** The system's share sheet for the planner link. */
private fun share(context: Context, url: String) = Share.send(context, url)
