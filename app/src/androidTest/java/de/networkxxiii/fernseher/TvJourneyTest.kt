package de.networkxxiii.fernseher

import android.content.pm.PackageManager
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.networkxxiii.fernseher.tv.TvActivity
import de.networkxxiii.fernseher.tv.TvTab
import de.networkxxiii.fernseher.tv.TvTags
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The TV journey, by remote only: key presses go through the system as a remote's would. Runs on the
 * Android TV and Google TV emulators (and harmlessly on the phone ones).
 */
@RunWith(AndroidJUnit4::class)
class TvJourneyTest {
    @get:Rule
    val compose = createAndroidComposeRule<TvActivity>()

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

    @Test
    fun theTvLauncherListsTheApp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return
        assertNotNull(context.packageManager.getLeanbackLaunchIntentForPackage(context.packageName))
    }
}
