package de.networkxxiii.fernseher.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import java.time.Instant

/**
 * A tab whose view is not built yet (M2 replaces these one slice at a time). Now and Guide already
 * carry what their real views will: the stale-data notice and pull to refresh.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaceholderScreen(tab: Tab, status: DataStatus?, now: Instant, onRefresh: () -> Unit) {
    val refreshable = tab == Tab.Now || tab == Tab.Guide
    val pull = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = refreshable && status?.syncing == true,
        onRefresh = onRefresh,
        state = pull,
        modifier = Modifier
            .fillMaxSize()
            .testTag(tab.screenTag),
        indicator = {
            if (refreshable) {
                PullToRefreshDefaults.Indicator(
                    state = pull,
                    isRefreshing = status?.syncing == true,
                    modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = StationColors.Panel,
                    color = StationColors.Steel,
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.L, vertical = Spacing.Xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.M),
        ) {
            Text(
                text = stringResource(R.string.app_name).uppercaseForUi(),
                style = MonoSmall,
                color = StationColors.TextMuted,
            )
            Text(
                text = stringResource(tab.label).uppercaseForUi(),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            if (refreshable) StaleNotice(status, now)
            Notice(stringResource(R.string.screen_being_built), Modifier.fillMaxWidth())
            if (tab == Tab.Settings) {
                DataSection(status, now, onSync = onRefresh, modifier = Modifier.padding(top = Spacing.L))
                Text(
                    stringResource(R.string.tagline),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = Spacing.L),
                )
                Text(stringResource(R.string.network_name), style = MonoSmall, color = StationColors.TextMuted)
            }
        }
    }
}
