package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiDownload
import de.networkxxiii.fernseher.core.api.FernseherApi
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import de.networkxxiii.fernseher.core.api.ApiDownloadList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Downloads to Televisor and clips (M8.5), against a small fake of the account's library endpoints. */
class LibraryTest {
    private val server = MockWebServer()
    private val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val vault = TokenVault.Memory().apply { save("tok") }
    private lateinit var account: Account
    private lateinit var library: Library

    @Volatile private var status = "running"
    @Volatile private var version = 1
    @Volatile private var refuse = false
    @Volatile private var down = false
    @Volatile private var notModified = 0
    @Volatile private var noGrant = false
    @Volatile private var refusedGrant = 0
    private val allowed = MutableStateFlow(true)

    private fun list() = """{"downloads":[{"id":7,"media":501,"title":"Tatort","quality":"hd","status":"$status","bytes_done":10,"bytes_total":100}],"used":100,"quota":1000,"free":null}"""

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                calls += "${request.method} $path${request.url.query?.let { "?$it" } ?: ""}"
                if (refuse) return MockResponse(code = 401, body = """{"error":{"status":401,"message":"Signed out","code":"token"}}""")
                if (down) return MockResponse(code = 502, body = "<html>Bad Gateway</html>")
                if (noGrant) return MockResponse(
                    code = 403,
                    body = """{"error":{"status":403,"message":"Downloads and clips need an extra grant, which the station gives by hand.","code":"no_downloads"}}""",
                )
                assertEquals("Bearer tok", request.headers["Authorization"])
                return when {
                    request.method == "GET" && path.endsWith("/me/downloads") -> {
                        val etag = "\"v$version\""
                        if (request.headers["If-None-Match"] == etag) MockResponse(code = 304).also { notModified++ }
                        else MockResponse.Builder().code(200).addHeader("ETag", etag).body(list()).build()
                    }
                    request.method == "POST" && path.endsWith("/me/downloads") -> {
                        version++
                        MockResponse(code = 201, body = """{"id":7,"status":"queued"}""")
                    }
                    request.method == "POST" && path.endsWith("/link") ->
                        MockResponse(code = 409, body = """{"error":{"status":409,"message":"Der Film ist noch nicht heruntergeladen.","code":"not_downloaded"}}""")
                    else -> MockResponse(code = 404)
                }
            }
        }
        server.start()
        val api = FernseherApi(OkHttpClient(), server.url("/api/v1/"))
        account = Account(api, Settings(), vault, null, Clock.fixed(Instant.parse("2026-12-10T12:00:00Z"), ZoneOffset.UTC))
        library = Library(api, account, allowed, { refusedGrant++ }, every = Duration.ofMillis(50))
    }

    @After
    fun tearDown() = server.close()

    private fun gets() = calls.count { it.startsWith("GET") }

    @Test
    fun whileADownloadRunsTheListLooksAgainUntilItIsDone() = runBlocking {
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                val shelves = mutableListOf<ApiDownloadList>()
                library.downloads("de").filterIsInstance<Shelf.Ready<*>>().first { shelf ->
                    shelves += shelf.value as ApiDownloadList
                    // Done on the server after a few looks: the next answer is a new list.
                    if (shelves.size == 3) {
                        status = "done"
                        version++
                    }
                    shelves.last().downloads.single().status == ApiDownload.DONE
                }
                assertEquals(ApiDownload.RUNNING, shelves.first().downloads.single().status)
            }
        }
        // Unchanged answers came back as 304 after the first.
        assertTrue(calls.toString(), notModified >= 2)
        assertEquals("GET /api/v1/me/downloads?lang=de", calls.first())
    }

    @Test
    fun withNothingUnderWayTheListStopsLooking() = runBlocking {
        status = "done"
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                launch {
                    library.downloads("de").collect {}
                }.also { job ->
                    while (gets() == 0) delay(10)
                    // Many poll periods later, still the one look.
                    delay(500)
                    job.cancel()
                }
            }
        }
        assertEquals(calls.toString(), 1, gets())
    }

    @Test
    fun aListThatFailedLoadsAgainOnRetryAndShowsNoProxyText(): Unit = runBlocking {
        down = true
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                library.downloads("de").first { shelf ->
                    if (shelf is Shelf.Failed) {
                        // A proxy's page is no sentence for the person: the app says it in its own words.
                        assertEquals(null, shelf.message)
                        down = false
                        library.reload()
                    }
                    shelf is Shelf.Ready
                }
            }
        }
    }

    @Test
    fun aPageOpenedAgainShowsTheLastListAtOnce(): Unit = runBlocking {
        status = "done"
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                library.downloads("de").first { it is Shelf.Ready }
                down = true
                // Coming back (from a player, say): the list is there before any answer, not "loading".
                assertTrue(library.downloads("de").first() is Shelf.Ready)
            }
        }
    }

    @Test
    fun anActionLoadsTheListAgainAtOnce() = runBlocking {
        status = "done"
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                val flow = library.downloads("en", media = listOf(501, 502))
                var seen = 0
                flow.first { shelf ->
                    if (shelf is Shelf.Ready) {
                        seen++
                        // Nothing under way: no polling; the start brings a fresh list.
                        if (seen == 1) assertTrue(library.start("en", 501, "hd", 3) is Done.Ok)
                    }
                    seen == 2
                }
            }
        }
        assertTrue(calls.toString(), calls.contains("POST /api/v1/me/downloads?lang=en"))
        assertTrue(calls.toString(), calls.first().endsWith("?lang=en&media=501%2C502") || calls.first().endsWith("?lang=en&media=501,502"))
    }

    @Test
    fun aRefusedActionCarriesTheServersSentenceAndCode() = runBlocking {
        val no = library.link("de", 7, save = false) as Done.No
        assertEquals("not_downloaded", no.code)
        assertEquals("Der Film ist noch nicht heruntergeladen.", no.message)
    }

    @Test
    fun withoutTheGrantNothingIsAsked() = runBlocking {
        allowed.value = false
        withContext(Dispatchers.Default) {
            withTimeout(5_000) { assertEquals(Shelf.NotAllowed, library.downloads("de").first { it !is Shelf.Loading }) }
        }
        val no = library.start("de", 501, "hd", 3) as Done.No
        assertEquals(Library.NO_DOWNLOADS, no.code)
        assertTrue(calls.toString(), calls.isEmpty())
        assertEquals(0, refusedGrant)
    }

    @Test
    fun theGrantTakenAwayMidSessionIsToldAndTheListGoes() = runBlocking {
        status = "done"
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                library.downloads("de").first { shelf ->
                    if (shelf is Shelf.Ready) {
                        // Taken away on the station's side: the server refuses the next action.
                        noGrant = true
                        val no = library.delete("de", 7) as Done.No
                        assertEquals(Library.NO_DOWNLOADS, no.code)
                        assertEquals(1, refusedGrant)
                        // What the app then does with the account's answer.
                        allowed.value = false
                    }
                    shelf is Shelf.NotAllowed
                }
            }
        }
        // Told once: the refused action doesn't load the list again (it would only be refused too).
        assertEquals(1, refusedGrant)
        assertEquals(calls.toString(), 1, calls.count { it.startsWith("GET") })
        assertTrue(account.state.value is AccountState.SignedIn)
    }

    @Test
    fun aStoredFilesLinkRefusedInThePlayerIsToldOnlyInItsOwnSignIn() {
        val generation = library.generation
        library.fileRefused(generation)
        assertEquals(1, refusedGrant)
        account.forget()
        library.fileRefused(generation)
        assertEquals(1, refusedGrant)
    }

    @Test
    fun aListRefusedForWantOfTheGrantSaysNotAllowedNotFailed() = runBlocking {
        noGrant = true
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                val first = library.downloads("de").first { it !is Shelf.Loading }
                assertEquals(Shelf.NotAllowed, first)
            }
        }
        assertEquals(1, refusedGrant)
    }

    @Test
    fun aRefusedTokenSignsOutAndTheListSaysSo() = runBlocking {
        refuse = true
        withContext(Dispatchers.Default) {
            withTimeout(5_000) { library.downloads("de").first { it is Shelf.SignedOut } }
        }
        assertTrue(account.state.value !is AccountState.SignedIn)
    }
}
