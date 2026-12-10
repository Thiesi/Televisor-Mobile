package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiException
import de.networkxxiii.fernseher.core.api.FernseherApi
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Collections
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Pairing a TV (M6.3): a code confirmed on the website, then the TV collects its own token. */
class PairingTest {
    private val server = MockWebServer()
    private val requests: MutableList<Pair<RecordedRequest, String>> = Collections.synchronizedList(mutableListOf())
    private val polls = ArrayDeque<MockResponse>()
    private var startAnswer: MockResponse = MockResponse.Builder().code(201).body(START).build()
    private val settings = Settings()
    private val vault = TokenVault.Memory()
    private lateinit var account: Account

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request to request.body?.utf8().orEmpty()
                return when (request.url.encodedPath) {
                    "/api/v1/pair/start" -> startAnswer
                    "/api/v1/pair/poll" -> synchronized(polls) { polls.removeFirstOrNull() } ?: error(410, "expired")
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
        account = Account(
            FernseherApi(OkHttpClient(), server.url("/api/v1/")), settings, vault, null,
            Clock.fixed(Instant.parse("2026-12-09T20:00:00Z"), ZoneOffset.UTC),
        )
    }

    @After
    fun tearDown() = server.close()

    private fun error(status: Int, code: String) = MockResponse.Builder().code(status)
        .body("""{"error":{"status":$status,"message":"m-$code","code":"$code"}}""").build()

    private fun pending() = MockResponse.Builder().code(202).body("""{"status":"pending"}""").build()

    @Test
    fun theTvStartsWithItsSettingsAndCollectsTheTokenOnceConfirmed() = runTest {
        settings.setHiddenGenres(setOf("sports"))
        val pairing = account.pairStart("Google Chromecast", "de")
        assertEquals("47DST7V5", pairing.code)
        assertEquals("https://televisor.networkxxiii.de/pair?code=47DST7V5", pairing.url)
        assertEquals(Instant.parse("2026-12-09T20:10:00Z"), pairing.expiresAt)
        val start = Json.parseToJsonElement(requests.single().second).jsonObject
        assertEquals("Google Chromecast", start["device"]!!.jsonPrimitive.content)
        assertEquals("sports", start["device_settings"]!!.jsonObject["hidden_genres"]!!.jsonPrimitive.content)
        assertEquals("de", requests.single().first.headers["Accept-Language"])

        polls += pending()
        assertEquals(PairOutcome.Pending, account.pairPoll(pairing, "de"))
        assertEquals(AccountState.SignedOut, account.state.value)
        polls += MockResponse.Builder().code(200).body(TOKEN).build()
        assertEquals(PairOutcome.SignedIn, account.pairPoll(pairing, "de"))
        // Signed in as after a phone sign-in: the token kept, the account's settings taken over.
        assertEquals("tok-tv", vault.load())
        assertEquals(AccountState.SignedIn("Ada", "ada@example.org"), account.state.value)
        assertEquals(setOf("news"), settings.hiddenGenres.value)
        val poll = Json.parseToJsonElement(requests.last().second).jsonObject
        assertEquals(POLL, poll["poll"]!!.jsonPrimitive.content)
        assertNull(requests.last().first.headers["Authorization"])
    }

    @Test
    fun refusalsSayWhatHappened() = runTest {
        val pairing = account.pairStart("TV", "en")
        polls += error(429, "slow_down")
        assertEquals(PairOutcome.Pending, account.pairPoll(pairing, "en"))
        polls += error(410, "declined")
        assertEquals(PairOutcome.Declined, account.pairPoll(pairing, "en"))
        polls += error(410, "expired")
        assertEquals(PairOutcome.Expired, account.pairPoll(pairing, "en"))
        polls += error(403, "disabled")
        assertEquals(PairOutcome.Failed(SignInProblem.Disabled("m-disabled")), account.pairPoll(pairing, "en"))
        polls += MockResponse.Builder().code(500).body("oops").build()
        assertEquals(PairOutcome.Failed(SignInProblem.Server), account.pairPoll(pairing, "en"))
        assertEquals(AccountState.SignedOut, account.state.value)
        assertNull(vault.load())
    }

    @Test
    fun offlineAPollJustTriesAgainLater() = runTest {
        val pairing = account.pairStart("TV", "en")
        server.close()
        assertEquals(PairOutcome.Offline, account.pairPoll(pairing, "en"))
    }

    @Test
    fun tooManyStartsAreTheServersRateLimit() = runTest {
        startAnswer = error(429, "rate_limited")
        try {
            account.pairStart("TV", "en")
            fail("expected the rate limit")
        } catch (e: ApiException) {
            assertEquals(429, e.status)
            assertTrue(e.code == "rate_limited")
        }
    }

    private companion object {
        const val POLL = "Pq6m2Fq0r8dW1xJYzT4sQbN7uVcE3kA9hL5oG2iR0aB"
        val START = """
            {"code":"47DST7V5","poll":"$POLL",
             "url":"https://televisor.networkxxiii.de/pair?code=47DST7V5",
             "expires_at":"2026-12-09T20:10:00Z","interval":5}
        """.trimIndent()
        val TOKEN = """
            {"token":"tok-tv","user":{"name":"Ada","email":"ada@example.org"},
             "me":{"user":{"name":"Ada","email":"ada@example.org"},
                   "lineup":{"spec":null,"etag":"\"l1\""},
                   "hidden_genres":{"genres":"news","etag":"\"g1\""},
                   "plan":{"picks":"","mode":null,"etag":"\"p1\""}}}
        """.trimIndent()
    }
}
