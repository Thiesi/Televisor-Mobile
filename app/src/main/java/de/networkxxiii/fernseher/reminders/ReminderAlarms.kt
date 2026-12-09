package de.networkxxiii.fernseher.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.edit
import de.networkxxiii.fernseher.core.data.Reminder
import java.time.Instant

/**
 * The reminders as alarms. Exact when the system allows it; otherwise in a window that ends at the
 * reminder's time, so it may come up to [WINDOW_MS] early but not late (the plan's decision). The
 * set reminders are kept outside backups, to cancel them and to show them again after a restart.
 */
class ReminderAlarms(private val context: Context) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** The reminders set now. */
    fun scheduled(): List<Reminder> = Reminder.listFromJson(prefs.getString(KEY, null))

    /** Sets [list] and cancels every set reminder not in it. */
    fun replace(list: List<Reminder>) {
        val keep = list.map { it.pick }.toSet()
        scheduled().filter { it.pick !in keep }.forEach(::cancel)
        list.forEach(::set)
        prefs.edit { putString(KEY, Reminder.listToJson(list)) }
    }

    private fun set(r: Reminder) {
        val at = r.at.toEpochMilli()
        val pending = pending(r, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        if (exactAllowed(context)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                return
            } catch (_: SecurityException) {
                // Taken away a moment ago: fall back to the window.
            }
        }
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at - WINDOW_MS, WINDOW_MS, pending)
    }

    /** "Remind me later": the reminder again [SNOOZE_MS] from [now]. Not one of the set reminders. */
    fun snooze(r: Reminder, now: Instant) {
        val at = now.toEpochMilli() + SNOOZE_MS
        val pending = PendingIntent.getBroadcast(
            context, 0, intent(context, r, ACTION, scheme = "snooze"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (exactAllowed(context)) {
            try {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                return
            } catch (_: SecurityException) {
                // Taken away a moment ago: inexact instead.
            }
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }

    private fun cancel(r: Reminder) {
        pending(r, PendingIntent.FLAG_NO_CREATE)?.let {
            alarms.cancel(it)
            it.cancel()
        }
    }

    private fun pending(r: Reminder, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(context, 0, intent(context, r), flags or PendingIntent.FLAG_IMMUTABLE)

    companion object {
        private const val FILE = "reminders"
        private const val KEY = "set"
        const val ACTION = "de.networkxxiii.fernseher.action.REMINDER"
        const val SNOOZE = "de.networkxxiii.fernseher.action.REMINDER_LATER"

        /** How much later "Remind me later" reminds again. */
        const val SNOOZE_MS = 10 * 60 * 1000L
        const val EXTRA = "reminder"

        /** How early a reminder may come without the exact-alarm permission. */
        const val WINDOW_MS = 10 * 60 * 1000L

        /** One alarm per pick: the data tells them apart, the extra carries the reminder. */
        fun intent(context: Context, r: Reminder, action: String = ACTION, scheme: String = "reminder"): Intent =
            Intent(context, ReminderReceiver::class.java)
                .setAction(action)
                .setData(Uri.fromParts(scheme, r.pick.toString(), null))
                .putExtra(EXTRA, r.toJson().toString())

        fun exactAllowed(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
    }
}
