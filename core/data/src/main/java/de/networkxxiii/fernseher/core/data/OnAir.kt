package de.networkxxiii.fernseher.core.data

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import de.networkxxiii.fernseher.core.api.AirSignal
import de.networkxxiii.fernseher.core.api.FernseherApi
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Televisor's switch: on, only the app (the website shows a testcard), or off for the public. */
enum class AirMode { On, AppOnly, Off }

/**
 * What the app knows of Televisor's switch. [refused]: off, and this person may not use it meanwhile
 * (only accounts with the downloads grant may), so the app shows nothing of its programme data;
 * [since] and the owner's [note] come with the refusal.
 */
data class AirState(
    val mode: AirMode = AirMode.On,
    val refused: Boolean = false,
    val since: Instant? = null,
    val note: String? = null,
) {
    /** Links into Televisor's website open only where the app is installed (or not at all). */
    val websiteDark: Boolean get() = mode != AirMode.On
}

/**
 * Follows the switch from every answer of Televisor's, and remembers it: after a restart while off,
 * no programme data shows before Televisor has answered again.
 */
class OnAir(
    private val api: FernseherApi,
    private val prefs: SharedPreferences? = null,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
) {
    private val current = MutableStateFlow(read())
    val state: StateFlow<AirState> = current.asStateFlow()

    /** When Televisor last answered at all (elapsed time); 0 before the first answer in this process. */
    @Volatile private var lastAnswer = 0L

    /**
     * Whether Televisor withholds the broadcasters' descriptions from the public (its minimal mode),
     * as its anonymous answers say; null until the first. Signed answers may see more, so they don't count.
     */
    @Volatile private var withheld: Boolean? = prefs?.takeIf { it.contains(WITHHELD) }?.getBoolean(WITHHELD, false)

    /** Set by the data layer: the minimal mode went on or off, so the cached days are read again. */
    @Volatile var detailChanged: () -> Unit = {}

    fun seen(signal: AirSignal) {
        lastAnswer = elapsed().coerceAtLeast(1L)
        if (signal is AirSignal.Answered && !signal.signed) {
            val now = signal.detail?.trim() == "minimal"
            val before = withheld
            if (before != now) {
                withheld = now
                prefs?.change { putBoolean(WITHHELD, now) }
                // The first answer only says how things are; a change afterwards makes the days stale.
                if (before != null) detailChanged()
            }
        }
        val next = when (signal) {
            is AirSignal.Answered -> AirState(mode(signal.mode))
            is AirSignal.Refused -> AirState(AirMode.Off, refused = true, since = signal.error.since, note = signal.error.note)
        }
        val before = current.value
        if (before == next) return
        current.value = next
        prefs?.change {
            putString(MODE, next.mode.name)
            putBoolean(REFUSED, next.refused)
            if (next.since != null) putLong(SINCE, next.since.toEpochMilli()) else remove(SINCE)
            if (next.note != null) putString(NOTE, next.note) else remove(NOTE)
        }
        if (before.refused != next.refused || before.mode != next.mode) changed(next)
    }

    /**
     * Asks Televisor (its smallest answer, the index) unless it answered within [unless]; the state
     * follows from the answer. Offline, it stays as it was.
     */
    suspend fun check(unless: Duration = Duration.ZERO): AirState {
        val last = lastAnswer
        if (!unless.isZero && last != 0L && elapsed() - last < unless.toMillis()) return current.value
        try {
            api.info()
        } catch (_: IOException) {
            // Refused (the state has it already), offline or a proxy's page: nothing more to learn.
        }
        return current.value
    }

    private fun read(): AirState {
        val p = prefs ?: return AirState()
        val mode = runCatching { AirMode.valueOf(p.getString(MODE, null) ?: return AirState()) }.getOrDefault(AirMode.On)
        return AirState(
            mode = mode,
            refused = p.getBoolean(REFUSED, false),
            since = p.getLong(SINCE, -1L).takeIf { it >= 0 }?.let(Instant::ofEpochMilli),
            note = p.getString(NOTE, null),
        )
    }

    companion object {
        const val FILE = "on_air"
        private const val MODE = "mode"
        private const val REFUSED = "refused"
        private const val SINCE = "since"
        private const val NOTE = "note"
        private const val WITHHELD = "withheld"

        /** The header's value; one this app doesn't know yet still means the website isn't simply on. */
        fun mode(header: String?): AirMode = when (header?.trim()?.lowercase()) {
            null, "", "on" -> AirMode.On
            "off" -> AirMode.Off
            else -> AirMode.AppOnly
        }

        /** The app's part of a change of the switch (its widgets, the background check), set at start. */
        @Volatile var changed: (AirState) -> Unit = {}
    }
}

/**
 * While Televisor refuses this person: asks again now and then in the background, so the widgets
 * come back without the app being opened. First after Televisor's own Retry-After (ten minutes), then
 * twice as long each time, up to six hours.
 */
class OnAirWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val state = FernseherData.get(applicationContext).onAir.check()
        if (state.refused) schedule(applicationContext, inputData.getInt(ROUND, 0) + 1)
        return Result.success()
    }

    companion object {
        private const val NAME = "on-air-check"
        private const val ROUND = "round"
        private val FIRST: Duration = Duration.ofMinutes(10)
        private val LONGEST: Duration = Duration.ofHours(6)

        /** How long before the [round]th check (0: the first). */
        fun delay(round: Int): Duration {
            val doubled = FIRST.multipliedBy(1L shl round.coerceIn(0, 10))
            return if (doubled > LONGEST) LONGEST else doubled
        }

        /**
         * The next check: the first is kept if one is already waiting; a later round's (from the check
         * itself, still running) follows it. Once Televisor answers again, a check still waiting just
         * asks once more and stops.
         */
        fun schedule(context: Context, round: Int = 0) {
            val request = OneTimeWorkRequestBuilder<OnAirWorker>()
                .setInitialDelay(delay(round).toMillis(), TimeUnit.MILLISECONDS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInputData(workDataOf(ROUND to round))
                .build()
            val policy = if (round == 0) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.APPEND_OR_REPLACE
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, policy, request)
        }
    }
}
