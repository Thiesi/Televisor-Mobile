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

    /**
     * Sets [list], leaving out reminders already shown (a window alarm comes up to ten minutes early,
     * and is still ahead when the reminders are set again), and cancels every set reminder not in it.
     */
    fun replace(list: List<Reminder>, now: Instant = Instant.now()) {
        val shown = shown(now)
        val due = list.filter { key(it) !in shown }
        val keep = due.map { it.pick }.toSet()
        scheduled().filter { it.pick !in keep }.forEach(::cancel)
        prefs.edit { putString(KEY, Reminder.listToJson(due)) }
        due.forEach { set(it, now) }
    }

    /** Notes that [r] came, so setting the reminders again doesn't bring it twice. */
    fun shown(r: Reminder, now: Instant = Instant.now()) {
        // The worker (setting reminders inside their window) and the receiver both note reminders:
        // one read-and-write at a time, so neither loses the other's.
        synchronized(LOCK) {
            val keys = shown(now) + key(r)
            prefs.edit(commit = true) { putStringSet(SHOWN, keys) }
        }
    }

    /** The reminders that came, as "pick@at"; those more than a day past are forgotten. */
    private fun shown(now: Instant): Set<String> {
        val horizon = now.minusSeconds(86_400).epochSecond
        return prefs.getStringSet(SHOWN, emptySet()).orEmpty().filterTo(HashSet()) { k ->
            (k.substringAfter('@').toLongOrNull() ?: 0) > horizon
        }
    }

    private fun key(r: Reminder) = "${r.pick}@${r.at.epochSecond}"

    /** The "Remind me later" reminders waiting, each with its new time as [Reminder.at]. */
    fun snoozed(): List<Reminder> = Reminder.listFromJson(prefs.getString(SNOOZED, null))

    /**
     * Keeps the waiting "Remind me later" reminders that [keep] still wants (the pick is still
     * picked, reminders are on) and sets them again (after a restart they are gone); cancels the rest.
     */
    fun keepSnoozed(now: Instant = Instant.now(), keep: (Reminder) -> Boolean) {
        val (kept, dropped) = snoozed().partition { keep(it) && it.at.isAfter(now) }
        dropped.forEach { snoozePending(it, PendingIntent.FLAG_NO_CREATE)?.let { p -> alarms.cancel(p); p.cancel() } }
        kept.forEach { arm(it.at.toEpochMilli(), snoozePending(it, PendingIntent.FLAG_UPDATE_CURRENT) ?: return@forEach) }
        prefs.edit { putString(SNOOZED, Reminder.listToJson(kept)) }
    }

    /** A "Remind me later" reminder came. */
    fun snoozeCame(pick: Long) {
        prefs.edit { putString(SNOOZED, Reminder.listToJson(snoozed().filter { it.pick != pick })) }
    }

    private fun set(r: Reminder, now: Instant) {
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
        if (at - WINDOW_MS <= now.toEpochMilli()) {
            // Already inside its window: the system would start the window now and could bring it up
            // to ten minutes late. It may come early, so it comes now (once: noted as shown).
            pending.cancel()
            shown(r, now)
            context.sendBroadcast(intent(context, r))
            return
        }
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at - WINDOW_MS, WINDOW_MS, pending)
    }

    /** "Remind me later": the reminder again [SNOOZE_MS] from [now], kept apart from the set reminders. */
    fun snooze(r: Reminder, now: Instant) {
        val later = r.copy(at = Instant.ofEpochMilli(now.toEpochMilli() + SNOOZE_MS))
        prefs.edit { putString(SNOOZED, Reminder.listToJson(snoozed().filter { it.pick != r.pick } + later)) }
        arm(later.at.toEpochMilli(), snoozePending(later, PendingIntent.FLAG_UPDATE_CURRENT) ?: return)
    }

    private fun snoozePending(r: Reminder, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(context, 0, intent(context, r, ACTION, scheme = SNOOZE_SCHEME), flags or PendingIntent.FLAG_IMMUTABLE)

    private fun arm(at: Long, pending: PendingIntent) {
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
        private const val SHOWN = "shown"
        private const val SNOOZED = "snoozed"
        private val LOCK = Any()
        const val SNOOZE_SCHEME = "snooze"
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
