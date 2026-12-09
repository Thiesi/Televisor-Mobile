package de.networkxxiii.fernseher.widgets

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.core.data.LineupEntry
import de.networkxxiii.fernseher.core.ui.FernseherTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Choosing the channels of a "now and next" widget. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "de-w411dp-h1600dp")
class WidgetSetupTest {
    @get:Rule
    val compose = createComposeRule()

    private val lineup = (1..10).map { LineupEntry("c$it", "c$it", "Sender $it", it) }

    @Test
    fun chosenInTheLineUpsOrderAndAtMostEight() {
        var done: List<String>? = null
        compose.setContent { FernseherTheme { WidgetSetupContent(lineup, listOf("c2")) { done = it } } }
        compose.onNodeWithTag(WidgetSetupTags.channel("c2")).assertIsOn()
        (10 downTo 4).forEach { compose.onNodeWithTag(WidgetSetupTags.channel("c$it")).performScrollTo().performClick() }
        // Eight are chosen now: a ninth can't be added.
        compose.onNodeWithTag(WidgetSetupTags.channel("c1")).performScrollTo().performClick().assertIsOff()
        compose.onNodeWithTag(WidgetSetupTags.DONE).performClick()
        assertEquals(listOf("c2", "c4", "c5", "c6", "c7", "c8", "c9", "c10"), done)
    }

    @Test
    fun channelsSinceHiddenDontCountAndDoneWaitsForTheLineUp() {
        var lineupNow by androidx.compose.runtime.mutableStateOf<List<LineupEntry>?>(null)
        compose.setContent { FernseherTheme { WidgetSetupContent(lineupNow, (1..8).map { "gone$it" }) {} } }
        compose.onNodeWithTag(WidgetSetupTags.DONE).assertIsNotEnabled()
        lineupNow = lineup
        compose.onNodeWithTag(WidgetSetupTags.DONE).assertIsEnabled()
        // Eight stored channels, none of them in the line-up any more: a channel can still be chosen.
        compose.onNodeWithTag(WidgetSetupTags.channel("c1")).performClick().assertIsOn()
    }
}
