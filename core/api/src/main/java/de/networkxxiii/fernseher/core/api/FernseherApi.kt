package de.networkxxiii.fernseher.core.api

import java.io.IOException
import java.time.LocalDate
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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

/** The API answered with an error (`{"error": {"status": …, "message": …}}`), 429 included. */
class ApiException(val status: Int, message: String) : IOException("HTTP $status: $message")

/** JSON as the API writes it; fields added in later versions of v1 are ignored. */
val ApiJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

/**
 * Fernseher's read-only API v1. Nothing personal is sent: no account, no cookie, no identifier beyond
 * the User-Agent "Televisor-Android/<version>". Network failures throw [IOException]; error answers
 * throw [ApiException].
 */
class FernseherApi(
    private val http: OkHttpClient,
    private val base: HttpUrl = PRODUCTION,
    private val userAgent: String = "Televisor-Android",
) {
    suspend fun info(etag: String? = null): Fetched<ApiInfo> = get(url(), etag, ApiInfo.serializer())

    suspend fun channels(etag: String? = null): Fetched<ApiChannelList> =
        get(url("channels"), etag, ApiChannelList.serializer())

    suspend fun genres(lang: String, etag: String? = null): Fetched<ApiGenreList> =
        get(url("genres") { addQueryParameter("lang", lang) }, etag, ApiGenreList.serializer())

    suspend fun day(date: LocalDate, etag: String? = null): Fetched<ApiDay> =
        get(url("days", date.toString()), etag, ApiDay.serializer())

    suspend fun event(id: Long): ApiEventDetail =
        fresh(get(url("events", id.toString()), null, ApiEventDetail.serializer()))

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
        val response = http.newCall(call).await()
        return withContext(Dispatchers.IO) { response.use { fresh(read(it, ApiPlanResult.serializer())) } }
    }

    /** The stream to hand to a player: all languages where the broadcaster has them, unless [quality]. */
    suspend fun stream(mediaId: Long, quality: String? = null): ApiStreamChoice =
        fresh(get(url("media", mediaId.toString(), "stream") {
            if (quality != null) addQueryParameter("q", quality)
        }, null, ApiStreamChoice.serializer()))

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

    private suspend fun <T> get(url: HttpUrl, etag: String?, strategy: DeserializationStrategy<T>): Fetched<T> {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .header("User-Agent", userAgent)
            .apply { if (etag != null) header("If-None-Match", etag) }
            .build()
        val response = http.newCall(request).await()
        // Reading and parsing the body is blocking work: never on the caller's (perhaps main) thread.
        return withContext(Dispatchers.IO) { response.use { read(it, strategy) } }
    }

    private fun <T> read(response: Response, strategy: DeserializationStrategy<T>): Fetched<T> = when {
        response.code == 304 -> Fetched.NotModified
        response.isSuccessful -> Fetched.Fresh(
            ApiJson.decodeFromString(strategy, response.body.string()),
            response.header("ETag"),
        )
        else -> throw error(response)
    }

    private fun error(response: Response): ApiException {
        val message = runCatching {
            ApiJson.decodeFromString(ErrorBody.serializer(), response.body.string()).error.message
        }.getOrNull()
        return ApiException(response.code, message ?: response.message.ifEmpty { "error" })
    }

    @Serializable
    private data class ErrorBody(val error: ErrorDetail)

    @Serializable
    private data class ErrorDetail(val status: Int = 0, val message: String = "")

    companion object {
        val PRODUCTION: HttpUrl = "https://televisor.networkxxiii.de/api/v1/".toHttpUrl()
        private val JSON = "application/json".toMediaType()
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
