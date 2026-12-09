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
 * A reminder for one pick, due [at]. [Kind.Tv]: the airing the plan chose for it ([event], which may
 * be a rerun of the picked programme [pick]) on [channel], from [start] to [end]. [Kind.Mediathek]:
 * the pick the plan expects in the Mediathek after its airing ([start] to [end]), due when it ends.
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
    val kind: Kind = Kind.Tv,
) {
    enum class Kind(val code: String) { Tv("tv"), Mediathek("mediathek") }

    /** Whether it is still worth showing at [now]: a TV reminder until the airing ends, a Mediathek one for a day. */
    fun current(now: Instant): Boolean = when (kind) {
        Kind.Tv -> end.isAfter(now)
        Kind.Mediathek -> at.plusSeconds(MEDIATHEK_DAYS * 86_400).isAfter(now)
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("pick", pick)
        put("event", event)
        put("title", title)
        put("subtitle", subtitle)
        put("channel", channel)
        put("start", start.epochSecond)
        put("end", end.epochSecond)
        put("at", at.epochSecond)
        if (kind != Kind.Tv) put("kind", kind.code)
    }

    companion object {
        private const val MEDIATHEK_DAYS = 1L

        private fun fromJson(o: JsonObject): Reminder {
            fun long(k: String) = o.getValue(k).jsonPrimitive.long
            fun text(k: String) = o[k]?.jsonPrimitive?.content.orEmpty()
            return Reminder(
                long("pick"), long("event"), text("title"), text("subtitle"), text("channel"),
                Instant.ofEpochSecond(long("start")), Instant.ofEpochSecond(long("end")), Instant.ofEpochSecond(long("at")),
                Kind.entries.firstOrNull { it.code == text("kind") } ?: Kind.Tv,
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

/** A picked programme's own airing, for Mediathek reminders. */
data class Airing(val start: Instant, val end: Instant, val channel: String)

object Reminders {
    /**
     * The reminders for a plan, if their moment is still ahead: one per pick the plan puts on TV,
     * [minutes] before its airing; and one per pick the plan expects in the Mediathek (not there yet),
     * when its own airing ([airings]) ends. Picks already in the Mediathek, and those that cannot be
     * planned, get none.
     */
    fun of(plan: ApiPlanResult, minutes: Int, now: Instant, airings: Map<Long, Airing> = emptyMap()): List<Reminder> {
        if (minutes <= 0) return emptyList()
        return plan.assignments.mapNotNull { a ->
            val o = a.option ?: return@mapNotNull null
            val r = when (o.kind) {
                "live" -> {
                    val start = o.start ?: return@mapNotNull null
                    val end = o.end ?: return@mapNotNull null
                    Reminder(a.event, o.event ?: a.event, a.title, a.subtitle, o.channels.firstOrNull().orEmpty(), start, end, start.minusSeconds(minutes * 60L))
                }
                "mediathek" -> {
                    if (o.certainty >= 1.0) return@mapNotNull null
                    val airing = airings[a.event] ?: return@mapNotNull null
                    Reminder(a.event, a.event, a.title, a.subtitle, airing.channel, airing.start, airing.end, airing.end, Reminder.Kind.Mediathek)
                }
                else -> return@mapNotNull null
            }
            r.takeIf { it.at.isAfter(now) }
        }.sortedBy { it.at }
    }
}
