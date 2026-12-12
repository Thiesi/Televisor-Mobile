package de.networkxxiii.fernseher.search

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.guide.programmeTag
import de.networkxxiii.fernseher.programme.ProgrammeTags
import de.networkxxiii.fernseher.shell.Tab
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The search tab over the stored programmes, with the website's filters. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SearchScreenTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

    private fun open() {
        compose.onNodeWithTag(Tab.Search.navTag).performClick()
        count("11 Sendungen")
    }

    /** The search runs off the main thread: wait for its count. */
    private fun count(text: String) {
        val matcher = hasTestTag(SearchTags.COUNT) and hasText(text, substring = true)
        compose.waitUntil(5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    /** A tap on a node below the fold would be lost: scroll to it first. */
    private fun tap(tag: String) {
        compose.onNodeWithTag(SearchTags.SCREEN).performScrollToNode(hasTestTag(tag))
        compose.onNodeWithTag(tag).performClick()
    }

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    @Test
    @Config(qualifiers = "de")
    fun everythingFromNowThenFiltered() {
        open()
        // Ended before now: not listed.
        compose.onAllNodes(hasTestTag(programmeTag(11))).assertCountEqualsZero()
        compose.onNodeWithTag(SearchTags.FILTER.text).performTextInput("nachrichten")
        count("2 Sendungen")
        compose.onNodeWithTag(SearchTags.FILTER.text).performTextClearance()
        count("11 Sendungen")
        tap(SearchTags.FILTER.choose("docu"))
        count("2 Sendungen")
        tap(SearchTags.FILTER.choose("docu"))
        tap(SearchTags.FILTER.leaveOut)
        tap(SearchTags.FILTER.leaveOut("news"))
        // Four news programmes are left out; the one without a genre stays.
        count("7 Sendungen")
    }

    @Test
    @Config(qualifiers = "de")
    fun noMatchOffersToShowAll() {
        open()
        compose.onNodeWithTag(SearchTags.FILTER.text).performTextInput("gibt es nicht")
        // Below the head (with its note on keeping searches): there once the list has no match.
        compose.waitUntil(5_000) {
            runCatching { compose.onNodeWithTag(SearchTags.SCREEN).performScrollToNode(hasTestTag(SearchTags.NO_MATCH)) }.isSuccess
        }
        compose.onNode(hasText("Alle zeigen", ignoreCase = true)).performClick()
        count("11 Sendungen")
    }

    @Test
    @Config(qualifiers = "de")
    fun aHitOpensTheProgramme() {
        open()
        compose.onNodeWithTag(SearchTags.FILTER.text).performTextInput("wale")
        count("1 Sendung")
        compose.onNodeWithTag(SearchTags.SCREEN).performScrollToNode(hasTestTag(programmeTag(6)))
        compose.onNodeWithTag(programmeTag(6)).assertTextContains("arte", substring = true).performClick()
        compose.onNodeWithTag(ProgrammeTags.TITLE).assertTextContains("Die Reise der Wale")
        compose.onNodeWithTag(Tab.Search.navTag).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun screenshot() {
        open()
        compose.onRoot().captureRoboImage("src/test/screenshots/search.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun screenshotFilteredSmallestWidth() {
        open()
        compose.onNodeWithTag(SearchTags.FILTER.choose("news")).performClick()
        count("4 Sendungen")
        compose.onNodeWithTag(SearchTags.SCREEN).performScrollToNode(hasTestTag(SearchTags.COUNT))
        compose.onRoot().captureRoboImage("src/test/screenshots/search-filtered-320dp.png", roborazziOptions = options)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountEqualsZero() =
        assertCountEquals(0)
}
