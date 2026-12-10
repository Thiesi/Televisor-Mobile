package de.networkxxiii.fernseher.tv

import android.os.Looper
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import java.time.Duration
import java.util.Collections
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

/** Signing the TV in by pairing (M6.3), against a fake of the pairing endpoints. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalTestApi::class)
class TvPairingTest {
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                paths += request.url.encodedPath
                return when (request.url.encodedPath) {
                    "/api/v1/pair/start" -> MockResponse.Builder().code(201).body(start).build()
                    "/api/v1/pair/poll" -> if (confirmed) MockResponse.Builder().code(200).body(TOKEN).build()
                        else MockResponse.Builder().code(202).body("""{"status":"pending"}""").build()
                    // The sync after signing in: the account as the token answer said.
                    "/api/v1/me" -> MockResponse.Builder().code(200).body(ME).build()
                    else -> MockResponse.Builder().code(404).body("""{"error":{"status":404,"message":"no"}}""").build()
                }
            }
        }
        start()
    }
    private val paths: MutableList<String> = Collections.synchronizedList(mutableListOf())
    @Volatile private var confirmed = false
    @Volatile private var start = START

    private val data = TestDataRule(TestFixtures.WITH_PROGRAMME) { server.url("/api/v1/") }
    private val composeRule = createAndroidComposeRule<TvActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(data).around(composeRule)

    @After
    fun stop() = server.close()

    private fun press(key: Key) {
        composeRule.onRoot().performKeyInput { pressKey(key) }
        composeRule.waitForIdle()
    }

    /** Lets the polls' waits pass (the fake asks for one second between them). */
    private fun pass(seconds: Long) {
        repeat(seconds.toInt() * 4) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
            Thread.sleep(20)
        }
        composeRule.waitForIdle()
    }

    @Test
    @Config(qualifiers = "de-w960dp-h540dp-land-television-mdpi")
    fun theTvShowsItsCodeAndIsSignedInOnceConfirmed() {
        // To the settings: up to the sections, right twice, down to "Sign in this TV".
        press(Key.DirectionUp)
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        composeRule.onNodeWithTag(TvTags.PAIR).assertIsFocused()
        press(Key.DirectionCenter)
        composeRule.waitUntil(5_000) { runCatching { composeRule.onNodeWithTag(TvTags.PAIR_CODE).assertExists() }.isSuccess }
        composeRule.onNodeWithTag(TvTags.PAIR_CODE).assertTextEquals("47DS-T7V5")
        composeRule.onNodeWithTag(TvTags.PAIR_QR).assertIsDisplayed()
        composeRule.onNodeWithTag(TvTags.PAIR_CANCEL).assertIsFocused()
        composeRule.onRoot().captureRoboImage("src/test/screenshots/tv-pairing.png", roborazziOptions = options)
        pass(2)
        assertTrue("polled while waiting", "/api/v1/pair/poll" in paths)
        // Confirmed on the website: the next poll brings the token.
        confirmed = true
        pass(2)
        composeRule.waitUntil(5_000) { runCatching { composeRule.onNodeWithTag(TvTags.SIGNED_IN).assertExists() }.isSuccess }
        composeRule.onNodeWithTag(TvTags.SIGNED_IN).assertTextContains("Ada", substring = true)
        // Focus moved on to the account's button instead of being lost with the code.
        composeRule.onNodeWithTag(TvTags.SIGN_OUT).assertIsFocused()
        assertEquals(1, paths.count { it == "/api/v1/pair/start" })
    }

    @Test
    @Config(qualifiers = "en-w960dp-h540dp-land-television-mdpi")
    fun aWrongClockOnTheTvDoesNotEndThePairing() {
        // The server's expiry is an hour before the TV's (wrong) clock: only the server says when it expired.
        start = START.replace("2026-12-09T12:10:00Z", "2026-12-09T11:10:00Z")
        press(Key.DirectionUp)
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        composeRule.waitUntil(5_000) { runCatching { composeRule.onNodeWithTag(TvTags.PAIR_CODE).assertExists() }.isSuccess }
        confirmed = true
        pass(2)
        composeRule.waitUntil(5_000) { runCatching { composeRule.onNodeWithTag(TvTags.SIGNED_IN).assertExists() }.isSuccess }
    }

    @Test
    fun theCodeIsShownInTwoGroups() {
        assertEquals("47DS-T7V5", pairingCode("47DST7V5"))
        assertEquals("ABC", pairingCode("ABC"))
        // The QR code holds the page with the code; version 3 or so, small enough to read from the sofa.
        assertTrue(qrModules("https://televisor.networkxxiii.de/pair?code=47DST7V5") in 21..37)
    }

    private companion object {
        val START = """
            {"code":"47DST7V5","poll":"Pq6m2Fq0r8dW1xJYzT4sQbN7uVcE3kA9hL5oG2iR0aB",
             "url":"https://televisor.networkxxiii.de/pair?code=47DST7V5",
             "expires_at":"2026-12-09T12:10:00Z","interval":1}
        """.trimIndent()
        val ME = """
            {"user":{"name":"Ada","email":"ada@example.org"},
             "lineup":{"spec":null,"etag":"\"l1\""},
             "hidden_genres":{"genres":null,"etag":"\"g1\""},
             "plan":{"picks":"","mode":null,"etag":"\"p1\""}}
        """.trimIndent()
        val TOKEN = """{"token":"tok-tv","user":{"name":"Ada","email":"ada@example.org"},"me":$ME}"""
    }
}
