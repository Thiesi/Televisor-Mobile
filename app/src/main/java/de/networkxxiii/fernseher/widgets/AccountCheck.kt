package de.networkxxiii.fernseher.widgets

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.networkxxiii.fernseher.core.api.ApiPlanResult
import de.networkxxiii.fernseher.core.data.AccountState
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.reminders.ReminderWorker
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Keeps the "my picks" widget in step with the account while the app is closed (M8.9): reads the
 * account every 15 minutes (Android's shortest period), and once more a little after a planned airing
 * ends, when the server takes the watched pick out. Unchanged, the answer is an empty 304. Only while
 * signed in with that widget on a home screen; otherwise nothing runs.
 */
object AccountCheck {
    const val PERIODIC = "account-check"
    const val AFTER_AIRING = "account-check-after-airing"

    /** How long after an airing's end the account is read: the server's worker needs up to two minutes. */
    val AFTER: Duration = Duration.ofMinutes(3)

    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    private fun needed(context: Context): Boolean =
        Widgets.picksPlaced(context) && FernseherData.get(context).account.state.value is AccountState.SignedIn

    /** Starts or stops the checks, as needed now; calling it again keeps the running schedule. */
    fun arrange(context: Context) {
        if (!needed(context)) return stop(context)
        val request = PeriodicWorkRequestBuilder<AccountCheckWorker>(15, TimeUnit.MINUTES).setConstraints(online).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun stop(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
        WorkManager.getInstance(context).cancelUniqueWork(AFTER_AIRING)
    }

    /**
     * The next check after a planned airing's end: [AFTER] its end, for the first one where that is
     * still ahead. An airing that has just ended counts, although the widget no longer shows it.
     */
    fun nextAfterAiring(plan: ApiPlanResult, now: Instant): Instant? = plan.assignments
        .mapNotNull { a -> a.option?.takeIf { it.kind == "live" }?.end?.plus(AFTER) }
        .filter { it.isAfter(now) }
        .minOrNull()

    /** Sets the check after the next airing of [plan] (replacing the one set before). */
    fun afterAiring(context: Context, plan: ApiPlanResult, now: Instant) {
        val at = nextAfterAiring(plan, now)
        if (at == null || !needed(context)) return
        val request = OneTimeWorkRequestBuilder<AccountCheckWorker>()
            .setInitialDelay(Duration.between(now, at).toMillis(), TimeUnit.MILLISECONDS)
            .setConstraints(online)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(AFTER_AIRING, ExistingWorkPolicy.REPLACE, request)
    }

    /** Reads the account; when something the widgets or reminders depend on changed, both are set again. */
    internal suspend fun run(context: Context) {
        if (!needed(context)) return stop(context)
        val data = FernseherData.get(context)
        val s = data.settings
        fun shown() = listOf(s.picks.value, s.planMode.value, s.lineupSpec.value, s.hiddenGenres.value)
        val before = shown()
        data.checkAccount()
        if (shown() != before) {
            Widgets.update(context)
            ReminderWorker.update(context)
        }
        // The server may have refused the token: signed out, nothing is left to check.
        if (!needed(context)) stop(context)
    }
}

/** One check; trouble with the network or the server waits for the next one. */
class AccountCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        AccountCheck.run(applicationContext)
        return Result.success()
    }
}
