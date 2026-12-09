package de.networkxxiii.fernseher.guide

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.shell.Tab
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChannelScreenTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private fun tag(t: String) = compose.onNodeWithTag(t)

    private fun scrollTo(t: String) = tag(ChannelTags.SCREEN).performScrollToNode(hasTestTag(t))

    @Before
    fun openDasErste() {
        tag(Tab.Guide.navTag).performClick()
        tag(GuideTags.channel("das-erste")).performClick()
    }

    @Test
    @Config(qualifiers = "de")
    fun theChannelsDayWithItsGaps() {
        tag(ChannelTags.SCREEN).assertIsDisplayed()
        tag(Tab.Guide.navTag).assertIsSelected()
        scrollTo(programmeTag(11))
        tag(programmeTag(11)).assertTextContains("Vormittagsprogramm")
        // From 05:00 to the first programme at 11:00 there is no data; the day's data ends at 14:30.
        tag(ChannelTags.gap(TestFixtures.at("05:00"))).assertTextContains("Keine Programmdaten für diese Zeit.")
        scrollTo(ChannelTags.gap(TestFixtures.at("14:00")))
    }

    @Test
    @Config(qualifiers = "de")
    fun choosingAGenreFilters() {
        scrollTo(ChannelTags.choose("news"))
        tag(ChannelTags.choose("news")).performClick()
        tag(ChannelTags.COUNT).assertTextContains("2 von 3 Sendungen passen")
        compose.onNodeWithTag(programmeTag(11)).assertDoesNotExist()
        compose.onNodeWithTag(ChannelTags.gap(TestFixtures.at("05:00"))).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "de")
    fun aTextWithoutHitsOffersToShowAll() {
        tag(ChannelTags.FILTER_TEXT).performTextInput("tatort")
        scrollTo(ChannelTags.NO_MATCH)
        compose.onNodeWithText("Keine Sendung an diesem Tag passt zum Filter.").assertIsDisplayed()
        compose.onNodeWithText("Alle zeigen", ignoreCase = true).performClick()
        tag(ChannelTags.FILTER_TEXT).assertTextContains("")
        compose.onNodeWithTag(ChannelTags.NO_MATCH).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "de")
    fun backReturnsToTheGuide() {
        tag(ChannelTags.BACK).performClick()
        tag(GuideTags.GRID).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "de")
    fun aDayWithoutDataShowsTheTestCard() {
        tag(ChannelTags.DAY_AFTER).performClick()
        tag(ChannelTags.EMPTY).assertTextContains("Für diesen Tag gibt es keine Programmdaten.")
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun screenshotChannel() = compose.onRoot().captureRoboImage("src/test/screenshots/channel.png", roborazziOptions = options)

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun screenshotFilteredSmallestWidth() {
        tag(ChannelTags.choose("news")).performClick()
        scrollTo(ChannelTags.LEAVE_OUT)
        tag(ChannelTags.LEAVE_OUT).performClick()
        compose.onRoot().captureRoboImage("src/test/screenshots/channel-filtered-320dp.png", roborazziOptions = options)
    }
}
