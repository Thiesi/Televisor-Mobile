package de.networkxxiii.fernseher.core.api

import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Past plans, kept searches and single-pick removal (M9), under `me/` with the app token: the
 * website's own data (`web.history`, `web.autopick`), read and changed as the website does.
 */

/** One airing the plan scheduled on TV ([reason]: as_selected, parallel or rerun); [event] null if its channel is no longer listed. */
@Serializable
data class ApiPastEntry(
    val id: Long,
    /** The pick it was planned for: "Pick again" puts this one back. */
    val pick: Long,
    @Serializable(InstantIso::class) val start: Instant,
    @Serializable(InstantIso::class) val end: Instant,
    val reason: String = "as_selected",
    val event: ApiEvent? = null,
)

/**
 * One broadcast day of past plans, with the nearest days before and after that have entries.
 * [enabled] false: past plans are switched off for the account, and there is nothing else.
 */
@Serializable
data class ApiPastDay(
    val enabled: Boolean,
    @Serializable(DateIso::class) val day: LocalDate? = null,
    @Serializable(DateIso::class) val previous: LocalDate? = null,
    @Serializable(DateIso::class) val next: LocalDate? = null,
    val days: Int = 0,
    val entries: List<ApiPastEntry> = emptyList(),
)

@Serializable
data class ApiPastSettings(val enabled: Boolean)

/** Programme id → start of the latest ended planned airing of the same programme; ids never planned are left out. */
@Serializable
data class ApiPlannedBefore(val events: Map<String, @Serializable(InstantIso::class) Instant> = emptyMap())

/** A kept search: what new matches it watches for, and whether it adds them or only suggests them. */
@Serializable
data class ApiSearch(
    val id: Long,
    val query: String,
    /** Only these genres ("film,crime"); "" for all. */
    val genres: String = "",
    @SerialName("leave_out") val leaveOut: String = "",
    val mode: String = ADD,
    @Serializable(InstantIso::class) val created: Instant? = null,
    @Serializable(InstantIso::class) val checked: Instant? = null,
) {
    companion object {
        const val ADD = "add"
        const val SUGGEST = "suggest"
    }
}

/**
 * A programme a kept search found: waiting for a decision ([state] suggested, or full when the planner
 * had no room) or added to the planner. [new] until seen on the website or in the app.
 */
@Serializable
data class ApiOffer(
    val id: Long,
    val search: Long,
    val query: String,
    val state: String,
    val new: Boolean = false,
    /** Still in the planner (an added pick may have been removed since). */
    @SerialName("in_plan") val inPlan: Boolean = false,
    val event: ApiEvent,
) {
    companion object {
        const val SUGGESTED = "suggested"
        const val FULL = "full"
        const val ADDED = "added"
    }
}

/** `GET me/searches`: the kept searches, what they found, and how many of those are unseen ([new], the website's notice). */
@Serializable
data class ApiSearches(
    val searches: List<ApiSearch> = emptyList(),
    val suggestions: List<ApiOffer> = emptyList(),
    val added: List<ApiOffer> = emptyList(),
    val new: Int = 0,
    /** Pick id → the kept search that put it into the planner, for the planner's chip. */
    @SerialName("from_search") val fromSearch: Map<String, String> = emptyMap(),
    @SerialName("max_searches") val maxSearches: Int = 20,
    @SerialName("max_picks") val maxPicks: Int = 60,
)

@Serializable
data class ApiSearchIn(
    val query: String,
    val genres: String = "",
    @SerialName("leave_out") val leaveOut: String = "",
    val mode: String = ApiSearch.ADD,
)

/** A search kept (or found kept already, [existing]), and what its first check did. */
@Serializable
data class ApiSearchMade(
    val search: ApiSearch,
    val existing: Boolean = false,
    val added: Int = 0,
    val offered: Int = 0,
    /** Of the offered: would have been added, but the planner was full. */
    val full: Int = 0,
)

@Serializable
data class ApiModeIn(val mode: String)

@Serializable
data class ApiSeen(val marked: Int = 0)

/** `DELETE me/plan/picks/{event}`: whether it was a pick, and the plan now, with its etag. */
@Serializable
data class ApiPickRemoved(val removed: Boolean = false, val plan: ApiMePlan = ApiMePlan())
