package de.networkxxiii.fernseher.account

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The sign-up's way back while already signed in: the settings show the account, and no sign-in starts. */
@RunWith(AndroidJUnit4::class)
class RegisteredSignedInTest {
    private val data = TestDataRule(token = "tok-1")
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(data).around(compose)

    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun alreadySignedInNothingStarts() {
        val back = Intent(Intent.ACTION_VIEW, Uri.parse("https://televisor.networkxxiii.de/app/registered")).setClass(app, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(back).use {
            compose.waitUntil(15_000) {
                shadowOf(Looper.getMainLooper()).idle()
                compose.onAllNodes(hasTestTag(AccountTags.SIGNED_IN)).fetchSemanticsNodes().isNotEmpty()
            }
            assertNull(shadowOf(app).nextStartedActivity)
        }
    }
}
