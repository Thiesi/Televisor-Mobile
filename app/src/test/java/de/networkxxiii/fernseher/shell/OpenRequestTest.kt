package de.networkxxiii.fernseher.shell

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.programme.ProgrammeTags
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A reminder's actions open the app on the programme, and "Play in the Mediathek" plays it. */
@RunWith(AndroidJUnit4::class)
class OpenRequestTest {
    private val server = MockWebServer()
    private val data = TestDataRule(TestFixtures.WITH_PROGRAMME) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/api/v1/events/3" -> MockResponse.Builder().code(200).body(EVENT).build()
                "/api/v1/media/77/stream" -> MockResponse.Builder().code(200).body("""{"url":"https://example.org/film/master.m3u8","all_languages":true}""").build()
                else -> MockResponse.Builder().code(404).build()
            }
        }
        server.start()
        server.url("/api/v1/")
    }
    private val compose = createEmptyComposeRule()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(data).around(compose)

    private val app: Application get() = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() = server.close()

    private fun waitForTag(tag: String) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun openOpensTheProgramme() {
        ActivityScenario.launch<MainActivity>(OpenRequest(3).intent(app, "test")).use {
            waitForTag(ProgrammeTags.TITLE)
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun playOpensTheProgrammeAndHandsTheStreamToAPlayer() {
        ActivityScenario.launch<MainActivity>(OpenRequest(3, play = true).intent(app, "test")).use {
            waitForTag(ProgrammeTags.TITLE)
            var started: Intent? = null
            compose.waitUntil(15_000) {
                // Launched through ActivityScenario: the answers resume on the paused main looper; let them run.
                shadowOf(Looper.getMainLooper()).idle()
                started = started ?: shadowOf(app).nextStartedActivity?.takeIf { it.action == Intent.ACTION_VIEW }
                started != null
            }
            assertEquals("https://example.org/film/master.m3u8", started!!.dataString)
            assertEquals("application/vnd.apple.mpegurl", started!!.type)
        }
    }

    private companion object {
        val EVENT = """
            {"id":3,"channel":"zdf","start":"${TestFixtures.at("12:10")}","end":"${TestFixtures.at("13:40")}",
             "title":"Ein Fernsehfilm mit einem recht langen Titel über zwei Zeilen","subtitle":"Folge 3: Der Umweg",
             "media":[{"id":76,"kind":"other","sender":"ZDF","title":"Ein Fernsehfilm (Wiederholung)","streams":[]},
                      {"id":77,"kind":"airing","sender":"ZDF","title":"Ein Fernsehfilm","streams":[{"quality":"hd","url":"https://example.org/film/hd.mp4"}]}]}
        """.trimIndent()
    }
}
