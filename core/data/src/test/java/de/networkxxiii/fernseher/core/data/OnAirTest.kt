package de.networkxxiii.fernseher.core.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.networkxxiii.fernseher.core.api.AirSignal
import de.networkxxiii.fernseher.core.api.FernseherApi
import de.networkxxiii.fernseher.core.api.OffAirException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OnAirTest {
    private val server = MockWebServer()
    private lateinit var api: FernseherApi
    private val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("on-air-test", Context.MODE_PRIVATE)
    private var clock = 1_000_000L

    @Before
    fun start() {
        server.start()
        api = FernseherApi(OkHttpClient(), server.url("/api/v1/"), retryAfter = Duration.ZERO)
        prefs.edit().clear().commit()
    }

    @After
    fun stop() = server.close()

    private fun onAir() = OnAir(api, prefs) { clock }.also { api.onAir = it::seen }

    private fun refused(note: String? = "Gegen 18 Uhr wieder da") =
        AirSignal.Refused(OffAirException("aus", Instant.parse("2026-12-22T14:05:00Z"), note))

    @Test
    fun theHeaderSaysTheMode() {
        assertEquals(AirMode.On, OnAir.mode(null))
        assertEquals(AirMode.Off, OnAir.mode("off"))
        assertEquals(AirMode.AppOnly, OnAir.mode("app-only"))
        // A value this version doesn't know still means the website isn't simply on.
        assertEquals(AirMode.AppOnly, OnAir.mode("something-new"))
    }

    @Test
    fun aRefusalIsRememberedAcrossARestartUntilTelevisorAnswersAgain() {
        val changes = mutableListOf<AirState>()
        OnAir.changed = { changes += it }
        try {
            val first = onAir()
            first.seen(refused())
            assertTrue(first.state.value.refused)
            // After a restart: still off, with its note, before Televisor has said anything.
            val again = onAir()
            assertEquals(AirState(AirMode.Off, true, Instant.parse("2026-12-22T14:05:00Z"), "Gegen 18 Uhr wieder da"), again.state.value)
            again.seen(AirSignal.Answered(null))
            assertEquals(AirState(), again.state.value)
            assertEquals(AirState(), onAir().state.value)
            // Each change once; the same answer again changes nothing.
            again.seen(AirSignal.Answered(null))
            assertEquals(2, changes.size)
        } finally {
            OnAir.changed = {}
        }
    }

    @Test
    fun anAccountWithAccessIsNotRefusedWhileOff() {
        val onAir = onAir()
        onAir.seen(AirSignal.Answered("off"))
        assertEquals(AirMode.Off, onAir.state.value.mode)
        assertFalse(onAir.state.value.refused)
        assertTrue(onAir.state.value.websiteDark)
    }

    @Test
    fun aCheckAsksOnlyWhenTelevisorHasNotAnsweredLately() = runTest {
        val onAir = onAir()
        server.enqueue(MockResponse.Builder().code(404).addHeader(FernseherApi.OFF_AIR_HEADER, "app-only").body("""{"error":{"status":404,"message":"x"}}""").build())
        assertEquals(AirMode.AppOnly, onAir.check(Duration.ofMinutes(10)).mode)
        assertEquals(1, server.requestCount)
        // Five minutes later: the last answer still counts.
        clock += Duration.ofMinutes(5).toMillis()
        onAir.check(Duration.ofMinutes(10))
        assertEquals(1, server.requestCount)
        // Eleven: asked again. A proxy's page (twice) leaves the state as it was.
        clock += Duration.ofMinutes(6).toMillis()
        repeat(2) { server.enqueue(MockResponse.Builder().code(502).body("<html>standby</html>").build()) }
        assertEquals(AirMode.AppOnly, onAir.check(Duration.ofMinutes(10)).mode)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun theDaysAreReadAgainOnlyWhenThePublicsDescriptionsComeOrGo() {
        var changes = 0
        val onAir = onAir().also { it.detailChanged = { changes++ } }
        // The first answer only says how things are.
        onAir.seen(AirSignal.Answered(null, "minimal"))
        assertEquals(0, changes)
        onAir.seen(AirSignal.Answered(null, "minimal"))
        // An account's own answer may see more: it says nothing about the public's.
        onAir.seen(AirSignal.Answered(null, "full", signed = true))
        assertEquals(0, changes)
        onAir.seen(AirSignal.Answered(null, null))
        assertEquals(1, changes)
        // Remembered across a restart: switched on again meanwhile is a change.
        val again = onAir().also { it.detailChanged = { changes++ } }
        again.seen(AirSignal.Answered(null, "minimal"))
        assertEquals(2, changes)
    }

    @Test
    fun theBackgroundCheckWaitsLongerEachTime() {
        assertEquals(Duration.ofMinutes(10), OnAirWorker.delay(0))
        assertEquals(Duration.ofMinutes(20), OnAirWorker.delay(1))
        assertEquals(Duration.ofMinutes(320), OnAirWorker.delay(5))
        assertEquals(Duration.ofHours(6), OnAirWorker.delay(6))
        assertEquals(Duration.ofHours(6), OnAirWorker.delay(99))
    }
}
