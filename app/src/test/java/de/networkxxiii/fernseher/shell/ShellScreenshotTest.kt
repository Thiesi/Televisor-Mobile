package de.networkxxiii.fernseher.shell

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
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

/** The app frame: tab bar on phones (at the smallest width and the largest font too), rail on wide screens. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShellScreenshotTest {
    @get:Rule(order = 0)
    val data = TestDataRule()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val options = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f),
    )

    private fun capture(name: String) {
        compose.setContent { FernseherTheme { FernseherApp() } }
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun phone() = capture("shell-phone")

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun smallestWidth() = capture("shell-320dp")

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi", fontScale = 2.0f)
    fun largestFont() = capture("shell-font-200")

    @Test
    @Config(qualifiers = "en-w411dp-h891dp-xhdpi")
    fun english() = capture("shell-english")

    @Test
    @Config(qualifiers = "de-w840dp-h600dp-xhdpi")
    fun wide() = capture("shell-wide")
}
