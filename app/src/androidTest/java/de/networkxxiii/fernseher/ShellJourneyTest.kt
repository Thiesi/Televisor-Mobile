package de.networkxxiii.fernseher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.shell.Tab
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The emulator journey through the app shell. */
@RunWith(AndroidJUnit4::class)
class ShellJourneyTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun runsThroughAllTabs() {
        compose.onNodeWithTag(Tab.Now.screenTag).assertIsDisplayed()
        Tab.entries.forEach { tab ->
            compose.onNodeWithTag(tab.navTag).performClick()
            compose.onNodeWithTag(tab.screenTag).assertIsDisplayed()
            compose.onNodeWithTag(tab.navTag).assertIsSelected()
        }
        Espresso.pressBack()
        compose.onNodeWithTag(Tab.Now.screenTag).assertIsDisplayed()
    }

    @Test
    fun emulatorRunsInUtc() {
        // Times are shown in Europe/Berlin by the app itself; the test device stays on UTC.
        assertEquals("UTC", TimeZone.getDefault().id.removePrefix("Etc/"))
    }
}
