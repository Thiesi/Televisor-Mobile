package de.networkxxiii.fernseher.core.data

import java.time.Instant

/** One channel as the user's line-up shows it: [slug] is the regional variant in use. */
data class LineupEntry(val key: String, val slug: String, val name: String, val number: Int)

object Lineup {
    /** The default line-up: every channel in the API's order, each with its default variant. */
    fun default(channels: List<Channel>): List<LineupEntry> = channels.mapNotNull { c ->
        val variant = c.variants.firstOrNull() ?: return@mapNotNull null
        LineupEntry(c.key, variant.slug, variant.name, c.number)
    }
}

/** What a channel shows now and what comes next. [current] is null in a gap in the data. */
data class NowAndNext(val channel: LineupEntry, val current: Programme?, val next: Programme?)

/**
 * Now and next for each channel of the line-up, from programmes sorted by channel and start (as the
 * cache delivers them). "Next" is the first programme that starts at or after the current one ends, or
 * after [now] in a gap.
 */
fun nowAndNext(lineup: List<LineupEntry>, programmes: List<Programme>, now: Instant): List<NowAndNext> {
    val byChannel = programmes.groupBy { it.channel }
    return lineup.map { entry ->
        val list = byChannel[entry.slug].orEmpty().sortedBy { it.start }
        val current = list.lastOrNull { it.isOnAir(now) }
        val after = current?.end ?: now
        val next = list.firstOrNull { !it.start.isBefore(after) && it != current }
        NowAndNext(entry, current, next)
    }
}
