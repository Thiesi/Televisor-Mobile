package de.networkxxiii.fernseher.account

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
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
    const val CREATE = "account_create"
    const val SIGNED_IN = "account_signed_in"
    const val DOWNLOADS = "account_downloads"
    const val CLIPS = "account_clips"
    const val WORKING = "account_working"
    const val PROBLEM = "account_problem"
    const val PRIVACY = "account_privacy"
    const val DELETE = "account_delete"
    const val ADD_TELEVISOR = "account_add_televisor"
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
        onSignIn = { startSignIn(context) },
        onCreate = { openSignUp(context, data) },
        onSignOut = data::signOut,
        onDownloads = onDownloads.takeIf { downloads },
        onClips = onClips.takeIf { downloads },
        onPrivacy = { openPage(context, R.string.account_privacy_url) },
        onDelete = { openPage(context, R.string.account_delete_url) },
        onAddTelevisor = { openPage(context, R.string.account_add_televisor_url) },
    )
}

/**
 * A web page in the browser: the privacy page's section on the app (in the app's language), or the
 * station's account pages for deleting the account or adding Televisor to it (through Televisor's host).
 */
private fun openPage(context: Context, url: Int) {
    val intent = Intent(Intent.ACTION_VIEW, context.getString(url).toUri())
    if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No browser: nothing to open it with.
    }
}

/**
 * Opens the sign-in in a Custom Tab (the browser's own, with its saved sign-in); dark, like the app.
 * Also where the app goes on after a new account was created.
 */
fun startSignIn(context: Context) {
    val data = FernseherData.get(context)
    openTab(context, data.account.start(), data)
}

/** The station's sign-up form for Televisor, through Televisor's own address. */
private fun openSignUp(context: Context, data: FernseherData) {
    SignUpReturn.started(context, data.clock)
    openTab(context, context.getString(R.string.account_create_url), data)
}

/** A Custom Tab for the station's sign-in or sign-up pages; without a browser, the account section says so. */
private fun openTab(context: Context, url: String, data: FernseherData) {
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
    onCreate: () -> Unit = {},
    onDownloads: (() -> Unit)? = null,
    onClips: (() -> Unit)? = null,
    onPrivacy: () -> Unit = {},
    onDelete: () -> Unit = {},
    onAddTelevisor: () -> Unit = {},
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
                // Play: an account must be deletable from inside the app; the station's page deletes it with Televisor's data.
                StationButton(stringResource(R.string.account_delete) + " ↗", onDelete, Modifier.testTag(AccountTags.DELETE), kind = ButtonKind.Ghost)
            }
            else -> {
                problem?.let { ProblemNotice(it) }
                // A station account without Televisor: its owner can add Televisor on the account page.
                if (problem is SignInProblem.NoAccess) {
                    StationButton(stringResource(R.string.account_add_televisor) + " ↗", onAddTelevisor, Modifier.testTag(AccountTags.ADD_TELEVISOR), kind = ButtonKind.Ghost)
                }
                Text(stringResource(R.string.account_note), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.S), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                    StationButton(stringResource(R.string.account_sign_in), onSignIn, Modifier.testTag(AccountTags.SIGN_IN))
                    StationButton(stringResource(R.string.account_create), onCreate, Modifier.testTag(AccountTags.CREATE), kind = ButtonKind.Secondary)
                }
                Text(stringResource(R.string.account_sign_in_note), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
                Text(stringResource(R.string.account_create_note), style = MaterialTheme.typography.bodySmall, color = StationColors.TextMuted)
            }
        }
        // What the app and Televisor keep, signed in or not: the privacy page covers the app since 2026-12-15.
        StationButton(stringResource(R.string.account_privacy) + " ↗", onPrivacy, Modifier.testTag(AccountTags.PRIVACY), kind = ButtonKind.Ghost)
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
