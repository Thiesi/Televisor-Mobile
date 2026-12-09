package de.networkxxiii.fernseher.shell

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.core.ui.Spacing
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
class ShellTest {
    @get:Rule(order = 0)
    val data = TestDataRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(qualifiers = "de")
    fun startsOnNow() {
        compose.onNodeWithTag(Tab.Now.screenTag).assertIsDisplayed()
        compose.onNodeWithTag(Tab.Now.navTag).assertIsSelected()
        Tab.entries.drop(1).forEach { compose.onNodeWithTag(it.navTag).assertIsNotSelected() }
    }

    @Test
    @Config(qualifiers = "de")
    fun everyTabOpensItsScreen() {
        Tab.entries.forEach { tab ->
            compose.onNodeWithTag(tab.navTag).performClick()
            compose.onNodeWithTag(tab.screenTag).assertIsDisplayed()
            compose.onNodeWithTag(tab.navTag).assertIsSelected()
        }
    }

    @Test
    @Config(qualifiers = "de")
    fun backFromAnotherTabReturnsToNow() {
        compose.onNodeWithTag(Tab.Search.navTag).performClick()
        compose.onNodeWithTag(Tab.Guide.navTag).performClick()
        Espresso.pressBack()
        compose.onNodeWithTag(Tab.Now.screenTag).assertIsDisplayed()
        compose.onNodeWithTag(Tab.Now.navTag).assertIsSelected()
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp")
    fun tabsHaveGermanLabelsAndTouchTargets() {
        Tab.entries.zip(listOf("JETZT", "PROGRAMM", "SUCHE", "PLANER", "OPTIONEN")).forEach { (tab, label) ->
            compose.onNodeWithTag(tab.navTag).assertTextEquals(label)
        }
        Tab.entries.forEach { compose.onNodeWithTag(it.navTag).assertHeightIsAtLeast(Spacing.Touch) }
    }

    @Test
    @Config(qualifiers = "en")
    fun tabsHaveEnglishLabels() {
        Tab.entries.zip(listOf("NOW", "GUIDE", "SEARCH", "PLANNER", "SETTINGS")).forEach { (tab, label) ->
            compose.onNodeWithTag(tab.navTag).assertTextEquals(label)
        }
    }

    @Test
    @Config(qualifiers = "de-w840dp-h600dp")
    fun wideScreensUseTheRail() {
        Tab.entries.forEach { tab ->
            compose.onNodeWithTag(tab.navTag).performClick()
            compose.onNodeWithTag(tab.screenTag).assertIsDisplayed()
        }
    }
}
