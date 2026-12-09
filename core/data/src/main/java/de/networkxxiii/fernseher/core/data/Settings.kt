package de.networkxxiii.fernseher.core.data

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The person's settings, kept on the device: the line-up spec ([Lineup]), the hidden genres, the
 * planner's picks ([Selection]), its preference and the reminders. Every change goes through here, so the flows are
 * always current. Without [prefs] (tests) they live in memory.
 */
class Settings(private val prefs: SharedPreferences? = null) {
    private val spec = MutableStateFlow(prefs?.getString(LINEUP, null).orEmpty())
    private val hidden = MutableStateFlow(codes(prefs?.getString(HIDDEN, null).orEmpty()))
    private val selection = MutableStateFlow(Selection.decode(prefs?.getString(PICKS, null)))
    private val mode = MutableStateFlow(PlanMode.of(prefs?.getString(MODE, null)))
    private val lead = MutableStateFlow(prefs?.getInt(REMINDER, 0)?.takeIf { it in REMINDER_CHOICES } ?: 0)

    /** Minutes before a planned airing that a reminder comes; 0 is off (the default). */
    val reminderMinutes: StateFlow<Int> = lead.asStateFlow()

    fun setReminderMinutes(value: Int) {
        val v = value.takeIf { it in REMINDER_CHOICES } ?: 0
        lead.value = v
        prefs?.edit()?.apply { if (v == 0) remove(REMINDER) else putInt(REMINDER, v) }?.apply()
    }

    /** The planner's picks, in the order they were picked. */
    val picks: StateFlow<List<Pick>> = selection.asStateFlow()

    val planMode: StateFlow<PlanMode> = mode.asStateFlow()

    fun setPicks(value: List<Pick>) {
        val list = value.distinctBy { it.event }.take(Selection.MAX)
        selection.value = list
        prefs?.edit()?.apply { if (list.isEmpty()) remove(PICKS) else putString(PICKS, Selection.encode(list)) }?.apply()
    }

    fun setPlanMode(value: PlanMode) {
        mode.value = value
        prefs?.edit()?.apply { if (value == PlanMode.Balanced) remove(MODE) else putString(MODE, value.code) }?.apply()
    }

    val lineupSpec: StateFlow<String> = spec.asStateFlow()

    /** Genre codes whose programmes are left out of lists and leave a gap in the grid. */
    val hiddenGenres: StateFlow<Set<String>> = hidden.asStateFlow()

    fun setLineup(value: String) {
        spec.value = value
        prefs?.edit()?.apply { if (value.isEmpty()) remove(LINEUP) else putString(LINEUP, value) }?.apply()
    }

    fun setHiddenGenres(value: Set<String>) {
        hidden.value = value
        prefs?.edit()?.apply { if (value.isEmpty()) remove(HIDDEN) else putString(HIDDEN, value.sorted().joinToString(",")) }?.apply()
    }

    private fun codes(s: String): Set<String> = s.split(',').filter { it.isNotEmpty() }.toSet()

    companion object {
        /** The file backup covers (the cache is not backed up: the next sync refills it). */
        const val FILE = "settings"
        private const val LINEUP = "lineup"
        private const val HIDDEN = "hidden_genres"
        private const val PICKS = "picks"
        private const val MODE = "plan_mode"
        private const val REMINDER = "reminder_minutes"

        /** The reminder choices, in minutes before; 0 is off. */
        val REMINDER_CHOICES = listOf(0, 5, 10, 15, 30)
    }
}
