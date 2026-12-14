package de.networkxxiii.fernseher.account

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.data.AccountState
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.SignInProblem
import de.networkxxiii.fernseher.core.ui.ButtonKind
import de.networkxxiii.fernseher.core.ui.Notice
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationButton
import de.networkxxiii.fernseher.core.ui.StationColors
import de.networkxxiii.fernseher.core.ui.uppercaseForUi

object AccountTags {
    const val SECTION = "account"
    const val SIGN_IN = "account_sign_in"
    const val SIGN_OUT = "account_sign_out"
    const val SIGNED_IN = "account_signed_in"
    const val DOWNLOADS = "account_downloads"
    const val CLIPS = "account_clips"
    const val WORKING = "account_working"
    const val PROBLEM = "account_problem"
}

/** The NETWORK XXIII account in the settings: optional; signing in adds the sync with the website. */
@Composable
fun AccountSection(modifier: Modifier = Modifier, onDownloads: (() -> Unit)? = null, onClips: (() -> Unit)? = null) {
    val context = LocalContext.current
    val data = remember { FernseherData.get(context) }
    val state by data.account.state.collectAsStateWithLifecycle()
    val working by data.account.working.collectAsStateWithLifecycle()
    val problem by data.account.problem.collectAsStateWithLifecycle()
    // Downloads and clips only for an account with their grant.
    val downloads by data.library.allowed.collectAsStateWithLifecycle()
    AccountContent(
        state, working, problem, modifier,
        onSignIn = { signIn(context, data) },
        onSignOut = data::signOut,
        onDownloads = onDownloads.takeIf { downloads },
        onClips = onClips.takeIf { downloads },
    )
}

/** Opens the sign-in in a Custom Tab (the browser's own, with its saved sign-in); dark, like the app. */
private fun signIn(context: Context, data: FernseherData) {
    val url = data.account.start()
    val dark = CustomTabColorSchemeParams.Builder()
        .setToolbarColor(StationColors.Background.toArgb())
        .setNavigationBarColor(StationColors.Background.toArgb())
        .build()
    val tab = CustomTabsIntent.Builder()
        .setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK)
        .setDefaultColorSchemeParams(dark)
        .setShowTitle(true)
        .build()
    try {
        tab.launchUrl(context, url.toUri())
    } catch (_: ActivityNotFoundException) {
        data.account.noBrowser()
    }
}

@Composable
fun AccountContent(
    state: AccountState,
    working: Boolean,
    problem: SignInProblem?,
    modifier: Modifier = Modifier,
    onSignIn: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onDownloads: (() -> Unit)? = null,
    onClips: (() -> Unit)? = null,
) {
    Column(modifier.testTag(AccountTags.SECTION), verticalArrangement = Arrangement.spacedBy(Spacing.S)) {
        Text(
            stringResource(R.string.account).uppercaseForUi(),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        when {
            working -> Text(
                stringResource(R.string.account_working),
                style = MaterialTheme.typography.bodyMedium,
                color = StationColors.TextMuted,
                modifier = Modifier.testTag(AccountTags.WORKING),
            )
            state is AccountState.SignedIn -> {
                Text(
                    stringResource(R.string.account_signed_in, state.label),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.testTag(AccountTags.SIGNED_IN),
                )
                Text(stringResource(R.string.account_signed_in_note), style = MaterialTheme.typography.bodyMedium)
                // The person's films in Televisor and the clips cut from them (M8.5).
                if (onDownloads != null && onClips != null) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                        StationButton(stringResource(R.string.library_downloads) + " ▸", onDownloads, Modifier.testTag(AccountTags.DOWNLOADS), kind = ButtonKind.Secondary)
                        StationButton(stringResource(R.string.library_clips) + " ▸", onClips, Modifier.testTag(AccountTags.CLIPS), kind = ButtonKind.Secondary)
                    }
                }
                StationButton(stringResource(R.string.account_sign_out), onSignOut, Modifier.testTag(AccountTags.SIGN_OUT), kind = ButtonKind.Secondary)
                Text(stringResource(R.string.account_sign_out_note), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
            }
            else -> {
                problem?.let { ProblemNotice(it) }
                Text(stringResource(R.string.account_note), style = MaterialTheme.typography.bodyMedium)
                StationButton(stringResource(R.string.account_sign_in), onSignIn, Modifier.testTag(AccountTags.SIGN_IN))
                Text(stringResource(R.string.account_sign_in_note), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
            }
        }
    }
}

@Composable
private fun ProblemNotice(problem: SignInProblem) {
    val text = when (problem) {
        SignInProblem.Cancelled -> stringResource(R.string.account_cancelled)
        SignInProblem.Expired -> stringResource(R.string.account_expired)
        is SignInProblem.NoAccess -> problem.message ?: stringResource(R.string.account_no_access)
        is SignInProblem.Disabled -> problem.message ?: stringResource(R.string.account_disabled)
        SignInProblem.Offline -> stringResource(R.string.account_offline)
        SignInProblem.Server -> stringResource(R.string.account_failed)
        SignInProblem.NoBrowser -> stringResource(R.string.account_no_browser)
    }
    // Cancelling is the person's own choice: a plain notice; the rest are warnings (amber).
    Notice(text, Modifier.fillMaxWidth().testTag(AccountTags.PROBLEM), warning = problem != SignInProblem.Cancelled)
}
