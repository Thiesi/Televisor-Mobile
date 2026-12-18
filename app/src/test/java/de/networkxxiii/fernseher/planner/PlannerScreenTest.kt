package de.networkxxiii.fernseher.planner

import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.data.Pick
import de.networkxxiii.fernseher.guide.GuideTags
import de.networkxxiii.fernseher.guide.pickTag
import de.networkxxiii.fernseher.guide.programmeTag
import de.networkxxiii.fernseher.programme.ProgrammeTags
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

/** Picking in the guide and on the programme page, and the plan the server makes of the picks. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlannerScreenTest {
    private val server = MockWebServer()
    private val bodies: MutableList<String> = Collections.synchronizedList(mutableListOf())

    /** While set, the fake server holds its plan answers back until it is counted down. */
    @Volatile private var hold: java.util.concurrent.CountDownLatch? = null

    private val data = TestDataRule(TestFixtures.WITH_PROGRAMME) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.url.encodedPath != "/api/v1/plan") return MockResponse.Builder().code(404).build()
                bodies += request.body?.utf8().orEmpty()
                hold?.await(10, java.util.concurrent.TimeUnit.SECONDS)
                return MockResponse.Builder().code(200).body(PLAN).build()
            }
        }
        server.start()
        server.url("/api/v1/")
    }
    private val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val rules: TestRule = RuleChain.outerRule(data).around(compose)

    private val options = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.005f))

    @After
    fun tearDown() = server.close()

    private fun tag(t: String) = compose.onNodeWithTag(t)

    private fun waitForTag(t: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag(t)).fetchSemanticsNodes().isNotEmpty() }

    private val settings get() = FernseherData.get(ApplicationProvider.getApplicationContext()).settings

    /** The picks of [PLAN], made in the guide's list. */
    private fun pickInTheList() {
        tag(Tab.Guide.navTag).performClick()
        tag(GuideTags.VIEW_LIST).performClick()
        listOf(3L, 5L, 7L).forEach { id ->
            tag(GuideTags.LIST).performScrollToNode(hasTestTag(pickTag(id)))
            tag(pickTag(id)).performClick()
        }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp") // tall: the whole plan is composed
    fun picksFromTheListArePlannedLikeTheWebsite() {
        pickInTheList()
        tag(pickTag(3)).assertIsOn()
        assertEquals(listOf(Pick(3), Pick(5), Pick(7)), settings.picks.value)

        tag(Tab.Planner.navTag).performClick()
        waitForTag(PlannerTags.TV)
        assertEquals("""{"picks":[{"event":3},{"event":5},{"event":7}]}""", bodies.last())
        tag(PlannerTags.COUNT).assertExists()
        compose.onNode(hasTestTag(PlannerTags.COUNT) and hasText("3 VON 60 VORMERKUNGEN")).assertExists()
        compose.onNode(hasTestTag(PlannerTags.CONFLICTS) and hasText("(1×)", substring = true)).assertExists()
        // On TV: as picked; in the Mediathek: moved away from the film; and one that cannot be planned.
        compose.onNode(hasTestTag(PlannerTags.TV) and hasAnyDescendantText("Wie gewählt")).assertExists()
        compose.onNode(hasTestTag(PlannerTags.ONLINE) and hasAnyDescendantText("~60 %")).assertExists()
        compose.onNode(hasTestTag(PlannerTags.ONLINE) and hasAnyDescendantText("Ausgewichen wegen Überschneidung mit", substring = true)).assertExists()
        compose.onNode(hasTestTag(PlannerTags.LOST) and hasAnyDescendantText("Keine passende Ausstrahlung", substring = true)).assertExists()
        compose.onNode(hasTestTag(PlannerTags.SHARE_LINK) and hasText("https://televisor.networkxxiii.de/planner?p=3.5.7")).assertExists()

        // ✕ takes a pick out, and the plan is asked for again.
        tag(PlannerTags.remove(7)).performClick()
        compose.waitUntil(5_000) { bodies.lastOrNull() == """{"picks":[{"event":3},{"event":5}]}""" }
        assertEquals(listOf(3L, 5L), settings.picks.value.map { it.event })
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun aPickTakenOutLeavesTheOtherRowsInPlaceWhileThePlanIsAskedAgain() {
        pickInTheList()
        tag(Tab.Planner.navTag).performClick()
        waitForTag(PlannerTags.TV)
        // The server takes its time with the new plan.
        hold = java.util.concurrent.CountDownLatch(1)
        tag(PlannerTags.remove(7)).performClick()
        compose.waitUntil(5_000) { bodies.lastOrNull() == """{"picks":[{"event":3},{"event":5}]}""" }
        compose.waitForIdle()
        // Before the new plan is in: the rest of the old plan stays (the page keeps its length and place).
        tag(PlannerTags.row(3)).assertExists()
        tag(PlannerTags.row(5)).assertExists()
        tag(PlannerTags.row(7)).assertDoesNotExist()
        hold?.countDown()
        hold = null
        // Another mode is another plan: the old one isn't shown as if it were the new mode's.
        hold = java.util.concurrent.CountDownLatch(1)
        tag(PlannerTags.mode(de.networkxxiii.fernseher.core.data.PlanMode.entries.last())).performClick()
        compose.waitUntil(5_000) { bodies.lastOrNull()?.contains("mode") == true }
        compose.waitForIdle()
        tag(PlannerTags.row(3)).assertDoesNotExist()
        hold?.countDown()
        hold = null
        waitForTag(PlannerTags.row(3))
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun severalPicksAreChosenAndRemovedAtOnce() {
        pickInTheList()
        tag(Tab.Planner.navTag).performClick()
        waitForTag(PlannerTags.TV)
        tag(PlannerTags.SELECT).performClick()
        tag(PlannerTags.SELECT_BAR).assertExists()
        // While choosing, a row is chosen by a tap; no ✕, no programme page.
        tag(PlannerTags.remove(3)).assertDoesNotExist()
        tag(PlannerTags.row(3)).performClick()
        tag(PlannerTags.row(7)).performClick()
        tag(PlannerTags.row(3)).assertIsOn()
        tag(PlannerTags.row(5)).assertIsOff()
        captureScreen("planner-select")
        val asked = bodies.size
        tag(PlannerTags.SELECT_REMOVE).performClick()
        assertEquals(listOf(Pick(5)), settings.picks.value)
        tag(PlannerTags.SELECT_BAR).assertDoesNotExist()
        compose.waitUntil(5_000) { bodies.lastOrNull() == """{"picks":[{"event":5}]}""" }
        // Both went in one change: one plan request, not one per pick.
        Thread.sleep(800)
        compose.waitForIdle()
        assertEquals(asked + 1, bodies.size)
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp", fontScale = 2f)
    fun withLargeTextOnANarrowScreenTheLastRowScrollsAboveTheSelectionBar() {
        pickInTheList()
        tag(Tab.Planner.navTag).performClick()
        waitForTag(PlannerTags.row(7))
        tag(PlannerTags.SCREEN).performScrollToNode(hasTestTag(PlannerTags.SELECT))
        tag(PlannerTags.SELECT).performClick()
        compose.waitForIdle()
        tag(PlannerTags.SCREEN).performTouchInput { swipeUp(startY = bottom - 1f, endY = top, durationMillis = 200) }
        tag(PlannerTags.SCREEN).performTouchInput { swipeUp(startY = bottom - 1f, endY = top, durationMillis = 200) }
        tag(PlannerTags.SCREEN).performTouchInput { swipeUp(startY = bottom - 1f, endY = top, durationMillis = 200) }
        compose.waitForIdle()
        val row = listOf(3L, 5L, 7L).map { tag(PlannerTags.row(it)).fetchSemanticsNode().boundsInRoot }.maxBy { it.bottom }
        val bar = tag(PlannerTags.SELECT_BAR).fetchSemanticsNode().boundsInRoot
        assertTrue("last row ${row.bottom} under the bar ${bar.top}", row.bottom <= bar.top)
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun aLongPressStartsChoosingAndBackEndsIt() {
        pickInTheList()
        tag(Tab.Planner.navTag).performClick()
        waitForTag(PlannerTags.TV)
        tag(PlannerTags.row(5)).performTouchInput { longClick() }
        tag(PlannerTags.row(5)).assertIsOn()
        tag(PlannerTags.SELECT_ALL).performClick()
        tag(PlannerTags.row(3)).assertIsOn()
        tag(PlannerTags.SELECT_ALL).assertDoesNotExist()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        tag(PlannerTags.SELECT_BAR).assertDoesNotExist()
        tag(PlannerTags.remove(5)).assertExists()
        assertEquals(3, settings.picks.value.size)
    }

    private fun captureScreen(name: String) =
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = options)

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun theProgrammePagePicksAndStars() {
        tag(Tab.Guide.navTag).performClick()
        tag(GuideTags.VIEW_LIST).performClick()
        tag(programmeTag(3)).performClick()
        tag(ProgrammeTags.PICK).performClick()
        tag(ProgrammeTags.IMPORTANT).performClick()
        assertEquals(listOf(Pick(3, important = true)), settings.picks.value)
        tag(ProgrammeTags.PICK).assertIsOn()
        tag(ProgrammeTags.TO_PLANNER).performClick()
        waitForTag(PlannerTags.TV)
        assertTrue(bodies.last().contains("""{"event":3,"important":true}"""))
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp")
    fun thePreferenceAndRemovingEverything() {
        pickInTheList()
        tag(Tab.Planner.navTag).performClick()
        waitForTag(PlannerTags.TV)
        tag(PlannerTags.mode(de.networkxxiii.fernseher.core.data.PlanMode.Mediathek)).performClick()
        compose.waitUntil(5_000) { bodies.last().contains(""""mode":"mediathek"""") }
        // The server has the request; the plan (and its buttons) shows once the answer is in.
        waitForTag(PlannerTags.CLEAR)
        tag(PlannerTags.CLEAR).performClick()
        tag(PlannerTags.CLEAR_CONFIRM).performClick()
        waitForTag(PlannerTags.EMPTY)
        assertTrue(settings.picks.value.isEmpty())
    }

    @Test
    @Config(qualifiers = "de")
    fun withoutPicksThePlannerLeadsToTheGuide() {
        tag(Tab.Planner.navTag).performClick()
        waitForTag(PlannerTags.EMPTY)
        tag(PlannerTags.SCREEN).performScrollToNode(hasTestTag(PlannerTags.TO_GUIDE))
        tag(PlannerTags.TO_GUIDE).performClick()
        tag(Tab.Guide.screenTag).assertExists()
    }

    @Test
    @Config(qualifiers = "de")
    fun withoutAConnectionThePlannerSaysSo() {
        server.close()
        settings.setPicks(listOf(Pick(3)))
        tag(Tab.Planner.navTag).performClick()
        waitForTag(PlannerTags.FAILED)
        compose.onNode(hasText("Für den Plan braucht Televisor eine Verbindung.", substring = true)).assertExists()
        compose.onAllNodes(hasTestTag(PlannerTags.TV)).assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun screenshot() {
        settings.setPicks(listOf(Pick(3, important = true), Pick(5), Pick(7)))
        tag(Tab.Planner.navTag).performClick()
        waitForTag(PlannerTags.TV)
        compose.onRoot().captureRoboImage("src/test/screenshots/planner.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun screenshotSmallestWidth() {
        settings.setPicks(listOf(Pick(3, important = true), Pick(5), Pick(7)))
        tag(Tab.Planner.navTag).performClick()
        waitForTag(PlannerTags.TV)
        compose.onRoot().captureRoboImage("src/test/screenshots/planner-320dp.png", roborazziOptions = options)
    }

    private fun hasAnyDescendantText(text: String, substring: Boolean = false) =
        androidx.compose.ui.test.hasAnyDescendant(hasText(text, substring = substring))

    companion object {
        private fun at(hhmm: String) = TestFixtures.at(hhmm).toString()

        /** A plan as the server makes it for the fixture's programmes 3 (the film), 5 and 7. */
        val PLAN = """
            {"assignments":[
             {"event":3,"title":"Ein Fernsehfilm mit einem recht langen Titel über zwei Zeilen","subtitle":"Folge 3: Der Umweg",
              "important":true,"reason":"as_selected",
              "option":{"kind":"live","start":"${at("12:10")}","end":"${at("13:40")}","event":3,"channels":["zdf"],"media":null,"certainty":1.0,"available_from":null},
              "moved_by":[],"busy":false,"backups":[]},
             {"event":5,"title":"Vulkane der Welt","subtitle":"","important":false,"reason":"mediathek_expected",
              "option":{"kind":"mediathek","start":null,"end":null,"event":null,"channels":[],"media":null,"certainty":0.6,"available_from":"${at("13:25")}"},
              "moved_by":[3],"busy":false,
              "backups":[{"kind":"live","start":"${at("13:25")}","end":"${at("14:20")}","event":6,"channels":["arte"],"media":null,"certainty":1.0,"available_from":null}]},
             {"event":7,"title":"Kulturmagazin","subtitle":"","important":false,"reason":"unplanned","option":null,
              "moved_by":[],"busy":false,"backups":[]}
            ],"conflicts":[[3,5]],"optimal":false}
        """.trimIndent()
    }
}
