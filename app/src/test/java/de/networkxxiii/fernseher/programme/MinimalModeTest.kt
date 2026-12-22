package de.networkxxiii.fernseher.programme

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import java.util.Collections
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Televisor's minimal mode: the broadcasters' descriptions only for accounts with the downloads grant.
 * Only the programme page's request carries the token, and only for such an account.
 */
abstract class MinimalModeCase(token: String?, downloads: Boolean) {
    private val server = MockWebServer()

    /** What the programme requests carried as Authorization ("" for none). */
    val sent: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** Every other request's Authorization, by path: none may carry the token but the account's own. */
    val others: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private val data = TestDataRule(TestFixtures.WITH_PROGRAMME, token = token, downloads = downloads) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val bearer = request.headers["Authorization"].orEmpty()
                return if (path == "/api/v1/events/3") {
                    sent += bearer
                    val full = bearer == "Bearer tok" && downloads
                    MockResponse.Builder().code(200)
                        .addHeader("X-Televisor-Detail", if (full) "full" else "minimal")
                        .body(event(if (full) "Ein Kommissar ermittelt in Köln." else ""))
                        .build()
                } else {
                    if (!path.startsWith("/api/v1/me") && !path.startsWith("/api/v1/auth")) others += "$path $bearer"
                    MockResponse.Builder().code(404).addHeader("X-Televisor-Detail", "minimal")
                        .body("""{"error":{"status":404,"message":"x","code":"not_found"}}""").build()
                }
            }
        }
        server.start()
        server.url("/api/v1/")
    }
    val compose = createEmptyComposeRule()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(data).around(compose)

    private val app: Application get() = ApplicationProvider.getApplicationContext()

    private fun event(description: String) = """
        {"id":3,"channel":"zdf","start":"${TestFixtures.at("12:10")}","end":"${TestFixtures.at("13:40")}",
         "title":"Ein Fernsehfilm","subtitle":"","description":"$description"}
    """.trimIndent()

    fun openProgramme(check: () -> Unit) {
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("https://televisor.networkxxiii.de/event/3")).setClass(app, MainActivity::class.java)
        ActivityScenario.launch<MainActivity>(link).use { check() }
    }

    fun waitForText(text: String) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    }

    fun assertOthersAnonymous() = assertEquals(emptyList<String>(), others.filter { !it.endsWith(" ") })
}

@RunWith(AndroidJUnit4::class)
class MinimalModeGrantedTest : MinimalModeCase("tok", downloads = true) {
    @Test
    @Config(qualifiers = "de")
    fun anAccountWithTheGrantSeesTheDescription() = openProgramme {
        waitForText("Ein Kommissar ermittelt in Köln.")
        assertEquals(listOf("Bearer tok"), sent.distinct())
        assertOthersAnonymous()
    }
}

@RunWith(AndroidJUnit4::class)
class MinimalModeNoGrantTest : MinimalModeCase("tok", downloads = false) {
    @Test
    @Config(qualifiers = "de")
    fun anAccountWithoutTheGrantSendsNoTokenAndIsToldTheDescriptionIsWithheld() = openProgramme {
        waitForText("Die Beschreibung wird gerade nicht angezeigt.")
        compose.onNodeWithTag(ProgrammeTags.NO_DESCRIPTION).assertTextEquals("Die Beschreibung wird gerade nicht angezeigt.")
        assertEquals(listOf(""), sent.distinct())
        assertOthersAnonymous()
    }
}

@RunWith(AndroidJUnit4::class)
class MinimalModeSignedOutTest : MinimalModeCase(null, downloads = false) {
    @Test
    @Config(qualifiers = "en")
    fun signedOutTheRequestStaysAnonymous() = openProgramme {
        waitForText("The description isn't shown at the moment.")
        assertEquals(listOf(""), sent.distinct())
        assertOthersAnonymous()
    }
}
