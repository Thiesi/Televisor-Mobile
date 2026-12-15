package de.networkxxiii.fernseher.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.core.data.AccountState
import de.networkxxiii.fernseher.core.data.SignInProblem
import de.networkxxiii.fernseher.core.ui.FernseherTheme
import de.networkxxiii.fernseher.core.ui.Spacing
import de.networkxxiii.fernseher.core.ui.StationColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The account section's links to the station's account pages: deleting the account, adding Televisor to it. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccountContentTest {
    @get:Rule
    val compose = createComposeRule()

    private val opened = mutableListOf<String>()

    private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

    private fun show(state: AccountState, problem: SignInProblem? = null, downloads: Boolean = false) = compose.setContent {
        FernseherTheme {
            Box(Modifier.fillMaxSize().background(StationColors.Background).padding(Spacing.L)) {
                AccountContent(
                    state, working = false, problem = problem,
                    onDownloads = if (downloads) ({}) else null,
                    onClips = if (downloads) ({}) else null,
                    onDelete = { opened += "delete" },
                    onAddTelevisor = { opened += "add" },
                    onPrivacy = { opened += "privacy" },
                )
            }
        }
    }

    private fun capture(name: String) = compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = options)

    private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag))

    @Test
    @Config(qualifiers = "de")
    fun signedInTheAccountCanBeDeletedFromTheApp() {
        show(AccountState.SignedIn("Ada", "ada@example.org"))
        count(AccountTags.CREATE).assertCountEquals(0)
        compose.onNodeWithTag(AccountTags.DELETE).performClick()
        assertEquals(listOf("delete"), opened)
        count(AccountTags.ADD_TELEVISOR).assertCountEquals(0)
        count(AccountTags.PRIVACY).assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = "de")
    fun signedOutThereIsNothingToDelete() {
        show(AccountState.SignedOut)
        count(AccountTags.DELETE).assertCountEquals(0)
        count(AccountTags.ADD_TELEVISOR).assertCountEquals(0)
        compose.onNodeWithText("Die Anmeldung öffnet sich im Browser.").assertExists()
        count(AccountTags.CREATE).assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = "de")
    fun anAccountWithoutTelevisorIsSentToAddIt() {
        show(AccountState.SignedOut, SignInProblem.NoAccess(null))
        compose.onNodeWithText("Füge Televisor in deinem Konto hinzu", substring = true).assertExists()
        compose.onNodeWithTag(AccountTags.ADD_TELEVISOR).performClick()
        assertEquals(listOf("add"), opened)
    }

    @Test
    @Config(qualifiers = "en")
    fun inEnglishToo() {
        show(AccountState.SignedOut, SignInProblem.NoAccess(null))
        count(AccountTags.ADD_TELEVISOR).assertCountEquals(1)
        compose.onNodeWithText("Add Televisor to your account, then sign in again.", substring = true).assertExists()
    }

    @Test
    @Config(qualifiers = "de-w411dp-h600dp-xhdpi")
    fun screenshotSignedIn() {
        show(AccountState.SignedIn("Ada", "ada@example.org"), downloads = true)
        capture("account-signed-in")
    }

    @Test
    @Config(qualifiers = "de-w411dp-h600dp-xhdpi")
    fun screenshotNoAccess() {
        show(AccountState.SignedOut, SignInProblem.NoAccess(null))
        capture("account-no-access")
    }
}
