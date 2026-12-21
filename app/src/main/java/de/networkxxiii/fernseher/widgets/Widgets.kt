package de.networkxxiii.fernseher.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.CurrentPlan
import de.networkxxiii.fernseher.shell.Tab
import de.networkxxiii.fernseher.core.data.FernseherData
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The home-screen widgets (M5): "now and next" and "my picks". A worker draws them when what they
 * show changes (programme data, line-up, hidden genres, picks; restart, clock, language), and one
 * alarm draws them again at the next programme boundary. The alarm doesn't wake the phone: it comes
 * when the screen is on anyway, which is when a widget is seen.
 */
object Widgets {
    private const val PREFS = "widgets"
    private const val WORK = "widgets"
    const val ACTION_TICK = "de.networkxxiii.fernseher.action.WIDGET_TICK"

    private fun ids(context: Context, provider: Class<*>): IntArray =
        AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, provider)) ?: IntArray(0)

    /** Whether any of the app's widgets is on a home screen. */
    fun placed(context: Context): Boolean =
        ids(context, NowWidgetProvider::class.java).isNotEmpty() || ids(context, PicksWidgetProvider::class.java).isNotEmpty()

    fun picksPlaced(context: Context): Boolean = ids(context, PicksWidgetProvider::class.java).isNotEmpty()

    /** Draws the widgets again soon (a newer call replaces one still waiting); nothing if none is placed. */
    fun update(context: Context) {
        if (!placed(context)) return
        val request = OneTimeWorkRequestBuilder<WidgetWorker>().setInitialDelay(1, TimeUnit.SECONDS).build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request)
    }

    /** The channels chosen for a "now and next" widget (channel keys); empty: the line-up's first ones. */
    fun chosen(context: Context, id: Int): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("now_$id", null)
            ?.split(',')?.filter { it.isNotEmpty() }.orEmpty()

    fun choose(context: Context, id: Int, keys: List<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("now_$id", keys.joinToString(",")) }
    }

    fun forget(context: Context, ids: IntArray) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { ids.forEach { remove("now_$it") } }
    }

    /**
     * Draws every placed widget. With [network], a plan the programme data has outdated is asked
     * for again (the worker); without, the stored one is shown (the boundary alarm, which must be quick).
     */
    suspend fun draw(context: Context, network: Boolean) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val nowIds = ids(context, NowWidgetProvider::class.java)
        val pickIds = ids(context, PicksWidgetProvider::class.java)
        val data = FernseherData.get(context)
        val now = data.clock.instant()
        val changes = mutableListOf<Instant?>()
        var failed = true
        try {
            drawAll(context, manager, nowIds, pickIds, data, now, network, changes)
            failed = false
        } finally {
            // Always a next drawing, so a failure doesn't leave the widgets standing still.
            schedule(context, if (failed) now.plus(Duration.ofMinutes(15)) else changes.filterNotNull().minOrNull())
        }
    }

    private suspend fun drawAll(
        context: Context,
        manager: AppWidgetManager,
        nowIds: IntArray,
        pickIds: IntArray,
        data: FernseherData,
        now: Instant,
        network: Boolean,
        changes: MutableList<Instant?>,
    ) {
        // Televisor is off for this person: the widgets say so and show nothing from the cache; no
        // next drawing until it answers again (that draws them anew).
        val air = data.onAir.state.value
        if (air.refused) {
            for (id in nowIds) manager.updateAppWidget(id, WidgetViews.offAir(context, context.getString(R.string.tab_now), Tab.Now, air.note))
            for (id in pickIds) manager.updateAppWidget(id, WidgetViews.offAir(context, context.getString(R.string.widget_picks_title), Tab.Planner, air.note))
            return
        }
        if (nowIds.isNotEmpty()) {
            val lineup = data.lineup.first()
            val from = now.truncatedTo(ChronoUnit.HOURS)
            val programmes = data.guide.programmes(from, from.plus(Duration.ofHours(12))).first()
            val hidden = data.settings.hiddenGenres.value
            val colours = data.guide.genres(WidgetViews.lang(context)).first()
                .mapNotNull { g -> g.colour?.let { g.code to it } }.toMap()
            for (id in nowIds) {
                val model = NowWidgetModel.of(now, lineup, programmes, hidden, chosen(context, id), colours)
                manager.updateAppWidget(id, sized(manager, id) { w, h -> WidgetViews.now(context, model, w, h) })
                val shown = sizes(manager, id).maxOf { WidgetViews.nowRows(context, it.height) }
                changes += model.nextChange(shown)
            }
        }
        if (pickIds.isNotEmpty()) {
            val model = when (val plan = if (network) data.planner.current() else data.planner.stored()) {
                CurrentPlan.NoPicks -> PicksWidgetModel(now, PicksWidgetModel.State.NoPicks)
                CurrentPlan.Unknown -> PicksWidgetModel(now, PicksWidgetModel.State.Unknown)
                is CurrentPlan.Known -> {
                    AccountCheck.afterAiring(context, plan.plan.result, now)
                    val names = data.guide.channels.first().flatMap { c -> c.variants.map { it.slug to it.name } }.toMap()
                    PicksWidgetModel.of(now, plan.plan.result, names)
                }
            }
            for (id in pickIds) manager.updateAppWidget(id, sized(manager, id) { w, h -> WidgetViews.picks(context, model, w, h) })
            changes += model.nextChange()
        }
    }

    /** The sizes (dp) the launcher shows the widget at (Android 12+), else its portrait size. */
    private fun sizes(manager: AppWidgetManager, id: Int): List<SizeF> {
        val options: Bundle = manager.getAppWidgetOptions(id)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            if (!sizes.isNullOrEmpty()) return sizes.distinct().take(8)
        }
        val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250)
        val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110)
        return listOf(SizeF(width.toFloat(), height.toFloat()))
    }

    /** The views for each of the widget's sizes: a map by size on Android 12+, where the launcher picks. */
    private fun sized(manager: AppWidgetManager, id: Int, build: (Float, Float) -> RemoteViews): RemoteViews {
        val sizes = sizes(manager, id)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sizes.size > 1) {
            return RemoteViews(sizes.associateWith { build(it.width, it.height) })
        }
        return sizes.first().let { build(it.width, it.height) }
    }

    private fun tick(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, NowWidgetProvider::class.java).setAction(ACTION_TICK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /**
     * The next drawing, just after [at]: an alarm that doesn't wake the phone. Exact where the
     * reminders' permission allows it, else within ten minutes after.
     */
    fun schedule(context: Context, at: Instant?) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val pending = tick(context)
        alarms.cancel(pending)
        if (at == null) return
        val time = at.toEpochMilli() + 1_000
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) {
            alarms.setExact(AlarmManager.RTC, time, pending)
        } else {
            alarms.setWindow(AlarmManager.RTC, time, TimeUnit.MINUTES.toMillis(10), pending)
        }
    }
}

/** Draws the widgets, with the network for an outdated plan. */
class WidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Also after a restart, an update or a widget just placed: the account checks run if needed.
        AccountCheck.arrange(applicationContext)
        Widgets.draw(applicationContext, network = true)
        return Result.success()
    }
}

/** The widgets' common callbacks: drawn when placed, resized or after a restart; their choice forgotten when removed. */
abstract class StationWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.update(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = Widgets.update(context)

    override fun onDeleted(context: Context, ids: IntArray) = Widgets.forget(context, ids)

    override fun onDisabled(context: Context) {
        if (!Widgets.placed(context)) Widgets.schedule(context, null)
    }
}

/** "Now and next" on chosen channels. Also receives the boundary alarm, which draws both widgets at once. */
class NowWidgetProvider : StationWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Widgets.ACTION_TICK) {
            val result = goAsync()
            CoroutineScope(Dispatchers.Default).launch {
                try {
                    Widgets.draw(context.applicationContext, network = false)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The next change or the worker draws them.
                } finally {
                    result.finish()
                }
            }
            return
        }
        super.onReceive(context, intent)
    }
}

/** "My picks": the next airings the plan puts on TV; ✕ on a row takes its pick out of the planner (M9). */
class PicksWidgetProvider : StationWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_REMOVE) {
            val pick = intent.getLongExtra(EXTRA_PICK, -1L)
            // The receiver is exported (for the launcher): only the app's own ✕ carries its secret.
            if (pick >= 0 && intent.getStringExtra(EXTRA_TOKEN) == PickRemoval.token(context)) {
                // Kept alive until the device's part is written (null when not called by the system).
                val pending: PendingResult? = goAsync()
                PickRemoval.remove(context.applicationContext, pick) { pending?.finish() }
            }
            return
        }
        super.onReceive(context, intent)
    }

    override fun onDisabled(context: Context) {
        AccountCheck.widgetGone(context)
        super.onDisabled(context)
    }

    companion object {
        const val ACTION_REMOVE = "de.networkxxiii.fernseher.action.WIDGET_REMOVE_PICK"
        const val EXTRA_PICK = "de.networkxxiii.fernseher.extra.PICK"
        const val EXTRA_TOKEN = "de.networkxxiii.fernseher.extra.WIDGET_TOKEN"
    }
}

/**
 * Removing a pick from the widget: out of the device's picks at once (the widget and reminders follow),
 * then out of the account's plan by its own request (no If-Match, so a change on the website meanwhile
 * isn't overwritten), when there is a network; signed out, the device's picks are all there is.
 */
object PickRemoval {
    private const val WORK = "remove-pick-"

    /** All removals still to send: cancelled at sign-out, as they belong to that sign-in. */
    const val TAG = "remove-pick"
    const val KEY_PICK = "pick"

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)

    /** The app's own secret for the widget's ✕ intents (made once; two drawings at once agree on it). */
    @Synchronized
    fun token(context: Context): String {
        val prefs = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
        prefs.getString("remove_token", null)?.let { return it }
        val token = java.util.UUID.randomUUID().toString()
        prefs.edit(commit = true) { putString("remove_token", token) }
        return token
    }

    /** Takes [pick] out here at once and out of the account when online; [done] when the device's part is. */
    fun remove(context: Context, pick: Long, done: () -> Unit = {}) {
        val data = FernseherData.get(context)
        // The settings change on the main thread, as everywhere (the sync reads them there).
        scope.launch {
            try {
                // Offline the widget still draws the rest of the plan.
                data.planner.keepStoredWithout(pick)
                data.planner.setPicked(pick, false)
                Widgets.update(context)
                de.networkxxiii.fernseher.reminders.ReminderWorker.update(context)
            } finally {
                done()
            }
        }
        if (data.account.state.value !is de.networkxxiii.fernseher.core.data.AccountState.SignedIn) return
        val request = OneTimeWorkRequestBuilder<PickRemovalWorker>()
            .addTag(TAG)
            .setInputData(androidx.work.workDataOf(KEY_PICK to pick))
            .setConstraints(androidx.work.Constraints.Builder().setRequiredNetworkType(androidx.work.NetworkType.CONNECTED).build())
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK + pick, ExistingWorkPolicy.REPLACE, request)
    }
}

/** Takes one pick out of the account's plan; tried again later while the server can't be reached. */
class PickRemovalWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val pick = inputData.getLong(PickRemoval.KEY_PICK, -1L)
        if (pick < 0) return Result.success()
        val data = FernseherData.get(applicationContext)
        val done = withContext(Dispatchers.Main.immediate) { data.accountSync.removePick(pick) }
        if (!done) return if (runAttemptCount < 5) Result.retry() else Result.success()
        // The account's plan came in: what else changed there shows too.
        Widgets.update(applicationContext)
        de.networkxxiii.fernseher.reminders.ReminderWorker.update(applicationContext)
        return Result.success()
    }
}
