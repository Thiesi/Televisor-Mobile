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

/** `GET me`: the account's synced settings; null where the account has none of its own (its default). */
@Serializable
data class ApiMe(
    val user: ApiUser = ApiUser(),
    val lineup: ApiMeLineup = ApiMeLineup(),
    @SerialName("hidden_genres") val hiddenGenres: ApiMeGenres = ApiMeGenres(),
    val plan: ApiMePlan = ApiMePlan(),
)

@Serializable
data class ApiTokenResult(val token: String, val user: ApiUser = ApiUser(), val me: ApiMe = ApiMe())

@Serializable
data class ApiLineupIn(val spec: String)

@Serializable
data class ApiHiddenGenresIn(val genres: String)

@Serializable
data class ApiPlanIn(val picks: String, val mode: String)
