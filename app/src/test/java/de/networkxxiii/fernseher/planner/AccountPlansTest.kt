package de.networkxxiii.fernseher.planner

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.TestFixtures.at
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Pick
import de.networkxxiii.fernseher.core.data.Selection
import de.networkxxiii.fernseher.guide.plannedBeforeTag
import de.networkxxiii.fernseher.search.SearchTags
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage

/** Past plans, kept searches and the "Planned before" mark (M9), signed in, against a fake of their endpoints. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w411dp-h1600dp")
class AccountPlansTest {
    private val server = MockWebServer()
    private val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @Volatile private var picks = "3"
    @Volatile private var planVersion = 1
    @Volatile private var pastOn = true
    @Volatile private var suggestions = true
    @Volatile private var addedThree = false

    private fun plan() = """{"picks":"$picks","mode":"balanced","etag":"\"p$planVersion\""}"""

    private fun event(id: Long, channel: String, from: String, to: String, title: String) =
        """{"id":$id,"channel":"$channel","start":"${at(from)}","end":"${at(to)}","title":"$title","subtitle":"","description":"","genre":"news","flags":[],"min_age":null,"mediathek":false,"group":null}"""

    private fun searches() = """{"searches":[{"id":4,"query":"Kurznachrichten","genres":"news","leave_out":"","mode":"suggest","created":"2026-12-08T10:00:00Z","checked":"2026-12-09T11:50:00Z"}],
        "suggestions":${if (suggestions) """[{"id":21,"search":4,"query":"Kurznachrichten","state":"suggested","new":true,"in_plan":false,"event":${event(4, "zdf", "13:40", "14:00", "Kurznachrichten")}}]""" else "[]"},
        "added":[${if (addedThree) """{"id":23,"search":4,"query":"Kurznachrichten","state":"added","new":false,"in_plan":true,"event":${event(3, "zdf", "13:00", "13:30", "Drei")}},""" else ""}{"id":22,"search":4,"query":"Kurznachrichten","state":"added","new":true,"in_plan":false,"event":${event(12, "zdf", "14:00", "14:05", "Kurz")}}],
        "new":${if (suggestions) 2 else 1},"from_search":{"3":"Fernsehfilm"},"max_searches":20,"max_picks":60}"""

    private fun past() = if (!pastOn) """{"enabled":false,"day":null,"previous":null,"next":null,"days":0,"entries":[]}"""
    else """{"enabled":true,"day":"2026-12-08","previous":"2026-12-07","next":null,"days":2,
        "entries":[{"id":50,"pick":5,"start":"2026-12-08T11:30:00Z","end":"2026-12-08T12:25:00Z","reason":"rerun","event":${event(5, "arte", "12:30", "13:25", "Vulkane der Welt")}}]}"""

    private val data = TestDataRule(TestFixtures.WITH_PROGRAMME, token = "tok") {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath.removePrefix("/api/v1/")
                val query = request.url.query?.let { "?$it" }.orEmpty()
                val body = request.body?.utf8().orEmpty()
                calls += "${request.method} $path$query" + if (body.isNotEmpty() && body != "{}") " $body" else ""
                fun ok(json: String, code: Int = 200) = MockResponse(code = code, body = json)
                return when ("${request.method} $path") {
                    "GET me" -> ok("""{"user":{"name":"Ada"},"lineup":{"spec":null,"etag":"l"},"hidden_genres":{"genres":null,"etag":"g"},"plan":${plan()}}""")
                    "PUT me/plan" -> {
                        picks = Regex("\"picks\":\"([^\"]*)\"").find(body)!!.groupValues[1]
                        planVersion++
                        ok(plan())
                    }
                    "POST plan" -> ok(PlannerScreenTest.PLAN)
                    "GET me/searches" -> ok(searches())
                    "POST me/searches/seen" -> ok("""{"marked":2}""")
                    "POST me/searches/suggestions/21/take" -> {
                        picks = "$picks.4"
                        planVersion++
                        suggestions = false
                        ok(plan())
                    }
                    "POST me/searches" -> ok("""{"search":{"id":5,"query":"Mittag","mode":"add"},"existing":false,"added":0,"offered":1,"full":0}""", 201)
                    "GET me/past-plans" -> ok(past())
                    "PUT me/past-plans/settings" -> {
                        pastOn = false
                        ok("""{"enabled":false}""")
                    }
                    "GET me/planned-before" -> ok("""{"events":{"3":"2026-11-30T19:15:00Z"}}""")
                    else -> MockResponse(code = 404)
                }
            }
        }
        server.start()
        server.url("/api/v1/")
    }
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(data).around(compose)

    @After
    fun tearDown() = server.close()

    private fun tag(t: String) = compose.onNodeWithTag(t)

    private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

    /** The page [screen] alone: the tab bar's touch ripple, with random sparkles, doesn't settle under Robolectric. */
    private fun shoot(name: String, screen: String) {
        compose.waitForIdle()
        tag(screen).captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = options)
    }

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(5_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForTag(t: String) = waitFor(hasTestTag(t))

    private fun inRow(t: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(t), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    /**
     * Waits for [condition] on data outside the screen: each look first lets the main thread run (as a
     * look at the screen does), where the answers of the fake server come in.
     */
    private fun until(condition: () -> Boolean) = compose.waitUntil(5_000) {
        compose.waitForIdle()
        condition()
    }

    private fun waitForCall(call: String) = until { calls.any { it.startsWith(call) } }

    private val settings get() = FernseherData.get(ApplicationProvider.getApplicationContext()).settings

    private fun planner() {
        tag(Tab.Planner.navTag).performClick()
        waitForTag(PlannerTags.TO_SEARCHES)
    }

    @Test
    fun signedInThePlannerShowsKeptSearchesAndPastPlans() {
        planner()
        waitForTag(PlannerTags.NEW_FINDS)
        // The chips are part of their row (one item for TalkBack, with its long-press action).
        inRow(PlannerTags.fromSearch(3))
        inRow(plannedBeforeTag(3))
        shoot("planner-account", PlannerTags.SCREEN)
        tag(PlannerTags.TO_PAST).performClick()
        waitForTag(PastTags.entry(50))
        shoot("past-plans", PastTags.SCREEN)
    }

    @Test
    fun aSuggestionTakenIsInTheDevicesPicksAndThePageCountsAsSeen() {
        planner()
        tag(PlannerTags.TO_SEARCHES).performClick()
        waitForTag(KeptTags.take(21))
        waitForCall("POST me/searches/seen")
        shoot("kept-searches", KeptTags.SCREEN)
        tag(KeptTags.SCREEN).performScrollToNode(hasTestTag(KeptTags.take(21)))
        tag(KeptTags.take(21)).performClick()
        until { settings.picks.value == listOf(Pick(3), Pick(4)) }
        // The page looks again: the suggestion is gone, the addition still says it was removed from the planner.
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(KeptTags.take(21))).fetchSemanticsNodes().isEmpty() }
        waitFor(hasText("aus dem Planer entfernt"))
        assertTrue(calls.none { it.startsWith("PUT me/plan") })
    }

    @Test
    fun aSearchsPicksStillInThePlannerGoTogether() {
        addedThree = true
        planner()
        tag(PlannerTags.TO_SEARCHES).performClick()
        // Of its two additions only 3 is still in the planner (12 was taken out).
        waitFor(hasTestTag(KeptTags.removePicks(4)) and hasText("(1)", substring = true))
        tag(KeptTags.removePicks(4)).performClick()
        tag(KeptTags.REMOVE_PICKS_CONFIRM).performClick()
        until { settings.picks.value.isEmpty() }
        waitForCall("PUT me/plan")
    }

    @Test
    fun aPastPickIsPickedAgainAndPastPlansSwitchOffOnlyWhenConfirmed() {
        planner()
        tag(PlannerTags.TO_PAST).performClick()
        waitForTag(PastTags.again(50))
        tag(PastTags.again(50)).performClick()
        until { settings.picks.value == listOf(Pick(3), Pick(5)) }
        tag(PastTags.SCREEN).performScrollToNode(hasTestTag(PastTags.SWITCH_OFF))
        tag(PastTags.SWITCH_OFF).performClick()
        waitForTag(PastTags.SWITCH_OFF_CONFIRM)
        assertTrue("asked first", calls.none { it.startsWith("PUT me/past-plans/settings") })
        tag(PastTags.SWITCH_OFF_CONFIRM).performClick()
        waitForTag(PastTags.OFF)
        assertEquals(1, calls.count { it.startsWith("PUT me/past-plans/settings") })
    }

    @Test
    fun aSearchIsKeptWithItsGenres() {
        tag(Tab.Search.navTag).performClick()
        tag(SearchTags.FILTER.text).performTextInput("Mittag")
        tag(SearchTags.SCREEN).performScrollToNode(hasTestTag(SearchTags.FILTER.choose("news")))
        tag(SearchTags.FILTER.choose("news")).performClick()
        waitForTag(SearchTags.KEEP_BUTTON)
        tag(SearchTags.SCREEN).performScrollToNode(hasTestTag(SearchTags.KEEP_BUTTON))
        tag(SearchTags.KEEP_BUTTON).performClick()
        waitForTag(SearchTags.KEEP_DONE)
        shoot("search-kept", SearchTags.SCREEN)
        assertTrue(calls.toString(), calls.any { it == """POST me/searches {"query":"Mittag","genres":"news"}""" })
    }

    @Test
    fun theSelectionCodeOfTheFixturesIsWhatTheServerGets() {
        // Guard for the fake above: picks travel in base 36, and these ids read the same either way.
        assertEquals("3.4.5", Selection.encode(listOf(Pick(3), Pick(4), Pick(5))))
    }
}
