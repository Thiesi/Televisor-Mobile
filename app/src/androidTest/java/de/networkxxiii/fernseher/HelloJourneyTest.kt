package de.networkxxiii.fernseher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The emulator journey: the app starts and shows its start screen. */
@RunWith(AndroidJUnit4::class)
class HelloJourneyTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun startsAndShowsTheStartScreen() {
        compose.onNodeWithTag(HelloTags.TITLE).assertIsDisplayed()
        compose.onNodeWithTag(HelloTags.TAGLINE).assertIsDisplayed()
    }

    @Test
    fun emulatorRunsInUtc() {
        // Times are shown in Europe/Berlin by the app itself; the test device stays on UTC.
        assertEquals("UTC", TimeZone.getDefault().id.removePrefix("Etc/"))
    }
}
