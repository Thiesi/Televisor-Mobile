package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiAssignment
import de.networkxxiii.fernseher.core.api.ApiPlanOption
import de.networkxxiii.fernseher.core.api.ApiPlanResult
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** New programme data that moves or drops a planned airing is noticed; time passing is not. */
class PlanChangesTest {
    private val now = Instant.parse("2026-12-09T12:00:00Z")
    private fun t(hm: String) = Instant.parse("2026-12-09T${hm}:00Z")

    private fun live(event: Long, start: String, airing: Long = event, channel: String = "zdf") =
        ApiPlanOption("live", t(start), t(start).plusSeconds(3600), airing, listOf(channel))

    private fun a(event: Long, option: ApiPlanOption?, reason: String = "as_selected") = ApiAssignment(event, "P$event", reason = reason, option = option)

    private fun plan(epg: Long, vararg list: ApiAssignment) = SavedPlan("1.2.3.4|balanced|", ApiPlanResult(list.toList()), now.epochSecond, epg)

    @Test
    fun aMovedAiringAMediathekOnlyPickAndAnUnplannablePickAreFound() {
        val old = plan(1, a(1, live(1, "20:15")), a(2, live(2, "21:00")), a(3, live(3, "22:00")), a(4, live(4, "23:00")))
        val new = plan(
            2,
            a(1, live(1, "20:30")),
            a(2, ApiPlanOption("mediathek", null, null, null, emptyList(), media = 7), "mediathek"),
            a(3, null, "unplanned"),
            a(4, live(4, "23:00")),
        )
        assertEquals(
            listOf(
                PlanChange(1, "P1", PlanChange.Kind.Moved, t("20:15"), t("20:30"), listOf("zdf"), was = 1),
                PlanChange(2, "P2", PlanChange.Kind.Mediathek, t("21:00"), was = 2),
                PlanChange(3, "P3", PlanChange.Kind.Unplanned, t("22:00"), was = 3),
            ),
            PlanChanges.between(old, new, now),
        )
    }

    @Test
    fun anotherAiringAtTheSameTimeIsAMoveAndIsKept() {
        val old = plan(1, a(1, live(1, "20:15")))
        val new = plan(2, a(1, live(1, "20:15", airing = 9, channel = "3sat"), "parallel"))
        val moved = PlanChange(1, "P1", PlanChange.Kind.Moved, t("20:15"), t("20:15"), listOf("3sat"), was = 1)
        assertEquals(listOf(moved), PlanChanges.between(old, new, now))
        assertEquals(listOf(moved), PlanChanges.merge(emptyList(), listOf(moved), new, setOf(1), now))
    }

    @Test
    fun aChangeGoesWhenThePickIsBackOnItsAiring() {
        val gone = PlanChange(1, "P1", PlanChange.Kind.Unplanned, t("20:15"), was = 1)
        // The next programme data has it again, at the same airing: nothing left to tell.
        assertTrue(PlanChanges.merge(listOf(gone), emptyList(), plan(3, a(1, live(1, "20:15"))), setOf(1), now).isEmpty())
        // Another airing at that time is still a change.
        val other = plan(3, a(1, live(1, "20:15", airing = 9)))
        assertEquals(listOf(gone), PlanChanges.merge(listOf(gone), emptyList(), other, setOf(1), now))
    }

    @Test
    fun picksAddedMeanwhileDontHideAMoveButAnotherModeDoes() {
        val old = plan(1, a(1, live(1, "20:15")))
        val more = plan(2, a(1, live(1, "20:30")), a(5, live(5, "21:00"))).copy(key = "1.5|balanced|")
        assertEquals(listOf(1L), PlanChanges.between(old, more, now).map { it.event })
        assertTrue(PlanChanges.between(old, more.copy(key = "1.5|live|"), now).isEmpty())
    }

    @Test
    fun theSameDataOtherPicksAnAiringUnderWayOrAMediathekOptionChangeNothing() {
        val old = plan(1, a(1, live(1, "11:30")), a(2, ApiPlanOption("mediathek", null, null, null, emptyList()), "mediathek"))
        val new = plan(2, a(1, live(1, "13:00")), a(2, live(2, "20:00"), "rerun"))
        // 1 began before now (time moves the plan on); 2 was a Mediathek option.
        assertTrue(PlanChanges.between(old, new, now).isEmpty())
        // The same programme data: nothing moved.
        assertTrue(PlanChanges.between(plan(1, a(1, live(1, "20:15"))), plan(1, a(1, live(1, "20:30"))), now).isEmpty())
    }

    @Test
    fun mergingKeepsTheFirstKnownAiringAndDropsUndoneUnpickedAndOldChanges() {
        val first = PlanChange(1, "P1", PlanChange.Kind.Moved, t("20:15"), t("20:30"), was = 1)
        val again = PlanChange(1, "P1", PlanChange.Kind.Moved, t("20:30"), t("20:45"), was = 8)
        val at2045 = plan(3, a(1, live(1, "20:45", airing = 8)))
        assertEquals(listOf(again.copy(from = t("20:15"), was = 1)), PlanChanges.merge(listOf(first), listOf(again), at2045, setOf(1), now))
        // Moved back to the airing it was on: nothing to tell.
        val back = PlanChange(1, "P1", PlanChange.Kind.Moved, t("20:30"), t("20:15"), was = 8)
        assertTrue(PlanChanges.merge(listOf(first), listOf(back), plan(4, a(1, live(1, "20:15"))), setOf(1), now).isEmpty())
        // No longer picked.
        assertTrue(PlanChanges.merge(listOf(first), emptyList(), at2045, emptySet(), now).isEmpty())
        // Long past: more than 12 hours after its time.
        assertTrue(PlanChanges.merge(listOf(first), emptyList(), at2045, setOf(1), t("20:30").plusSeconds(13 * 3600)).isEmpty())
    }

    @Test
    fun storedAsJson() {
        val list = listOf(
            PlanChange(1, "Tatort", PlanChange.Kind.Moved, t("20:15"), t("20:30"), listOf("das-erste", "one"), was = 4),
            PlanChange(2, "Doku", PlanChange.Kind.Unplanned, t("22:00")),
        )
        assertEquals(list, PlanChange.listFromJson(PlanChange.listToJson(list)))
        assertTrue(PlanChange.listFromJson("{broken").isEmpty())
        assertTrue(PlanChange.listFromJson(null).isEmpty())
    }
}
