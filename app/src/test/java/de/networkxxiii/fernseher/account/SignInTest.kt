package de.networkxxiii.fernseher.account

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.core.data.AccountState
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Pick
import de.networkxxiii.fernseher.shell.Tab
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

/** Signing in from the settings: the login in the browser, back through `/app/callback`, and signing out. */
@RunWith(AndroidJUnit4::class)
class SignInTest {
    private val server = MockWebServer()
    private val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val data = TestDataRule {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                // Whether Televisor is on (the index, asked when the app comes to the front) isn't the account's business.
                if (request.url.encodedPath == "/api/v1/") return MockResponse.Builder().code(404).build()
                calls += "${request.method} ${request.url.encodedPath}"
                return when (request.url.encodedPath) {
                    "/api/v1/auth/token" ->
                        if (request.method == "DELETE") MockResponse.Builder().code(204).build()
                        else MockResponse.Builder().code(200).body(TOKEN).build()
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
        server.url("/api/v1/")
    }
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(data).around(compose)

    private val app: Application get() = ApplicationProvider.getApplicationContext()
    private val account get() = FernseherData.get(app).account

    @After
    fun tearDown() = server.close()

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun shown(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun toSettings() = compose.onNodeWithTag(Tab.Settings.navTag).performClick()

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun signInInTheBrowserAndBack() {
        FernseherData.get(app).settings.setPicks(listOf(Pick(9)))
        var state = ""
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor { shown(Tab.Settings.navTag) }
            toSettings()
            waitFor { shown(AccountTags.SIGN_IN) }
            compose.onNodeWithTag(AccountTags.SIGN_IN).performScrollTo().performClick()

            // The sign-in opens in the browser, at Televisor's own start page for it.
            val opened = shadowOf(app).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, opened.action)
            val login = opened.data!!
            assertEquals("/app/login", login.path)
            state = login.getQueryParameter("state")!!
            assertTrue(login.getQueryParameter("code_challenge")!!.length == 43)
        }

        // The browser comes back to the return activity, which hands the answer to the app's activity.
        val back = Uri.parse("https://televisor.networkxxiii.de/app/callback?code=the-code&state=$state")
        ActivityScenario.launch<SignInReturnActivity>(Intent(Intent.ACTION_VIEW, back).setClass(app, SignInReturnActivity::class.java)).close()
        val handed = shadowOf(app).nextStartedActivity
        assertEquals(MainActivity::class.java.name, handed.component?.className)
        assertTrue(handed.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)

        ActivityScenario.launch<MainActivity>(handed).use {
            // The app finishes the sign-in and, in the settings, says who is signed in.
            waitFor { shown(AccountTags.SIGNED_IN) }
            compose.onNodeWithText("Angemeldet als Ada").assertExists()
            assertEquals(listOf("POST /api/v1/auth/token"), calls.toList())
            // The account's picks, after the server's first sign-in rules.
            assertEquals(listOf(Pick(3, important = true), Pick(9)), FernseherData.get(app).settings.picks.value)

            // Deleting the account goes through Televisor's host to the station's page, in the browser.
            compose.onNodeWithTag(AccountTags.DELETE).performScrollTo().performClick()
            assertEquals("https://televisor.networkxxiii.de/app/delete-account", shadowOf(app).nextStartedActivity.dataString)

            compose.onNodeWithTag(AccountTags.SIGN_OUT).performScrollTo().performClick()
            waitFor { shown(AccountTags.SIGN_IN) }
            assertEquals("DELETE /api/v1/auth/token", calls.last())
            assertEquals(AccountState.SignedOut, account.state.value)
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun aCallbackThisAppDidNotStartDoesNothing() {
        val back = Uri.parse("https://televisor.networkxxiii.de/app/callback?code=x&state=not-ours")
        ActivityScenario.launch<MainActivity>(Intent(Intent.ACTION_VIEW, back).setClass(app, MainActivity::class.java)).use {
            waitFor { shown(AccountTags.PROBLEM) }
            assertTrue(calls.isEmpty())
            assertEquals(AccountState.SignedOut, account.state.value)
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun thePrivacyLinkOpensTheAppsSectionInGerman() = privacyOpens("https://NETWORKXXIII.de/datenschutz/#dienst-fernsehprogramm-und-mediathek")

    @Test
    @Config(qualifiers = "en-w411dp-h1600dp")
    fun thePrivacyLinkOpensTheAppsSectionInEnglish() = privacyOpens("https://NETWORKXXIII.de/privacy/#dienst-fernsehprogramm-und-mediathek")

    private fun privacyOpens(url: String) {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor { shown(Tab.Settings.navTag) }
            toSettings()
            waitFor { shown(AccountTags.PRIVACY) }
            compose.onNodeWithTag(AccountTags.PRIVACY).performScrollTo().performClick()
            val opened = shadowOf(app).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, opened.action)
            assertEquals(url, opened.dataString)
            assertTrue(calls.isEmpty())
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun createAccountOpensTheSignUpThroughTelevisor() {
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor { shown(Tab.Settings.navTag) }
            toSettings()
            waitFor { shown(AccountTags.CREATE) }
            compose.onNodeWithTag(AccountTags.CREATE).performScrollTo().performClick()
            val opened = shadowOf(app).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, opened.action)
            assertEquals("https://televisor.networkxxiii.de/app/register", opened.dataString)
            assertTrue(calls.isEmpty())
            // Opening the sign-up starts no sign-in of its own.
            assertEquals(AccountState.SignedOut, account.state.value)
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun backFromCreatingAnAccountTheSignInStarts() {
        // "Create account" was tapped here a day ago.
        val clock = FernseherData.get(app).clock
        SignUpReturn.started(app, java.time.Clock.offset(clock, java.time.Duration.ofDays(-1)))
        val back = Uri.parse("https://televisor.networkxxiii.de/app/registered")
        ActivityScenario.launch<SignInReturnActivity>(Intent(Intent.ACTION_VIEW, back).setClass(app, SignInReturnActivity::class.java)).close()
        val handed = shadowOf(app).nextStartedActivity
        assertEquals(MainActivity::class.java.name, handed.component?.className)
        ActivityScenario.launch<MainActivity>(handed).use {
            // The settings, with the account section, and the normal sign-in in the browser.
            waitFor { shown(AccountTags.SIGN_IN) }
            waitFor { shadowOf(app).peekNextStartedActivity() != null }
            val login = shadowOf(app).nextStartedActivity.data!!
            assertEquals("/app/login", login.path)
            assertTrue(login.getQueryParameter("code_challenge")!!.length == 43)
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun aWayBackFromASignUpNotStartedHereOnlyShowsTheSettings() {
        val back = Intent(Intent.ACTION_VIEW, Uri.parse("https://televisor.networkxxiii.de/app/registered")).setClass(app, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(back).use {
            waitFor { shown(AccountTags.SIGN_IN) }
            assertTrue(shadowOf(app).nextStartedActivity == null)
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun aSignUpOlderThanTwoDaysOrAlreadyUsedStartsNothing() {
        val clock = FernseherData.get(app).clock
        SignUpReturn.started(app, java.time.Clock.offset(clock, java.time.Duration.ofHours(-49)))
        assertTrue(!SignUpReturn.take(app, clock))
        SignUpReturn.started(app, clock)
        assertTrue(SignUpReturn.take(app, clock))
        assertTrue(!SignUpReturn.take(app, clock))
    }

    private companion object {
        val TOKEN = """
            {"token":"tok-123","user":{"name":"Ada","email":"ada@example.org"},
             "me":{"user":{"name":"Ada","email":"ada@example.org"},
                   "lineup":{"spec":null,"etag":"\"l0\""},"hidden_genres":{"genres":null,"etag":"\"g0\""},
                   "plan":{"picks":"3!.9","mode":"balanced","etag":"\"p1\""}}}
        """.trimIndent()
    }
}
