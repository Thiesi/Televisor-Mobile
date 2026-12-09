package de.networkxxiii.fernseher.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** The website's selection code (`tests/test_planner_db.py::test_selection_roundtrip_and_leniency`). */
class SelectionTest {
    @Test
    fun roundTripAndLeniency() {
        val picks = listOf(Pick(12345), Pick(7, important = true), Pick(2_000_000_000))
        val s = Selection.encode(picks)
        assertEquals("9ix.7!.x2qxvk", s)
        assertEquals(picks, Selection.decode(s))
        assertEquals(listOf(Pick(12345), Pick(7, important = true)), Selection.decode("9IX..bad-item.7!.7.zzzzzzzzzz"))
        assertEquals(emptyList<Pick>(), Selection.decode(null))
        assertEquals(60, Selection.decode((1..199).joinToString(".")).size)
    }

    @Test
    fun settingsKeepPicksAndModeOnce() {
        val settings = Settings()
        settings.setPicks(listOf(Pick(1), Pick(2), Pick(1, important = true)) + (3L..80L).map { Pick(it) })
        assertEquals(Selection.MAX, settings.picks.value.size)
        assertEquals(listOf(1L, 2L, 3L), settings.picks.value.take(3).map { it.event })
        settings.setPlanMode(PlanMode.Mediathek)
        assertEquals(PlanMode.Mediathek, settings.planMode.value)
        assertEquals(PlanMode.Balanced, PlanMode.of("nonsense"))
    }
}
