package de.networkxxiii.fernseher.core.data

/** A programme picked for the planner; [important] ones the plan keeps live where it can (the website's ★). */
data class Pick(val event: Long, val important: Boolean = false)

/** The planner's preference, as the website names it. */
enum class PlanMode(val code: String) {
    Balanced("balanced"),
    Live("live"),
    Mediathek("mediathek"),
    ;

    companion object {
        fun of(code: String?): PlanMode = entries.firstOrNull { it.code == code } ?: Balanced
    }
}

/**
 * The website's selection code (`planner.build`): programme ids in base 36, "!" after an important
 * one, joined by "." (`9ix.7!`). It is what the website keeps in its cookie and puts in a shared
 * planner link (`/planner?p=…`), so the app stores it the same way.
 */
object Selection {
    /** At most this many picks, as on the website. */
    const val MAX = 60

    private val ITEM = Regex("^([0-9a-z]{1,9})(!?)$")

    fun encode(picks: List<Pick>): String =
        picks.joinToString(".") { it.event.toString(36) + if (it.important) "!" else "" }

    /**
     * [shared] added to [own] (the website's "Add to my selection"): the own picks first, with their
     * stars; shared picks not yet in them after, in their order, with their stars; at most [MAX].
     * Also says how many shared picks didn't fit.
     */
    fun merge(own: List<Pick>, shared: List<Pick>): Pair<List<Pick>, Int> {
        val have = own.map { it.event }.toSet()
        val new = shared.filter { it.event !in have }.distinctBy { it.event }
        val room = (MAX - own.size).coerceAtLeast(0)
        return (own + new.take(room)) to (new.size - room).coerceAtLeast(0)
    }

    /** Lenient: invalid items are skipped, duplicates merged (important wins), at most [MAX]. */
    fun decode(s: String?): List<Pick> {
        val out = LinkedHashMap<Long, Boolean>()
        for (item in s.orEmpty().lowercase().split('.')) {
            val m = ITEM.matchEntire(item.trim()) ?: continue
            val id = m.groupValues[1].toLong(36)
            out[id] = (out[id] ?: false) || m.groupValues[2].isNotEmpty()
            if (out.size >= MAX) break
        }
        return out.map { (id, important) -> Pick(id, important) }
    }
}
