package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiOffer
import de.networkxxiii.fernseher.core.api.ApiPastDay
import de.networkxxiii.fernseher.core.api.ApiSearch
import de.networkxxiii.fernseher.core.api.ApiSearches
import de.networkxxiii.fernseher.core.api.ApiJson
import de.networkxxiii.fernseher.core.api.FernseherApi
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4

/** Past plans, the "planned before" marks and kept searches (M9), against a small fake of their endpoints. */
@RunWith(AndroidJUnit4::class)
class PlansTest {
    private val server = MockWebServer()
    private val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val settings = Settings()
    private val vault = TokenVault.Memory().apply { save("tok") }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var account: Account
    private lateinit var sync: AccountSync
    private lateinit var before: PlannedBefore
    private lateinit var past: PastPlans
    private lateinit var kept: KeptSearches

    @Volatile private var picks = "3"
    @Volatile private var planEtag = 1
    @Volatile private var full = false
    @Volatile private var newOffer = true
    @Volatile private var searchesVersion = 1
    @Volatile private var down = false
    @Volatile private var noSearches = false
    @Volatile private var hold: java.util.concurrent.CountDownLatch? = null

    private fun searches() = """{"searches":[{"id":4,"query":"Tatort","genres":"","leave_out":"","mode":"suggest","created":"2026-12-12T10:00:00Z","checked":null}],
        "suggestions":[{"id":21,"search":4,"query":"Tatort","state":"suggested","new":$newOffer,"in_plan":false,
          "event":{"id":9,"channel":"das-erste","start":"2026-12-14T19:15:00Z","end":"2026-12-14T20:45:00Z","title":"Tatort","subtitle":"","description":"","genre":"film","flags":[],"min_age":null,"mediathek":false,"group":null}}],
        "added":[],"new":${if (newOffer) 1 else 0},"from_search":{"7":"Tatort"},"max_searches":20,"max_picks":60}"""

    private fun plan() = """{"picks":"$picks","mode":"balanced","etag":"\"p$planEtag\""}"""

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath.removePrefix("/api/v1/")
                calls += "${request.method} $path${request.url.query?.let { "?$it" } ?: ""}"
                if (down) return MockResponse(code = 503, body = """{"error":{"status":503,"message":"away","code":"unavailable"}}""")
                assertEquals("Bearer tok", request.headers["Authorization"])
                return when ("${request.method} $path") {
                    "GET me" -> MockResponse(code = 200, body = """{"lineup":{"spec":null,"etag":"l"},"hidden_genres":{"genres":null,"etag":"g"},"plan":${plan()}}""")
                    "PUT me/plan" -> {
                        picks = ApiJson.parseToJsonElement(request.body!!.utf8()).let { it as kotlinx.serialization.json.JsonObject }["picks"].toString().trim('"')
                        planEtag++
                        MockResponse(code = 200, body = plan())
                    }
                    "GET me/past-plans" -> MockResponse(code = 200, body = """{"enabled":true,"day":"2026-12-12","previous":"2026-12-10","next":null,"days":2,
                        "entries":[{"id":5,"pick":3,"start":"2026-12-12T19:15:00Z","end":"2026-12-12T20:45:00Z","reason":"rerun","event":null}]}""")
                    "PUT me/past-plans/settings" -> MockResponse(code = 200, body = """{"enabled":false}""")
                    "DELETE me/past-plans/entries/5" -> MockResponse(code = 204)
                    "GET me/planned-before" -> hold?.await(5, java.util.concurrent.TimeUnit.SECONDS).let { MockResponse(code = 200, body = """{"events":{"9":"2026-11-30T19:15:00Z"}}""") }
                    "GET me/searches" -> if (noSearches) MockResponse(code = 200, body = """{"searches":[]}""") else {
                        val etag = "\"s$searchesVersion\""
                        if (request.headers["If-None-Match"] == etag) MockResponse(code = 304)
                        else MockResponse.Builder().code(200).addHeader("ETag", etag).body(searches()).build()
                    }
                    "POST me/searches" -> MockResponse(code = 201, body = """{"search":{"id":5,"query":"Polizeiruf","mode":"add"},"existing":false,"added":1,"offered":0,"full":0}""").also {
                        picks = "$picks.11"; planEtag++
                    }
                    "POST me/searches/seen" -> MockResponse(code = 200, body = """{"marked":1}""")
                    "POST me/searches/suggestions/21/take" ->
                        if (full) MockResponse(code = 409, body = """{"error":{"status":409,"message":"The planner is full (60 picks). Remove a pick first.","code":"planner_full"}}""")
                        else {
                            picks = "$picks.9"; planEtag++
                            MockResponse(code = 200, body = plan())
                        }
                    else -> MockResponse(code = 404)
                }
            }
        }
        server.start()
        val api = FernseherApi(OkHttpClient(), server.url("/api/v1/"))
        val clock = Clock.fixed(Instant.parse("2026-12-13T12:00:00Z"), ZoneOffset.UTC)
        account = Account(api, settings, vault, null, clock)
        sync = AccountSync(api, settings, account, null)
        account.agreed = sync::remember
        before = PlannedBefore(api, account, clock, { scope }, gather = Duration.ofMillis(50))
        past = PastPlans(api, account) { before.forget() }
        kept = KeptSearches(api, account, sync, null)
        account.forgotten = {
            sync.forget()
            kept.forget()
            before.forget()
        }
        runBlocking { sync.pull() }
        calls.clear()
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    @Test
    fun pastPlansShowADayAndTheirSwitchForgetsTheMarks(): Unit = runBlocking {
        val day = withTimeout(5_000) { past.day(null).filterIsInstance<Shelf.Ready<ApiPastDay>>().first().value }
        assertEquals(LocalDate.parse("2026-12-12"), day.day)
        assertEquals(LocalDate.parse("2026-12-10"), day.previous)
        assertEquals("rerun", day.entries.single().reason)
        assertNull("its channel is no longer listed", day.entries.single().event)
        assertEquals("GET me/past-plans", calls.last())

        before.want(listOf(9L))
        withTimeout(5_000) { while (before.marks.value.isEmpty()) delay(20) }
        assertTrue(past.remove(5) is Done.Ok)
        assertTrue("asked again when next shown", before.marks.value.isEmpty())
        assertTrue(past.setEnabled(false) is Done.Ok)
        assertTrue(calls.contains("PUT me/past-plans/settings"))
    }

    @Test
    fun marksAreAskedTogetherAndOnlyOnce(): Unit = runBlocking {
        before.want(listOf(9L, 10L))
        before.want(listOf(11L))
        withTimeout(5_000) { while (before.marks.value.isEmpty()) delay(20) }
        assertEquals(mapOf(9L to Instant.parse("2026-11-30T19:15:00Z")), before.marks.value)
        assertEquals(listOf("GET me/planned-before?events=9,10,11"), calls.toList())
        before.want(listOf(9L, 10L))
        delay(200)
        assertEquals("known and recent: not asked again", 1, calls.size)
    }

    @Test
    fun signedOutNoMarksAreAsked(): Unit = runBlocking {
        account.forget()
        calls.clear()
        before.want(listOf(9L))
        delay(200)
        assertTrue(calls.isEmpty())
        assertTrue(before.marks.value.isEmpty())
    }

    @Test
    fun aMarkThatCouldNotBeAskedIsAskedAgain(): Unit = runBlocking {
        down = true
        before.want(listOf(9L))
        withTimeout(5_000) { while (calls.isEmpty()) delay(20) }
        delay(100)
        down = false
        before.want(listOf(9L))
        withTimeout(5_000) { while (before.marks.value.isEmpty()) delay(20) }
        assertEquals(2, calls.size)
    }

    @Test
    fun anAnswerToMarksAskedBeforePastPlansChangedIsDropped(): Unit = runBlocking {
        val latch = java.util.concurrent.CountDownLatch(1)
        hold = latch
        before.want(listOf(9L))
        withTimeout(5_000) { while (calls.isEmpty()) delay(20) }
        // Past plans switched off while the request is out.
        before.forget()
        latch.countDown()
        delay(300)
        assertTrue(before.marks.value.isEmpty())
        hold = null
        before.want(listOf(9L))
        withTimeout(5_000) { while (before.marks.value.isEmpty()) delay(20) }
        assertEquals("asked again", 2, calls.size)
    }

    @Test
    fun withoutKeptSearchesTheyAreStillReadNowAndThen(): Unit = runBlocking {
        noSearches = true
        val following = launch(Dispatchers.Default) { kept.follow(Duration.ofMillis(5)) }
        // A search kept on the website shows, though less often than with searches.
        withTimeout(5_000) { while (calls.count { it == "GET me/searches" } < 2) delay(5) }
        following.cancel()
        assertFalse(kept.has.value)
    }

    @Test
    fun takingASuggestionBringsItIntoTheDevicesPicks(): Unit = runBlocking {
        assertTrue(kept.take(21) is Done.Ok)
        assertEquals(listOf(Pick(3), Pick(9)), settings.picks.value)
        assertFalse(sync.dirty())
        full = true
        val no = kept.take(21) as Done.No
        assertEquals("planner_full", no.code)
    }

    @Test
    fun keepingASearchThatAddedPicksBringsThemIn(): Unit = runBlocking {
        val made = kept.keep("Polizeiruf", emptySet(), setOf("sports")) as Done.Ok
        assertEquals(1, made.value.added)
        assertTrue(calls.contains("GET me"))
        assertEquals("\"11\" is 37 in the selection code", listOf(Pick(3), Pick(37)), settings.picks.value)
        assertTrue(kept.has.value)
    }

    @Test
    fun checkingAsksOnlyWhetherSomethingChanged(): Unit = runBlocking {
        val first = kept.check()
        assertNotNull(first)
        assertTrue(kept.has.value)
        val again = kept.check()
        assertEquals(first, again)
        assertEquals(listOf("GET me/searches", "GET me/searches"), calls.toList())
        assertEquals("Tatort", again!!.fromSearch["7"])
    }

    @Test
    fun eachNewFindIsToldOnce(): Unit = runBlocking {
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("plans-test", Context.MODE_PRIVATE)
        val told = KeptSearches(FernseherApi(OkHttpClient(), server.url("/api/v1/")), account, sync, prefs)
        val found = told.check()!!
        assertEquals(listOf(21L), told.untold(found).map(ApiOffer::id))
        assertTrue("told already", told.untold(found).isEmpty())
        // Seen on the website: no longer new, nothing to tell; and once gone, forgotten.
        assertTrue(told.untold(found.copy(suggestions = emptyList())).isEmpty())
        assertEquals(listOf(21L), told.untold(found).map(ApiOffer::id))
        told.forget()
        assertFalse(told.has.value)
    }

    @Test
    fun seenClearsTheNewCountAtOnce(): Unit = runBlocking {
        assertEquals(1, kept.check()!!.new)
        assertTrue(kept.seen() is Done.Ok)
        assertEquals(0, kept.latest.value!!.new)
        assertTrue(kept.latest.value!!.suggestions.none { it.new })
    }

    @Test
    fun aSearchIsKeptAlreadyWhenItsWordsAndGenresAreTheSame() {
        val s = listOf(ApiSearch(1, "Tatort Münster", genres = "film", leaveOut = "sports"))
        assertNotNull(KeptSearches.same(s, "tatort  MÜNSTER!", setOf("film"), setOf("sports")))
        assertNull(KeptSearches.same(s, "Tatort", setOf("film"), setOf("sports")))
        assertNull(KeptSearches.same(s, "Tatort Münster", emptySet(), setOf("sports")))
        assertTrue(KeptSearches.keepable("abc"))
        assertFalse(KeptSearches.keepable("a b"))
        assertFalse(KeptSearches.keepable("!!"))
    }

    @Test
    fun theSearchesAreReadInTheDevicesFormat() {
        val s = ApiJson.decodeFromString(ApiSearches.serializer(), searches())
        assertEquals(ApiOffer.SUGGESTED, s.suggestions.single().state)
        assertEquals(ApiSearch.SUGGEST, s.searches.single().mode)
        assertNull(s.searches.single().checked)
    }
}
