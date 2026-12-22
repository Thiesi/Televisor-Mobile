package de.networkxxiii.fernseher.tv

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import de.networkxxiii.fernseher.core.data.Reminder
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.tv.material3.Surface
import de.networkxxiii.fernseher.core.data.AirState
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.ui.ControlLabel
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

object TvTags {
    const val APP = "tv_app"
    const val OFF_AIR = "tv_off_air"
    const val OFF_AIR_RETRY = "tv_off_air_retry"
    fun tab(tab: TvTab) = "tv_tab_${tab.name.lowercase()}"
    fun screen(tab: TvTab) = "tv_screen_${tab.name.lowercase()}"
    const val NOW_LIST = "tv_now_list"
    const val NOW_EMPTY = "tv_now_empty"
    fun nowRow(slug: String) = "tv_now_row_$slug"
    const val SYNC = "tv_sync"
    const val GUIDE = "tv_guide"
    fun day(d: java.time.LocalDate) = "tv_day_$d"
    fun cell(id: Long) = "tv_cell_$id"
    fun picked(id: Long) = "tv_picked_$id"
    const val PROGRAMME = "tv_programme"
    fun play(media: Long) = "tv_play_$media"
    const val PICK = "tv_pick"
    const val NOTE = "tv_note"
    const val DESCRIPTION = "tv_description"
    const val PAIR = "tv_pair"
    const val PAIR_CODE = "tv_pair_code"
    const val PAIR_QR = "tv_pair_qr"
    const val PAIR_CANCEL = "tv_pair_cancel"
    const val PAIR_PROBLEM = "tv_pair_problem"
    const val SIGNED_IN = "tv_signed_in"
    const val SIGN_OUT = "tv_sign_out"
    const val BANNER = "tv_banner"
    const val ABOUT = "tv_about"
    const val SOURCES = "tv_sources"
    const val REMINDERS = "tv_reminders"
    const val REMINDERS_OFF = "tv_reminders_off"
    const val REMINDERS_NOT_EXACT = "tv_reminders_not_exact"
    fun reminder(minutes: Int) = "tv_reminder_$minutes"
}

/** The TV's sections, along the top as on every TV app; the remote's focus selects them. */
enum class TvTab(val label: Int) {
    Now(R.string.tv_tab_now),
    Guide(R.string.tv_tab_guide),
    Settings(R.string.tv_tab_settings),
}

/** The device's programme data and its sync, for the TV's screens. */
class TvViewModel(app: Application) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)
    val clock: Clock = data.clock

    /** Null until the cache has been read. */
    val status: StateFlow<DataStatus?> =
        data.guide.status.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        data.watchAccount()
        // Picks (also from the account), programme data or the reminder time changed: the app sets
        // the reminders again (also once when the TV app starts), as the phone's screens do.
        viewModelScope.launch { data.reminderInputs.collect { TvHost.reminders(app) } }
    }

    /** Televisor's switch: while it refuses this person, the TV shows only the off-air page. */
    val air: StateFlow<AirState> = data.onAir.state

    /** Asks Televisor whether it is on (the state follows from its answer). */
    suspend fun askOnAir() {
        data.onAir.check()
    }

    /** When the app comes to the front: sync unless the last complete sync is recent (as on the phone). */
    fun syncIfDue() {
        data.checkOnAir()
        data.syncInBackground(SYNC_ON_START_AFTER)
        data.syncAccount()
    }

    fun refresh() {
        data.syncInBackground()
        data.syncAccount()
    }

    suspend fun followAccount(): Nothing = data.followAccount()

    companion object {
        val SYNC_ON_START_AFTER: Duration = Duration.ofMinutes(30)
    }
}

/** The current time, renewed every [period]; a fixed clock in tests gives a still picture. */
@Composable
fun rememberTvNow(clock: Clock, period: Duration = Duration.ofSeconds(30)): State<Instant> =
    produceState(clock.instant(), clock) {
        while (true) {
            delay(period.toMillis())
            value = clock.instant()
        }
    }

/** The language the screens are shown in ("de" or "en"), for dates and the API's genre names. */
@Composable
fun tvLanguage(): String = stringResource(de.networkxxiii.fernseher.core.ui.R.string.ui_locale)

/**
 * The TV app: the sections along the top, the chosen one below. Inside the TV's safe area (5 % from
 * every edge, as Android TV asks), so nothing is cut off on a set that overscans.
 */
@Composable
fun TvApp(request: Long? = null, onRequest: () -> Unit = {}, vm: TvViewModel = viewModel()) {
    // Televisor is off for this person: only the off-air page; a reminder's programme waits.
    val air by vm.air.collectAsStateWithLifecycle()
    if (air.refused) {
        TvOffAir(vm, air)
        return
    }
    val status by vm.status.collectAsStateWithLifecycle()
    val now by rememberTvNow(vm.clock)
    var tab by rememberSaveable { mutableStateOf(TvTab.Now) }
    // The programme page, over the sections; Back closes it and the focus returns to where it was opened.
    var opened by rememberSaveable { mutableStateOf<Long?>(null) }
    var returnTo by rememberSaveable { mutableStateOf<Long?>(null) }
    // Only at the start does a screen take the focus by itself (Now's first row); after that the
    // remote leads, and a screen takes it back only when its programme page closes.
    var started by rememberSaveable { mutableStateOf(false) }
    val restored = { returnTo = null; started = true }
    var focusTab by remember { mutableStateOf(false) }
    val tabFocus = remember { TvTab.entries.associateWith { FocusRequester() } }
    // Kept while a programme page is open over the sections, so Back finds the rows where they were.
    val nowList = rememberLazyListState()
    val guideList = rememberLazyListState()
    val guideScroll = rememberScrollState()
    // On screen: sync unless recent, then read the account once a minute (changes made on the website or the phone).
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            vm.syncIfDue()
            vm.followAccount()
        }
    }
    // Back from another section goes to Now first, as TV apps do; Back on Now leaves the app.
    BackHandler(enabled = tab != TvTab.Now) {
        tab = TvTab.Now
        runCatching { tabFocus.getValue(TvTab.Now).requestFocus() }
    }
    val open: (Long) -> Unit = { id ->
        returnTo = id
        opened = id
    }
    // A reminder asked for its programme: opened over whatever is shown; Back leads to the sections.
    LaunchedEffect(request) {
        if (request != null) {
            // Closing it, the focus goes to its row or cell if the screen shows it, else to the screen's start.
            returnTo = request
            opened = request
            onRequest()
        }
    }
    // A reminder that comes while the TV app is on screen shows as a banner for a while (TVs don't
    // show other apps' notifications); it takes no focus, so the remote carries on undisturbed.
    var banner by remember { mutableStateOf<Reminder?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { TvHost.due.collect { banner = it } }
    }
    LaunchedEffect(banner) {
        if (banner != null) {
            delay(BANNER_MS)
            banner = null
        }
    }
    val page = opened
    Box(Modifier.fillMaxSize()) {
        if (page != null) {
            BackHandler {
                opened = null
                // Settings shows no programmes (a reminder opened this page over them): back to its tab.
                if (tab == TvTab.Settings) {
                    returnTo = null
                    focusTab = true
                }
            }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(StationColors.Background)
                    .padding(horizontal = 48.dp, vertical = 27.dp),
            ) {
                TvProgrammeScreen(page, now)
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(StationColors.Background)
                    .padding(horizontal = 48.dp, vertical = 27.dp)
                    .testTag(TvTags.APP),
            ) {
                TvTopBar(tab, now, tabFocus) { tab = it }
                LaunchedEffect(focusTab) {
                    if (focusTab) {
                        runCatching { tabFocus.getValue(tab).requestFocus() }
                        focusTab = false
                    }
                }
                Box(Modifier.fillMaxWidth().weight(1f).padding(top = 16.dp)) {
                    when (tab) {
                        TvTab.Now -> TvNowScreen(status, now, Modifier.testTag(TvTags.screen(TvTab.Now)), returnTo, !started, restored, open, nowList)
                        TvTab.Guide -> TvGuideScreen(now, Modifier.testTag(TvTags.screen(TvTab.Guide)), returnTo, restored, open, guideList, guideScroll)
                        TvTab.Settings -> TvSettingsScreen(status, now, vm::refresh, Modifier.testTag(TvTags.screen(TvTab.Settings)))
                    }
                }
            }
        }
        banner?.let { TvReminderBanner(it, Modifier.align(Alignment.BottomEnd).padding(horizontal = 48.dp, vertical = 27.dp)) }
    }
}

/** How long a reminder's banner stays. */
const val BANNER_MS = 20_000L

@Composable
private fun TvTopBar(tab: TvTab, now: Instant, focus: Map<TvTab, FocusRequester>, onTab: (TvTab) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.tv_brand), style = MonoSmall, color = StationColors.TextMuted)
        Spacer(Modifier.width(32.dp))
        // Up from the content lands on the chosen section, not on whichever tab is nearest.
        Row(
            Modifier.focusRestorer(focus.getValue(tab)).focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (t in TvTab.entries) {
                TvTabButton(t, selected = t == tab, focus.getValue(t), onSelect = { onTab(t) })
            }
        }
        Spacer(Modifier.weight(1f))
        Text(Formats.hm(now), style = TimeText.copy(fontSize = TimeText.fontSize * 1.3f), color = StationColors.Text)
    }
}

/** One section's tab: focusing it selects it (the remote's way); OK does the same. */
@Composable
private fun TvTabButton(tab: TvTab, selected: Boolean, focus: FocusRequester, onSelect: () -> Unit) {
    val label = stringResource(tab.label)
    Surface(
        onClick = onSelect,
        modifier = Modifier
            .focusRequester(focus)
            .onFocusChanged { if (it.isFocused) onSelect() }
            .semantics {
                role = Role.Tab
                this.selected = selected
            }
            .testTag(TvTags.tab(tab)),
        shape = TvFocus.shape,
        colors = TvFocus.colors,
        border = TvFocus.border,
        scale = TvFocus.scale,
        glow = TvFocus.glow,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                label.uppercaseForUi(),
                style = ControlLabel,
                color = if (selected) StationColors.Text else StationColors.TextMuted,
            )
            // The chosen section is underlined in steel, also while the focus is elsewhere.
            Box(
                Modifier
                    .padding(top = 4.dp)
                    .width(24.dp)
                    .background(if (selected) StationColors.Steel else androidx.compose.ui.graphics.Color.Transparent)
                    .padding(vertical = 1.dp),
            )
        }
    }
}
