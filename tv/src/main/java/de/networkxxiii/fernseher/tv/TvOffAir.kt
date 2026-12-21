package de.networkxxiii.fernseher.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import de.networkxxiii.fernseher.core.data.AirState
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TestCard
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.core.ui.R as UiR
import java.time.Duration
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** How often the off-air page asks Televisor again while it is shown (Televisor's own Retry-After). */
private val ASK_EVERY: Duration = Duration.ofMinutes(10)

/**
 * In place of the TV app while Televisor is off for this person: nothing of its programme data shows.
 * The account section below pairs or signs out as in the settings; an account with access gets in at
 * once. Asks again every ten minutes and on "Try again".
 */
@Composable
fun TvOffAir(vm: TvViewModel, air: AirState) {
    val context = LocalContext.current
    val account = remember { FernseherData.get(context).account }
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                vm.askOnAir()
                delay(ASK_EVERY.toMillis())
            }
        }
    }
    LaunchedEffect(Unit) { account.state.drop(1).collect { vm.askOnAir() } }
    val retry = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { retry.requestFocus() } }
    val lang = tvLanguage()
    Column(
        Modifier
            .fillMaxSize()
            .background(StationColors.Background)
            .padding(horizontal = 48.dp, vertical = 27.dp)
            .verticalScroll(rememberScrollState())
            .testTag(TvTags.OFF_AIR),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            stringResource(UiR.string.off_air_title).uppercaseForUi(),
            style = MaterialTheme.typography.headlineMedium,
            color = StationColors.Text,
            modifier = Modifier.semantics { heading() },
        )
        TestCard(stringResource(UiR.string.off_air_text), Modifier.width(720.dp)) {
            air.note?.let {
                Text(it, style = MaterialTheme.typography.bodyLarge, color = StationColors.Text, modifier = Modifier.padding(horizontal = 16.dp))
            }
            air.since?.let { since ->
                val day = Formats.day(Formats.calendarDay(since), lang, Formats.calendarDay(vm.clock.instant())) + " " + Formats.hm(since)
                Text(stringResource(UiR.string.off_air_since, day), style = MonoSmall, color = StationColors.TextMuted)
            }
            TvButton(
                stringResource(UiR.string.off_air_retry),
                onClick = {
                    if (!asking) scope.launch {
                        asking = true
                        try {
                            vm.askOnAir()
                        } finally {
                            asking = false
                        }
                    }
                },
                modifier = Modifier.focusRequester(retry).testTag(TvTags.OFF_AIR_RETRY),
            )
        }
        Text(stringResource(UiR.string.off_air_access), style = MaterialTheme.typography.bodyLarge, color = StationColors.TextMuted, modifier = Modifier.width(720.dp))
        TvAccountSection()
    }
}
