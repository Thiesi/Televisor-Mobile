package de.networkxxiii.fernseher.core.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What TalkBack hears, and the touch target sizes. */
@RunWith(AndroidJUnit4::class)
class ComponentSemanticsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    @Config(qualifiers = "de")
    fun lampReadsThePlainWordInGerman() {
        compose.setContent { FernseherTheme { OnAirLamp() } }
        compose.onNodeWithContentDescription("Läuft").assertExists()
    }

    @Test
    @Config(qualifiers = "en")
    fun lampReadsThePlainWordInEnglish() {
        compose.setContent { FernseherTheme { OnAirLamp() } }
        compose.onNodeWithContentDescription("On now").assertExists()
    }

    @Test
    @Config(qualifiers = "de")
    fun genreChipTogglesAndNamesItsFilter() {
        compose.setContent {
            FernseherTheme {
                var on by remember { mutableStateOf(false) }
                GenreChip("Sport", GenreColors.Sports, on, GenreFilter.LeaveOut, onToggle = { on = it })
            }
        }
        val chip = compose.onNodeWithText("Sport", useUnmergedTree = false)
        chip.assertIsOff().assertHasClickAction().assertHeightIsAtLeast(Spacing.Touch)
        chip.performClick()
        chip.assertIsOn().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "ausgelassen"))
    }

    @Test
    @Config(qualifiers = "tr")
    fun labelsAreUpperCasedInTheStringsLanguageNotTheSystems() {
        // A Turkish phone gets the German strings; Turkish upper-casing would turn "i" into "İ".
        assertEquals("tr", java.util.Locale.getDefault().language)
        compose.setContent { FernseherTheme { StationButton("Teilen", onClick = {}) } }
        compose.onNodeWithText("TEILEN").assertExists()
    }

    @Test
    fun buttonsMeetTheTouchTarget() {
        compose.setContent {
            FernseherTheme { StationButton("Planen", onClick = {}, kind = ButtonKind.Ghost) }
        }
        compose.onNodeWithText("PLANEN").assertHeightIsAtLeast(Spacing.Touch)
    }
}
