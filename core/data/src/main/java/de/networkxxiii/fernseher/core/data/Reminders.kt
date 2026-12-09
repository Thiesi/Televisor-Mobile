package de.networkxxiii.fernseher.core.data

import de.networkxxiii.fernseher.core.api.ApiJson
import de.networkxxiii.fernseher.core.api.ApiPlanResult
import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/**
 * A reminder for one pick, due [at]: the airing the plan chose for it ([event], which may be a rerun
 * of the picked programme [pick]) on [channel], from [start] to [end].
 */
data class Reminder(
    val pick: Long,
    val event: Long,
    val title: String,
    val subtitle: String,
    val channel: String,
    val start: Instant,
    val end: Instant,
    val at: Instant,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("pick", pick)
        put("event", event)
        put("title", title)
        put("subtitle", subtitle)
        put("channel", channel)
        put("start", start.epochSecond)
        put("end", end.epochSecond)
        put("at", at.epochSecond)
    }

    companion object {
        private fun fromJson(o: JsonObject): Reminder {
            fun long(k: String) = o.getValue(k).jsonPrimitive.long
            fun text(k: String) = o[k]?.jsonPrimitive?.content.orEmpty()
            return Reminder(
                long("pick"), long("event"), text("title"), text("subtitle"), text("channel"),
                Instant.ofEpochSecond(long("start")), Instant.ofEpochSecond(long("end")), Instant.ofEpochSecond(long("at")),
            )
        }

        /** One reminder from [toJson]'s text; null if it is broken. */
        fun fromJson(text: String): Reminder? = runCatching { fromJson(ApiJson.parseToJsonElement(text).jsonObject) }.getOrNull()

        fun listToJson(list: List<Reminder>): String = JsonArray(list.map { it.toJson() }).toString()

        /** Reminders stored by [listToJson]; nothing for a missing or broken text. */
        fun listFromJson(text: String?): List<Reminder> = runCatching {
            ApiJson.parseToJsonElement(text ?: return emptyList()).jsonArray.map { fromJson(it.jsonObject) }
        }.getOrDefault(emptyList())
    }
}

object Reminders {
    /**
     * The reminders for a plan: one per pick the plan puts on TV, [minutes] before its airing, if
     * that moment is still ahead. Mediathek picks and those that cannot be planned get none.
     */
    fun of(plan: ApiPlanResult, minutes: Int, now: Instant): List<Reminder> {
        if (minutes <= 0) return emptyList()
        return plan.assignments.mapNotNull { a ->
            val o = a.option ?: return@mapNotNull null
            if (o.kind != "live") return@mapNotNull null
            val start = o.start ?: return@mapNotNull null
            val end = o.end ?: return@mapNotNull null
            val at = start.minusSeconds(minutes * 60L)
            if (!at.isAfter(now)) return@mapNotNull null
            Reminder(a.event, o.event ?: a.event, a.title, a.subtitle, o.channels.firstOrNull().orEmpty(), start, end, at)
        }.sortedBy { it.at }
    }
}
