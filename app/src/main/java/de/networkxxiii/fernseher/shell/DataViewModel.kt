package de.networkxxiii.fernseher.shell

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.deviceLabel
import de.networkxxiii.fernseher.reminders.ReminderWorker
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Locale
import de.networkxxiii.fernseher.widgets.AccountCheck
import de.networkxxiii.fernseher.widgets.Widgets
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import de.networkxxiii.fernseher.core.data.AccountState
import de.networkxxiii.fernseher.core.data.AirState

/** The state of the device's programme data, and the two ways to sync it from the screens. */
class DataViewModel(app: Application) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)

    val clock: Clock = data.clock

    /** Null until the cache has been read. */
    val status: StateFlow<DataStatus?> =
        data.guide.status.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Televisor's switch: while it refuses this person, the app shows only the off-air page. */
    val air: StateFlow<AirState> = data.onAir.state

    /** Asks Televisor whether it is on (the state follows from its answer). */
    suspend fun askOnAir() {
        data.onAir.check()
    }

    /** Ids of the picked programmes, for the "+ Plan" toggles everywhere. */
    val picked: StateFlow<Set<Long>> =
        data.planner.picked.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), data.planner.pickedNow())

    fun pick(id: Long, on: Boolean) = data.planner.setPicked(id, on)

    /** Signed in: the "Planned before" marks are shown (and asked for). */
    val signedIn: StateFlow<Boolean> = data.account.state.map { it is AccountState.SignedIn }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** The "Planned before" marks known so far. */
    val plannedBefore: StateFlow<Map<Long, Instant>> = data.plannedBefore.marks

    /** Asks for the marks of programmes on screen. */
    val wantPlannedBefore: (Collection<Long>) -> Unit = data.plannedBefore::want

    /** Finishes a sign-in the browser came back with (the device's model names the token on the account page). */
    fun completeSignIn(back: OpenRequest.SignIn) =
        data.completeSignIn(back.code, back.state, back.error, deviceLabel(), Locale.getDefault().toLanguageTag())

    init {
        // Picks, preference, hidden channels, reminder time or programme data changed: set the
        // reminders again (also once when the app starts).
        viewModelScope.launch { data.reminderInputs.collect { ReminderWorker.update(app) } }
        data.watchAccount()
        // What the home-screen widgets show changed: they are drawn again (only if any is placed).
        viewModelScope.launch { data.widgetInputs.collect { Widgets.update(app) } }
        // Signed in or out, kept searches or none: the background checks (the "my picks" widget,
        // new finds of kept searches) start or stop.
        viewModelScope.launch { combine(data.account.state, data.keptSearches.has, ::Pair).collect { AccountCheck.arrange(app) } }
    }

    /** When the app comes to the front: sync unless the last complete sync is recent. */
    fun syncIfDue() {
        // Switched off meanwhile? Asked unless Televisor answered in the last ten minutes.
        data.checkOnAir()
        data.syncInBackground(SYNC_ON_START_AFTER)
        // The account's settings are small: read them every time, to show changes made on the website.
        data.syncAccount()
    }

    /** While on screen: the account once a minute, and its kept searches. */
    suspend fun followAccount(): Nothing = coroutineScope {
        launch { data.followSearches() }
        data.followAccount()
    }

    /** Pull to refresh, or the button in the settings. */
    fun refresh() {
        data.syncInBackground()
        data.syncAccount()
    }

    companion object {
        val SYNC_ON_START_AFTER: Duration = Duration.ofMinutes(30)
    }
}

/** The current time, renewed every [period]; a fixed clock in tests gives a still picture. */
@Composable
fun rememberNow(clock: Clock, period: Duration = Duration.ofSeconds(30)): State<Instant> =
    produceState(clock.instant(), clock) {
        while (true) {
            delay(period.toMillis())
            value = clock.instant()
        }
    }
