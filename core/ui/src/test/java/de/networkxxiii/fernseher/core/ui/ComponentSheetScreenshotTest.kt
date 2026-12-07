package de.networkxxiii.fernseher.core.ui

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The component sheet at a common phone width and at the smallest supported width. Reference images
 * are in src/test/screenshots; `verifyRoborazziDebug` compares against them, `recordRoborazziDebug`
 * renews them after an intended change. Small anti-aliasing differences between hosts are tolerated.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComponentSheetScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val options = RoborazziOptions(
        compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f),
    )

    private fun capture(name: String) {
        compose.setContent { FernseherTheme { ComponentSheet() } }
        compose.onNodeWithTag("sheet").captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-w411dp-h2400dp-xhdpi")
    fun phone() = capture("component-sheet-phone")

    @Test
    @Config(qualifiers = "de-w320dp-h2800dp-xhdpi")
    fun smallestWidth() = capture("component-sheet-320dp")

    @Test
    @Config(qualifiers = "de-w411dp-h3600dp-xhdpi", fontScale = 2.0f)
    fun largestFont() = capture("component-sheet-font-200")
}
