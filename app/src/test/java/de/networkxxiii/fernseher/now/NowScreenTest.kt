package de.networkxxiii.fernseher.now

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowScreenTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private fun row(slug: String) = compose.onNodeWithTag(NowTags.row(slug), useUnmergedTree = false)

    private fun scrollTo(slug: String) =
        compose.onNodeWithTag(NowTags.LIST).performScrollToNode(hasTestTag(NowTags.row(slug)))

    @Test
    @Config(qualifiers = "de")
    fun everyChannelShowsWhatRunsNowAndNext() {
        row("das-erste").assertIsDisplayed()
            .assertTextContains("Mittagsmagazin")
            .assertTextContains("noch 15 Min.")
            .assertTextContains("13:15", substring = true)
            .assertTextContains("Nachrichten am Mittag")
        row("das-erste").assert(hasContentDescription("Läuft"))
        row("das-erste").assert(hasContentDescription("12:00 bis 13:15"))
    }

    @Test
    @Config(qualifiers = "de")
    fun aGapSaysSoAndStillShowsWhatComes() {
        scrollTo("3sat")
        row("3sat").assertTextContains("Keine Programmdaten").assertTextContains("Kulturmagazin")
        row("3sat").assert(hasContentDescription("Läuft").not())
    }

    @Test
    @Config(qualifiers = "en")
    fun inEnglish() {
        row("das-erste").assertTextContains("15 min left").assertTextContains("NEXT")
        row("das-erste").assert(hasContentDescription("On now"))
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun screenshotPhone() = compose.onRoot().captureRoboImage("src/test/screenshots/now-phone.png", roborazziOptions = options)

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun screenshotSmallestWidth() = compose.onRoot().captureRoboImage("src/test/screenshots/now-320dp.png", roborazziOptions = options)

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi", fontScale = 2.0f)
    fun screenshotLargestFont() = compose.onRoot().captureRoboImage("src/test/screenshots/now-font-200.png", roborazziOptions = options)
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowEmptyTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.CHANNELS_ONLY)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun withoutProgrammesTheTestCardShows() {
        compose.onNodeWithTag(NowTags.EMPTY).assertIsDisplayed()
            .assertTextContains("Für diese Zeit gibt es keine Programmdaten.")
        compose.onRoot().captureRoboImage("src/test/screenshots/now-empty.png", roborazziOptions = options)
    }
}
