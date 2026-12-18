package de.networkxxiii.fernseher.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.SyncError
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TimeText
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import java.time.Instant

object DataTags {
    const val STALE = "data_stale"
    const val SECTION = "data_section"
    const val SYNC_HINT = "data_sync_hint"
}

/** The language the strings come from ("de" or "en"), for the date formats. */
@Composable
fun uiLanguage(): String = stringResource(de.networkxxiii.fernseher.core.ui.R.string.ui_locale)

/**
 * The website's warning above the guide: shown when the last EPG grab the device knows of is more than
 * six hours old, or nothing has arrived yet. Without a connection it says so in one more sentence.
 */
@Composable
fun StaleNotice(status: DataStatus?, now: Instant, modifier: Modifier = Modifier) {
    if (status == null || !status.isStale(now)) return
    if (status.epgUpdated == null && status.syncing) return // the first sync is running; the indicator shows it
    val lang = uiLanguage()
    val text = buildString {
        append(
            status.epgUpdated?.let { stringResource(R.string.data_stale, Formats.moment(it, lang, now)) }
                ?: stringResource(R.string.data_none),
        )
        if (status.lastError == SyncError.Offline && !status.syncing) append(' ').append(stringResource(R.string.data_offline))
    }
    Notice(
        text,
        modifier
            .fillMaxWidth()
            .testTag(DataTags.STALE)
            .semantics { liveRegion = LiveRegionMode.Polite },
        warning = true,
    )
}

/**
 * The settings' section about the programme data on the device. Syncing now is pulling the page down,
 * as in Now and the guide; for TalkBack the line that says so carries it as an action (a line TalkBack
 * stops on: the section itself is no stop of its own).
 */
@Composable
fun DataSection(status: DataStatus?, now: Instant, onSync: () -> Unit, modifier: Modifier = Modifier) {
    val lang = uiLanguage()
    val today = Formats.calendarDay(now)
    val syncNow = stringResource(R.string.sync_now)
    Column(
        modifier.testTag(DataTags.SECTION),
        verticalArrangement = Arrangement.spacedBy(Spacing.S),
    ) {
        Text(
            stringResource(R.string.data_heading).uppercaseForUi(),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        if (status?.epgUpdated == null) {
            Text(stringResource(R.string.data_none), style = MaterialTheme.typography.bodyMedium)
        } else {
            Line(stringResource(R.string.data_as_of), Formats.moment(status.epgUpdated!!, lang, now))
        }
        if (status != null && status.days.isNotEmpty()) {
            Text(
                pluralStringResource(
                    R.plurals.data_days,
                    status.days.size,
                    status.days.size,
                    Formats.day(status.days.max(), lang, today),
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        status?.lastSync?.let { Line(stringResource(R.string.data_synced), Formats.moment(it, lang, now)) }
        status?.lastError?.takeIf { !status.syncing }?.let { error ->
            Text(
                stringResource(
                    when (error) {
                        SyncError.Offline -> R.string.sync_failed_offline
                        SyncError.RateLimited -> R.string.sync_failed_busy
                        SyncError.Server -> R.string.sync_failed_server
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = StationColors.Amber,
            )
        }
        Text(
            stringResource(if (status?.syncing == true) R.string.sync_running else R.string.sync_pull),
            style = MaterialTheme.typography.bodySmall,
            color = StationColors.TextMuted,
            modifier = Modifier.testTag(DataTags.SYNC_HINT).semantics {
                liveRegion = LiveRegionMode.Polite
                customActions = listOf(CustomAccessibilityAction(syncNow) { onSync(); true })
            },
        )
    }
}

@Composable
private fun Line(label: String, value: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
        Text(value, style = TimeText)
    }
}
