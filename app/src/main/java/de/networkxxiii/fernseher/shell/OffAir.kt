package de.networkxxiii.fernseher.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.account.startSignIn
import de.networkxxiii.fernseher.core.data.AccountState
import de.networkxxiii.fernseher.core.data.AirState
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.MonoSmall
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.TestCard
import de.networkxxiii.fernseher.core.ui.uppercaseForUi
import de.networkxxiii.fernseher.core.ui.R as UiR
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

object OffAirTags {
    const val SCREEN = "off_air"
    const val NOTE = "off_air_note"
    const val SINCE = "off_air_since"
    const val RETRY = "off_air_retry"
    const val SIGN_IN = "off_air_sign_in"
    const val SIGN_OUT = "off_air_sign_out"
    const val NO_ACCESS = "off_air_no_access"
}

/** How often the off-air page asks Televisor again while it is shown (Televisor's own Retry-After). */
private val ASK_EVERY: Duration = Duration.ofMinutes(10)

/**
 * In place of the whole app while Televisor is off for this person: nothing of its programme data
 * shows (the cache stays on the device). Asks again every ten minutes, at once when the person signs
 * in or out, and on "Try again". Back from a sign-in started here, it finishes the sign-in; other
 * pages asked for from outside wait until Televisor answers again.
 */
@Composable
fun OffAirGate(data: DataViewModel, air: AirState, opened: OpenRequest?, onOpened: () -> Unit) {
    val context = LocalContext.current
    val fernseher = remember { FernseherData.get(context) }
    val account by fernseher.account.state.collectAsStateWithLifecycle()
    val working by fernseher.account.working.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    val ask: () -> Unit = {
        if (!asking) scope.launch {
            asking = true
            try {
                data.askOnAir()
            } finally {
                asking = false
            }
        }
    }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                data.askOnAir()
                delay(ASK_EVERY.toMillis())
            }
        }
    }
    // Signed in or out here: an account with access gets in at once.
    LaunchedEffect(Unit) { fernseher.account.state.drop(1).collect { data.askOnAir() } }
    LaunchedEffect(opened) {
        if (opened is OpenRequest.SignIn) {
            data.completeSignIn(opened)
            onOpened()
        }
    }
    OffAirScreen(
        air, account, working, asking, data.clock,
        onRetry = ask,
        onSignIn = { startSignIn(context) },
        onSignOut = fernseher::signOut,
    )
}

@Composable
fun OffAirScreen(
    air: AirState,
    account: AccountState,
    working: Boolean,
    asking: Boolean,
    clock: Clock,
    onRetry: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(StationColors.Background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag(OffAirTags.SCREEN),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(Spacing.L),
            verticalArrangement = Arrangement.spacedBy(Spacing.L),
        ) {
            Text(
                stringResource(UiR.string.off_air_title).uppercaseForUi(),
                style = MaterialTheme.typography.headlineSmall,
                color = StationColors.Text,
                modifier = Modifier.padding(top = Spacing.Xl).semantics { heading() },
            )
            TestCard(stringResource(UiR.string.off_air_text), Modifier.fillMaxWidth()) {
                // The owner's own line, as he wrote it.
                air.note?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyLarge,
                        color = StationColors.Text,
                        modifier = Modifier.padding(horizontal = Spacing.L).testTag(OffAirTags.NOTE),
                    )
                }
                air.since?.let { since ->
                    Text(
                        stringResource(UiR.string.off_air_since, sinceText(since, clock, stringResource(UiR.string.ui_locale))),
                        style = MonoSmall,
                        color = StationColors.TextMuted,
                        modifier = Modifier.testTag(OffAirTags.SINCE),
                    )
                }
                StationButton(stringResource(UiR.string.off_air_retry), onRetry, Modifier.testTag(OffAirTags.RETRY), enabled = !asking)
            }
            when {
                working -> Text(stringResource(R.string.account_working), style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
                account is AccountState.SignedIn -> {
                    Text(stringResource(R.string.account_signed_in, account.label), style = MaterialTheme.typography.bodyLarge, color = StationColors.Text)
                    Text(
                        stringResource(UiR.string.off_air_no_access),
                        style = MaterialTheme.typography.bodyMedium,
                        color = StationColors.TextMuted,
                        modifier = Modifier.testTag(OffAirTags.NO_ACCESS),
                    )
                    StationButton(stringResource(R.string.account_sign_out), onSignOut, Modifier.testTag(OffAirTags.SIGN_OUT), kind = ButtonKind.Secondary)
                }
                else -> {
                    Text(stringResource(UiR.string.off_air_access), style = MaterialTheme.typography.bodyMedium, color = StationColors.TextMuted)
                    StationButton(stringResource(R.string.account_sign_in), onSignIn, Modifier.testTag(OffAirTags.SIGN_IN), kind = ButtonKind.Secondary)
                }
            }
        }
    }
}

/** "Di 22.12. 15:05" in Berlin time, as the share text writes a programme's time. */
private fun sinceText(since: Instant, clock: Clock, lang: String): String =
    Formats.day(Formats.calendarDay(since), lang, Formats.calendarDay(clock.instant())) + " " + Formats.hm(since)
