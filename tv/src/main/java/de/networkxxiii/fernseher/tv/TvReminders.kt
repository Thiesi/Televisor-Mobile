package de.networkxxiii.fernseher.tv

import android.Manifest
import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.Reminder
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.core.ui.genreEdge
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Settings
import de.networkxxiii.fernseher.core.ui.StationColors

/**
 * Reminders on the TV (M6.4): the same reminder time as on the phone (a notification before each
 * picked programme the plan puts on TV), with what the TV allows.
 */
@Composable
fun TvReminderSection() {
    val context = LocalContext.current
    val settings = remember { FernseherData.get(context).settings }
    val minutes by settings.reminderMinutes.collectAsStateWithLifecycle()
    var notify by remember { mutableStateOf(notificationsAllowed(context)) }
    var exact by remember { mutableStateOf(exactAllowed(context)) }
    LifecycleResumeEffect(Unit) {
        notify = notificationsAllowed(context)
        exact = exactAllowed(context)
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notify = it }
    TvReminderContent(
        minutes, notify, exact,
        canOpenNotifications = remember { resolves(context, notificationSettings(context)) },
        canAllowExact = remember { exactSettings(context)?.let { resolves(context, it) } == true },
        onMinutes = { m ->
            settings.setReminderMinutes(m)
            if (m > 0 && !notify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        },
        onOpenNotifications = { start(context, notificationSettings(context)) },
        onAllowExact = { exactSettings(context)?.let { start(context, it) } },
    )
}

@Composable
fun TvReminderContent(
    minutes: Int,
    notificationsAllowed: Boolean,
    exactAllowed: Boolean,
    canOpenNotifications: Boolean = true,
    canAllowExact: Boolean = true,
    onMinutes: (Int) -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onAllowExact: () -> Unit = {},
) {
    TvSectionHeading(stringResource(R.string.tv_reminders), Modifier.padding16())
    Text(stringResource(R.string.tv_reminders_note), style = MaterialTheme.typography.bodyLarge, color = StationColors.TextMuted, modifier = Modifier.width(720.dp))
    // Coming into the row, the focus lands on the chosen time.
    val choices = remember { Settings.REMINDER_CHOICES.associateWith { FocusRequester() } }
    val chosen = choices[minutes] ?: choices.getValue(0)
    Row(Modifier.focusRestorer(chosen).focusGroup().testTag(TvTags.REMINDERS), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Settings.REMINDER_CHOICES.forEach { m ->
            TvButton(
                if (m == 0) stringResource(R.string.tv_reminders_off) else stringResource(R.string.tv_reminders_minutes, m.toString()),
                onClick = { onMinutes(m) },
                modifier = Modifier.focusRequester(choices.getValue(m)).testTag(TvTags.reminder(m)),
                selected = m == minutes,
            )
        }
    }
    if (minutes > 0 && !notificationsAllowed) {
        Text(
            stringResource(R.string.tv_reminders_notifications_off),
            style = MaterialTheme.typography.bodyLarge,
            color = StationColors.Amber,
            modifier = Modifier.width(720.dp).testTag(TvTags.REMINDERS_OFF),
        )
        if (canOpenNotifications) TvButton(stringResource(R.string.tv_reminders_open_notifications), onClick = onOpenNotifications)
    } else if (minutes > 0 && !exactAllowed) {
        Text(
            stringResource(R.string.tv_reminders_not_exact),
            style = MaterialTheme.typography.bodyMedium,
            color = StationColors.TextMuted,
            modifier = Modifier.width(720.dp).testTag(TvTags.REMINDERS_NOT_EXACT),
        )
        if (canAllowExact) TvButton(stringResource(R.string.tv_reminders_allow_exact), onClick = onAllowExact)
    }
}

private fun Modifier.padding16() = this.then(Modifier.padding(top = 16.dp))

private fun notificationsAllowed(context: Context): Boolean {
    val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    return granted && NotificationManagerCompat.from(context).areNotificationsEnabled()
}

private fun exactAllowed(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

private fun notificationSettings(context: Context) =
    Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName)

private fun exactSettings(context: Context): Intent? =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) null
    else Intent(SystemSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, ("package:" + context.packageName).toUri())

/** TVs leave out many of the phone's settings pages: a button only where the page exists. */
private fun resolves(context: Context, intent: Intent) = intent.resolveActivity(context.packageManager) != null

private fun start(context: Context, intent: Intent) {
    if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No such settings page on this TV.
    }
}

/** A reminder that came while the TV app is on screen: what, when and where, for [BANNER_MS]. */
@Composable
fun TvReminderBanner(r: Reminder, modifier: Modifier = Modifier) {
    val text = when {
        r.kind == Reminder.Kind.Mediathek -> stringResource(R.string.tv_banner_mediathek)
        r.channel.isEmpty() -> "${Formats.hm(r.start)}–${Formats.hm(r.end)}"
        else -> stringResource(R.string.tv_banner_tv, Formats.hm(r.start), Formats.hm(r.end), r.channel)
    }
    val label = stringResource(R.string.tv_banner)
    Column(
        modifier
            .width(460.dp)
            .background(StationColors.Panel)
            .border(1.dp, StationColors.Line)
            .genreEdge(StationColors.Steel)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
            .testTag(TvTags.BANNER),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label.uppercaseForUi(), style = MonoSmall, color = StationColors.Steel)
        Text(
            r.title,
            style = MaterialTheme.typography.titleMedium,
            color = StationColors.Text,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(text, style = TimeText, color = StationColors.TextMuted)
    }
}
