package de.networkxxiii.fernseher.reminders

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Settings
import de.networkxxiii.fernseher.core.data.Variant
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.guide.VariantChips

object ReminderTags {
    const val SECTION = "reminders"
    const val NOTIFICATIONS_OFF = "reminders_notifications_off"
    const val OPEN_NOTIFICATIONS = "reminders_open_notifications"
    const val NOT_EXACT = "reminders_not_exact"
    const val ALLOW_EXACT = "reminders_allow_exact"
    fun minutes(m: Int) = "reminders_minutes_$m"
}

/**
 * The reminder time, with what the system allows: asks for notifications when reminders are turned
 * on, says so when they are off, and explains the exact-alarm permission while it is missing.
 */
@Composable
fun ReminderSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { FernseherData.get(context).settings }
    val minutes by settings.reminderMinutes.collectAsStateWithLifecycle()
    var notify by remember { mutableStateOf(ReminderNotifications.allowed(context)) }
    var exact by remember { mutableStateOf(ReminderAlarms.exactAllowed(context)) }
    // Back from the system's settings: read what was allowed.
    LifecycleResumeEffect(Unit) {
        notify = ReminderNotifications.allowed(context)
        exact = ReminderAlarms.exactAllowed(context)
        onPauseOrDispose { }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { notify = it }
    ReminderContent(
        minutes, notify, exact, modifier,
        onMinutes = { m ->
            settings.setReminderMinutes(m)
            if (m > 0 && !notify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        },
        onOpenNotifications = { openNotificationSettings(context) },
        onAllowExact = { openExactAlarmSettings(context) },
    )
}

@Composable
fun ReminderContent(
    minutes: Int,
    notificationsAllowed: Boolean,
    exactAllowed: Boolean,
    modifier: Modifier = Modifier,
    onMinutes: (Int) -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    onAllowExact: () -> Unit = {},
) {
    Column(modifier.testTag(ReminderTags.SECTION), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
        Text(
            stringResource(R.string.reminders).uppercaseForUi(),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.reminders_note), style = MaterialTheme.typography.bodyMedium)
        val off = stringResource(R.string.reminders_off)
        val choices = Settings.REMINDER_CHOICES.map { m ->
            Variant(m.toString(), if (m == 0) off else stringResource(R.string.reminders_minutes, m.toString()))
        }
        VariantChips(
            choices,
            minutes.toString(),
            stringResource(R.string.reminders_choice),
            onSelect = { onMinutes(it.toInt()) },
            tag = { ReminderTags.minutes(it.toInt()) },
        )
        if (minutes > 0 && !notificationsAllowed) {
            Notice(
                stringResource(R.string.reminders_notifications_off),
                Modifier
                    .fillMaxWidth()
                    .testTag(ReminderTags.NOTIFICATIONS_OFF),
                warning = true,
            )
            StationButton(
                stringResource(R.string.reminders_open_notifications), onOpenNotifications,
                Modifier.testTag(ReminderTags.OPEN_NOTIFICATIONS), kind = ButtonKind.Secondary,
            )
        } else if (minutes > 0 && !exactAllowed) {
            Text(
                stringResource(R.string.reminders_not_exact),
                style = MaterialTheme.typography.bodySmall,
                color = StationColors.TextMuted,
                modifier = Modifier.testTag(ReminderTags.NOT_EXACT),
            )
            StationButton(
                stringResource(R.string.reminders_allow_exact), onAllowExact,
                Modifier.testTag(ReminderTags.ALLOW_EXACT), kind = ButtonKind.Secondary,
            )
        }
    }
}

private fun openNotificationSettings(context: Context) {
    start(context, Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName))
}

private fun openExactAlarmSettings(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    start(context, Intent(SystemSettings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, ("package:" + context.packageName).toUri()))
}

private fun start(context: Context, intent: Intent) {
    if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No such settings page on this device.
    }
}
