package de.networkxxiii.fernseher.shell

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.FernseherData
import java.time.Clock
import java.time.Duration
import java.time.Instant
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

    /** When the app comes to the front: sync unless the last complete sync is recent. */
    fun syncIfDue() {
        viewModelScope.launch { data.syncer.syncIfDue(SYNC_ON_START_AFTER) }
    }

    /** Pull to refresh, or the button in the settings. */
    fun refresh() {
        viewModelScope.launch { data.guide.refresh() }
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
