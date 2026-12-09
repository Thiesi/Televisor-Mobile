package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiJson
import de.networkxxiii.fernseher.core.api.ApiPlanResult
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reminders come before the airings the plan puts on TV, and only while that moment is ahead. */
class RemindersTest {
    private val plan = ApiJson.decodeFromString(
        ApiPlanResult.serializer(),
        checkNotNull(javaClass.getResource("/fixtures/plan.json")).readText(),
    )

    private fun live() = plan.assignments.filter { it.option?.kind == "live" }

    @Test
    fun onePerPickOnTvAtTheChosenTime() {
        val first = live().minOf { it.option!!.start!! }
        val list = Reminders.of(plan, 10, first.minusSeconds(3600))
        assertEquals(live().map { it.event }.toSet(), list.map { it.pick }.toSet())
        val r = list.first()
        assertEquals(r.start.minusSeconds(600), r.at)
        assertEquals(list.sortedBy { it.at }, list)
        // Mediathek picks get none.
        val online = plan.assignments.filter { it.option?.kind == "mediathek" }.map { it.event }
        assertTrue(list.none { it.pick in online })
    }

    @Test
    fun noneWhenOffOrAlreadyDue() {
        val first = live().minOf { it.option!!.start!! }
        assertTrue(Reminders.of(plan, 0, first.minusSeconds(3600)).isEmpty())
        // Five minutes before the start, a ten-minute reminder is past: none for that airing.
        val late = Reminders.of(plan, 10, first.minusSeconds(300))
        assertTrue(late.none { it.start == first })
    }

    @Test
    fun storedAndReadBack() {
        val r = Reminder(1, 2, "Tatort", "Folge", "Das Erste", Instant.parse("2026-12-09T19:15:00Z"), Instant.parse("2026-12-09T20:45:00Z"), Instant.parse("2026-12-09T19:05:00Z"))
        assertEquals(listOf(r), Reminder.listFromJson(Reminder.listToJson(listOf(r))))
        assertEquals(r, Reminder.fromJson(r.toJson().toString()))
        assertTrue(Reminder.listFromJson("not json").isEmpty())
        assertTrue(Reminder.listFromJson(null).isEmpty())
        assertNull(Reminder.fromJson("{}"))
    }

    @Test
    fun theReminderTimeIsOneOfTheChoices() {
        val s = Settings()
        assertEquals(0, s.reminderMinutes.value)
        s.setReminderMinutes(15)
        assertEquals(15, s.reminderMinutes.value)
        s.setReminderMinutes(7)
        assertEquals(0, s.reminderMinutes.value)
    }

    @Test
    fun aPickExpectedInTheMediathekIsRemindedWhenItsAiringEnds() {
        val expected = plan.assignments.single { it.reason == "mediathek_expected" }
        val start = Instant.parse("2026-12-09T17:50:00Z")
        val airing = Airing(start, start.plusSeconds(3300), "das-erste")
        val list = Reminders.of(plan, 10, start.minusSeconds(3600), mapOf(expected.event to airing))
        val r = list.single { it.pick == expected.event }
        assertEquals(Reminder.Kind.Mediathek, r.kind)
        assertEquals(airing.end, r.at)
        // Without its airing (not in the cache) there is no time for it.
        assertTrue(Reminders.of(plan, 10, start.minusSeconds(3600)).none { it.pick == expected.event })
        // Shown for a day after it is due, then dropped; a TV reminder only until its airing ends.
        assertTrue(r.current(r.at.plusSeconds(3600)))
        assertTrue(!r.current(r.at.plusSeconds(2 * 86_400)))
        assertEquals(r, Reminder.fromJson(r.toJson().toString()))
    }
}
