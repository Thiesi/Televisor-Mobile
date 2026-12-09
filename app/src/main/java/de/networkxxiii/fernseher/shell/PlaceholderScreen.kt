package de.networkxxiii.fernseher.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.uppercaseForUi

/** A tab whose view is not built yet (M2 replaces these one slice at a time). */
@Composable
fun PlaceholderScreen(tab: Tab) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.L, vertical = Spacing.Xl)
            .testTag(tab.screenTag),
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
        Notice(stringResource(R.string.screen_being_built), Modifier.fillMaxWidth())
        if (tab == Tab.Settings) {
            Text(stringResource(R.string.tagline), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.network_name), style = MonoSmall, color = StationColors.TextMuted)
        }
    }
}
