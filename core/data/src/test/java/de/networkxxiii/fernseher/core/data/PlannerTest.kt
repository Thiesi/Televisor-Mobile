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
    @Volatile private var answer = plan

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                bodies += request.body?.utf8().orEmpty()
                return MockResponse.Builder().code(200).body(answer).build()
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
    fun newProgrammeDataThatMovesAPlannedAiringIsNotedUntilDismissed() = runTest {
        planner.setPicked(1, true)
        fun answer(start: String) = """{"assignments":[{"event":1,"title":"Tatort","reason":"as_selected",""" +
            """"option":{"kind":"live","start":"$start","end":"2026-12-09T21:45:00Z","event":1,"channels":["das-erste"]}}]}"""
        answer = answer("2026-12-09T20:15:00Z")
        planner.current()
        assertTrue(planner.changes.first().isEmpty())
        // The next programme data has it a quarter of an hour later.
        epg.value = now.plusSeconds(3600)
        answer = answer("2026-12-09T20:30:00Z")
        planner.current()
        val moved = PlanChange(1, "Tatort", PlanChange.Kind.Moved, Instant.parse("2026-12-09T20:15:00Z"), Instant.parse("2026-12-09T20:30:00Z"), listOf("das-erste"), was = 1)
        assertEquals(listOf(moved), planner.changes.first())
        // Back at 20:15 with the data after that: nothing left to tell.
        epg.value = now.plusSeconds(1800)
        answer = answer("2026-12-09T20:15:00Z")
        planner.current()
        assertTrue(planner.changes.first().isEmpty())
        epg.value = now.plusSeconds(2700)
        answer = answer("2026-12-09T20:30:00Z")
        planner.current()
        assertEquals(listOf(moved), planner.changes.first())
        planner.dismissChanges()
        assertTrue(planner.changes.first().isEmpty())
        // A pick taken out takes its change with it.
        epg.value = now.plusSeconds(7200)
        answer = answer("2026-12-09T20:45:00Z")
        planner.current()
        assertEquals(1, planner.changes.first().size)
        planner.setPicked(1, false)
        assertTrue(planner.changes.first().isEmpty())
    }

    @Test
    fun severalPicksGoInOneChange() = runTest {
        planner.setPicked(1, true)
        planner.setPicked(2, true)
        planner.setImportant(3, true)
        planner.removeAll(setOf(1L, 3L, 99L))
        assertEquals(listOf(Pick(2)), planner.picks.value)
        // Nothing of them picked: nothing changes.
        planner.removeAll(setOf(1L))
        assertEquals(listOf(Pick(2)), planner.picks.value)
    }

    @Test
    fun onlyPicksTakenOutKeepTheLastPlanInPlaceWhileItIsAskedAgain() = runTest {
        planner.setPicked(1, true)
        planner.setPicked(2, true)
        planner.setPicked(3, true)
        val before = (planner.current() as CurrentPlan.Known).plan
        // Two taken out: the plan for all three stays on hand until the new one is in.
        planner.removeAll(setOf(2L, 3L))
        val removing = planner.state.first() as PlanState.Loading
        assertNull(removing.last)
        assertEquals(before.key, removing.kept?.key)
        // Starred, added or another mode: not the same plan minus some rows, so nothing is kept.
        planner.setImportant(1, true)
        assertNull((planner.state.first() as PlanState.Loading).kept)
        planner.setImportant(1, false)
        planner.setPicked(4, true)
        assertNull((planner.state.first() as PlanState.Loading).kept)
        planner.setPicked(4, false)
        planner.setMode(PlanMode.entries.first { it != planner.mode.value })
        assertNull((planner.state.first() as PlanState.Loading).kept)
    }

    @Test
    fun aPickTakenOutOfflineLeavesTheRestOfThePlanToDrawThenAsksAgain() = runTest {
        planner.setPicked(1, true)
        planner.setPicked(2, true)
        answer = """{"assignments":[{"event":1,"title":"Tatort","reason":"as_selected",""" +
            """"option":{"kind":"live","start":"2026-12-09T20:15:00Z","end":"2026-12-09T21:45:00Z","event":1,"channels":["das-erste"]}},""" +
            """{"event":2,"title":"Doku","reason":"overlap","option":null}],"conflicts":[[1,2]]}"""
        planner.current()
        // The widget's ✕ on 2 with no network.
        planner.keepStoredWithout(2)
        planner.setPicked(2, false)
        server.close()
        val offline = planner.current() as CurrentPlan.Known
        assertEquals(listOf(1L), offline.plan.result.assignments.map { it.event })
        assertTrue(offline.plan.result.conflicts.isEmpty())
        // Not the server's plan for these picks: asked again when online, and a move for the removal is no news.
        assertEquals(null, offline.plan.epg)
        assertTrue(planner.changes.first().isEmpty())
    }

    @Test
    fun aPickMovedForAnAddedPickIsNoNewsButADroppedAiringStillIs() = runTest {
        // The airings on the device: Tatort's stays at 20:15 in the new data, until it is dropped.
        val airings = mutableMapOf(1L to Instant.parse("2026-12-09T20:15:00Z"))
        planner = Planner(
            FernseherApi(OkHttpClient(), server.url("/api/v1/")), settings, rows, epg,
            Clock.fixed(now, ZoneOffset.UTC), PlanStore.Memory(),
        ) { airings[it] }
        planner.setPicked(1, true)
        answer = """{"assignments":[{"event":1,"title":"Tatort","reason":"as_selected",""" +
            """"option":{"kind":"live","start":"2026-12-09T20:15:00Z","end":"2026-12-09T21:45:00Z","event":1,"channels":["das-erste"]}}]}"""
        planner.current()
        // A second pick at the same time, with newer programme data: Tatort goes to the Mediathek
        // because of the pick, not because the data moved it.
        val withSecond = """{"assignments":[{"event":1,"title":"Tatort","reason":"overlap",""" +
            """"option":{"kind":"mediathek","event":1}},""" +
            """{"event":2,"title":"Doku","reason":"as_selected","option":{"kind":"live","start":"2026-12-09T20:15:00Z",""" +
            """"end":"2026-12-09T21:00:00Z","event":2,"channels":["zdf"]}}]}"""
        epg.value = now.plusSeconds(3600)
        answer = withSecond
        planner.setPicked(2, true)
        planner.current()
        assertTrue(planner.changes.first().isEmpty())
        // Taken out again, and this time the new data has dropped Tatort's airing: that is news.
        planner.setPicked(2, false)
        answer = """{"assignments":[{"event":1,"title":"Tatort","reason":"as_selected",""" +
            """"option":{"kind":"live","start":"2026-12-09T20:15:00Z","end":"2026-12-09T21:45:00Z","event":1,"channels":["das-erste"]}}]}"""
        planner.current()
        airings.remove(1L)
        epg.value = now.plusSeconds(7200)
        answer = withSecond
        planner.setPicked(2, true)
        planner.current()
        assertEquals(listOf(PlanChange.Kind.Mediathek), planner.changes.first().map { it.kind })
    }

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
