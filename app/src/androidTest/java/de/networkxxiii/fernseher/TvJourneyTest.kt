package de.networkxxiii.fernseher

import android.content.pm.PackageManager
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.networkxxiii.fernseher.tv.TvActivity
import de.networkxxiii.fernseher.tv.TvTab
import de.networkxxiii.fernseher.tv.TvTags
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The TV journey, by remote only: key presses go through the system as a remote's would. Runs on the
 * Android TV and Google TV emulators; skipped on phones, where key presses arrive in touch mode.
 */
@RunWith(AndroidJUnit4::class)
class TvJourneyTest {
    @get:Rule
    val compose = createAndroidComposeRule<TvActivity>()

    @Before
    fun onlyOnTvs() {
        val pm = InstrumentationRegistry.getInstrumentation().targetContext.packageManager
        assumeTrue("a TV journey", pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK))
    }

    private companion object {
        /** The first sync of today's data takes a few seconds; the emulator's network may be slow. */
        const val SYNC_TIMEOUT = 120_000L
    }

    private fun key(code: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(code)
        compose.waitForIdle()
    }

    @Test
    fun theRemoteReachesEverySection() {
        compose.onNodeWithTag(TvTags.screen(TvTab.Now)).assertIsDisplayed()
        // Up to the sections, then right through them; each one shows as it gets the focus.
        key(KeyEvent.KEYCODE_DPAD_UP)
        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(TvTags.tab(TvTab.Now)).assertIsFocused()
        TvTab.entries.drop(1).forEach { tab ->
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.onNodeWithTag(tab.let(TvTags::tab)).assertIsFocused().assertIsSelected()
            compose.onNodeWithTag(TvTags.screen(tab)).assertIsDisplayed()
        }
        key(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag(TvTags.screen(TvTab.Now)).assertIsDisplayed()
    }

    /**
     * The guide by remote, with the programme data the app syncs from Televisor on its first start:
     * Now's row opens its programme, Back returns; then the grid, a programme from it, and Back.
     */
    @Test
    fun theGuideAndAProgrammeByRemote() {
        compose.waitUntil(SYNC_TIMEOUT) { compose.onAllNodes(hasTestTag(TvTags.NOW_LIST)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(isFocused()).assertExists()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithTag(TvTags.PROGRAMME).assertIsDisplayed()
        key(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag(TvTags.NOW_LIST).assertIsDisplayed()
        compose.onNode(isFocused()).assertExists()
        // To the guide: up to the sections (from wherever Now's focus came back), right, down to the days, down into the grid.
        repeat(2) { key(KeyEvent.KEYCODE_DPAD_UP) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(TvTags.tab(TvTab.Now)) and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(TvTags.tab(TvTab.Guide)).assertIsFocused()
        compose.waitUntil(SYNC_TIMEOUT) { compose.onAllNodes(hasTestTag(TvTags.GUIDE)).fetchSemanticsNodes().isNotEmpty() }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNode(isFocused() and hasTestTagStartingWith("tv_cell_")).assertExists()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithTag(TvTags.PROGRAMME).assertIsDisplayed()
        key(KeyEvent.KEYCODE_BACK)
        compose.onNode(isFocused() and hasTestTagStartingWith("tv_cell_")).assertExists()
    }

    private fun hasTestTagStartingWith(prefix: String) =
        SemanticsMatcher("TestTag starts with $prefix") { node ->
            node.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true
        }

    @Test
    fun theTvLauncherListsTheApp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertNotNull(context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName))
    }
}
