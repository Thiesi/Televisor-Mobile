package de.networkxxiii.fernseher.reminders

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.planner.PlanChangeNotifications
import de.networkxxiii.fernseher.core.data.Airing
import de.networkxxiii.fernseher.core.data.CurrentPlan
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Reminder
import de.networkxxiii.fernseher.core.data.Reminders
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.shell.OpenRequest
import androidx.compose.ui.graphics.toArgb
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Sets the reminders from the plan of the picks: after a change of the picks, the preference, the
 * hidden channels or the reminder time, after new programme data, after a restart and after the
 * clock or time zone changed. Without a connection it uses the stored plan for the same picks; with
 * none, it leaves the set reminders and tries again later.
 */
class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val data = FernseherData.get(applicationContext)
        val alarms = ReminderAlarms(applicationContext)
        val minutes = data.settings.reminderMinutes.value
        // "Remind me later" stays only for programmes still picked, with reminders on.
        val picked = data.planner.picks.value.map { it.event }.toSet()
        alarms.keepSnoozed { minutes > 0 && it.pick in picked }
        if (minutes == 0) {
            alarms.replace(emptyList())
            return Result.success()
        }
        return when (val current = data.planner.current()) {
            CurrentPlan.NoPicks -> {
                alarms.replace(emptyList())
                Result.success()
            }
            CurrentPlan.Unknown -> Result.retry()
            is CurrentPlan.Known -> {
                val names = data.guide.channels.first().flatMap { c -> c.variants.map { it.slug to it.name } }.toMap()
                // The picks' own airings, for those the plan expects in the Mediathek after them.
                val expected = current.plan.result.assignments
                    .filter { it.option?.kind == "mediathek" && (it.option?.certainty ?: 1.0) < 1.0 }
                val airings = expected.mapNotNull { a ->
                    data.guide.programme(a.event)?.let { a.event to Airing(it.start, it.end, it.channel) }
                }.toMap()
                val now = data.clock.instant()
                val list = Reminders.of(current.plan.result, minutes, now, airings)
                    .map { it.copy(channel = names[it.channel] ?: it.channel) }
                alarms.replace(list, now)
                // New programme data that moved or dropped a planned airing: a notification too.
                PlanChangeNotifications.showNew(applicationContext, data.planner.changes.first(), names, now)
                Result.success()
            }
        }
    }

    companion object {
        private const val NAME = "reminders"

        /** Sets the reminders again soon; a newer call replaces one still waiting. */
        fun update(context: Context) {
            val request = OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(1, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.REPLACE, request)
        }
    }
}

/** The system's moments when alarms are lost or due times move: restart, update, clock, permission. */
class ReminderSystemReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in ACTIONS) {
            ReminderWorker.update(context)
            de.networkxxiii.fernseher.widgets.Widgets.update(context)
        }
    }

    private companion object {
        val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_LOCALE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
        )
    }
}

/** A reminder is due (the notification, unless it is no longer current), or "Remind me later" was tapped. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminder = intent.getStringExtra(ReminderAlarms.EXTRA)?.let(Reminder::fromJson) ?: return
        val alarms = ReminderAlarms(context)
        when (intent.action) {
            ReminderAlarms.ACTION -> {
                if (intent.data?.scheme == ReminderAlarms.SNOOZE_SCHEME) alarms.snoozeCame(reminder.pick) else alarms.shown(reminder)
                val now = Instant.now()
                ReminderNotifications.show(context, reminder, now)
                // The TV app, if it is on screen, shows it as a banner (TVs don't show the notification).
                if (reminder.current(now)) de.networkxxiii.fernseher.tv.TvHost.due.tryEmit(reminder)
            }
            ReminderAlarms.SNOOZE -> {
                NotificationManagerCompat.from(context).cancel(ReminderNotifications.id(reminder.pick))
                alarms.snooze(reminder, Instant.now())
            }
        }
    }
}

object ReminderNotifications {
    const val CHANNEL = "reminders"

    /** The channel, named in the person's language; creating it again only updates the name. */
    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_HIGH)
        channel.description = context.getString(R.string.reminder_channel_note)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    fun allowed(context: Context): Boolean {
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun activity(context: Context, open: OpenRequest.Programme, tag: String): PendingIntent = PendingIntent.getActivity(
        context, 0, open.intent(context, tag), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Shows [r], unless it is no longer current or notifications are off. A TV reminder opens the
     * airing and offers "Remind me later" while that leaves time before the end; a Mediathek reminder
     * offers to play it.
     */
    fun show(context: Context, r: Reminder, now: Instant) {
        if (!r.current(now) || !allowed(context)) return
        createChannel(context)
        val open = activity(context, OpenRequest.Programme(r.event), "${r.pick}/open")
        val time = Formats.hm(r.start) + "–" + Formats.hm(r.end)
        val text = when {
            r.kind == Reminder.Kind.Mediathek -> context.getString(R.string.reminder_mediathek)
            r.channel.isEmpty() -> time
            else -> context.getString(R.string.reminder_text, time, r.channel)
        }
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(StationColors.Steel.toArgb())
            .setContentTitle(r.title)
            .setContentText(text)
            .setSubText(r.subtitle.ifEmpty { null })
            .setWhen((if (r.kind == Reminder.Kind.Tv) r.start else r.at).toEpochMilli())
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
        if (r.kind == Reminder.Kind.Mediathek) {
            val play = activity(context, OpenRequest.Programme(r.event, play = true), "${r.pick}/play")
            builder.addAction(0, context.getString(R.string.reminder_play), play)
        }
        builder.addAction(0, context.getString(R.string.reminder_open), open)
        if (r.kind == Reminder.Kind.Tv && now.plusMillis(ReminderAlarms.SNOOZE_MS).isBefore(r.end)) {
            val later = PendingIntent.getBroadcast(
                context, 0, ReminderAlarms.intent(context, r, ReminderAlarms.SNOOZE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, context.getString(R.string.reminder_later), later)
        }
        try {
            NotificationManagerCompat.from(context).notify(id(r.pick), builder.build())
        } catch (_: SecurityException) {
            // The permission was taken away a moment ago.
        }
    }

    fun id(pick: Long): Int = (pick xor (pick ushr 32)).toInt()
}
