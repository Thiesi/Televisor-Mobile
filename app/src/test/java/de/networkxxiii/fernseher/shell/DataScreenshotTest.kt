package de.networkxxiii.fernseher.shell

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.core.ui.FernseherTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The stale-data notice and the settings' data section, with data two days old. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DataScreenshotTest {
    @get:Rule(order = 0)
    val data = TestDataRule(TestDataRule.STALE)

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val options = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f),
    )

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun staleNotice() {
        compose.setContent { FernseherTheme { FernseherApp() } }
        compose.onRoot().captureRoboImage("src/test/screenshots/data-stale-320dp.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun settingsSection() {
        compose.setContent { FernseherTheme { FernseherApp() } }
        compose.onNodeWithTag(Tab.Settings.navTag).performClick()
        compose.onNodeWithTag(Tab.Settings.screenTag).performScrollToNode(hasTestTag(DataTags.SECTION))
        compose.onRoot().captureRoboImage("src/test/screenshots/data-settings.png", roborazziOptions = options)
    }
}
