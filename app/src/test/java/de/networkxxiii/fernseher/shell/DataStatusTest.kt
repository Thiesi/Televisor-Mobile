package de.networkxxiii.fernseher.shell

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.performCustomAccessibilityActionWithLabel
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class FreshDataTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestDataRule.FRESH)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(qualifiers = "de")
    fun freshDataShowsNoNotice() {
        compose.onNodeWithTag(Tab.Now.screenTag).assertIsDisplayed()
        compose.onNodeWithTag(DataTags.STALE).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "de")
    fun theSettingsSayWhatIsOnTheDevice() {
        compose.onNodeWithTag(Tab.Settings.navTag).performClick()
        compose.onNodeWithTag(Tab.Settings.screenTag).performScrollToNode(hasTestTag(DataTags.SECTION))
        compose.onNodeWithText("Mi 09.12. 12:00").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("24 Tage auf dem Gerät, bis Do 31.12.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Mi 09.12. 12:55").performScrollTo().assertIsDisplayed()
        // No button: the page is pulled down to sync, and says so.
        compose.onNodeWithText("Jetzt abgleichen").assertDoesNotExist()
        compose.onNodeWithTag(DataTags.SYNC_HINT).performScrollTo().assertTextContains("Zum Abgleichen die Seite nach unten ziehen.")
    }

    @Test
    @Config(qualifiers = "de")
    fun pullingTheSettingsDownSyncs() {
        compose.onNodeWithTag(Tab.Settings.navTag).performClick()
        // The test's API refuses connections: the sync that the pull starts fails for want of one.
        compose.onNodeWithTag(Tab.Settings.screenTag).performTouchInput { swipeDown() }
        compose.onNodeWithTag(Tab.Settings.screenTag).performScrollToNode(hasTestTag(DataTags.SECTION))
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Der letzte Abgleich ging nicht", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    @Config(qualifiers = "en")
    fun talkBackSyncsFromTheSection() {
        compose.onNodeWithTag(Tab.Settings.navTag).performClick()
        compose.onNodeWithTag(Tab.Settings.screenTag).performScrollToNode(hasTestTag(DataTags.SECTION))
        compose.onNodeWithTag(DataTags.SYNC_HINT).performCustomAccessibilityActionWithLabel("Sync now")
        compose.waitUntil(15_000) { compose.onAllNodesWithText("no connection", substring = true).fetchSemanticsNodes().isNotEmpty() }
    }
}

@RunWith(AndroidJUnit4::class)
class StaleDataTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestDataRule.STALE)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(qualifiers = "de")
    fun oldDataGetsTheWebsitesNotice() {
        compose.onNodeWithTag(DataTags.STALE).assertIsDisplayed().assertTextContains(
            "Die Programmdaten wurden zuletzt am Mo 07.12. 14:05 aktualisiert. Sie sind möglicherweise veraltet.",
        )
    }

    @Test
    @Config(qualifiers = "en")
    fun inEnglishToo() {
        compose.onNodeWithTag(DataTags.STALE).assertTextContains(
            "The programme data was last updated on Mon 7 Dec 14:05. It may be out of date.",
        )
    }
}

@RunWith(AndroidJUnit4::class)
class NoDataTest {
    @get:Rule(order = 0)
    val data = TestDataRule(seed = {})

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(qualifiers = "de")
    fun withoutDataAndWithoutNetworkTheNoticeSaysBoth() {
        // The sync on start fails at once: the test API refuses connections.
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasTestTag(DataTags.STALE)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitUntil(5_000) {
            runCatching {
                compose.onNodeWithTag(DataTags.STALE)
                    .assertTextContains("Es sind noch keine Programmdaten eingegangen. Keine Verbindung zu Televisor.")
            }.isSuccess
        }
    }
}
