package de.networkxxiii.fernseher.planner

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.PlanChange
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.startEdge
import de.networkxxiii.fernseher.reminders.ReminderNotifications
import de.networkxxiii.fernseher.shell.OpenRequest
import de.networkxxiii.fernseher.shell.Tab
import java.time.Instant

/** One change in words: "Tatort: now Thu 10 Dec 20:30 on Das Erste (was Thu 10 Dec 20:15)". */
fun PlanChange.describe(context: Context, names: Map<String, String>, lang: String, now: Instant): String {
    val was = Formats.moment(from, lang, now)
    return when (kind) {
        PlanChange.Kind.Moved -> {
            val at = to?.let { Formats.moment(it, lang, now) } ?: was
            val channel = channels.firstOrNull()?.let { names[it] ?: it }
            if (channel != null) context.getString(R.string.planner_change_moved, title, at, channel, was)
            else context.getString(R.string.planner_change_moved_plain, title, at, was)
        }
        PlanChange.Kind.Mediathek -> context.getString(R.string.planner_change_mediathek, title, was)
        PlanChange.Kind.Unplanned -> context.getString(R.string.planner_change_unplanned, title, was)
    }
}

/** At the top of the planner: what new programme data changed, each opening its programme; "Got it" clears it. */
@Composable
fun PlanChangesNotice(
    changes: List<PlanChange>,
    names: Map<String, String>,
    lang: String,
    now: Instant,
    onProgramme: (Long) -> Unit,
    onSeen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Column(
        modifier
            .fillMaxWidth()
            .background(StationColors.BackgroundRaised)
            .startEdge(StationColors.Amber, 3.dp)
            .padding(start = 3.dp)
            .padding(horizontal = Spacing.L, vertical = Spacing.M)
            .testTag(PlannerTags.CHANGES),
        verticalArrangement = Arrangement.spacedBy(Spacing.S),
    ) {
        Text(stringResource(R.string.planner_changes), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp), color = StationColors.Text)
        for (c in changes) {
            Text(
                c.describe(context, names, lang, now),
                style = MaterialTheme.typography.bodyMedium,
                // Steel: each line opens its programme, like a link.
                color = StationColors.Steel,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onProgramme(c.event) }
                    .padding(vertical = Spacing.Xs)
                    .testTag(PlannerTags.change(c.event)),
            )
        }
        StationButton(stringResource(R.string.planner_changes_seen), onSeen, Modifier.testTag(PlannerTags.CHANGES_SEEN))
    }
}

object PlanChangeNotifications {
    const val CHANNEL = "plan_changes"
    private const val ID = 0x504c414e // "PLAN": one notification, replaced by the next

    fun createChannel(context: Context) {
        val channel = NotificationChannel(CHANNEL, context.getString(R.string.plan_change_channel), NotificationManager.IMPORTANCE_DEFAULT)
        channel.description = context.getString(R.string.plan_change_channel_note)
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private const val PREFS = "plan_changes"
    private const val TOLD = "told"

    private fun key(c: PlanChange) = "${c.event}/${c.kind}/${c.to?.epochSecond}"

    /**
     * Tells of [changes] if any is new since the last time (the reminder worker calls this after each
     * plan, so only with reminders on); the notification lists them all and opens the planner. With
     * none left, one shown before goes. The TV has no planner: it tells nothing.
     */
    fun showNew(context: Context, changes: List<PlanChange>, names: Map<String, String>, now: Instant) {
        if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return
        if (changes.isEmpty()) cancel(context)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val told = prefs.getStringSet(TOLD, emptySet()).orEmpty()
        val keys = changes.map(::key).toSet()
        if (keys != told) prefs.edit { putStringSet(TOLD, keys) }
        if ((keys - told).isNotEmpty()) show(context, changes, names, now)
    }

    /** The person has seen the changes in the planner: the notification goes too. */
    fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(ID)

    private fun show(context: Context, changes: List<PlanChange>, names: Map<String, String>, now: Instant) {
        if (changes.isEmpty() || !ReminderNotifications.allowed(context)) return
        createChannel(context)
        val lang = context.getString(de.networkxxiii.fernseher.core.ui.R.string.ui_locale)
        val lines = changes.map { it.describe(context, names, lang, now) }
        val open = PendingIntent.getActivity(
            context, 0, OpenRequest.ToTab(Tab.Planner).intent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val style = NotificationCompat.InboxStyle()
        lines.forEach(style::addLine)
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(StationColors.Steel.toArgb())
            .setContentTitle(context.getString(R.string.plan_change_title))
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
}
