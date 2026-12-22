package de.networkxxiii.fernseher.shell

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.core.api.AirSignal
import de.networkxxiii.fernseher.core.api.FernseherApi
import de.networkxxiii.fernseher.core.data.AirMode
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.tv.TvActivity
import de.networkxxiii.fernseher.tv.TvTab
import de.networkxxiii.fernseher.tv.TvTags
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * A fake Televisor with its switch: off (every call refused with the owner's note), or on (every
 * call some answer of Televisor's own; which one doesn't matter for the switch).
 */
class SwitchServer : ExternalResource() {
    val server = MockWebServer()
    val off = AtomicReference(true)

    /** How many calls were refused. */
    val refused = AtomicInteger()

    override fun before() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (off.get()) {
                    refused.incrementAndGet()
                    MockResponse.Builder().code(503)
                        .addHeader(FernseherApi.OFF_AIR_HEADER, "off")
                        .addHeader("Retry-After", "600")
                        .body(
                            """{"error":{"status":503,"code":"off_air","message":"Televisor ist gerade aus."},""" +
                                """"off_air":{"mode":"off","since":"2026-12-09T10:05:00Z","note":"Gegen 18 Uhr wieder da"}}""",
                        )
                        .build()
                } else {
                    MockResponse.Builder().code(404).body("""{"error":{"status":404,"message":"nothing here","code":"not_found"}}""").build()
                }
        }
        server.start()
    }

    override fun after() = server.close()
}

@RunWith(AndroidJUnit4::class)
class OffAirTest {
    private val televisor = SwitchServer()
    private val data = TestDataRule(TestFixtures.WITH_PROGRAMME, apiUrl = { televisor.server.url("/api/v1/") })
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(televisor).around(data).around(compose)

    private fun waitFor(tag: String) = compose.waitUntil(10_000) {
        compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    @Config(qualifiers = "de")
    fun switchedOffOnlyTheOffAirPageShowsAndTryAgainBringsTheAppBack() {
        // The app asks at the front: Televisor refuses, and nothing of the programme data shows.
        waitFor(OffAirTags.SCREEN)
        compose.onNodeWithText("SENDEPAUSE").assertIsDisplayed()
        compose.onNodeWithText("Televisor macht gerade Pause. Wir sind bald zurück.", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(OffAirTags.NOTE, useUnmergedTree = true).assertTextContains("Gegen 18 Uhr wieder da")
        compose.onNodeWithTag(OffAirTags.SINCE, useUnmergedTree = true).assertTextContains("11:05", substring = true)
        compose.onNodeWithTag(Tab.Now.screenTag).assertDoesNotExist()
        compose.onNodeWithTag(Tab.Now.navTag).assertDoesNotExist()
        compose.onNodeWithTag(OffAirTags.SIGN_IN).performScrollTo().assertIsDisplayed()
        // Back on: "Try again" asks, and the app is there again. (The page itself has asked once
        // by then: it does so when it opens, and on its own answer it would go before the button is pressed.)
        compose.waitUntil(10_000) { televisor.refused.get() >= 2 }
        televisor.off.set(false)
        compose.onNodeWithTag(OffAirTags.RETRY).performScrollTo().performClick()
        waitFor(Tab.Now.screenTag)
        compose.onNodeWithTag(OffAirTags.SCREEN).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "en")
    fun inEnglishToo() {
        waitFor(OffAirTags.SCREEN)
        compose.onNodeWithText("OFF AIR").assertIsDisplayed()
        compose.onNodeWithText("Televisor is taking a break. We'll be back shortly.", substring = true).assertIsDisplayed()
        // Nothing says that Televisor goes on for some accounts.
        compose.onNodeWithText("access", substring = true, ignoreCase = true).assertDoesNotExist()
    }
}

@RunWith(AndroidJUnit4::class)
class OffAirSignedInTest {
    private val televisor = SwitchServer()
    private val data = TestDataRule(TestFixtures.WITH_PROGRAMME, token = "t", downloads = false, apiUrl = { televisor.server.url("/api/v1/") })
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(televisor).around(data).around(compose)

    @Test
    @Config(qualifiers = "de")
    fun anAccountWithoutAccessMaySignOut() {
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag(OffAirTags.SCREEN)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Zugang", substring = true).assertDoesNotExist()
        compose.onNodeWithTag(OffAirTags.SIGN_OUT).performScrollTo().assertIsDisplayed()
        // Refused is no sign-out: the token stays.
        compose.onNodeWithTag(OffAirTags.SIGN_IN).assertDoesNotExist()
    }
}

@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class OffAirTvTest {
    private fun idle() {
        Thread.sleep(20)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private val televisor = SwitchServer()
    private val data = TestDataRule(TestFixtures.WITH_PROGRAMME, apiUrl = { televisor.server.url("/api/v1/") })
    private val compose = createAndroidComposeRule<TvActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(televisor).around(data).around(compose)

    @Test
    @Config(qualifiers = "de-w960dp-h540dp-land-television-mdpi")
    fun theTvShowsTheBreakWithItsPairingAndComesBack() {
        // The answer comes back to the main thread after the IO work: run what it posted while waiting.
        compose.waitUntil(10_000) { idle(); compose.onAllNodes(hasTestTag(TvTags.OFF_AIR)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Gegen 18 Uhr wieder da", substring = true).assertIsDisplayed()
        compose.onNodeWithTag(TvTags.OFF_AIR_RETRY).assertIsFocused()
        compose.onNodeWithTag(TvTags.PAIR).assertExists()
        compose.onNodeWithTag(TvTags.screen(TvTab.Now)).assertDoesNotExist()
        televisor.off.set(false)
        // The remote's centre key on the focused "Try again".
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(10_000) { idle(); compose.onAllNodes(hasTestTag(TvTags.screen(TvTab.Now))).fetchSemanticsNodes().isNotEmpty() }
    }
}

/** Sharing while the website is off: a short note first that the link opens only in the app. */
@RunWith(AndroidJUnit4::class)
class ShareWhileOffTest {
    @get:Rule
    val data = TestDataRule()

    @Test
    @Config(qualifiers = "en")
    fun theNoteSaysWhatTheLinkDoes() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val onAir = FernseherData.get(app).onAir
        Share.send(app, "https://televisor.networkxxiii.de/event/1")
        assertNull("on: no note", ShadowToast.getTextOfLatestToast())
        onAir.seen(AirSignal.Answered("app-only"))
        assertEquals(AirMode.AppOnly, onAir.state.value.mode)
        assertFalse(onAir.state.value.refused)
        Share.send(app, "https://televisor.networkxxiii.de/event/1")
        assertEquals("Televisor's website is off for now: the link only opens where the app is installed.", ShadowToast.getTextOfLatestToast())
        // Off, for an account with access (others never get as far as sharing).
        onAir.seen(AirSignal.Answered("off"))
        Share.send(app, "https://televisor.networkxxiii.de/event/1")
        assertEquals("Televisor is off for the public: the link only opens in the app, with an account that has access.", ShadowToast.getTextOfLatestToast())
    }
}
