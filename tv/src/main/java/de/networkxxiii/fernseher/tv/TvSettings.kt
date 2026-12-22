package de.networkxxiii.fernseher.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Surface
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.SyncError
import de.networkxxiii.fernseher.core.ui.ControlLabel
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import java.time.Instant

/** The TV's settings: the programme data and its sync, and what the app is. */
@Composable
fun TvSettingsScreen(status: DataStatus?, now: Instant, onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    val lang = tvLanguage()
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TvAccountSection()
        TvReminderSection()
        TvSectionHeading(stringResource(R.string.tv_settings_data), Modifier.padding(top = 16.dp))
        Text(
            status?.epgUpdated?.let { stringResource(R.string.tv_settings_updated, Formats.moment(it, lang, now)) }
                ?: stringResource(R.string.tv_settings_never),
            style = MaterialTheme.typography.bodyLarge,
            color = StationColors.Text,
        )
        Text(
            stringResource(de.networkxxiii.fernseher.core.ui.R.string.data_sources),
            style = MaterialTheme.typography.bodyLarge,
            color = StationColors.TextMuted,
            modifier = Modifier.testTag(TvTags.SOURCES),
        )
        val failure = when (status?.lastError.takeIf { status?.syncing != true }) {
            SyncError.Offline -> R.string.tv_sync_failed_offline
            SyncError.RateLimited -> R.string.tv_sync_failed_busy
            SyncError.Server -> R.string.tv_sync_failed_server
            null -> null
        }
        failure?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge, color = StationColors.Amber, modifier = Modifier.width(720.dp)) }
        val syncing = status?.syncing == true
        TvButton(
            stringResource(if (syncing) R.string.tv_sync_running else R.string.tv_sync_now),
            onClick = { if (!syncing) onRefresh() },
            modifier = Modifier.testTag(TvTags.SYNC),
        )
        TvSectionHeading(stringResource(R.string.tv_settings_about), Modifier.padding(top = 16.dp))
        // Focusable, so the remote can scroll down to it (it is the last thing on the page).
        var about by remember { mutableStateOf(false) }
        Text(
            stringResource(R.string.tv_settings_version, appVersion()),
            style = MaterialTheme.typography.bodyLarge,
            color = StationColors.TextMuted,
            modifier = Modifier
                .width(720.dp)
                .onFocusChanged { about = it.isFocused }
                .focusable()
                .border(if (about) 3.dp else 0.dp, if (about) StationColors.Steel else Color.Transparent)
                .padding(8.dp)
                .testTag(TvTags.ABOUT),
        )
    }
}

@Composable
fun TvSectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercaseForUi(), style = MonoSmall, color = StationColors.TextMuted, modifier = modifier.semantics { heading() })
}

/** A control for the remote: steel outline, steel fill under the focus (the station's buttons). */
@Composable
fun TvButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean? = null) {
    Surface(
        onClick = onClick,
        // One of a choice: the chosen one carries a check mark and says so to TalkBack.
        modifier = if (selected == null) modifier else modifier.semantics { this.selected = selected; role = Role.RadioButton },
        shape = TvFocus.shape,
        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(
            containerColor = StationColors.Panel,
            contentColor = StationColors.Steel,
            focusedContainerColor = StationColors.Steel,
            focusedContentColor = StationColors.OnSteel,
            pressedContainerColor = StationColors.Steel,
            pressedContentColor = StationColors.OnSteel,
        ),
        border = androidx.tv.material3.ClickableSurfaceDefaults.border(
            border = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(1.dp, StationColors.Steel)),
            focusedBorder = androidx.tv.material3.Border(androidx.compose.foundation.BorderStroke(3.dp, StationColors.Text)),
        ),
        scale = TvFocus.scale,
        glow = TvFocus.glow,
    ) {
        androidx.tv.material3.Text(
            (if (selected == true) "✓ " else "") + text.uppercaseForUi(),
            // A fixed line height: the check mark comes from a fallback font with taller lines.
            style = ControlLabel.copy(
                lineHeight = 18.sp,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
            ),
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun appVersion(): String {
    val context = LocalContext.current
    return runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
}
