package de.networkxxiii.fernseher.core.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The device's own settings, handed over at sign-in so the server can apply the website's first
 * sign-in rules: the picks join the account's; line-up and hidden genres become the account's unless
 * it has its own. Values in the website's formats; null for "not set on this device".
 */
@Serializable
data class ApiDeviceSettings(
    val lineup: String?,
    @SerialName("hidden_genres") val hiddenGenres: String?,
    val picks: String?,
    val mode: String?,
)

/** `POST auth/token`: the sign-in's code and PKCE verifier, for the app's own token. */
@Serializable
data class ApiTokenRequest(
    val code: String,
    @SerialName("code_verifier") val codeVerifier: String,
    val nonce: String,
    val device: String,
    @SerialName("device_settings") val deviceSettings: ApiDeviceSettings,
)

@Serializable
data class ApiUser(val name: String = "", val email: String = "")

@Serializable
data class ApiMeLineup(val spec: String? = null, val etag: String = "")

@Serializable
data class ApiMeGenres(val genres: String? = null, val etag: String = "")

@Serializable
data class ApiMePlan(val picks: String = "", val mode: String? = null, val etag: String = "")

/**
 * `GET me`: the account's synced settings; null where the account has none of its own (its default).
 * [downloads]: whether the account may download to Televisor and cut clips (a grant the station gives
 * by hand); missing counts as not.
 */
@Serializable
data class ApiMe(
    val user: ApiUser = ApiUser(),
    val lineup: ApiMeLineup = ApiMeLineup(),
    @SerialName("hidden_genres") val hiddenGenres: ApiMeGenres = ApiMeGenres(),
    val plan: ApiMePlan = ApiMePlan(),
    val downloads: Boolean = false,
)

@Serializable
data class ApiTokenResult(val token: String, val user: ApiUser = ApiUser(), val me: ApiMe = ApiMe())

@Serializable
data class ApiLineupIn(val spec: String)

@Serializable
data class ApiHiddenGenresIn(val genres: String)

@Serializable
data class ApiPlanIn(val picks: String, val mode: String)

/** `POST pair/start`: the TV asks for a pairing code; [device] names it on the account page. */
@Serializable
data class ApiPairStartIn(
    val device: String,
    @SerialName("device_settings") val deviceSettings: ApiDeviceSettings,
)

/**
 * A pairing under way: [code] (8 characters, shown as two groups of four) is entered at [url]'s page,
 * or [url] is opened from the QR code; [poll] is the TV's own secret for collecting the token.
 */
@Serializable
data class ApiPairStart(
    val code: String,
    val poll: String,
    val url: String,
    @SerialName("expires_at") @Serializable(InstantIso::class) val expiresAt: java.time.Instant,
    val interval: Int = 5,
)

@Serializable
data class ApiPairPollIn(val poll: String)

/** What `POST pair/poll` said: not confirmed yet, or the token (once). Refusals are [ApiException]s. */
sealed interface PairPoll {
    data object Pending : PairPoll
    data class Done(val result: ApiTokenResult) : PairPoll
}
