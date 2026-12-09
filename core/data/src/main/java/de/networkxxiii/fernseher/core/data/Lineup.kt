package de.networkxxiii.fernseher.core.data

import java.time.Instant

/**
 * One channel as the user's line-up shows it: [name] is the channel's (as the website's guide shows it,
 * "NDR" for every NDR variant); [slug] is the regional variant in use; [variants] are all of its
 * variants, the one in use first (search and the planner cover them all, as on the website).
 */
data class LineupEntry(
    val key: String,
    val slug: String,
    val name: String,
    val number: Int,
    val variants: List<Variant> = listOf(Variant(slug, name)),
)

/** A channel of the line-up in the settings: shown or hidden. */
data class LineupRow(val entry: LineupEntry, val hidden: Boolean)

/**
 * The line-up, the website's way (`epg.lineup`): a person's line-up is a short spec, the slug of the
 * variant in use per channel in their order, "!" before a hidden one, joined by "." (for example
 * `das-erste.zdf.ndr-fs-nds.!kika`). Channels it does not name (new ones) follow in the default order,
 * shown. The default line-up is the empty spec.
 */
object Lineup {
    const val SPEC_MAX = 2000

    /** The default line-up: every channel in the API's order, each with its default variant. */
    fun default(channels: List<Channel>): List<LineupEntry> = personal(channels, "")

    /** The shown channels in the person's order, with their variants, numbered from 01. */
    fun personal(channels: List<Channel>, spec: String): List<LineupEntry> =
        arrange(channels, spec).filterNot { it.hidden }.mapIndexed { i, r -> r.entry.copy(number = i + 1) }

    /** Every channel as shown or hidden, in the person's order, with the variant in use first. */
    fun arrange(channels: List<Channel>, spec: String): List<LineupRow> {
        val entries = channels.mapNotNull { c ->
            val v = c.variants.firstOrNull() ?: return@mapNotNull null
            LineupEntry(c.key, v.slug, c.name, c.number, c.variants)
        }
        val bySlug = entries.flatMap { e -> e.variants.map { it.slug to e } }.toMap()
        val placed = mutableListOf<LineupRow>()
        val used = mutableSetOf<String>()
        for ((slug, hidden) in parseSpec(spec)) {
            val e = bySlug[slug] ?: continue
            if (!used.add(e.key)) continue
            val chosen = e.variants.first { it.slug == slug }
            placed += LineupRow(e.copy(slug = slug, variants = listOf(chosen) + (e.variants - chosen)), hidden)
        }
        return placed + entries.filter { it.key !in used }.map { LineupRow(it, false) }
    }

    /** The spec of [rows]; empty when they are the default line-up. */
    fun specOf(channels: List<Channel>, rows: List<LineupRow>): String {
        val items = rows.map { it.entry.slug to it.hidden }
        val default = arrange(channels, "").map { it.entry.slug to false }
        return if (items == default) "" else encodeSpec(items)
    }

    /** [(slug, hidden)] from a spec; junk is dropped. */
    fun parseSpec(spec: String): List<Pair<String, Boolean>> = spec.take(SPEC_MAX).split('.').mapNotNull { tok ->
        val hidden = tok.startsWith("!")
        val slug = if (hidden) tok.drop(1) else tok
        if (slug.isNotEmpty() && slug.length <= 60 && slug.all { it.isLetterOrDigit() || it == '-' }) slug to hidden else null
    }

    fun encodeSpec(items: List<Pair<String, Boolean>>): String =
        items.joinToString(".") { (slug, hidden) -> (if (hidden) "!" else "") + slug }.take(SPEC_MAX)

    /** The website's settings form: moves [key] one place up or down (hidden channels included). */
    fun move(rows: List<LineupRow>, key: String, up: Boolean): List<LineupRow> {
        val i = rows.indexOfFirst { it.entry.key == key }
        val j = if (up) i - 1 else i + 1
        if (i < 0 || j !in rows.indices) return rows
        return rows.toMutableList().apply { this[i] = this[j].also { this[j] = this[i] } }
    }

    /** Shows or hides [key]; at least one channel stays shown. */
    fun show(rows: List<LineupRow>, key: String, shown: Boolean): List<LineupRow> {
        val out = rows.map { if (it.entry.key == key) it.copy(hidden = !shown) else it }
        return if (out.all { it.hidden }) rows else out
    }

    /** Puts [slug] in use for its channel. */
    fun useVariant(rows: List<LineupRow>, key: String, slug: String): List<LineupRow> = rows.map { r ->
        val chosen = r.entry.variants.firstOrNull { it.slug == slug }
        if (r.entry.key != key || chosen == null) r
        else r.copy(entry = r.entry.copy(slug = slug, name = chosen.name, variants = listOf(chosen) + (r.entry.variants - chosen)))
    }
}

/**
 * What a channel shows now and what comes next. [current] is null in a gap in the data, or when what
 * runs is of a hidden genre ([hiddenNow]).
 */
data class NowAndNext(
    val channel: LineupEntry,
    val current: Programme?,
    val next: Programme?,
    val hiddenNow: Boolean = false,
    /** When the hidden programme running now ends (a widget changes then). */
    val hiddenUntil: java.time.Instant? = null,
)

/**
 * Now and next for each channel of the line-up, from programmes sorted by channel and start (as the
 * cache delivers them). "Next" is the first programme that starts at or after the current one ends, or
 * after [now] in a gap.
 */
fun nowAndNext(
    lineup: List<LineupEntry>,
    programmes: List<Programme>,
    now: Instant,
    hidden: Set<String> = emptySet(),
): List<NowAndNext> {
    val byChannel = programmes.groupBy { it.channel }
    return lineup.map { entry ->
        val list = byChannel[entry.slug].orEmpty().sortedBy { it.start }
        val current = list.lastOrNull { it.isOnAir(now) }
        val after = current?.end ?: now
        // Hidden genres drop out, as from lists: "next" is the next programme that is not hidden.
        val next = list.firstOrNull { !it.start.isBefore(after) && it != current && !Filters.hidden(it, hidden) }
        val hiddenNow = current != null && Filters.hidden(current, hidden)
        NowAndNext(entry, current.takeUnless { hiddenNow }, next, hiddenNow, current?.end?.takeIf { hiddenNow })
    }
}
