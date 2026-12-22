package de.networkxxiii.fernseher.core.api

import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/*
 * The answers of Fernseher's API v1, field for field (`/api/v1/openapi.json`). Version 1 only grows, so
 * unknown fields are ignored (ApiJson) and new optional fields can be added here when the app needs them.
 * Times are UTC instants; broadcast days are Berlin dates that start at 05:00.
 */

@Serializable
data class ApiInfo(
    val api: Int,
    val release: String,
    @SerialName("epg_first") @Serializable(InstantIso::class) val epgFirst: Instant? = null,
    @SerialName("epg_last") @Serializable(InstantIso::class) val epgLast: Instant? = null,
    @SerialName("epg_updated") @Serializable(InstantIso::class) val epgUpdated: Instant? = null,
    val days: List<@Serializable(DateIso::class) LocalDate> = emptyList(),
    @SerialName("archive_first") @Serializable(DateIso::class) val archiveFirst: LocalDate? = null,
)

@Serializable
data class ApiVariant(val slug: String, val name: String)

@Serializable
data class ApiChannel(val number: Int, val key: String, val name: String, val variants: List<ApiVariant>)

@Serializable
data class ApiChannelList(val channels: List<ApiChannel>)

@Serializable
data class ApiGenre(val code: String, val label: String, val colour: String? = null, val filter: Boolean = false)

@Serializable
data class ApiGenreList(val genres: List<ApiGenre>)

@Serializable
data class ApiEvent(
    val id: Long,
    val channel: String,
    @Serializable(InstantIso::class) val start: Instant,
    @Serializable(InstantIso::class) val end: Instant,
    val title: String,
    val subtitle: String = "",
    val description: String = "",
    val genre: String? = null,
    val flags: List<String> = emptyList(),
    @SerialName("min_age") val minAge: Int? = null,
    val mediathek: Boolean = false,
    val group: Long? = null,
)

@Serializable
data class ApiDay(
    @Serializable(DateIso::class) val date: LocalDate,
    @Serializable(InstantIso::class) val start: Instant,
    @Serializable(InstantIso::class) val end: Instant,
    val events: List<ApiEvent>,
)

@Serializable
data class ApiStream(val quality: String, val url: String)

@Serializable
data class ApiMedia(
    val id: Long,
    val kind: String,
    val flags: List<String> = emptyList(),
    val sender: String = "",
    val topic: String = "",
    val title: String = "",
    @SerialName("duration_s") val durationS: Int? = null,
    val website: String = "",
    val streams: List<ApiStream> = emptyList(),
    val subtitles: String? = null,
    val geo: String? = null,
    @SerialName("all_languages") val allLanguages: Boolean = false,
    /** The qualities a download to Televisor accepts (streams may hold playlists that can't be downloaded). */
    val downloads: List<String> = emptyList(),
)

@Serializable
data class ApiAiring(
    @Serializable(InstantIso::class) val start: Instant,
    @Serializable(InstantIso::class) val end: Instant,
    val events: List<Long>,
    val channels: List<String>,
)

@Serializable
data class ApiReview(val site: String, val url: String)

@Serializable
data class ApiEventDetail(
    val id: Long,
    val channel: String,
    @Serializable(InstantIso::class) val start: Instant,
    @Serializable(InstantIso::class) val end: Instant,
    val title: String,
    val subtitle: String = "",
    val description: String = "",
    val genre: String? = null,
    val flags: List<String> = emptyList(),
    @SerialName("min_age") val minAge: Int? = null,
    val mediathek: Boolean = false,
    val group: Long? = null,
    @SerialName("other_airings") val otherAirings: List<ApiAiring> = emptyList(),
    @SerialName("earlier_airings") val earlierAirings: List<ApiAiring> = emptyList(),
    @SerialName("last_confirmed") @Serializable(InstantIso::class) val lastConfirmed: Instant? = null,
    @Serializable(InstantIso::class) val removed: Instant? = null,
    val parallel: List<String> = emptyList(),
    val media: List<ApiMedia> = emptyList(),
    val reviews: List<ApiReview> = emptyList(),
    /** Televisor withheld the broadcaster's description (its minimal mode): not that none was sent. */
    @Transient val withheld: Boolean = false,
)

@Serializable
data class ApiStreamChoice(
    val url: String,
    val quality: String? = null,
    @SerialName("all_languages") val allLanguages: Boolean = false,
)

@Serializable
data class ApiSearchResult(val events: List<ApiEvent>, val more: Boolean = false)

@Serializable
data class ApiPickIn(val event: Long, val important: Boolean = false)

/** What `POST plan` takes: the picks, the preference, and the hidden channels (no reruns offered there). */
@Serializable
data class ApiPlanRequest(
    val picks: List<ApiPickIn>,
    val mode: String = "balanced",
    @SerialName("skip_channels") val skipChannels: List<String> = emptyList(),
)

/** Where to watch: live (an airing) or in the Mediathek (now, or [certainty] that it will be). */
@Serializable
data class ApiPlanOption(
    val kind: String,
    @Serializable(InstantIso::class) val start: Instant? = null,
    @Serializable(InstantIso::class) val end: Instant? = null,
    val event: Long? = null,
    val channels: List<String> = emptyList(),
    val media: Long? = null,
    val certainty: Double = 1.0,
    @SerialName("available_from") @Serializable(InstantIso::class) val availableFrom: Instant? = null,
)

/** One pick and how the plan has it watched. [reason]: as_selected, parallel, rerun, mediathek, mediathek_expected, unplanned. */
@Serializable
data class ApiAssignment(
    val event: Long,
    val title: String,
    val subtitle: String = "",
    val important: Boolean = false,
    val reason: String,
    val option: ApiPlanOption? = null,
    @SerialName("moved_by") val movedBy: List<Long> = emptyList(),
    val busy: Boolean = false,
    val backups: List<ApiPlanOption> = emptyList(),
)

@Serializable
data class ApiPlanResult(
    val assignments: List<ApiAssignment>,
    val conflicts: List<List<Long>> = emptyList(),
    val optimal: Boolean = true,
)

/** `2026-12-09T04:00:00Z` and the other ISO 8601 forms `Instant.parse` reads. */
object InstantIso : KSerializer<Instant> {
    override val descriptor = PrimitiveSerialDescriptor("Instant", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): Instant = parsing { Instant.parse(decoder.decodeString()) }
    override fun serialize(encoder: Encoder, value: Instant) = encoder.encodeString(value.toString())
}

/** `2026-12-09`. */
object DateIso : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun deserialize(decoder: Decoder): LocalDate = parsing { LocalDate.parse(decoder.decodeString()) }
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
}

/** A malformed date is a malformed answer: callers handle [SerializationException], not the parser's own error. */
private inline fun <T> parsing(block: () -> T): T = try {
    block()
} catch (e: DateTimeParseException) {
    throw SerializationException("Not an ISO 8601 date: ${e.parsedString}", e)
}
