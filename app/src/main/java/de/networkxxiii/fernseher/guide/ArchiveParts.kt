package de.networkxxiii.fernseher.guide

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.DayLoad
import de.networkxxiii.fernseher.core.data.SyncError
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationColors
import java.time.LocalDate

object ArchiveTags {
    const val LOADING = "archive_loading"
    const val FAILED = "archive_failed"
    const val RETRY = "archive_retry"
}

/** The first day the day arrows reach: the archive's, or the first synced day without one. */
fun firstDay(status: DataStatus?): LocalDate? {
    val days = status?.days.orEmpty()
    val synced = days.firstOrNull() ?: return null
    return status?.archiveFirst?.takeIf { it < synced } ?: synced
}

/** An archive day on its way, or why it could not be fetched (with a retry). Nothing for other states. */
@Composable
fun ArchiveDayState(load: DayLoad?, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    when (load) {
        DayLoad.Loading -> Text(
            stringResource(R.string.archive_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = StationColors.TextMuted,
            modifier = modifier
                .padding(horizontal = Spacing.L, vertical = Spacing.M)
                .testTag(ArchiveTags.LOADING),
        )
        is DayLoad.Failed -> Column(
            modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.L, vertical = Spacing.M)
                .testTag(ArchiveTags.FAILED),
            verticalArrangement = Arrangement.spacedBy(Spacing.S),
        ) {
            Notice(stringResource(archiveError(load.error)), Modifier.fillMaxWidth(), warning = load.error != SyncError.Offline)
            StationButton(stringResource(R.string.programme_retry), onRetry, Modifier.testTag(ArchiveTags.RETRY), kind = ButtonKind.Secondary)
        }
        else -> Unit
    }
}

fun archiveError(error: SyncError): Int = when (error) {
    SyncError.Offline -> R.string.archive_offline
    SyncError.RateLimited -> R.string.archive_busy
    SyncError.Server -> R.string.archive_failed
}
