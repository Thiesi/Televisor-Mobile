package de.networkxxiii.fernseher.planner

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.api.ApiOffer
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.reminders.ReminderNotifications
import de.networkxxiii.fernseher.shell.OpenRequest
import java.time.Instant

/**
 * New finds of kept searches (M9): one notification, replaced by the next, listing what was suggested
 * or picked since the last one; it opens the kept-searches page, which counts them as seen. Its own
 * channel, so it can be switched off apart from the reminders.
 */
object KeptSearchNotifications {
    const val CHANNEL = "kept_searches"
    private const val ID = 0x4b455054 // "KEPT"

    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.kept_channel), NotificationManager.IMPORTANCE_DEFAULT)
        channel.description = context.getString(R.string.kept_channel_note)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    /** One find in words: "Tatort · Mon 14 Dec 20:15 · suggested". */
    fun line(context: Context, o: ApiOffer, now: Instant): String {
        val lang = context.getString(de.networkxxiii.fernseher.core.ui.R.string.ui_locale)
        val at = Formats.moment(o.event.start, lang, now)
        return context.getString(if (o.state == ApiOffer.ADDED) R.string.kept_notify_added else R.string.kept_notify_suggested, o.event.title, at)
    }

    /** Tells of [found] (finds not told of before); nothing without the permission. */
    fun show(context: Context, found: List<ApiOffer>, now: Instant) {
        if (found.isEmpty() || !ReminderNotifications.allowed(context)) return
        createChannel(context)
        val lines = found.sortedBy { it.event.start }.map { line(context, it, now) }
        val open = PendingIntent.getActivity(
            context, ID, OpenRequest.KeptSearches.intent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val style = NotificationCompat.InboxStyle()
        lines.forEach(style::addLine)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(StationColors.Steel.toArgb())
            .setContentTitle(context.getString(R.string.kept_notify_title, found.size.toString()))
            .setContentText(lines.first())
            .setStyle(style)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(ID, notification)
        } catch (_: SecurityException) {
            // The permission was taken away a moment ago.
        }
    }

    /** The finds were seen (the page opened): the notification goes. */
    fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(ID)
}
