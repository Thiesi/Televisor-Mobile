package de.networkxxiii.fernseher.shell

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.guide.GuideTags
import de.networkxxiii.fernseher.now.NowTags
import de.networkxxiii.fernseher.programme.ProgrammeTags
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

/** Tablets (M8.4): a programme opens in a pane beside the list or grid; one-column pages keep a reading width. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val inPane = hasAnyAncestor(hasTestTag(ShellTags.PANE))

    private fun paneCount() = compose.onAllNodes(hasTestTag(ShellTags.PANE)).fetchSemanticsNodes().size

    /** The pane's page has given up on the (unreachable) details: the same state on every machine. */
    private fun paneSettled() = compose.waitUntil(5_000) {
        compose.onAllNodes(hasTestTag(ProgrammeTags.RETRY) and inPane).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp")
    fun aProgrammeOpensBesideTheList() {
        compose.onNodeWithTag(NowTags.row("das-erste")).performClick()
        compose.onNode(hasTestTag(ProgrammeTags.TITLE) and inPane).assertTextContains("Mittagsmagazin")
        // The list stays, and the next programme replaces the one in the pane.
        compose.onNodeWithTag(NowTags.LIST).assertIsDisplayed()
        compose.onNodeWithTag(NowTags.row("zdf")).performClick()
        assertTrue(paneCount() == 1)
        // Back closes the pane, not the tab.
        Espresso.pressBack()
        compose.waitForIdle()
        assertTrue(paneCount() == 0)
        compose.onNodeWithTag(Tab.Now.screenTag).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp")
    fun thePanesBackButtonClosesIt() {
        compose.onNodeWithTag(NowTags.row("das-erste")).performClick()
        compose.onNode(hasTestTag(ProgrammeTags.BACK) and inPane).performClick()
        compose.waitForIdle()
        assertTrue(paneCount() == 0)
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp")
    fun anotherTabClosesThePane() {
        compose.onNodeWithTag(NowTags.row("das-erste")).performClick()
        compose.onNodeWithTag(Tab.Search.navTag).performClick()
        compose.waitForIdle()
        assertTrue(paneCount() == 0)
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp")
    fun aNarrowerWindowShowsThePanesProgrammeAsItsOwnPage() {
        compose.onNodeWithTag(NowTags.row("das-erste")).performClick()
        RuntimeEnvironment.setQualifiers("w800dp-h1280dp")
        compose.activityRule.scenario.recreate()
        compose.waitForIdle()
        assertTrue(paneCount() == 0)
        compose.onNodeWithTag(ProgrammeTags.TITLE).assertTextContains("Mittagsmagazin")
        // Back returns to the list it was opened from.
        compose.onNodeWithTag(ProgrammeTags.BACK).performClick()
        compose.onNodeWithTag(NowTags.LIST).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp")
    fun onAPhoneTheProgrammeIsItsOwnPage() {
        compose.onNodeWithTag(NowTags.row("das-erste")).performClick()
        compose.onNodeWithTag(ProgrammeTags.TITLE).assertTextContains("Mittagsmagazin")
        assertTrue(paneCount() == 0)
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-mdpi")
    fun screenshotNowWithPane() {
        compose.onNodeWithTag(NowTags.row("das-erste")).performClick()
        paneSettled()
        compose.onRoot().captureRoboImage("src/test/screenshots/tablet-now-pane.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-mdpi")
    fun screenshotGuideWithPane() {
        compose.onNodeWithTag(Tab.Guide.navTag).performClick()
        compose.onNodeWithTag(GuideTags.VIEW_LIST).performClick()
        compose.onNodeWithTag(de.networkxxiii.fernseher.guide.programmeTag(1)).performClick()
        paneSettled()
        compose.onRoot().captureRoboImage("src/test/screenshots/tablet-guide-pane.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-w1280dp-h800dp-mdpi")
    fun screenshotSettingsReadingWidth() {
        compose.onNodeWithTag(Tab.Settings.navTag).performClick()
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/tablet-settings.png", roborazziOptions = options)
    }
}
