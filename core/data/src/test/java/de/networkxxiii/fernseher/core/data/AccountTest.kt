package de.networkxxiii.fernseher.core.data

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
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Signing in with code + PKCE through Televisor's server, and signing out. */
class AccountTest {
    private val server = MockWebServer()
    private val requests: MutableList<Pair<RecordedRequest, String>> = Collections.synchronizedList(mutableListOf())
    private var answer: MockResponse = MockResponse.Builder().code(200).body(TOKEN).build()
    private val settings = Settings()
    private val vault = TokenVault.Memory()
    /** A clock the tests can move on. */
    private val clock = object : Clock() {
        var now: Instant = Instant.parse("2026-12-09T20:00:00Z")
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId?) = this
        override fun instant() = now
    }
    private lateinit var account: Account

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request to request.body?.utf8().orEmpty()
                return if (request.method == "DELETE") MockResponse.Builder().code(204).build() else answer
            }
        }
        server.start()
        account = Account(FernseherApi(OkHttpClient(), server.url("/api/v1/")), settings, vault, null, clock)
    }

    @After
    fun tearDown() = server.close()

    /** Starts a sign-in and gives back what the login page was asked for. */
    private fun started(): Map<String, String> {
        val url = account.start().toHttpUrl()
        assertEquals("/app/login", url.encodedPath)
        return url.queryParameterNames.associateWith { url.queryParameter(it)!! }
    }

    @Test
    fun theChallengeIsS256OfTheVerifier() {
        // Computed independently (Python hashlib) for this verifier.
        assertEquals("iRVqSS121UqyJBmDcV4fOn0lq8wHya2EUoPvMsb8e54", Pkce.challenge("dBjftJeZ4CK-dQxa6ya-iVrhhZvh8G2W0hd-ZpkjJ28"))
        val secret = Pkce.secret()
        assertTrue(secret.matches(Regex("^[A-Za-z0-9_-]{43}$")))
    }

    @Test
    fun aSignInHandsOverTheDeviceSettingsAndTakesTheAccountsBack() = runTest {
        settings.setLineup("zdf.das-erste")
        settings.setHiddenGenres(setOf("sports", "film"))
        settings.setPicks(listOf(Pick(9)))
        val asked = started()
        assertEquals(setOf("code_challenge", "state", "nonce"), asked.keys)

        assertNull(account.complete("the-code", asked["state"], null, "Pixel 8", "de"))

        val (request, body) = requests.single()
        assertEquals("/api/v1/auth/token", request.url.encodedPath)
        assertEquals("de", request.headers["Accept-Language"])
        val json = Json.parseToJsonElement(body).jsonObject
        assertEquals("the-code", json["code"]!!.jsonPrimitive.content)
        assertEquals(asked["nonce"], json["nonce"]!!.jsonPrimitive.content)
        assertEquals(asked["code_challenge"], Pkce.challenge(json["code_verifier"]!!.jsonPrimitive.content))
        assertEquals("Pixel 8", json["device"]!!.jsonPrimitive.content)
        assertEquals(
            """{"lineup":"zdf.das-erste","hidden_genres":"film,sports","picks":"9","mode":"balanced"}""",
            json["device_settings"].toString(),
        )
        // The account's settings (after the server's first sign-in rules) are now the device's.
        assertEquals("tok-123", vault.load())
        assertEquals(AccountState.SignedIn("Ada", "ada@example.org"), account.state.value)
        assertEquals("das-erste.zdf", settings.lineupSpec.value)
        assertEquals(setOf("news"), settings.hiddenGenres.value)
        assertEquals(listOf(Pick(3, important = true), Pick(9)), settings.picks.value)
        assertEquals(PlanMode.Live, settings.planMode.value)
    }

    @Test
    fun aSignInOnlyFinishesOnceForTheStateItStarted() = runTest {
        val asked = started()
        assertEquals(SignInProblem.Expired, account.complete("c", "someone-elses-state", null, "d", "de"))
        // A wrong state doesn't use up the started sign-in…
        assertNull(account.complete("c", asked["state"], null, "d", "de"))
        // …but a finished one can't be replayed.
        assertEquals(SignInProblem.Expired, account.complete("c", asked["state"], null, "d", "de"))
        assertEquals(1, requests.size)
    }

    @Test
    fun aSignInLeftTooLongStartsAgain() = runTest {
        val asked = started()
        clock.now = clock.now.plusSeconds(16 * 60)
        assertEquals(SignInProblem.Expired, account.complete("c", asked["state"], null, "d", "de"))
        assertTrue(requests.isEmpty())
        assertEquals(SignInProblem.Expired, account.problem.value)
    }

    @Test
    fun aStrayCallbackLeavesTheShownStateAlone() = runTest {
        val asked = started()
        // Someone else's state while a sign-in is under way: no notice.
        account.complete("c", "forged", null, "d", "de")
        assertNull(account.problem.value)
        assertNull(account.complete("c", asked["state"], null, "d", "de"))
        // The same answer delivered again after it worked: still no notice.
        account.complete("c", asked["state"], null, "d", "de")
        assertNull(account.problem.value)
        assertEquals(1, requests.size)
    }

    @Test
    fun aTokenTheDeviceCantKeepIsGivenBack() = runTest {
        val broken = object : TokenVault {
            override fun load(): String? = null
            override fun save(token: String) = throw java.security.ProviderException("keystore")
            override fun clear() {}
        }
        account = Account(FernseherApi(OkHttpClient(), server.url("/api/v1/")), settings, broken, null, clock)
        settings.setPicks(listOf(Pick(9)))
        val asked = started()
        assertEquals(SignInProblem.Server, account.complete("c", asked["state"], null, "d", "de"))
        assertEquals(AccountState.SignedOut, account.state.value)
        // The device's settings are untouched, and the server was asked to forget the token.
        assertEquals(listOf(Pick(9)), settings.picks.value)
        assertEquals("DELETE", requests.last().first.method)
        assertEquals("Bearer tok-123", requests.last().first.headers["Authorization"])
    }

    @Test
    fun cancelledInTheBrowser() = runTest {
        val asked = started()
        assertEquals(SignInProblem.Cancelled, account.complete(null, asked["state"], "access_denied", "d", "de"))
        assertTrue(requests.isEmpty())
        assertEquals(AccountState.SignedOut, account.state.value)
    }

    @Test
    fun theServersReasonsAreKept() = runTest {
        answer = MockResponse.Builder().code(403)
            .body("""{"error":{"status":403,"message":"Kein Zugang. Zugang gibt es auf Anfrage.","code":"no_access"}}""").build()
        assertEquals(SignInProblem.NoAccess("Kein Zugang. Zugang gibt es auf Anfrage."), account.complete("c", started()["state"], null, "d", "de"))
        answer = MockResponse.Builder().code(400).body("""{"error":{"status":400,"message":"used","code":"invalid_grant"}}""").build()
        assertEquals(SignInProblem.Expired, account.complete("c", started()["state"], null, "d", "de"))
        answer = MockResponse.Builder().code(503).body("""{"error":{"status":503,"message":"down","code":"unavailable"}}""").build()
        assertEquals(SignInProblem.Server, account.complete("c", started()["state"], null, "d", "de"))
        assertEquals(AccountState.SignedOut, account.state.value)
        assertNull(vault.load())
    }

    @Test
    fun offlineTheSignInSaysSo() = runTest {
        val asked = started()
        server.close()
        assertEquals(SignInProblem.Offline, account.complete("c", asked["state"], null, "d", "de"))
    }

    @Test
    fun signingOutRevokesTheTokenAndKeepsTheSettings() = runTest {
        assertNull(account.complete("c", started()["state"], null, "d", "de"))
        account.signOut()
        val (request, _) = requests.last()
        assertEquals("DELETE", request.method)
        assertEquals("Bearer tok-123", request.headers["Authorization"])
        assertEquals(AccountState.SignedOut, account.state.value)
        assertNull(vault.load())
        assertEquals("das-erste.zdf", settings.lineupSpec.value)
    }

    @Test
    fun offlineSigningOutStillSignsOutHere() = runTest {
        assertNull(account.complete("c", started()["state"], null, "d", "de"))
        server.close()
        account.signOut()
        assertEquals(AccountState.SignedOut, account.state.value)
        assertNull(vault.load())
    }

    private companion object {
        val TOKEN = """
            {"token":"tok-123","user":{"name":"Ada","email":"ada@example.org"},
             "me":{"user":{"name":"Ada","email":"ada@example.org"},
                   "lineup":{"spec":"das-erste.zdf","etag":"\"l1\""},
                   "hidden_genres":{"genres":"news","etag":"\"g1\""},
                   "plan":{"picks":"3!.9","mode":"live","etag":"\"p1\""}}}
        """.trimIndent()
    }
}
