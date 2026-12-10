package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiJson
import java.time.Duration
import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * A pick whose planned airing changed under it after new programme data: moved to another time or
 * airing ([Kind.Moved], [to] and [channels] say where), now only planned in the Mediathek, or no
 * longer plannable at all. [from] is the start the person last knew, [was] the airing it belonged to
 * (null in changes stored before it was kept).
 */
data class PlanChange(
    val event: Long,
    val title: String,
    val kind: Kind,
    val from: Instant,
    val to: Instant? = null,
    val channels: List<String> = emptyList(),
    val was: Long? = null,
) {
    enum class Kind { Moved, Mediathek, Unplanned }

    fun toJson(): JsonObject = buildJsonObject {
        put("event", event)
        put("title", title)
        put("kind", kind.name)
        put("from", from.epochSecond)
        if (to != null) put("to", to.epochSecond)
        put("channels", JsonArray(channels.map(::JsonPrimitive)))
        if (was != null) put("was", was)
    }

    companion object {
        private fun fromJson(o: JsonObject) = PlanChange(
            o.getValue("event").jsonPrimitive.long,
            o.getValue("title").jsonPrimitive.content,
            Kind.valueOf(o.getValue("kind").jsonPrimitive.content),
            Instant.ofEpochSecond(o.getValue("from").jsonPrimitive.long),
            o["to"]?.jsonPrimitive?.longOrNull?.let(Instant::ofEpochSecond),
            o["channels"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty(),
            o["was"]?.jsonPrimitive?.longOrNull,
        )

        fun listToJson(list: List<PlanChange>): String = JsonArray(list.map { it.toJson() }).toString()

        /** Changes stored by [listToJson]; nothing for a missing or broken text. */
        fun listFromJson(text: String?): List<PlanChange> = runCatching {
            if (text == null) emptyList() else ApiJson.parseToJsonElement(text).jsonArray.map { fromJson(it.jsonObject) }
        }.getOrDefault(emptyList())
    }
}

object PlanChanges {
    /** How long a change stays after the time it is about: then it no longer matters. */
    private val KEEP: Duration = Duration.ofHours(12)

    /** The part of a plan's key that is not the picks: mode and left-out channels. */
    private fun setup(key: String) = key.substringAfter('|')

    /** Whether two plans' keys were made for the same picks (with the same stars, in the same order). */
    fun samePicks(a: String, b: String) = a.substringBefore('|') == b.substringBefore('|')

    /**
     * What changed for the picks between [old] and [new], two plans made with the same mode and
     * channels against different programme data (picks added or removed meanwhile don't matter: only
     * picks in both count). Only a planned TV airing still ahead counts: a Mediathek option or an
     * airing that has begun changes with time, not because the programme moved.
     */
    fun between(old: SavedPlan, new: SavedPlan, now: Instant): List<PlanChange> {
        if (setup(old.key) != setup(new.key) || old.epg == new.epg) return emptyList()
        val after = new.result.assignments.associateBy { it.event }
        return old.result.assignments.mapNotNull { a ->
            val was = a.option?.takeIf { it.kind == "live" } ?: return@mapNotNull null
            val start = was.start?.takeIf { it.isAfter(now) } ?: return@mapNotNull null
            val b = after[a.event] ?: return@mapNotNull null
            val next = b.option
            when {
                next == null || b.reason == "unplanned" -> PlanChange(a.event, b.title, PlanChange.Kind.Unplanned, start, was = was.event)
                next.kind == "mediathek" -> PlanChange(a.event, b.title, PlanChange.Kind.Mediathek, start, was = was.event)
                next.start != was.start || next.event != was.event ->
                    PlanChange(a.event, b.title, PlanChange.Kind.Moved, start, next.start, next.channels, was.event)
                else -> null
            }
        }
    }

    /** Whether [plan] has [c]'s pick back on the airing (and start) the person knew. */
    private fun restored(c: PlanChange, plan: SavedPlan?): Boolean {
        val option = plan?.result?.assignments?.firstOrNull { it.event == c.event }?.option ?: return false
        if (option.kind != "live" || option.start != c.from) return false
        // Stored before the airing was kept: the same start is all there is to go by.
        return c.was == null || option.event == c.was
    }

    /**
     * [known] with [found] added: a pick changed again keeps the airing the person knew first; a
     * change undone by the latest [plan] (the pick back on that airing) is dropped. Changes of picks
     * no longer [picked], and those whose time is long past, go.
     */
    fun merge(known: List<PlanChange>, found: List<PlanChange>, plan: SavedPlan?, picked: Set<Long>, now: Instant): List<PlanChange> {
        val byEvent = known.associateBy { it.event }.toMutableMap()
        for (c in found) {
            val first = byEvent[c.event]
            byEvent[c.event] = if (first == null) c else c.copy(from = first.from, was = first.was)
        }
        return byEvent.values
            .filter { it.event in picked && current(it, now) && !restored(it, plan) }
            .sortedBy { it.to ?: it.from }
    }

    /** Whether [c] still matters at [now]. */
    fun current(c: PlanChange, now: Instant): Boolean = (maxOf(c.from, c.to ?: c.from) + KEEP).isAfter(now)
}
