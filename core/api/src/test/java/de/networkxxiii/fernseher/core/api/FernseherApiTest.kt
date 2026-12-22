package de.networkxxiii.fernseher.core.api

import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class FernseherApiTest {
    private val server = MockWebServer()
    private lateinit var api: FernseherApi

    @Before
    fun start() {
        server.start()
        api = FernseherApi(OkHttpClient(), server.url("/api/v1/"), userAgent = "Televisor-Android/test", retryAfter = java.time.Duration.ZERO)
    }

    @After
    fun stop() = server.close()

    private fun fixture(name: String) =
        checkNotNull(javaClass.getResource("/fixtures/$name")) { name }.readText()

    private fun ok(body: String, etag: String? = null) = server.enqueue(
        MockResponse.Builder().code(200).body(body).apply { if (etag != null) addHeader("ETag", etag) }.build(),
    )

    @Test
    fun readsTheIndex() = runTest {
        ok(fixture("info.json"), "\"i1\"")
        val info = api.info() as Fetched.Fresh
        assertEquals("\"i1\"", info.etag)
        assertEquals(1, info.body.api)
        assertEquals(30, info.body.days.size)
        assertEquals(LocalDate.parse("2026-12-03"), info.body.archiveFirst)
        assertEquals(Instant.parse("2026-12-09T13:05:30Z"), info.body.epgUpdated)
        val request = server.takeRequest()
        assertEquals("/api/v1/", request.url.encodedPath)
        assertEquals("Televisor-Android/test", request.headers["User-Agent"])
        assertNull("no ETag sent the first time", request.headers["If-None-Match"])
        assertNull("nothing personal: no cookie", request.headers["Cookie"])
    }

    @Test
    fun aDroppedProxyConnectionIsAskedOnceMore() = runTest {
        // Apache answers 502 with its HTML standby page when its connection to Televisor dropped.
        server.enqueue(MockResponse.Builder().code(502).body("<html>standby</html>").build())
        ok(fixture("channels.json"))
        assertEquals(20, (api.channels() as Fetched.Fresh).body.channels.size)
        assertEquals(2, server.requestCount)
        // Twice in a row: an error, as before.
        repeat(2) { server.enqueue(MockResponse.Builder().code(503).body("<html>standby</html>").build()) }
        try {
            api.channels()
            fail("503 twice is an error")
        } catch (e: ApiException) {
            assertEquals(503, e.status)
        }
        assertEquals(4, server.requestCount)
    }

    private fun offAir(note: String? = "Back around 18:00") = server.enqueue(
        MockResponse.Builder().code(503)
            .addHeader("Retry-After", "600")
            .addHeader(FernseherApi.OFF_AIR_HEADER, "off")
            .body(
                """{"error":{"status":503,"code":"off_air","message":"Televisor ist gerade aus."},""" +
                    """"off_air":{"mode":"off","since":"2026-12-22T14:05:00Z","note":${note?.let { "\"$it\"" } ?: "null"}}}""",
            )
            .build(),
    )

    @Test
    fun switchedOffIsRefusedWithItsNoteAndNotAskedAgain() = runTest {
        val seen = mutableListOf<AirSignal>()
        api.onAir = { seen += it }
        offAir()
        try {
            api.channels()
            fail("off is a refusal")
        } catch (e: OffAirException) {
            assertEquals(503, e.status)
            assertEquals(OFF_AIR, e.code)
            assertEquals("Televisor ist gerade aus.", e.text)
            assertEquals(Instant.parse("2026-12-22T14:05:00Z"), e.since)
            assertEquals("Back around 18:00", e.note)
        }
        // Televisor's own 503 is its answer: not asked again as a dropped proxy connection would be.
        assertEquals(1, server.requestCount)
        assertEquals(1, seen.size)
        assertTrue(seen.single() is AirSignal.Refused)
        // Writes too, and a note left empty is none.
        offAir(note = null)
        try {
            api.me("t")
            fail("off is a refusal")
        } catch (e: OffAirException) {
            assertNull(e.note)
        }
    }

    @Test
    fun everyAnswerTellsTheSwitchButAProxyPageSaysNothing() = runTest {
        val seen = mutableListOf<AirSignal>()
        api.onAir = { seen += it }
        server.enqueue(MockResponse.Builder().code(200).addHeader(FernseherApi.OFF_AIR_HEADER, "app-only").body(fixture("channels.json")).build())
        api.channels()
        server.enqueue(MockResponse.Builder().code(304).addHeader(FernseherApi.OFF_AIR_HEADER, "off").build())
        assertEquals(Fetched.NotModified, api.channels("\"c1\""))
        ok(fixture("channels.json"))
        api.channels()
        // Televisor's own refusals carry it too; a proxy's page (twice, so no answer gets through) doesn't.
        server.enqueue(MockResponse.Builder().code(401).addHeader(FernseherApi.OFF_AIR_HEADER, "app-only").body("""{"error":{"status":401,"message":"no","code":"token"}}""").build())
        runCatching { api.me("t") }
        repeat(2) { server.enqueue(MockResponse.Builder().code(502).body("<html>standby</html>").build()) }
        runCatching { api.channels() }
        assertEquals(
            listOf(AirSignal.Answered("app-only"), AirSignal.Answered("off"), AirSignal.Answered(null), AirSignal.Answered("app-only", signed = true)),
            seen,
        )
    }

    @Test
    fun anAnswerToAnOlderRequestDoesNotOverrideANewerOne() = runTest {
        val seen = mutableListOf<AirSignal>()
        api.onAir = { seen += it }
        val late = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (!request.url.encodedPath.endsWith("/channels")) return MockResponse.Builder().code(200).body("{}").build()
                late.await(10, TimeUnit.SECONDS)
                return MockResponse.Builder().code(503).addHeader(FernseherApi.OFF_AIR_HEADER, "off")
                    .body("""{"error":{"status":503,"code":"off_air","message":"aus"},"off_air":{"mode":"off"}}""").build()
            }
        }
        val older = async(Dispatchers.IO) { runCatching { api.channels() } }
        server.takeRequest()
        runCatching { api.info() }
        late.countDown()
        assertTrue("its own caller still learns of it", older.await().exceptionOrNull() is OffAirException)
        assertEquals(listOf(AirSignal.Answered(null)), seen)
    }

    @Test
    fun aProgrammeCarriesTheTokenOnlyWhenGivenAndSaysWhenItsDescriptionIsWithheld() = runTest {
        val seen = mutableListOf<AirSignal>()
        api.onAir = { seen += it }
        val body = """{"id":3,"channel":"zdf","start":"2026-12-09T11:10:00Z","end":"2026-12-09T12:40:00Z","title":"Film","description":""}"""
        server.enqueue(MockResponse.Builder().code(200).addHeader(FernseherApi.DETAIL_HEADER, "minimal").body(body).build())
        assertTrue(api.event(3).withheld)
        assertNull(server.takeRequest().headers["Authorization"])
        server.enqueue(MockResponse.Builder().code(200).addHeader(FernseherApi.DETAIL_HEADER, "full").body(body.replace("\"description\":\"\"", "\"description\":\"Text\"")).build())
        val full = api.event(3, token = "tok")
        assertFalse(full.withheld)
        assertEquals("Text", full.description)
        assertEquals("Bearer tok", server.takeRequest().headers["Authorization"])
        // Without the minimal mode there is no header: an empty description is one that wasn't sent.
        server.enqueue(MockResponse.Builder().code(200).body(body).build())
        assertFalse(api.event(3).withheld)
        assertEquals(
            listOf(AirSignal.Answered(null, "minimal", false), AirSignal.Answered(null, "full", true), AirSignal.Answered(null, null, false)),
            seen,
        )
    }

    @Test
    fun readsChannelsWithTheirRegionalVariants() = runTest {
        ok(fixture("channels.json"))
        val channels = (api.channels() as Fetched.Fresh).body.channels
        assertEquals(20, channels.size)
        val ndr = channels.single { it.key == "ndr-fs-hh" }
        assertEquals(listOf("ndr-fs-hh", "ndr-fs-nds", "ndr-fs-mv", "ndr-fs-sh"), ndr.variants.map { it.slug })
        assertEquals("/api/v1/channels", server.takeRequest().url.encodedPath)
    }

    @Test
    fun readsGenresInTheAskedLanguage() = runTest {
        ok(fixture("genres-de.json"))
        val genres = (api.genres("de") as Fetched.Fresh).body.genres
        assertEquals("#e9609e", genres.single { it.code == "film" }.colour)
        assertNull(genres.single { it.code == "culture" }.colour)
        assertFalse(genres.single { it.code == "show" }.filter)
        assertEquals("de", server.takeRequest().url.queryParameter("lang"))
    }

    @Test
    fun readsADayAndIgnoresFieldsAddedLater() = runTest {
        ok(fixture("day.json"), "\"d1\"")
        val day = (api.day(LocalDate.parse("2026-12-09")) as Fetched.Fresh).body
        assertEquals(4, day.events.size)
        val film = day.events.single { it.id == 1003L }
        assertEquals("film", film.genre)
        assertEquals(12, film.minAge)
        assertEquals(listOf("audio_description"), film.flags)
        assertNull(day.events.first().genre)
        assertTrue(day.events[1].mediathek)
        assertEquals("/api/v1/days/2026-12-09", server.takeRequest().url.encodedPath)
    }

    @Test
    fun postsThePicksAndReadsThePlan() = runTest {
        ok(fixture("plan.json"))
        val plan = api.plan(ApiPlanRequest(listOf(ApiPickIn(2936), ApiPickIn(19073, important = true)), "live", listOf("kika")))
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/plan", request.url.encodedPath)
        assertEquals(
            """{"picks":[{"event":2936},{"event":19073,"important":true}],"mode":"live","skip_channels":["kika"]}""",
            request.body?.utf8(),
        )
        val moved = plan.assignments.single { it.event == 19073L }
        assertEquals("mediathek_expected", moved.reason)
        assertEquals(listOf(2936L), moved.movedBy)
        assertEquals(0.6, moved.option!!.certainty, 0.001)
        assertEquals("sr-fernsehen", plan.assignments.first().option!!.channels.first())
    }

    @Test
    fun aMalformedDateIsAMalformedAnswerNotACrash() = runTest {
        ok("""{"date":"2026-12-09","start":"gestern","end":"2026-12-10T04:00:00Z","events":[]}""")
        val error = runCatching { api.day(LocalDate.parse("2026-12-09")) }.exceptionOrNull()
        assertTrue("callers handle SerializationException: $error", error is kotlinx.serialization.SerializationException)
    }

    @Test
    fun sendsTheEtagAndUnderstandsNotModified() = runTest {
        server.enqueue(MockResponse.Builder().code(304).build())
        assertEquals(Fetched.NotModified, api.day(LocalDate.parse("2026-12-09"), etag = "\"d1\""))
        assertEquals("\"d1\"", server.takeRequest().headers["If-None-Match"])
    }

    @Test
    fun errorAnswersBecomeApiExceptionsWithTheServersMessage() = runTest {
        server.enqueue(
            MockResponse.Builder().code(429)
                .body("""{"error":{"status":429,"message":"Too many requests."}}""").build(),
        )
        try {
            api.info()
            fail("expected an ApiException")
        } catch (e: ApiException) {
            assertEquals(429, e.status)
            assertEquals("HTTP 429: Too many requests.", e.message)
        }
    }

    @Test
    fun errorAnswersWithoutJsonStillCarryTheStatus() = runTest {
        // Twice: a single 502 is asked once more.
        repeat(2) { server.enqueue(MockResponse.Builder().code(502).body("<html>Bad gateway</html>").build()) }
        try {
            api.channels()
            fail("expected an ApiException")
        } catch (e: ApiException) {
            assertEquals(502, e.status)
        }
    }

    @Test
    fun aDeadServerIsAnIoException() = runTest {
        server.close()
        try {
            api.info()
            fail("expected an IOException")
        } catch (e: IOException) {
            assertFalse(e is ApiException)
        }
    }

    @Test
    fun searchAndStreamBuildTheirQueries() = runTest {
        ok("""{"events":[],"more":false}""")
        api.search("tatort", listOf("film", "docu"), past = true)
        val search = server.takeRequest().url
        assertEquals("/api/v1/search", search.encodedPath)
        assertEquals("tatort", search.queryParameter("q"))
        assertEquals("film,docu", search.queryParameter("g"))
        assertEquals("past", search.queryParameter("when"))

        ok("""{"url":"https://example.org/master.m3u8","quality":null,"all_languages":true}""")
        val stream = api.stream(42)
        assertTrue(stream.allLanguages)
        assertNull(stream.quality)
        assertEquals("/api/v1/media/42/stream", server.takeRequest().url.encodedPath)
    }

    @Test
    fun theSignInStartsAtTelevisorsOwnPage() {
        val url = api.loginUrl("c".repeat(43), "state-1", "nonce-1")
        assertEquals("/app/login", url.encodedPath)
        assertEquals(server.url("/").host, url.host)
        assertEquals("state-1", url.queryParameter("state"))
    }

    @Test
    fun exchangesTheCodeForATokenAndReadsTheAccount() = runTest {
        ok(
            """{"token":"t","user":{"name":"Ada","email":"a@example.org"},"me":{"user":{"name":"Ada","email":"a@example.org"},""" +
                """"lineup":{"spec":null,"etag":"\"l\""},"hidden_genres":{"genres":"news","etag":"\"g\""},"plan":{"picks":"","mode":null,"etag":"\"p\""}}}""",
        )
        val result = api.token(ApiTokenRequest("code", "v".repeat(43), "n", "Pixel", ApiDeviceSettings(null, null, null, "balanced")), "en")
        assertEquals("t", result.token)
        assertNull(result.me.lineup.spec)
        assertEquals("news", result.me.hiddenGenres.genres)
        assertNull(result.me.plan.mode)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("en", request.headers["Accept-Language"])
        // Unset settings are left out (the server reads a missing one as null).
        assertTrue(request.body!!.utf8().contains(""""device_settings":{"mode":"balanced"}"""))
    }

    @Test
    fun accountCallsCarryTheTokenAndErrorsTheirCode() = runTest {
        server.enqueue(MockResponse.Builder().code(401).body("""{"error":{"status":401,"message":"Please sign in again.","code":"token"}}""").build())
        try {
            api.me("secret")
            fail()
        } catch (e: ApiException) {
            assertEquals(401, e.status)
            assertEquals("token", e.code)
            assertEquals("Please sign in again.", e.text)
        }
        assertEquals("Bearer secret", server.takeRequest().headers["Authorization"])
        server.enqueue(MockResponse.Builder().code(204).build())
        api.revoke("secret")
        assertEquals("DELETE", server.takeRequest().method)
    }

    @Test
    fun pairingStartsWithTheDeviceAndPollsUntilTheToken() = runTest {
        server.enqueue(
            MockResponse.Builder().code(201).body(
                """{"code":"47DST7V5","poll":"${"a".repeat(43)}","url":"https://televisor.networkxxiii.de/pair?code=47DST7V5",
                   "expires_at":"2026-12-09T20:10:00Z","interval":5}""",
            ).build(),
        )
        val pairing = api.pairStart(ApiPairStartIn("Sony BRAVIA", ApiDeviceSettings(null, "news", null, null)), "de")
        assertEquals(Instant.parse("2026-12-09T20:10:00Z"), pairing.expiresAt)
        assertEquals(5, pairing.interval)
        val start = server.takeRequest()
        assertEquals("/api/v1/pair/start", start.url.encodedPath)
        assertNull(start.headers["Authorization"])
        assertEquals("""{"device":"Sony BRAVIA","device_settings":{"hidden_genres":"news"}}""", start.body?.utf8())

        server.enqueue(MockResponse.Builder().code(202).body("""{"status":"pending"}""").build())
        assertEquals(PairPoll.Pending, api.pairPoll(pairing.poll, "de"))
        assertEquals("""{"poll":"${"a".repeat(43)}"}""", server.takeRequest().body?.utf8())
        server.enqueue(MockResponse.Builder().code(200).body("""{"token":"t","user":{"name":"Ada","email":""}}""").build())
        val done = api.pairPoll(pairing.poll, "de") as PairPoll.Done
        assertEquals("t", done.result.token)
    }

    @Test
    fun pairingRefusalsCarryTheirCodes() = runTest {
        // The server answers a malformed request with 400 invalid_request (not FastAPI's 422).
        for ((status, code) in listOf(400 to "invalid_request", 410 to "expired", 410 to "declined", 403 to "disabled", 429 to "slow_down")) {
            server.enqueue(MockResponse.Builder().code(status).body("""{"error":{"status":$status,"message":"m","code":"$code"}}""").build())
            try {
                api.pairPoll("x", "en")
                fail("expected $code")
            } catch (e: ApiException) {
                assertEquals(status, e.status)
                assertEquals(code, e.code)
            }
        }
    }

    @Test
    fun theM9CallsGoWhereTheWebsiteHasThem() = runTest {
        ok("""{"enabled":false,"day":null,"previous":null,"next":null,"days":0,"entries":[]}""")
        assertFalse((api.pastPlans("tok", LocalDate.parse("2026-12-12")) as Fetched.Fresh).body.enabled)
        ok("""{"events":{"9":"2026-11-30T19:15:00Z"}}""")
        assertEquals(Instant.parse("2026-11-30T19:15:00Z"), (api.plannedBefore("tok", listOf(9L, 10L)) as Fetched.Fresh).body.events["9"])
        ok("""{"picks":"3.9","mode":"balanced","etag":"\"p2\""}""")
        assertEquals("\"p2\"", api.takeSuggestion("tok", 21).etag)
        ok("""{"removed":true,"plan":{"picks":"3","mode":null,"etag":"\"p3\""}}""")
        assertTrue(api.removePick("tok", 9).removed)
        server.enqueue(MockResponse.Builder().code(409).body("""{"error":{"status":409,"message":"At most 20 kept searches.","code":"too_many"}}""").build())
        try {
            api.keepSearch("tok", ApiSearchIn("Tatort"))
            fail()
        } catch (e: ApiException) {
            assertEquals("too_many", e.code)
        }
        val asked = List(5) { server.takeRequest() }.map { "${it.method} ${it.url.encodedPath}${it.url.query?.let { q -> "?$q" } ?: ""}" }
        assertEquals(
            listOf(
                "GET /api/v1/me/past-plans?day=2026-12-12",
                "GET /api/v1/me/planned-before?events=9,10",
                "POST /api/v1/me/searches/suggestions/21/take",
                "DELETE /api/v1/me/plan/picks/9",
                "POST /api/v1/me/searches",
            ),
            asked,
        )
    }
}
