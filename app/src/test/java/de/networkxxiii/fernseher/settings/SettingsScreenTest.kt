package de.networkxxiii.fernseher.settings

import android.content.Context
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.core.data.Settings
import de.networkxxiii.fernseher.guide.GuideTags
import de.networkxxiii.fernseher.guide.HIDDEN_CHANGE
import de.networkxxiii.fernseher.guide.programmeTag
import de.networkxxiii.fernseher.now.NowTags
import de.networkxxiii.fernseher.search.SearchTags
import de.networkxxiii.fernseher.shell.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The line-up and hidden genres: changed in the settings, they show at once in the other views. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestFixtures.WITH_PROGRAMME)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun settings() {
        compose.onNodeWithTag(Tab.Settings.navTag).performClick()
    }

    private fun scrollTo(tag: String) = compose.onNodeWithTag(SettingsTags.SCREEN).performScrollToNode(hasTestTag(tag))

    private fun top(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot.top

    @Test
    @Config(qualifiers = "de")
    fun aHiddenGenreLeavesListsAndLeavesAGapInTheGrid() {
        settings()
        scrollTo(SettingsTags.hide("news"))
        compose.onNodeWithTag(SettingsTags.hide("news")).performClick()
        // The grid: the news programme is no longer a programme cell.
        compose.onNodeWithTag(Tab.Guide.navTag).performClick()
        compose.onAllNodes(hasTestTag(programmeTag(1))).assertCountEquals(0)
        compose.onAllNodes(hasTestTag(programmeTag(3))).assertCountEquals(1)
        compose.onNode(hasTestTag(GuideTags.HIDDEN) and hasAnyDescendant(hasText("Nachrichten", substring = true))).assertExists()
        // The list leaves it out.
        compose.onNodeWithTag(GuideTags.VIEW_LIST).performClick()
        compose.onAllNodes(hasTestTag(programmeTag(1))).assertCountEquals(0)
        // Search counts and names what it left out; the genre can no longer be chosen.
        compose.onNodeWithTag(Tab.Search.navTag).performClick()
        waitFor(hasTestTag(SearchTags.COUNT) and hasText("7 Sendungen", substring = true))
        compose.onNode(hasText("4 Sendungen ausgeblendeter Genres (Nachrichten) sind ausgelassen.")).assertExists()
        compose.onAllNodes(hasTestTag(SearchTags.FILTER.choose("news"))).assertCountEquals(0)
        // "Change" leads back to the settings, where the genre can be shown again.
        compose.onNodeWithTag(SearchTags.SCREEN).performScrollToNode(hasTestTag(SearchTags.HIDDEN))
        compose.onNodeWithTag(HIDDEN_CHANGE).performClick()
        scrollTo(SettingsTags.SHOW_ALL_GENRES)
        compose.onNodeWithTag(SettingsTags.SHOW_ALL_GENRES).performClick()
        compose.onNodeWithTag(Tab.Search.navTag).performClick()
        waitFor(hasTestTag(SearchTags.COUNT) and hasText("11 Sendungen", substring = true))
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp") // every row of Now composed, so a missing one is really gone
    fun orderAndHiddenChannelsShowInNow() {
        settings()
        scrollTo(SettingsTags.up("das-erste"))
        compose.onNodeWithTag(SettingsTags.up("das-erste")).assertIsNotEnabled()
        compose.onNodeWithTag(SettingsTags.up("zdf")).performClick()
        scrollTo(SettingsTags.show("kika"))
        compose.onNodeWithTag(SettingsTags.show("kika")).performClick()
        compose.onNodeWithTag(Tab.Now.navTag).performClick()
        assertTrue(top(NowTags.row("zdf")) < top(NowTags.row("das-erste")))
        compose.onAllNodes(hasTestTag(NowTags.row("kika"))).assertCountEquals(0)
        // The channel page numbers the channel as the line-up does.
        compose.onNodeWithTag(Tab.Guide.navTag).performClick()
        compose.onNodeWithTag(GuideTags.channel("zdf")).performClick()
        compose.onNode(hasText("SENDER 01", substring = true)).assertExists()
        // Back to the default.
        settings()
        scrollTo(SettingsTags.RESET_LINEUP)
        compose.onNodeWithTag(SettingsTags.RESET_LINEUP).performClick()
        compose.onNodeWithTag(Tab.Now.navTag).performClick()
        assertTrue(top(NowTags.row("das-erste")) < top(NowTags.row("zdf")))
        compose.onAllNodes(hasTestTag(NowTags.row("kika"))).assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun theSourcesOfTheProgrammeDataAreNamedWithoutSigningIn() {
        settings()
        scrollTo(SettingsTags.SOURCES)
        compose.onNodeWithTag(SettingsTags.SOURCES).assertIsDisplayed()
            .assertTextEquals("Quellen der Programmdaten: ARD und ZDF.")
        compose.onRoot().captureRoboImage("src/test/screenshots/settings-sources-320dp.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun screenshot() {
        settings()
        compose.onNodeWithTag(SettingsTags.hide("sports")).performClick()
        compose.onRoot().captureRoboImage("src/test/screenshots/settings.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun screenshotChannelsSmallestWidth() {
        settings()
        scrollTo(SettingsTags.show("arte"))
        compose.onNodeWithTag(SettingsTags.show("arte")).performClick()
        compose.onRoot().captureRoboImage("src/test/screenshots/settings-channels-320dp.png", roborazziOptions = options)
    }
}

/** The settings survive a restart: they are stored on the device. */
@RunWith(AndroidJUnit4::class)
class SettingsStoreTest {
    @Test
    fun keptAcrossRestarts() {
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences(Settings.FILE, Context.MODE_PRIVATE)
        Settings(prefs).apply {
            setLineup("zdf.!kika")
            setHiddenGenres(setOf("news", "sports"))
        }
        val again = Settings(prefs)
        assertEquals("zdf.!kika", again.lineupSpec.value)
        assertEquals(setOf("news", "sports"), again.hiddenGenres.value)
        again.setLineup("")
        again.setHiddenGenres(emptySet())
        assertEquals(setOf<String>(), prefs.all.keys)
    }
}
