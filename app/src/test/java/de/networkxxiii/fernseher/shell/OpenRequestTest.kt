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
import android.net.Uri
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Pick
import de.networkxxiii.fernseher.planner.PlannerScreenTest
import de.networkxxiii.fernseher.planner.PlannerTags
import java.time.LocalDate
import java.util.Collections
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    private val plans: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val data = TestDataRule(TestFixtures.WITH_PROGRAMME) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/api/v1/events/3" -> MockResponse.Builder().code(200).body(EVENT).build()
                "/api/v1/plan" -> {
                    plans.add(request.body?.utf8().orEmpty())
                    MockResponse.Builder().code(200).body(PlannerScreenTest.PLAN).build()
                }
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

    private val settings get() = FernseherData.get(app).settings

    private fun link(path: String) = Intent(Intent.ACTION_VIEW, Uri.parse("https://televisor.networkxxiii.de$path"))
        .setClass(app, MainActivity::class.java)

    private fun gone(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty()

    @Test
    fun linksAreReadAsTheWebsiteReadsThem() {
        fun read(url: String) = OpenRequest.fromLink(Uri.parse(url))
        val site = "https://televisor.networkxxiii.de"
        assertEquals(OpenRequest.Programme(123), read("$site/event/123"))
        assertEquals(OpenRequest.Channel("zdf", LocalDate.of(2026, 12, 9)), read("$site/channel/zdf?d=2026-12-09&g=film"))
        assertEquals(OpenRequest.Channel("das-erste", null), read("$site/channel/das-erste?d=gestern"))
        assertEquals(OpenRequest.Shared("2n.2p!"), read("$site/planner?p=2n.2p!"))
        assertEquals(OpenRequest.ToTab(Tab.Planner), read("$site/planner"))
        // Nothing readable to take over: just the planner.
        assertEquals(OpenRequest.ToTab(Tab.Planner), read("$site/planner?p="))
        assertEquals(OpenRequest.ToTab(Tab.Planner), read("$site/planner?p=@@"))
        assertEquals(OpenRequest.PastPlans(LocalDate.of(2026, 12, 8)), read("$site/planner/past?d=2026-12-08"))
        assertEquals(OpenRequest.PastPlans(null), read("$site/planner/past"))
        assertEquals(OpenRequest.PastPlans(null), read("$site/planner/past?d=gestern"))
        assertEquals(OpenRequest.KeptSearches, read("$site/planner/searches"))
        assertEquals(OpenRequest.Registered, read("$site/app/registered"))
        assertEquals(OpenRequest.Registered, read("$site/app/registered?x=1"))
        assertEquals(OpenRequest.KeptSearches, OpenRequest.from(ApplicationProvider.getApplicationContext(), OpenRequest.KeptSearches.intent(ApplicationProvider.getApplicationContext())))
        assertEquals(OpenRequest.ToTab(Tab.Guide), read("$site/?t=2026-12-09T20:00"))
        assertEquals(OpenRequest.ToTab(Tab.Guide), read(site))
        // The station writes the host Televisor.NETWORKXXIII.de; such a link may still reach the app (the shared
        // links stay lowercase, as Android checks a verified host exactly).
        assertEquals(OpenRequest.Shared("2n.2p!"), read("https://Televisor.NETWORKXXIII.de/planner?p=2n.2p!"))
        assertEquals(OpenRequest.Programme(3), read("HTTPS://TELEVISOR.NETWORKXXIII.DE/event/3"))
        assertEquals(OpenRequest.Programme(3), read(Share.programmeUrl(3)))
        assertNull(read("https://Fernseher.NETWORKXXIII.de/event/3"))
        // Pages the app doesn't have, other hosts and plain http stay out.
        listOf("$site/event/abc", "$site/event/3/extra", "$site/account", "$site/downloads", "http://televisor.networkxxiii.de/event/3",
            "https://example.org/event/3", "https://fernseher.networkxxiii.de/event/3").forEach { assertNull(it, read(it)) }
    }

    @Test
    fun onlyTheAppsOwnRemindersMayAskToPlay() {
        val own = OpenRequest.Programme(3, play = true).intent(app, "test")
        assertEquals(OpenRequest.Programme(3, play = true), OpenRequest.from(app, own))
        val forged = Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .putExtra("de.networkxxiii.fernseher.extra.PROGRAMME", 3L).putExtra("de.networkxxiii.fernseher.extra.PLAY", true)
        assertNull(OpenRequest.from(app, forged))
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun aProgrammeLinkOpensItsPage() {
        ActivityScenario.launch<MainActivity>(link("/event/3")).use { waitForTag(ProgrammeTags.TITLE) }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun aSharedSelectionIsShownWithoutTouchingTheOwnUntilItIsTakenOver() {
        settings.setPicks(listOf(Pick(9)))
        ActivityScenario.launch<MainActivity>(link("/planner?p=3!.5.7")).use {
            waitForTag(PlannerTags.SHARED)
            waitForTag(PlannerTags.TV)
            assertEquals("""{"picks":[{"event":3,"important":true},{"event":5},{"event":7}]}""", plans.last())
            assertEquals(listOf(Pick(9)), settings.picks.value)
            // Only looked at: no ✕, no "remove all".
            assertTrue(gone(PlannerTags.remove(3)) && gone(PlannerTags.CLEAR))

            compose.onNodeWithTag(PlannerTags.SHARED_USE).performScrollTo().performClick()
            assertEquals(listOf(Pick(3, important = true), Pick(5), Pick(7)), settings.picks.value)
            // The own planner, with the shared page gone.
            compose.waitUntil(15_000) {
                shadowOf(Looper.getMainLooper()).idle()
                gone(PlannerTags.SHARED) && !gone(PlannerTags.CLEAR)
            }
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun aSharedSelectionCanBeAddedToTheOwn() {
        settings.setPicks(listOf(Pick(9), Pick(5, important = true)))
        ActivityScenario.launch<MainActivity>(link("/planner?p=3!.5.7")).use {
            waitForTag(PlannerTags.SHARED)
            compose.onNodeWithTag(PlannerTags.SHARED_ADD).performScrollTo().performClick()
            assertEquals(listOf(Pick(9), Pick(5, important = true), Pick(3, important = true), Pick(7)), settings.picks.value)
            compose.waitUntil(15_000) {
                shadowOf(Looper.getMainLooper()).idle()
                gone(PlannerTags.SHARED) && !gone(PlannerTags.CLEAR)
            }
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun withoutOwnPicksThereIsNothingToAddTo() {
        ActivityScenario.launch<MainActivity>(link("/planner?p=3!.5.7")).use {
            waitForTag(PlannerTags.SHARED_USE)
            assertTrue(gone(PlannerTags.SHARED_ADD))
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun aLinkHoldingTheOwnSelectionOpensTheOwnPlanner() {
        settings.setPicks(listOf(Pick(3, important = true), Pick(5)))
        ActivityScenario.launch<MainActivity>(link("/planner?p=3!.5")).use {
            waitForTag(PlannerTags.CLEAR)
            assertTrue(gone(PlannerTags.SHARED))
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun openOpensTheProgramme() {
        ActivityScenario.launch<MainActivity>(OpenRequest.Programme(3).intent(app, "test")).use {
            waitForTag(ProgrammeTags.TITLE)
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun playOpensTheProgrammeAndHandsTheStreamToAPlayer() {
        ActivityScenario.launch<MainActivity>(OpenRequest.Programme(3, play = true).intent(app, "test")).use {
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
