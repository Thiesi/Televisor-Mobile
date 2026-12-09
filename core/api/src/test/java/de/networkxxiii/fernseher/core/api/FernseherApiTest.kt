package de.networkxxiii.fernseher.core.api

import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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
        api = FernseherApi(OkHttpClient(), server.url("/api/v1/"), userAgent = "Fernseher-Android/test")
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
        assertEquals("Fernseher-Android/test", request.headers["User-Agent"])
        assertNull("no ETag sent the first time", request.headers["If-None-Match"])
        assertNull("nothing personal: no cookie", request.headers["Cookie"])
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
        server.enqueue(MockResponse.Builder().code(502).body("<html>Bad gateway</html>").build())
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
}
