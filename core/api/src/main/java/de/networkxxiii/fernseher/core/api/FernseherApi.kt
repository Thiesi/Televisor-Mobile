package de.networkxxiii.fernseher.core.api

import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** An answer that may be unchanged since the ETag the client sent. */
sealed interface Fetched<out T> {
    data class Fresh<T>(val body: T, val etag: String?) : Fetched<T>
    data object NotModified : Fetched<Nothing>
}

/**
 * The API answered with an error (`{"error": {"status": …, "message": …, "code": …}}`), 429 included.
 * [code] is the machine-readable reason of sign-in and sync errors (`token`, `no_access`, …);
 * [text] the server's own message, in the asked language.
 */
open class ApiException(val status: Int, message: String, val code: String? = null) : IOException("HTTP $status: $message") {
    val text: String = message
}

/**
 * Televisor is switched off for this person (503 `off_air`): only accounts with the downloads grant
 * may use it meanwhile. [since] is when it went off; [note] is the owner's own line ("Back around
 * 18:00"), in whatever language he wrote it, to be shown as it is.
 */
class OffAirException(message: String, val since: Instant?, val note: String?) : ApiException(503, message, OFF_AIR)

/** What an answer from Televisor said about its switch (never a proxy's page, which says nothing). */
sealed interface AirSignal {
    /**
     * An ordinary answer; [mode] is the switch's state from its header, null while Televisor is on.
     * [detail] is the minimal mode's header (`minimal`, `full`; null while everything is shown), and
     * [signed] whether the request carried the app's token (then it may see more than the public).
     */
    data class Answered(val mode: String?, val detail: String? = null, val signed: Boolean = false) : AirSignal

    /** Refused: off, and this person may not use it meanwhile. */
    data class Refused(val error: OffAirException) : AirSignal
}

/** The code of Televisor's refusal while it is switched off. */
const val OFF_AIR = "off_air"

/** A write's `If-Match` was out of date (412 `stale`): someone changed it meanwhile; [current] is its value now (JSON). */
class StaleException(message: String, val current: String) : ApiException(412, message, "stale")

/** JSON as the API writes it; fields added in later versions of v1 are ignored. */
val ApiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/**
 * Fernseher's API v1. Without an account nothing personal is sent: no cookie, no identifier beyond
 * the User-Agent "Televisor-Android/<version>". Signed in, the account calls carry the app's own token
 * (`Authorization: Bearer`). Network failures throw [IOException]; error answers throw [ApiException].
 */
class FernseherApi(
    private val http: OkHttpClient,
    private val base: HttpUrl = PRODUCTION,
    private val userAgent: String = "Televisor-Android",
    /** How long a GET waits before it is asked once more after a 502–504. */
    private val retryAfter: java.time.Duration = java.time.Duration.ofSeconds(1),
) {
    /**
     * Told of the switch's state with every answer from Televisor (on OkHttp's or the IO threads): set
     * once by the data layer. The header is on every API answer while the switch isn't on.
     */
    @Volatile var onAir: (AirSignal) -> Unit = {}

    suspend fun info(etag: String? = null): Fetched<ApiInfo> = get(url(), etag, ApiInfo.serializer())

    suspend fun channels(etag: String? = null): Fetched<ApiChannelList> =
        get(url("channels"), etag, ApiChannelList.serializer())

    suspend fun genres(lang: String, etag: String? = null): Fetched<ApiGenreList> =
        get(url("genres") { addQueryParameter("lang", lang) }, etag, ApiGenreList.serializer())

    suspend fun day(date: LocalDate, etag: String? = null): Fetched<ApiDay> =
        get(url("days", date.toString()), etag, ApiDay.serializer())

    /**
     * A programme's details. With the [token] of an account that has the downloads grant, Televisor's
     * minimal mode still sends the broadcaster's description (the only call that carries the token
     * without being an account call; any other token is simply read as none).
     */
    suspend fun event(id: Long, token: String? = null): ApiEventDetail {
        val request = Request.Builder()
            .url(url("events", id.toString()))
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        val response = readOnce(request)
        return withContext(Dispatchers.IO) {
            response.use { r ->
                fresh(read(r, ApiEventDetail.serializer())).copy(withheld = r.header(DETAIL_HEADER)?.trim() == "minimal")
            }
        }
    }

    /** Upcoming programmes (running now and later), or the archive with [past]; [query] or [genres] needed. */
    suspend fun search(query: String, genres: List<String> = emptyList(), past: Boolean = false): ApiSearchResult =
        fresh(get(url("search") {
            if (query.isNotBlank()) addQueryParameter("q", query)
            if (genres.isNotEmpty()) addQueryParameter("g", genres.joinToString(","))
            if (past) addQueryParameter("when", "past")
        }, null, ApiSearchResult.serializer()))

    /** The plan for [request]: live, a rerun or the Mediathek per pick. The server stores nothing. */
    suspend fun plan(request: ApiPlanRequest): ApiPlanResult {
        val body = ApiJson.encodeToString(ApiPlanRequest.serializer(), request).toRequestBody(JSON)
        val call = Request.Builder()
            .url(url("plan"))
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .post(body)
            .build()
        val response = exchange(call)
        return withContext(Dispatchers.IO) { response.use { fresh(read(it, ApiPlanResult.serializer())) } }
    }

    /** The stream to hand to a player: all languages where the broadcaster has them, unless [quality]. */
    suspend fun stream(mediaId: Long, quality: String? = null): ApiStreamChoice =
        fresh(get(url("media", mediaId.toString(), "stream") {
            if (quality != null) addQueryParameter("q", quality)
        }, null, ApiStreamChoice.serializer()))

    /**
     * The page that starts a sign-in in the browser (a Custom Tab): the server sends it on to the
     * login service with the app's PKCE challenge, state and nonce, and back to `/app/callback`.
     */
    fun loginUrl(challenge: String, state: String, nonce: String): HttpUrl = base.newBuilder("/app/login")!!
        .addQueryParameter("code_challenge", challenge)
        .addQueryParameter("state", state)
        .addQueryParameter("nonce", nonce)
        .build()

    /** Exchanges a finished sign-in for the app's own token; the server applies the first sign-in rules. */
    suspend fun token(request: ApiTokenRequest, language: String): ApiTokenResult =
        send("POST", url("auth", "token"), ApiJson.encodeToString(ApiTokenRequest.serializer(), request), language = language)
            .let { fresh(it.decode(ApiTokenResult.serializer())) }

    /** Starts pairing a TV: a code to confirm on the website, and the secret to collect the token with. */
    suspend fun pairStart(request: ApiPairStartIn, language: String): ApiPairStart =
        send("POST", url("pair", "start"), ApiJson.encodeToString(ApiPairStartIn.serializer(), request), language = language)
            .let { fresh(it.decode(ApiPairStart.serializer())) }

    /**
     * Asks whether the pairing was confirmed: [PairPoll.Pending] (202) until then, the token once.
     * Expired, declined, disabled and too-fast polls are [ApiException]s with their codes.
     */
    suspend fun pairPoll(poll: String, language: String): PairPoll {
        val response = send("POST", url("pair", "poll"), ApiJson.encodeToString(ApiPairPollIn.serializer(), ApiPairPollIn(poll)), language = language)
        if (response.code == 202) {
            withContext(Dispatchers.IO) { response.close() }
            return PairPoll.Pending
        }
        return PairPoll.Done(fresh(response.decode(ApiTokenResult.serializer())))
    }

    /** The account's synced settings, unless unchanged since [etag]. */
    suspend fun me(token: String, etag: String? = null): Fetched<ApiMe> = authGet(url("me"), token, etag, ApiMe.serializer())

    /** Writes the account's line-up ("" for the default) if it is still at [etag]. */
    suspend fun putLineup(token: String, etag: String, spec: String): ApiMeLineup =
        fresh(send("PUT", url("me", "lineup"), ApiJson.encodeToString(ApiLineupIn.serializer(), ApiLineupIn(spec)), token, etag).decode(ApiMeLineup.serializer()))

    /** Writes the account's hidden genres ("film,sports"; "" for none) if they are still at [etag]. */
    suspend fun putHiddenGenres(token: String, etag: String, genres: String): ApiMeGenres =
        fresh(send("PUT", url("me", "hidden-genres"), ApiJson.encodeToString(ApiHiddenGenresIn.serializer(), ApiHiddenGenresIn(genres)), token, etag).decode(ApiMeGenres.serializer()))

    /** Writes the account's picks and planning preference if they are still at [etag]. */
    suspend fun putPlan(token: String, etag: String, picks: String, mode: String): ApiMePlan =
        fresh(send("PUT", url("me", "plan"), ApiJson.encodeToString(ApiPlanIn.serializer(), ApiPlanIn(picks, mode)), token, etag).decode(ApiMePlan.serializer()))

    // Downloads to Televisor and clips (M8.5): the person's own, with the app token; messages in [lang].

    /** The person's downloads (of the Mediathek entries [media] only, if given), unless unchanged since [etag]. */
    suspend fun downloads(token: String, lang: String, media: List<Long>? = null, etag: String? = null): Fetched<ApiDownloadList> =
        authGet(url("me", "downloads") {
            addQueryParameter("lang", lang)
            if (media != null) addQueryParameter("media", media.joinToString(","))
        }, token, etag, ApiDownloadList.serializer())

    /** Downloads a Mediathek entry to Televisor (or joins the download someone already started). */
    suspend fun startDownload(token: String, lang: String, request: ApiDownloadIn): ApiDownload =
        fresh(send("POST", url("me", "downloads") { addQueryParameter("lang", lang) }, ApiJson.encodeToString(ApiDownloadIn.serializer(), request), token).decode(ApiDownload.serializer()))

    /** Drops the person's download (the file stays while others have it). */
    suspend fun deleteDownload(token: String, lang: String, id: Long) {
        send("DELETE", url("me", "downloads", id.toString()) { addQueryParameter("lang", lang) }, null, token).close()
    }

    suspend fun retryDownload(token: String, lang: String, id: Long): ApiDownload =
        fresh(send("POST", url("me", "downloads", id.toString(), "retry") { addQueryParameter("lang", lang) }, "{}", token).decode(ApiDownload.serializer()))

    /** A signed link to the downloaded file: to play it ([save] false) or save it to the device. */
    suspend fun downloadLink(token: String, lang: String, id: Long, save: Boolean): ApiFileLink =
        fresh(send("POST", url("me", "downloads", id.toString(), "link") {
            addQueryParameter("lang", lang)
            if (save) addQueryParameter("save", "1")
        }, "{}", token).decode(ApiFileLink.serializer()))

    /** The person's clips, unless unchanged since [etag]. */
    suspend fun clips(token: String, lang: String, etag: String? = null): Fetched<ApiClipList> =
        authGet(url("me", "clips") { addQueryParameter("lang", lang) }, token, etag, ApiClipList.serializer())

    /** Cuts a clip from a finished download; mistakes in the parts are 422 [ApiException]s with their codes. */
    suspend fun makeClip(token: String, lang: String, download: Long, request: ApiClipIn): ApiClip =
        fresh(send("POST", url("me", "downloads", download.toString(), "clips") { addQueryParameter("lang", lang) }, ApiJson.encodeToString(ApiClipIn.serializer(), request), token).decode(ApiClip.serializer()))

    suspend fun deleteClip(token: String, lang: String, id: Long) {
        send("DELETE", url("me", "clips", id.toString()) { addQueryParameter("lang", lang) }, null, token).close()
    }

    suspend fun retryClip(token: String, lang: String, id: Long): ApiClip =
        fresh(send("POST", url("me", "clips", id.toString(), "retry") { addQueryParameter("lang", lang) }, "{}", token).decode(ApiClip.serializer()))

    /** Sends a video clip to Catbird (accounts with the grant). */
    suspend fun sendClip(token: String, lang: String, id: Long): ApiClip =
        fresh(send("POST", url("me", "clips", id.toString(), "send") { addQueryParameter("lang", lang) }, "{}", token).decode(ApiClip.serializer()))

    /** A signed link to one file of a clip. */
    suspend fun clipLink(token: String, lang: String, id: Long, position: Int, save: Boolean): ApiFileLink =
        fresh(send("POST", url("me", "clips", id.toString(), "files", position.toString(), "link") {
            addQueryParameter("lang", lang)
            if (save) addQueryParameter("save", "1")
        }, "{}", token).decode(ApiFileLink.serializer()))

    // Past plans, kept searches and single-pick removal (M9): the person's own, with the app token.

    /** One broadcast day of past plans ([day] null: the latest day with entries), unless unchanged since [etag]. */
    suspend fun pastPlans(token: String, day: LocalDate? = null, etag: String? = null): Fetched<ApiPastDay> =
        authGet(url("me", "past-plans") { if (day != null) addQueryParameter("day", day.toString()) }, token, etag, ApiPastDay.serializer())

    /** Removes one entry from past plans (the planner stays as it is). */
    suspend fun deletePastEntry(token: String, id: Long) {
        send("DELETE", url("me", "past-plans", "entries", id.toString()), null, token).close()
    }

    /** Switches past plans on or off; off deletes every entry. */
    suspend fun setPastPlans(token: String, enabled: Boolean): ApiPastSettings =
        fresh(send("PUT", url("me", "past-plans", "settings"), ApiJson.encodeToString(ApiPastSettings.serializer(), ApiPastSettings(enabled)), token).decode(ApiPastSettings.serializer()))

    /** Which of [events] (at most [PLANNED_BEFORE_MAX]) were planned before, and when last. */
    suspend fun plannedBefore(token: String, events: Collection<Long>, etag: String? = null): Fetched<ApiPlannedBefore> =
        authGet(url("me", "planned-before") { addQueryParameter("events", events.joinToString(",")) }, token, etag, ApiPlannedBefore.serializer())

    /** The kept searches with their suggestions and additions, unless unchanged since [etag]; never marks anything seen. */
    suspend fun searches(token: String, etag: String? = null): Fetched<ApiSearches> =
        authGet(url("me", "searches"), token, etag, ApiSearches.serializer())

    /** Keeps a search; it is checked at once. Too short, too many or an unknown genre are [ApiException]s with their codes. */
    suspend fun keepSearch(token: String, request: ApiSearchIn): ApiSearchMade =
        fresh(send("POST", url("me", "searches"), ApiJson.encodeToString(ApiSearchIn.serializer(), request), token).decode(ApiSearchMade.serializer()))

    /** Whether a kept search adds new matches or only suggests them. */
    suspend fun setSearchMode(token: String, id: Long, mode: String): ApiSearch =
        fresh(send("PUT", url("me", "searches", id.toString()), ApiJson.encodeToString(ApiModeIn.serializer(), ApiModeIn(mode)), token).decode(ApiSearch.serializer()))

    /** Stops keeping a search; the picks it made stay in the planner. */
    suspend fun deleteSearch(token: String, id: Long) {
        send("DELETE", url("me", "searches", id.toString()), null, token).close()
    }

    /** Everything found so far counts as seen (the website's notice goes too). */
    suspend fun searchesSeen(token: String): ApiSeen =
        fresh(send("POST", url("me", "searches", "seen"), "{}", token).decode(ApiSeen.serializer()))

    /** Puts a suggestion into the planner: the account's plan now, with its etag. A full planner is 409 `planner_full`. */
    suspend fun takeSuggestion(token: String, id: Long): ApiMePlan =
        fresh(send("POST", url("me", "searches", "suggestions", id.toString(), "take"), "{}", token).decode(ApiMePlan.serializer()))

    /** "Not interested": the suggestion goes and is never offered again. */
    suspend fun dismissSuggestion(token: String, id: Long) {
        send("POST", url("me", "searches", "suggestions", id.toString(), "dismiss"), "{}", token).close()
    }

    /** Removes one pick (no If-Match needed; one already gone is no error): the plan now, with its etag. */
    suspend fun removePick(token: String, event: Long): ApiPickRemoved =
        fresh(send("DELETE", url("me", "plan", "picks", event.toString()), null, token).decode(ApiPickRemoved.serializer()))

    /** Signs this device out on the server (revokes [token]); an already revoked token is fine. */
    suspend fun revoke(token: String) {
        send("DELETE", url("auth", "token"), null, token).close()
    }

    private suspend fun send(
        method: String,
        url: HttpUrl,
        json: String?,
        token: String? = null,
        etag: String? = null,
        language: String? = null,
    ): Response {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .apply {
                if (token != null) header("Authorization", "Bearer $token")
                if (etag != null) header("If-Match", etag)
                if (language != null) header("Accept-Language", language)
            }
            .method(method, json?.toRequestBody(JSON))
            .build()
        val response = exchange(request)
        if (!response.isSuccessful) throw withContext(Dispatchers.IO) { response.use { error(it) } }
        return response
    }

    private suspend fun <T> Response.decode(strategy: DeserializationStrategy<T>): Fetched<T> =
        withContext(Dispatchers.IO) { use { read(it, strategy) } }

    private fun url(vararg segments: String, query: HttpUrl.Builder.() -> Unit = {}): HttpUrl =
        base.newBuilder().apply {
            segments.forEach { addPathSegment(it) }
            if (segments.isEmpty()) addPathSegment("")
            query()
        }.build()

    private fun <T> fresh(fetched: Fetched<T>): T = when (fetched) {
        is Fetched.Fresh -> fetched.body
        Fetched.NotModified -> throw ApiException(304, "Not modified without an ETag")
    }

    /** A GET with the app token that may come back unchanged (304) since [etag]. */
    private suspend fun <T> authGet(url: HttpUrl, token: String, etag: String?, strategy: DeserializationStrategy<T>): Fetched<T> {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .header("Authorization", "Bearer $token")
            .apply { if (etag != null) header("If-None-Match", etag) }
            .build()
        val response = readOnce(request)
        return withContext(Dispatchers.IO) { response.use { read(it, strategy) } }
    }

    private suspend fun <T> get(url: HttpUrl, etag: String?, strategy: DeserializationStrategy<T>): Fetched<T> {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .apply { if (etag != null) header("If-None-Match", etag) }
            .build()
        val response = readOnce(request)
        // Reading and parsing the body is blocking work: never on the caller's (perhaps main) thread.
        return withContext(Dispatchers.IO) { response.use { read(it, strategy) } }
    }

    /**
     * A GET, asked once more after a moment when the proxy in front of Televisor answers 502–504
     * (its connection to Televisor dropped, or Televisor is restarting): a read is safe to repeat.
     */
    private suspend fun readOnce(request: Request): Response {
        val first = exchange(request)
        // Televisor's own 503 (switched off, with its header) is an answer, not a dropped connection.
        if (first.code !in GATEWAY || first.header(OFF_AIR_HEADER) != null) return first
        // Closing may read off the rest of the error page: a socket read, never on the caller's thread.
        withContext(Dispatchers.IO) { first.close() }
        delay(retryAfter.toMillis())
        return exchange(request)
    }

    /** One request; an answer that went through (304 included) tells [onAir] the switch's state. */
    private suspend fun exchange(request: Request): Response {
        val numbered = request.newBuilder().tag(Asked::class.java, Asked(asked.incrementAndGet())).build()
        val response = http.newCall(numbered).await()
        if (response.code < 400) tell(response, answered(response))
        return response
    }

    /** The order in which requests went out. */
    private class Asked(val number: Long)
    private val asked = AtomicLong()
    private var told = 0L

    /** Tells [onAir], unless a request sent later has been answered already: its answer is the newer one. */
    private fun tell(response: Response, signal: AirSignal) {
        val number = response.request.tag(Asked::class.java)?.number ?: 0L
        synchronized(asked) {
            if (number < told) return
            told = number
            onAir(signal)
        }
    }

    private fun <T> read(response: Response, strategy: DeserializationStrategy<T>): Fetched<T> = when {
        response.code == 304 -> Fetched.NotModified
        response.isSuccessful -> Fetched.Fresh(
            ApiJson.decodeFromString(strategy, response.body.string()),
            response.header("ETag"),
        )
        else -> throw error(response)
    }

    private fun answered(response: Response) = AirSignal.Answered(
        response.header(OFF_AIR_HEADER),
        response.header(DETAIL_HEADER),
        response.request.header("Authorization") != null,
    )

    private fun error(response: Response): ApiException {
        val body = runCatching { response.body.string() }.getOrDefault("")
        val detail = runCatching { ApiJson.decodeFromString(ErrorBody.serializer(), body).error }.getOrNull()
        val message = detail?.message?.ifEmpty { null } ?: response.message.ifEmpty { "error" }
        // Only Televisor's own refusals (JSON) say anything about its switch; a proxy's page doesn't.
        if (detail != null) {
            if (response.code == 503 && detail.code == OFF_AIR) {
                val off = runCatching { ApiJson.decodeFromString(ErrorBody.serializer(), body).offAir }.getOrNull()
                val since = off?.since?.let { runCatching { Instant.parse(it) }.getOrNull() }
                val refused = OffAirException(message, since, off?.note?.trim()?.ifEmpty { null })
                tell(response, AirSignal.Refused(refused))
                return refused
            }
            tell(response, answered(response))
        }
        if (response.code == 412) {
            val current = runCatching { ApiJson.parseToJsonElement(body).jsonObject["current"]?.toString() }.getOrNull()
            if (current != null) return StaleException(message, current)
        }
        return ApiException(response.code, message, detail?.code)
    }

    @Serializable
    private data class ErrorBody(val error: ErrorDetail, @SerialName("off_air") val offAir: OffAirDetail? = null)

    @Serializable
    private data class OffAirDetail(val mode: String? = null, val since: String? = null, val note: String? = null)

    @Serializable
    private data class ErrorDetail(val status: Int = 0, val message: String = "", val code: String? = null)

    companion object {
        val PRODUCTION: HttpUrl = "https://televisor.networkxxiii.de/api/v1/".toHttpUrl()

        /** At most this many programmes per planned-before question. */
        const val PLANNED_BEFORE_MAX = 300
        private val JSON = "application/json".toMediaType()
        private val GATEWAY = 502..504

        /** The switch's state on every API answer while Televisor isn't simply on: `off` or `app-only`. */
        const val OFF_AIR_HEADER = "X-Televisor-Off-Air"

        /** The minimal mode's state on every API answer while it is on: `minimal` (withheld here) or `full`. */
        const val DETAIL_HEADER = "X-Televisor-Detail"
    }
}

/** Runs the call on OkHttp's threads; cancelling the coroutine cancels the request. */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { _, value, _ -> value.close() }
        }

        override fun onFailure(call: Call, e: IOException) {
            cont.resumeWithException(e)
        }
    })
}
