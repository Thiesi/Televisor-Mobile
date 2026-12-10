package de.networkxxiii.fernseher.tv

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

/** A 1080p TV at mdpi: the 960 × 540 dp screen Android TV lays out for. */
private const val TV = "w960dp-h540dp-land-television-mdpi"

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class TvAppTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<TvActivity>()

    private fun node(tag: String) = compose.onNodeWithTag(tag)

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test
    @Config(qualifiers = "de-$TV")
    fun nowShowsEveryChannelAndTheFirstRowHasTheFocus() {
        node(TvTags.nowRow("das-erste")).assertIsDisplayed()
            .assertIsFocused()
            .assertTextContains("Mittagsmagazin")
            .assertTextContains("noch 15 Min.")
            .assertTextContains("Nachrichten am Mittag")
        node(TvTags.tab(TvTab.Now)).assertIsSelected()
        compose.onRoot().captureRoboImage("src/test/screenshots/tv-now.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "en-$TV")
    fun nowInEnglish() {
        node(TvTags.nowRow("das-erste")).assertTextContains("15 min left")
        compose.onRoot().captureRoboImage("src/test/screenshots/tv-now-en.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-$TV")
    fun theRemoteMovesThroughRowsAndSections() {
        press(Key.DirectionDown)
        node(TvTags.nowRow("zdf")).assertIsFocused()
        press(Key.DirectionUp)
        node(TvTags.nowRow("das-erste")).assertIsFocused()
        // Up from the first row reaches the sections; right selects the next one by focusing it.
        press(Key.DirectionUp)
        node(TvTags.tab(TvTab.Now)).assertIsFocused()
        press(Key.DirectionRight)
        node(TvTags.tab(TvTab.Guide)).assertIsFocused().assertIsSelected()
        press(Key.DirectionRight)
        node(TvTags.tab(TvTab.Settings)).assertIsFocused().assertIsSelected()
        node(TvTags.screen(TvTab.Settings)).assertIsDisplayed()
        press(Key.DirectionDown)
        node(TvTags.SYNC).assertIsFocused()
        compose.onRoot().captureRoboImage("src/test/screenshots/tv-settings.png", roborazziOptions = options)
        // Back first brings the focus up to the sections, then leads to Now (and only then out of the app).
        Espresso.pressBack()
        compose.waitForIdle()
        node(TvTags.tab(TvTab.Settings)).assertIsFocused()
        Espresso.pressBack()
        compose.waitForIdle()
        node(TvTags.screen(TvTab.Now)).assertIsDisplayed()
        node(TvTags.tab(TvTab.Now)).assertIsSelected()
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvEmptyTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.CHANNELS_ONLY)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<TvActivity>()

    @Test
    @Config(qualifiers = "de-$TV")
    fun withoutProgrammeDataTheTestCardSaysWhy() {
        compose.onNodeWithTag(TvTags.NOW_EMPTY).assertIsDisplayed()
    }
}
