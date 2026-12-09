package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.FernseherApi
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Collections
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The planner asks the server for the plan of the picks and keeps the last one for offline use. */
class PlannerTest {
    private val now = Instant.parse("2026-12-09T12:00:00Z")
    private val server = MockWebServer()
    private val bodies: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val settings = Settings()
    private val rows = MutableStateFlow(emptyList<LineupRow>())
    private val epg = MutableStateFlow<Instant?>(now)
    private lateinit var planner: Planner

    private val plan = checkNotNull(javaClass.getResource("/fixtures/plan.json")).readText()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                bodies += request.body?.utf8().orEmpty()
                return MockResponse.Builder().code(200).body(plan).build()
            }
        }
        server.start()
        planner = Planner(
            FernseherApi(OkHttpClient(), server.url("/api/v1/")), settings, rows, epg,
            Clock.fixed(now, ZoneOffset.UTC), PlanStore.Memory(),
        )
    }

    @After
    fun tearDown() = server.close()

    private suspend fun settled() = planner.state.first { it !is PlanState.Loading }

    @Test
    fun withoutPicksThereIsNothingToAsk() = runTest {
        assertEquals(PlanState.Empty, planner.state.first())
        assertTrue(bodies.isEmpty())
    }

    @Test
    fun picksArePlannedWithTheHiddenChannelsSkipped() = runTest {
        val ndr = LineupEntry("ndr-fs-hh", "ndr-fs-nds", "NDR", 2, listOf(Variant("ndr-fs-nds", "NDR Niedersachsen"), Variant("ndr-fs-hh", "NDR Hamburg")))
        rows.value = listOf(LineupRow(LineupEntry("zdf", "zdf", "ZDF", 1), false), LineupRow(ndr, true))
        planner.setPicked(2936, true)
        planner.setImportant(19073, true) // not picked yet: the star picks it
        planner.setMode(PlanMode.Live)

        val ready = settled() as PlanState.Ready
        assertEquals(listOf(listOf(2936L, 19073L)), ready.plan.result.conflicts)
        assertEquals(now, ready.plan.time)
        assertEquals(
            """{"picks":[{"event":2936},{"event":19073,"important":true}],"mode":"live","skip_channels":["ndr-fs-hh","ndr-fs-nds"]}""",
            bodies.last(),
        )
        assertEquals("29k.ept!", Selection.encode(settings.picks.value))
    }

    @Test
    fun withoutAConnectionTheLastPlanForTheSamePicksStays() = runTest {
        planner.setPicked(2936, true)
        val ready = settled() as PlanState.Ready
        server.close()

        planner.retry()
        val failed = settled() as PlanState.Failed
        assertEquals(SyncError.Offline, failed.error)
        assertEquals(ready.plan, failed.last)

        // Other picks: the old plan no longer fits them.
        planner.setPicked(194, true)
        assertNull((settled() as PlanState.Failed).last)
    }

    @Test
    fun newProgrammeDataAsksAgain() = runTest {
        planner.setPicked(2936, true)
        settled()
        val asked = bodies.size
        epg.value = now.plusSeconds(3600)
        planner.state.first { it is PlanState.Ready && bodies.size > asked }
    }

    @Test
    fun atMostSixtyPicks() {
        (1L..65L).forEach { planner.setPicked(it, true) }
        assertEquals(Selection.MAX, settings.picks.value.size)
        planner.setPicked(5, false)
        assertEquals(Selection.MAX - 1, settings.picks.value.size)
        planner.clear()
        assertTrue(settings.picks.value.isEmpty())
    }

    @Test
    fun theBackgroundUsesTheStoredPlanUntilTheDataChanges() = runTest {
        assertEquals(CurrentPlan.NoPicks, planner.current())
        planner.setPicked(2936, true)
        val first = planner.current() as CurrentPlan.Known
        assertEquals(1, bodies.size)
        assertEquals(now.epochSecond, first.plan.epg)
        // Same picks, same programme data: no new request.
        assertEquals(first, planner.current())
        assertEquals(1, bodies.size)
        // New programme data: asked again.
        epg.value = now.plusSeconds(3600)
        planner.current()
        assertEquals(2, bodies.size)
    }

    @Test
    fun offlineTheBackgroundKeepsTheStoredPlanForTheSamePicks() = runTest {
        planner.setPicked(2936, true)
        val known = planner.current() as CurrentPlan.Known
        server.close()
        epg.value = now.plusSeconds(3600)
        assertEquals(known, planner.current())
        planner.setPicked(194, true)
        assertEquals(CurrentPlan.Unknown, planner.current())
    }
}
