package de.networkxxiii.fernseher.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.core.api.FernseherApi
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Collections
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The account's grant for downloads, as stored on the device across versions of the app. */
@RunWith(AndroidJUnit4::class)
class DownloadsGrantTest {
    private val server = MockWebServer()
    private val asked: MutableList<String?> = Collections.synchronizedList(mutableListOf())
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("grant-test", Context.MODE_PRIVATE)
    private lateinit var api: FernseherApi
    private lateinit var account: Account

    @Before
    fun setUp() {
        prefs.edit().clear().commit()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += request.headers["If-None-Match"]
                return if (request.headers["If-None-Match"] == ETAG) MockResponse(code = 304)
                else MockResponse.Builder().code(200).addHeader("ETag", ETAG).body(ME).build()
            }
        }
        server.start()
        api = FernseherApi(OkHttpClient(), server.url("/api/v1/"))
        account = Account(api, Settings(), TokenVault.Memory().apply { save("tok") }, null, Clock.fixed(Instant.parse("2026-12-14T12:00:00Z"), ZoneOffset.UTC))
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun anAppThatReadTheAccountBeforeTheGrantReadsItOnceInFull() = runTest {
        // Left by the version before: the account's etag, already the one with the grant in it.
        prefs.edit().putString("sync_me_etag", ETAG).commit()
        val sync = AccountSync(api, Settings(), account, prefs)
        assertFalse(sync.downloads.value)
        sync.pull()
        assertNull(asked.single())
        assertTrue(sync.downloads.value)
        // From now on as before: unchanged is a 304.
        sync.pull()
        assertEquals(ETAG, asked.last())
    }

    @Test
    fun theGrantIsKeptForTheNextStartAndGoesWithTheSignOut() = runTest {
        AccountSync(api, Settings(), account, prefs).pull()
        val next = AccountSync(api, Settings(), account, prefs)
        assertTrue(next.downloads.value)
        next.forget()
        assertFalse(AccountSync(api, Settings(), account, prefs).downloads.value)
    }

    private companion object {
        const val ETAG = "\"me-1\""
        const val ME = """{"user":{"name":"Ada","email":"a@example.org"},"plan":{"picks":"","mode":null,"etag":"p"},"downloads":true}"""
    }
}
