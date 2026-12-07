package de.networkxxiii.fernseher

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class HelloScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(qualifiers = "de")
    fun showsTheGermanStartScreen() {
        compose.onNodeWithTag(HelloTags.TITLE).assertIsDisplayed().assertTextEquals("Fernseher")
        compose.onNodeWithTag(HelloTags.TAGLINE)
            .assertTextEquals("Das Fernsehprogramm ohne Werbung und ohne Tracking.")
    }

    @Test
    @Config(qualifiers = "en")
    fun showsTheEnglishStartScreen() {
        compose.onNodeWithTag(HelloTags.TITLE).assertTextEquals("Fernseher")
        compose.onNodeWithTag(HelloTags.TAGLINE).assertTextEquals("The TV guide without ads and without tracking.")
    }
}
