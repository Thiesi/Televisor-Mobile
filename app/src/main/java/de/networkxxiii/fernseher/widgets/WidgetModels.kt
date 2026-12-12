package de.networkxxiii.fernseher.widgets

import de.networkxxiii.fernseher.core.api.ApiPlanResult
import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.Formats
import de.networkxxiii.fernseher.core.data.LineupEntry
import de.networkxxiii.fernseher.core.data.NowAndNext
import de.networkxxiii.fernseher.core.data.Programme
import de.networkxxiii.fernseher.core.data.nowAndNext
import java.time.Instant

/** What the "now and next" widget shows at [now]: one row per chosen channel; empty while the cache holds no data. */
data class NowWidgetModel(
    val now: Instant,
    val rows: List<NowAndNext>,
    /** Genre code to its colour (`#rrggbb`), for the coloured edge; only the five coloured genres. */
    val colours: Map<String, String> = emptyMap(),
) {
    /**
     * When one of the first [shown] rows changes: a programme ends (a hidden one too) or, in a
     * gap, the next one starts. Rows the widget has no room for don't count.
     */
    fun nextChange(shown: Int = rows.size): Instant? =
        rows.take(shown).flatMap { listOfNotNull(it.current?.end, it.hiddenUntil, it.next?.start) }.filter { it.isAfter(now) }.minOrNull()

    companion object {
        /** At most this many channels: more never fit, and each one adds updates. */
        const val MAX_ROWS = 8

        /**
         * The rows for the channels chosen for the widget ([chosen], channel keys in their order), or
         * the first channels of the line-up when none are chosen (or none of them is in it any more).
         */
        fun of(
            now: Instant,
            lineup: List<LineupEntry>,
            programmes: List<Programme>,
            hidden: Set<String>,
            chosen: List<String>,
            colours: Map<String, String> = emptyMap(),
        ): NowWidgetModel {
            val byKey = lineup.associateBy { it.key }
            val picked = chosen.mapNotNull { byKey[it] }.ifEmpty { lineup }.take(MAX_ROWS)
            return NowWidgetModel(now, nowAndNext(picked, programmes, now, hidden), colours)
        }
    }
}

/** A planned airing in the "my picks" widget. */
/** One planned airing: [event] the airing (its page opens), [pick] the pick it is for (what ✕ removes). */
data class PickItem(val event: Long, val title: String, val channel: String, val start: Instant, val end: Instant, val pick: Long = event) {
    fun onAir(now: Instant) = !start.isAfter(now) && end.isAfter(now)
}

/** What the "my picks" widget shows at [now]. */
data class PicksWidgetModel(
    val now: Instant,
    val state: State,
    /** The airings the plan puts on TV that haven't ended, in time order. */
    val items: List<PickItem> = emptyList(),
    /** How many picks the plan has for the Mediathek. */
    val mediathek: Int = 0,
) {
    enum class State {
        /** Nothing picked. */
        NoPicks,

        /** Picks, but no plan for them yet (never online since they changed). */
        Unknown,
        Ready,
    }

    /**
     * When the list changes: an airing starts (its lamp lights) or ends (it leaves); and at
     * midnight in Berlin, when "Tomorrow" becomes "Today".
     */
    fun nextChange(): Instant? {
        val midnight = Formats.calendarDay(now).plusDays(1).atStartOfDay(BroadcastDay.BERLIN).toInstant()
        val times = items.flatMap { listOf(it.start, it.end) } + listOfNotNull(midnight.takeIf { items.isNotEmpty() })
        return times.filter { it.isAfter(now) }.minOrNull()
    }

    companion object {
        /** The widget's list from a plan; [names] gives channels' names by slug. */
        fun of(now: Instant, plan: ApiPlanResult, names: Map<String, String>): PicksWidgetModel {
            val items = plan.assignments.mapNotNull { a ->
                val o = a.option?.takeIf { it.kind == "live" } ?: return@mapNotNull null
                val start = o.start ?: return@mapNotNull null
                val end = o.end?.takeIf { it.isAfter(now) } ?: return@mapNotNull null
                val slug = o.channels.firstOrNull().orEmpty()
                PickItem(o.event ?: a.event, a.title, names[slug] ?: slug, start, end, pick = a.event)
            }.sortedBy { it.start }
            val mediathek = plan.assignments.count { it.option?.kind == "mediathek" }
            return PicksWidgetModel(now, State.Ready, items, mediathek)
        }
    }
}
