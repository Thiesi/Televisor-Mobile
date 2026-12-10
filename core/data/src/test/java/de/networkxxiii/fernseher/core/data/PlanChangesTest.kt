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

    private fun plan(epg: Long, vararg list: ApiAssignment) = SavedPlan("k", ApiPlanResult(list.toList()), now.epochSecond, epg)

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
                PlanChange(1, "P1", PlanChange.Kind.Moved, t("20:15"), t("20:30"), listOf("zdf")),
                PlanChange(2, "P2", PlanChange.Kind.Mediathek, t("21:00")),
                PlanChange(3, "P3", PlanChange.Kind.Unplanned, t("22:00")),
            ),
            PlanChanges.between(old, new, now),
        )
    }

    @Test
    fun anotherAiringAtTheSameTimeIsAMove() {
        val old = plan(1, a(1, live(1, "20:15")))
        val new = plan(2, a(1, live(1, "20:15", airing = 9, channel = "3sat"), "parallel"))
        assertEquals(listOf(PlanChange(1, "P1", PlanChange.Kind.Moved, t("20:15"), t("20:15"), listOf("3sat"))), PlanChanges.between(old, new, now))
    }

    @Test
    fun theSameDataOtherPicksAnAiringUnderWayOrAMediathekOptionChangeNothing() {
        val old = plan(1, a(1, live(1, "11:30")), a(2, ApiPlanOption("mediathek", null, null, null, emptyList()), "mediathek"))
        val new = plan(2, a(1, live(1, "13:00")), a(2, live(2, "20:00"), "rerun"))
        // 1 began before now (time moves the plan on); 2 was a Mediathek option.
        assertTrue(PlanChanges.between(old, new, now).isEmpty())
        // The same programme data: nothing moved.
        assertTrue(PlanChanges.between(plan(1, a(1, live(1, "20:15"))), plan(1, a(1, live(1, "20:30"))), now).isEmpty())
        // Other picks: the person changed the plan, not the programme data.
        assertTrue(PlanChanges.between(plan(1, a(1, live(1, "20:15"))), plan(2, a(1, live(1, "20:30"))).copy(key = "other"), now).isEmpty())
    }

    @Test
    fun mergingKeepsTheFirstKnownTimeAndDropsUndoneUnpickedAndOldChanges() {
        val first = PlanChange(1, "P1", PlanChange.Kind.Moved, t("20:15"), t("20:30"))
        val again = PlanChange(1, "P1", PlanChange.Kind.Moved, t("20:30"), t("20:45"))
        assertEquals(listOf(again.copy(from = t("20:15"))), PlanChanges.merge(listOf(first), listOf(again), setOf(1), now))
        // Moved back to where it was: nothing to tell.
        val back = PlanChange(1, "P1", PlanChange.Kind.Moved, t("20:30"), t("20:15"))
        assertTrue(PlanChanges.merge(listOf(first), listOf(back), setOf(1), now).isEmpty())
        // No longer picked.
        assertTrue(PlanChanges.merge(listOf(first), emptyList(), emptySet(), now).isEmpty())
        // Long past: more than 12 hours after its time.
        assertTrue(PlanChanges.merge(listOf(first), emptyList(), setOf(1), t("20:30").plusSeconds(13 * 3600)).isEmpty())
    }

    @Test
    fun storedAsJson() {
        val list = listOf(
            PlanChange(1, "Tatort", PlanChange.Kind.Moved, t("20:15"), t("20:30"), listOf("das-erste", "one")),
            PlanChange(2, "Doku", PlanChange.Kind.Unplanned, t("22:00")),
        )
        assertEquals(list, PlanChange.listFromJson(PlanChange.listToJson(list)))
        assertTrue(PlanChange.listFromJson("{broken").isEmpty())
        assertTrue(PlanChange.listFromJson(null).isEmpty())
    }
}
