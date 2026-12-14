package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.FernseherApi
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import java.time.Duration
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Keeping the settings in step with the account (M4.3), against a small fake of the account endpoints. */
class AccountSyncTest {
    /** The account on the "server": its values, as the website stores them, and etags that change with each write. */
    private class Remote {
        var lineup: String? = null
        var genres: String? = null
        var picks = ""
        var mode: String? = null
        var version = 0
        var lineupEtag = "\"l0\""
        var genresEtag = "\"g0\""
        var planEtag = "\"p0\""
        var down = false
        var whileAnswering: () -> Unit = {}
        var refuseToken = false
        /** The account's grant for downloads; null: a server from before the field. */
        var downloads: Boolean? = null

        fun next(prefix: String) = "\"$prefix${++version}\""
        fun lineupJson() = buildJsonObject { put("spec", lineup?.let(::JsonPrimitive) ?: JsonNull); put("etag", lineupEtag) }
        fun genresJson() = buildJsonObject { put("genres", genres?.let(::JsonPrimitive) ?: JsonNull); put("etag", genresEtag) }
        fun planJson() = buildJsonObject { put("picks", picks); put("mode", mode?.let(::JsonPrimitive) ?: JsonNull); put("etag", planEtag) }

        /** Someone changed it on the website. */
        fun websiteSetsGenres(value: String) { genres = value; genresEtag = next("g") }
        fun websiteSetsPicks(value: String) { picks = value; planEtag = next("p") }
    }

    private val remote = Remote()
    private val server = MockWebServer()
    private val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
    @Volatile private var notModified = 0
    private val settings = Settings()
    private val vault = TokenVault.Memory().apply { save("tok") }
    private lateinit var account: Account
    private lateinit var sync: AccountSync

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = synchronized(remote) { answer(request) }
        }
        server.start()
        val api = FernseherApi(OkHttpClient(), server.url("/api/v1/"))
        account = Account(api, settings, vault, null, Clock.fixed(Instant.parse("2026-12-09T20:00:00Z"), ZoneOffset.UTC))
        sync = AccountSync(api, settings, account, null)
        account.agreed = sync::remember
        account.forgotten = sync::forget
    }

    @After
    fun tearDown() = server.close()

    private fun json(code: Int, body: JsonObject) = MockResponse.Builder().code(code).body(body.toString()).build()

    private fun error(code: Int, name: String, current: JsonObject? = null) = json(
        code,
        buildJsonObject {
            put("error", buildJsonObject { put("status", code); put("message", name); put("code", name) })
            current?.let { put("current", it) }
        },
    )

    private fun answer(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath.removePrefix("/api/v1/")
        val ifMatch = request.headers["If-Match"]
        calls += "${request.method} $path${ifMatch?.let { " $it" }.orEmpty()}"
        remote.whileAnswering()
        if (remote.down) return error(503, "unavailable")
        if (remote.refuseToken || request.headers["Authorization"] != "Bearer tok") return error(401, "token")
        val body = request.body?.utf8()?.let { Json.parseToJsonElement(it).jsonObject }
        return when ("${request.method} $path") {
            "GET me" -> {
                // Made from the content, as the server does: the same settings again have the same etag again.
                val etag = "\"me-${listOf(remote.lineup, remote.genres, remote.picks, remote.mode, remote.downloads).hashCode()}\""
                if (request.headers["If-None-Match"] == etag) {
                    notModified++
                    MockResponse.Builder().code(304).addHeader("ETag", etag).build()
                } else {
                    json(200, buildJsonObject {
                        put("user", buildJsonObject { put("name", "Ada"); put("email", "a@example.org") })
                        put("lineup", remote.lineupJson()); put("hidden_genres", remote.genresJson()); put("plan", remote.planJson())
                        remote.downloads?.let { put("downloads", it) }
                    }).newBuilder().addHeader("ETag", etag).build()
                }
            }
            "PUT me/lineup" ->
                if (ifMatch != remote.lineupEtag) error(412, "stale", remote.lineupJson())
                else {
                    remote.lineup = body!!["spec"]!!.jsonPrimitive.content.ifEmpty { null }; remote.lineupEtag = remote.next("l")
                    json(200, remote.lineupJson())
                }
            "PUT me/hidden-genres" ->
                if (ifMatch != remote.genresEtag) error(412, "stale", remote.genresJson())
                else {
                    val g = body!!["genres"]!!.jsonPrimitive.content
                    if (g.split(',').any { it.isNotEmpty() && it !in listOf("film", "sports", "news", "docu", "children", "culture", "music") }) return error(400, "invalid")
                    remote.genres = g.ifEmpty { null }; remote.genresEtag = remote.next("g")
                    json(200, remote.genresJson())
                }
            "PUT me/plan" ->
                if (ifMatch != remote.planEtag) error(412, "stale", remote.planJson())
                else {
                    remote.picks = body!!["picks"]!!.jsonPrimitive.content; remote.mode = body["mode"]!!.jsonPrimitive.content; remote.planEtag = remote.next("p")
                    json(200, remote.planJson())
                }
            else -> if (request.method == "DELETE" && path.startsWith("me/plan/picks/")) {
                // One pick out, without If-Match (M9, the widget).
                val id = path.substringAfterLast('/').toLong()
                val before = Selection.decode(remote.picks)
                val removed = before.any { it.event == id }
                if (removed) {
                    remote.picks = Selection.encode(before.filterNot { it.event == id }); remote.planEtag = remote.next("p")
                }
                json(200, buildJsonObject { put("removed", removed); put("plan", remote.planJson()) })
            } else {
                MockResponse.Builder().code(404).build()
            }
        }
    }

    private fun puts() = calls.filter { it.startsWith("PUT") }

    /** Starts from an agreement: the device has just taken the account's settings. */
    private suspend fun agreed(lineup: String? = null, genres: String? = null, picks: String = "", mode: String? = "balanced") {
        remote.lineup = lineup; remote.genres = genres; remote.picks = picks; remote.mode = mode
        sync.pull()
        calls.clear()
    }

    @Test
    fun followingTheAccountTakesAWebsiteChangeWithoutARefresh() = runBlocking {
        agreed()
        val following = launch(Dispatchers.Default) { sync.follow(Duration.ofMillis(50)) }
        synchronized(remote) { remote.websiteSetsPicks("3") }
        withTimeout(5_000) { while (settings.picks.value != listOf(Pick(3))) delay(20) }
        following.cancel()
        assertTrue(calls.all { it == "GET me" })
    }

    @Test
    fun signedOutFollowingAsksNothing() = runBlocking {
        account.forget()
        calls.clear()
        val following = launch(Dispatchers.Default) { sync.follow(Duration.ofMillis(20)) }
        delay(300)
        following.cancel()
        assertTrue(calls.isEmpty())
    }

    @Test
    fun takesWhatChangedOnTheWebsite() = runTest {
        agreed()
        remote.lineup = "zdf.das-erste"; remote.lineupEtag = remote.next("l")
        remote.websiteSetsGenres("news,film")
        remote.websiteSetsPicks("3!.a")
        remote.mode = "live"
        sync.pull()
        assertEquals("zdf.das-erste", settings.lineupSpec.value)
        assertEquals(setOf("news", "film"), settings.hiddenGenres.value)
        assertEquals(listOf(Pick(3, important = true), Pick(10)), settings.picks.value)
        assertEquals(PlanMode.Live, settings.planMode.value)
        // Another order than the device's own is not a change of its own: nothing is written back.
        assertEquals(listOf("GET me"), calls.toList())
        assertFalse(sync.dirty())
    }

    @Test
    fun aChangeHereIsWrittenWithTheAgreedEtag() = runTest {
        agreed(picks = "3")
        val etag = remote.planEtag
        settings.setPicks(listOf(Pick(3), Pick(7, important = true)))
        assertTrue(sync.dirty())
        sync.push()
        assertEquals(listOf("PUT me/plan $etag"), puts())
        assertEquals("3.7!", remote.picks)
        assertFalse(sync.dirty())
        // Nothing more to write.
        sync.push()
        assertEquals(1, puts().size)
    }

    @Test
    fun picksChangedOnBothSidesAreMerged() = runTest {
        agreed(picks = "3.5")
        // Here: 3 removed, 7 added. There: 9 added, 5 starred.
        settings.setPicks(listOf(Pick(5), Pick(7)))
        remote.websiteSetsPicks("3.5!.9")
        sync.pull()
        assertEquals(listOf(Pick(5, important = true), Pick(9), Pick(7)), settings.picks.value)
        assertEquals("5!.9.7", remote.picks)
        assertFalse(sync.dirty())
    }

    @Test
    fun aStaleWriteTakesTheCurrentValueAndTriesAgain() = runTest {
        agreed(picks = "3", genres = "news")
        settings.setPicks(listOf(Pick(3), Pick(7)))
        settings.setHiddenGenres(setOf("sports"))
        // Meanwhile on the website, unseen by the device:
        remote.websiteSetsPicks("3.9")
        remote.websiteSetsGenres("film")
        sync.push()
        // The picks from both sides; the hidden genres are the device's (the newer change).
        assertEquals("3.9.7", remote.picks)
        assertEquals(listOf(Pick(3), Pick(9), Pick(7)), settings.picks.value)
        assertEquals("sports", remote.genres)
        assertEquals(setOf("sports"), settings.hiddenGenres.value)
        assertEquals(4, puts().size)
        assertFalse(sync.dirty())
    }

    @Test
    fun aPickTheAccountDroppedStaysGoneAfterAStaleWrite() = runTest {
        agreed(picks = "3.5")
        // Here: 7 added, and 3 starred. Meanwhile the server took 3 out (its airing is over).
        settings.setPicks(listOf(Pick(3, important = true), Pick(5), Pick(7)))
        remote.websiteSetsPicks("5")
        sync.push()
        assertEquals("5.7", remote.picks)
        assertEquals(listOf(Pick(5), Pick(7)), settings.picks.value)
        assertEquals(2, puts().size)
        assertFalse(sync.dirty())
    }

    @Test
    fun anUnchangedAccountIsA304AndAChangeHereIsStillWritten() = runTest {
        agreed(picks = "3", genres = "news")
        sync.pull()
        assertEquals(1, notModified)
        assertEquals(listOf(Pick(3)), settings.picks.value)
        assertEquals(setOf("news"), settings.hiddenGenres.value)
        // Changed here while nothing changed there: the read is a 304, the change goes out.
        settings.setPicks(listOf(Pick(3), Pick(7)))
        sync.pull()
        assertEquals(2, notModified)
        assertEquals("3.7", remote.picks)
        assertFalse(sync.dirty())
    }

    @Test
    fun aChangeTakenBackOnTheWebsiteIsSeenAlthoughTheOldEtagIsBack() = runTest {
        agreed(picks = "3")
        settings.setPicks(listOf(Pick(3), Pick(7)))
        sync.push()
        assertEquals("3.7", remote.picks)
        // The account is as it was at the last read, etag included, but not as last agreed.
        remote.websiteSetsPicks("3")
        sync.pull()
        assertEquals(listOf(Pick(3)), settings.picks.value)
        assertEquals(0, notModified)
    }

    @Test
    fun aValueTheServerRefusesIsTakenBack() = runTest {
        agreed(genres = "news")
        settings.setHiddenGenres(setOf("news", "nonsense"))
        sync.push()
        assertEquals("news", remote.genres)
        assertEquals(setOf("news"), settings.hiddenGenres.value)
        assertFalse(sync.dirty())
    }

    @Test
    fun whileTheServerIsAwayTheChangeWaits() = runTest {
        agreed()
        settings.setLineup("zdf")
        remote.down = true
        sync.push()
        assertTrue(sync.dirty())
        remote.down = false
        sync.pull()
        assertEquals("zdf", remote.lineup)
        assertEquals("zdf", settings.lineupSpec.value)
        assertFalse(sync.dirty())
    }

    @Test
    fun aRefusedTokenSignsOutAndKeepsTheSettings() = runTest {
        agreed(picks = "3")
        remote.refuseToken = true
        sync.pull()
        assertEquals(AccountState.SignedOut, account.state.value)
        assertEquals(listOf(Pick(3)), settings.picks.value)
        assertEquals(SyncBase(), sync.base)
        // Signed out, nothing more is sent.
        calls.clear()
        settings.setPicks(emptyList())
        sync.push()
        assertTrue(calls.isEmpty())
    }

    @Test
    fun anAnswerForASessionThatEndedIsDropped() = runTest {
        agreed(picks = "3")
        remote.websiteSetsPicks("3.8")
        // Signed out while the read is on its way.
        remote.whileAnswering = { account.forget() }
        sync.pull()
        assertEquals(listOf(Pick(3)), settings.picks.value)
        assertEquals(SyncBase(), sync.base)
    }

    @Test
    fun writesAMomentAfterAChange() = runBlocking {
        agreed()
        val scope = CoroutineScope(SupervisorJob())
        try {
            sync.watch(scope)
            settings.setPicks(listOf(Pick(4)))
            settings.setPicks(listOf(Pick(4), Pick(6)))
            val until = System.currentTimeMillis() + 10_000
            while (remote.picks != "4.6" && System.currentTimeMillis() < until) Thread.sleep(50)
            assertEquals("4.6", remote.picks)
            // The two changes in a row went out as one write.
            assertEquals(1, puts().size)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun theAccountsGrantForDownloadsComesWithItsSettings() = runTest {
        // A server from before the grant says nothing: no downloads.
        agreed()
        assertFalse(sync.downloads.value)
        remote.downloads = true
        sync.pull()
        assertTrue(sync.downloads.value)
        // Taken away on the station's side.
        remote.downloads = false
        sync.pull()
        assertFalse(sync.downloads.value)
    }

    @Test
    fun aDownloadRefusedForWantOfTheGrantHidesThemAndTheAccountIsReadInFull() = runTest {
        remote.downloads = true
        agreed()
        sync.pull()
        assertEquals(1, notModified)
        sync.downloadsRefused()
        assertFalse(sync.downloads.value)
        // The account is read again without its etag: its own answer counts, whatever it was before.
        sync.pull()
        assertEquals(1, notModified)
        assertTrue(sync.downloads.value)
    }

    @Test
    fun signingOutForgetsTheGrant() = runTest {
        remote.downloads = true
        agreed()
        assertTrue(sync.downloads.value)
        account.forget()
        assertFalse(sync.downloads.value)
    }

    @Test
    fun mergeKeepsBothSidesChanges() {
        val base = listOf(Pick(1), Pick(2), Pick(3, important = true))
        val local = listOf(Pick(2, important = true), Pick(3), Pick(4))
        val remote = listOf(Pick(1), Pick(3, important = true), Pick(5), Pick(2))
        // 1 removed here; 2 starred and 3 unstarred here; 4 added here; 5 added there.
        assertEquals(listOf(Pick(3), Pick(5), Pick(2, important = true), Pick(4)), AccountSync.merge(base, local, remote))
    }

    @Test
    fun aPickRemovedFromTheWidgetGoesWithoutOverwritingTheWebsite() = runTest {
        agreed(picks = "3.7")
        // Meanwhile a kept search added a pick on the server.
        remote.websiteSetsPicks("3.7.9")
        settings.setPicks(listOf(Pick(3)))
        assertTrue(sync.removePick(7))
        assertEquals(listOf("DELETE me/plan/picks/7"), calls.toList())
        assertEquals("3.9", remote.picks)
        assertEquals(listOf(Pick(3), Pick(9)), settings.picks.value)
        assertFalse(sync.dirty())
    }

    @Test
    fun aPickRemovedFromTheWidgetWaitsForTheNetwork() = runTest {
        agreed(picks = "3.7")
        settings.setPicks(listOf(Pick(3)))
        remote.down = true
        assertFalse("worth trying again", sync.removePick(7))
        remote.down = false
        assertTrue(sync.removePick(7))
        assertEquals("3", remote.picks)
        // Gone already: no error, nothing more to do.
        assertTrue(sync.removePick(7))
    }

    @Test
    fun aPickRemovedFromTheWidgetAndPickedAgainBeforeTheNetworkStays() = runTest {
        agreed(picks = "3.7")
        settings.setPicks(listOf(Pick(3)))
        // Offline the ✕ waits; meanwhile 7 is picked again in the app.
        settings.setPicks(listOf(Pick(3), Pick(7)))
        assertTrue(sync.removePick(7))
        assertTrue(calls.toString(), calls.none { it.startsWith("DELETE") })
        assertEquals("3.7", remote.picks)
        assertEquals(listOf(Pick(3), Pick(7)), settings.picks.value)
    }

    @Test
    fun aPlanTheServerChangedComesInWithTheDevicesOwnChanges() = runTest {
        agreed(picks = "3")
        // A suggestion taken: the server answers with its plan.
        remote.websiteSetsPicks("3.9")
        settings.setPicks(listOf(Pick(3), Pick(5)))
        sync.took(de.networkxxiii.fernseher.core.api.ApiMePlan("3.9", "balanced", remote.planEtag), account.generation)
        assertEquals(listOf(Pick(3), Pick(9), Pick(5)), settings.picks.value)
        assertEquals("3.9.5", remote.picks)
        assertFalse(sync.dirty())
        // An answer for another sign-in is no news for this one.
        calls.clear()
        sync.took(de.networkxxiii.fernseher.core.api.ApiMePlan("1", "balanced", "\"x\""), account.generation - 1)
        assertEquals(listOf(Pick(3), Pick(9), Pick(5)), settings.picks.value)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun picksAddedHereThatNoLongerFitAreReportedNotLost() = runTest {
        val base = (100L until 159L).map { Pick(it) }
        agreed(picks = Selection.encode(base))
        // The server fills the planner to 60 (a kept search) while the device adds one of its own.
        remote.websiteSetsPicks(Selection.encode(base + Pick(500)))
        settings.setPicks(base + Pick(600))
        sync.pull()
        assertEquals(base + Pick(500), settings.picks.value)
        assertEquals(listOf(600L), sync.dropped.value)
        sync.droppedSeen()
        assertTrue(sync.dropped.value.isEmpty())
    }

    @Test
    fun mergeCountsWhatDidNotFit() {
        val remote = (1L..60L).map { Pick(it) }
        val (merged, dropped) = AccountSync.mergeCounting(remote.take(59), remote.take(59) + Pick(99), remote)
        assertEquals(remote, merged)
        assertEquals(listOf(99L), dropped)
    }
}
