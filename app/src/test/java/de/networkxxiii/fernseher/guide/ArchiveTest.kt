package de.networkxxiii.fernseher.guide

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.TestDataRule
import de.networkxxiii.fernseher.TestFixtures
import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.CacheDao
import de.networkxxiii.fernseher.search.SearchTags
import de.networkxxiii.fernseher.shell.Tab
import java.time.LocalDate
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

/** Days before the synced ones and the archive search, against a fake API. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArchiveTest {
    private val server = MockWebServer()
    private val fake = FakeArchive()

    /** The synced days start on 8 December; the archive goes back to the 3rd. */
    private val seed: suspend CacheDao.() -> Unit = {
        TestFixtures.WITH_PROGRAMME(this)
        val sync = sync()!!
        putSync(sync.copy(archiveFirst = LocalDate.parse("2026-12-03").toEpochDay()))
    }

    private val data = TestDataRule(seed) {
        server.dispatcher = fake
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

    @Test
    @Config(qualifiers = "de")
    fun anArchiveDayIsFetchedInTheGuideAndTheArrowsStopAtTheArchivesStart() {
        tag(Tab.Guide.navTag).performClick()
        repeat(2) { tag(GuideTags.DAY_BEFORE).performClick() } // the 8th is synced, the 7th is not
        waitForTag(programmeTag(FakeArchive.id(7)))
        tag(GuideTags.DAY).assertIsDisplayed()
        // Each day waited for: a day passed over quickly is (rightly) not fetched at all.
        for (d in 6 downTo 3) {
            tag(GuideTags.DAY_BEFORE).performClick()
            waitForTag(programmeTag(FakeArchive.id(d)))
        }
        tag(GuideTags.DAY_BEFORE).assertIsNotEnabled()
        assertEquals("one request a day", (3..7).map { "/api/v1/days/2026-12-%02d".format(it) }.reversed(), fake.days.toList())
    }

    @Test
    @Config(qualifiers = "de")
    fun aFailedArchiveDaySaysSoAndCanBeTriedAgain() {
        fake.failing = true
        tag(Tab.Guide.navTag).performClick()
        tag(GuideTags.DAY_BEFORE).performClick()
        tag(GuideTags.DAY_BEFORE).performClick()
        waitForTag(ArchiveTags.FAILED)
        fake.failing = false
        tag(ArchiveTags.RETRY).performClick()
        waitForTag(programmeTag(FakeArchive.id(7)))
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp") // tall: the lists compose only what is on screen
    fun theChannelPageGoesBackIntoTheArchive() {
        tag(Tab.Guide.navTag).performClick()
        tag(GuideTags.channel("das-erste")).performClick()
        tag(ChannelTags.DAY_BEFORE).performClick()
        tag(ChannelTags.DAY_BEFORE).performClick()
        waitForTag(programmeTag(FakeArchive.id(7)))
    }

    @Test
    @Config(qualifiers = "de-w411dp-h1600dp") // tall: the lists compose only what is on screen
    fun theArchiveSearchAsksTheServerAndFiltersOnTheDevice() {
        tag(Tab.Search.navTag).performClick()
        tag(SearchTags.MODE_PAST).performClick()
        waitForTag(SearchTags.ARCHIVE_NOTE)
        tag(SearchTags.FILTER.text).performTextInput("tatort")
        val count = hasTestTag(SearchTags.COUNT) and hasText("2 Sendungen", substring = true)
        compose.waitUntil(5_000) { compose.onAllNodes(count).fetchSemanticsNodes().isNotEmpty() }
        // "arte-hd" is not in the line-up; the website leaves it out too.
        assertTrue(fake.searches.any { it.contains("q=tatort") && it.contains("when=past") })
        tag(programmeTag(901)).assertExists()
        // Leaving out a genre is applied on the device.
        tag(SearchTags.FILTER.leaveOut).performClick()
        tag(SearchTags.FILTER.leaveOut("film")).performClick()
        val one = hasTestTag(SearchTags.COUNT) and hasText("1 Sendung", substring = true)
        compose.waitUntil(5_000) { compose.onAllNodes(one).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xhdpi")
    fun screenshotArchiveSearch() {
        tag(Tab.Search.navTag).performClick()
        tag(SearchTags.MODE_PAST).performClick()
        tag(SearchTags.FILTER.text).performTextInput("tatort")
        val count = hasTestTag(SearchTags.COUNT) and hasText("2 Sendungen", substring = true)
        compose.waitUntil(5_000) { compose.onAllNodes(count).fetchSemanticsNodes().isNotEmpty() }
        compose.onRoot().captureRoboImage("src/test/screenshots/search-archive.png", roborazziOptions = options)
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp-xhdpi")
    fun screenshotArchiveDayFailedSmallestWidth() {
        server.close()
        tag(Tab.Guide.navTag).performClick()
        tag(GuideTags.DAY_BEFORE).performClick()
        tag(GuideTags.DAY_BEFORE).performClick()
        waitForTag(ArchiveTags.FAILED)
        compose.onRoot().captureRoboImage("src/test/screenshots/guide-archive-offline-320dp.png", roborazziOptions = options)
    }

    /** Archive days with one programme each on Das Erste at 12:00 (the grid opens near 13:00); a search with three hits, newest first. */
    private class FakeArchive : Dispatcher() {
        val days: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val searches: MutableList<String> = Collections.synchronizedList(mutableListOf())

        @Volatile var failing = false

        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.url.encodedPath
            if (failing) return MockResponse.Builder().code(500).body("""{"error":{"status":500,"message":"Oops."}}""").build()
            val body = when {
                path.startsWith("/api/v1/days/") -> {
                    days += path
                    day(LocalDate.parse(path.removePrefix("/api/v1/days/")))
                }
                path == "/api/v1/search" -> {
                    searches += request.url.toString()
                    val d = LocalDate.parse("2026-12-06")
                    """{"events":[${event(901, "das-erste", d, 20, "Tatort", "film")},""" +
                        """${event(902, "arte-hd", d, 18, "Tatort-Doku", "docu")},""" +
                        """${event(903, "zdf", d.minusDays(1), 22, "Tatort-Gespräch", null)}],"more":false}"""
                }
                else -> return MockResponse.Builder().code(404).body("""{"error":{"status":404,"message":"Not found."}}""").build()
            }
            return MockResponse.Builder().code(200).body(body).build()
        }

        private fun day(d: LocalDate) =
            """{"date":"$d","start":"${BroadcastDay.start(d)}","end":"${BroadcastDay.end(d)}",""" +
                """"events":[${event(id(d.dayOfMonth), "das-erste", d, 12, "Archivfilm ${d.dayOfMonth}", "film")}]}"""

        private fun event(id: Long, channel: String, d: LocalDate, hour: Long, title: String, genre: String?): String {
            val start = BroadcastDay.start(d).plusSeconds((hour - 5) * 3600)
            val g = genre?.let { "\"$it\"" } ?: "null"
            return """{"id":$id,"channel":"$channel","start":"$start","end":"${start.plusSeconds(5400)}","title":"$title",""" +
                """"subtitle":"","description":"","genre":$g,"flags":[],"min_age":null,"mediathek":false,"group":null}"""
        }

        companion object {
            fun id(dayOfMonth: Int) = 800L + dayOfMonth
        }
    }
}
