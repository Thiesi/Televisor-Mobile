package de.networkxxiii.fernseher.core.data

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The person's settings, kept on the device: the line-up spec ([Lineup]) and the hidden genres. Every
 * change goes through here, so the flows are always current. Without [prefs] (tests) they live in memory.
 */
class Settings(private val prefs: SharedPreferences? = null) {
    private val spec = MutableStateFlow(prefs?.getString(LINEUP, null).orEmpty())
    private val hidden = MutableStateFlow(codes(prefs?.getString(HIDDEN, null).orEmpty()))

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
    }
}
