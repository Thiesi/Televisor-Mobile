package de.networkxxiii.fernseher.tv

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Reminder
import de.networkxxiii.fernseher.shell.OpenRequest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val TV = "w960dp-h540dp-land-television-mdpi"

private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

/** Reminders on the TV (M6.4): the reminder time in the TV's settings. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class TvReminderTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<TvActivity>()

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test
    @Config(qualifiers = "de-$TV")
    fun theReminderTimeIsChosenByRemote() {
        val settings = FernseherData.get(ApplicationProvider.getApplicationContext<Application>()).settings
        press(Key.DirectionUp)
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        compose.onNodeWithTag(TvTags.PAIR).assertIsFocused()
        // Down to the reminder times, on "Off" (the default); right twice and OK chooses 10 minutes.
        press(Key.DirectionDown)
        compose.onNodeWithTag(TvTags.reminder(0)).assertIsFocused().assertIsSelected()
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        compose.onNodeWithTag(TvTags.reminder(10)).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(10, settings.reminderMinutes.value)
        compose.onNodeWithTag(TvTags.reminder(10)).assertIsSelected()
        compose.onNodeWithTag(TvTags.reminder(0)).assertIsNotSelected()
        compose.onRoot().captureRoboImage("src/test/screenshots/tv-reminders.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-$TV")
    fun theRemoteReachesTheEndOfTheSettings() {
        press(Key.DirectionUp)
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        compose.onNodeWithTag(TvTags.reminder(0)).assertIsFocused()
        press(Key.DirectionDown)
        compose.onNodeWithTag(TvTags.SYNC).assertIsFocused()
        compose.onNodeWithTag(TvTags.SOURCES).assertIsDisplayed().assertTextEquals("Quellen der Programmdaten: ARD und ZDF.")
        // The version line is the last thing on the page: focusable, so the page scrolls down to it.
        press(Key.DirectionDown)
        compose.onNodeWithTag(TvTags.ABOUT).assertIsFocused().assertIsDisplayed()
    }
}

/** A reminder that comes while the TV app is on screen shows as a banner; picks are marked on Now. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvReminderBannerTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<TvActivity>()

    @Test
    @Config(qualifiers = "de-$TV")
    fun aReminderShowsAsABannerWithoutTakingTheFocus() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        // The first Now row's next programme is picked: marked like in the guide.
        FernseherData.get(app).planner.setPicked(2, true)
        compose.waitForIdle()
        compose.onNodeWithTag(TvTags.nowRow("das-erste")).assertTextContains("✓ Nachrichten am Mittag", substring = true)
        compose.onNodeWithTag(TvTags.nowRow("das-erste")).assertIsFocused()
        val start = TestDataRule.NOW.plusSeconds(15 * 60)
        TvHost.due.tryEmit(Reminder(2, 2, "Nachrichten am Mittag", "", "Das Erste", start, start.plusSeconds(45 * 60), start.minusSeconds(600)))
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(TvTags.BANNER)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(TvTags.BANNER, useUnmergedTree = false).assertTextContains("13:15–14:00 · Das Erste", substring = true)
        compose.onNodeWithTag(TvTags.nowRow("das-erste")).assertIsFocused()
        compose.onRoot().captureRoboImage("src/test/screenshots/tv-banner.png", roborazziOptions = options)
        // It goes by itself after a while.
        compose.mainClock.advanceTimeBy(BANNER_MS + 1_000)
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasTestTag(TvTags.BANNER)).fetchSemanticsNodes().size)
    }
}

/** A reminder's notification opens its programme on the TV's screen, not the phone's. */
@RunWith(AndroidJUnit4::class)
class TvReminderOpenTest {
    private val data = TestDataRule(TestFixtures.WITH_PROGRAMME)
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(data).around(compose)

    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @Test
    @Config(qualifiers = "de-$TV")
    fun aRemindersTapOpensTheProgrammeOnTheTv() {
        val phone = OpenRequest.Programme(3).intent(app, "phone")
        assertEquals(MainActivity::class.java.name, phone.component?.className)
        shadowOf(app.packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        val intent = OpenRequest.Programme(3).intent(app, "tv")
        assertEquals(TvActivity::class.java.name, intent.component?.className)
        ActivityScenario.launch<TvActivity>(intent).use {
            compose.waitUntil(15_000) {
                shadowOf(Looper.getMainLooper()).idle()
                compose.onAllNodes(hasTestTag(TvTags.PROGRAMME)).fetchSemanticsNodes().isNotEmpty()
            }
        }
    }

    @Test
    @Config(qualifiers = "de-$TV")
    fun anotherAppsIntentOpensNothing() {
        val forged = Intent(app, TvActivity::class.java).setAction(Intent.ACTION_VIEW)
            .putExtra("de.networkxxiii.fernseher.extra.PROGRAMME", 3L)
        ActivityScenario.launch<TvActivity>(forged).use {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
            assertEquals(0, compose.onAllNodes(hasTestTag(TvTags.PROGRAMME)).fetchSemanticsNodes().size)
            compose.onNodeWithTag(TvTags.screen(TvTab.Now)).assertExists()
        }
    }
}
