package de.networkxxiii.fernseher.shell

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.reminders.ReminderWorker
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.Locale
import de.networkxxiii.fernseher.widgets.Widgets
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The state of the device's programme data, and the two ways to sync it from the screens. */
class DataViewModel(app: Application) : AndroidViewModel(app) {
    private val data = FernseherData.get(app)

    val clock: Clock = data.clock

    /** Null until the cache has been read. */
    val status: StateFlow<DataStatus?> =
        data.guide.status.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Ids of the picked programmes, for the "+ Plan" toggles everywhere. */
    val picked: StateFlow<Set<Long>> =
        data.planner.picked.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun pick(id: Long, on: Boolean) = data.planner.setPicked(id, on)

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
    }

    /** When the app comes to the front: sync unless the last complete sync is recent. */
    fun syncIfDue() {
        data.syncInBackground(SYNC_ON_START_AFTER)
        // The account's settings are small: read them every time, to show changes made on the website.
        data.syncAccount()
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

/** The device as the account page lists it: "Pixel 8", or with the maker where the model doesn't say. */
fun deviceLabel(): String {
    val model = android.os.Build.MODEL.orEmpty().trim()
    val maker = android.os.Build.MANUFACTURER.orEmpty().trim().replaceFirstChar { it.titlecase() }
    return (if (maker.isEmpty() || model.startsWith(maker, ignoreCase = true)) model else "$maker $model").ifEmpty { "Android" }.take(60)
}
