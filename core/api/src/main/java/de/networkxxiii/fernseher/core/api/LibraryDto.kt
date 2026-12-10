package de.networkxxiii.fernseher.core.api

import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A download to Televisor (M8.5): shared between users, one per Mediathek entry and quality, as on
 * the website. [status] is queued, running, done, failed or cancelled; [error] a sentence or null.
 */
@Serializable
data class ApiDownload(
    val id: Long,
    val media: Long? = null,
    val event: Long? = null,
    val title: String = "",
    val sender: String = "",
    val quality: String = "",
    @SerialName("duration_s") val durationS: Int? = null,
    val status: String,
    @SerialName("bytes_done") val bytesDone: Long = 0,
    @SerialName("bytes_total") val bytesTotal: Long? = null,
    @SerialName("estimate_bytes") val estimateBytes: Long? = null,
    val error: String? = null,
    @Serializable(InstantIso::class) val created: Instant? = null,
    @Serializable(InstantIso::class) val started: Instant? = null,
    @Serializable(InstantIso::class) val finished: Instant? = null,
) {
    val active: Boolean get() = status == QUEUED || status == RUNNING

    companion object {
        const val QUEUED = "queued"
        const val RUNNING = "running"
        const val DONE = "done"
        const val FAILED = "failed"
        const val CANCELLED = "cancelled"
    }
}

/** The person's downloads, newest first, and the storage they share ([free] null if unknown). */
@Serializable
data class ApiDownloadList(
    val downloads: List<ApiDownload> = emptyList(),
    val used: Long = 0,
    val quota: Long = 0,
    val free: Long? = null,
)

@Serializable
data class ApiDownloadIn(val media: Long, val quality: String, val event: Long? = null)

/** A file of a clip: one per part, or one for all parts joined. */
@Serializable
data class ApiClipFile(val position: Int, val segments: List<List<Double>> = emptyList(), val bytes: Long? = null)

/**
 * A clip cut from a download: private to the person. [segments] are `[start_s, end_s]` pairs;
 * [sendStatus] is "", queued, sending, sent or failed, [sendProblem] the reason as a sentence.
 */
@Serializable
data class ApiClip(
    val id: Long,
    val download: Long? = null,
    val media: Long? = null,
    val event: Long? = null,
    val title: String = "",
    val sender: String = "",
    val kind: String = VIDEO,
    val joined: Boolean = false,
    val segments: List<List<Double>> = emptyList(),
    val status: String,
    val error: String? = null,
    @Serializable(InstantIso::class) val created: Instant? = null,
    @Serializable(InstantIso::class) val finished: Instant? = null,
    val files: List<ApiClipFile> = emptyList(),
    @SerialName("send_status") val sendStatus: String = "",
    @SerialName("send_problem") val sendProblem: String? = null,
    @SerialName("catbird_url") val catbirdUrl: String? = null,
) {
    val active: Boolean get() = status == ApiDownload.QUEUED || status == ApiDownload.RUNNING ||
        sendStatus == "queued" || sendStatus == "sending"

    companion object {
        const val VIDEO = "video"
        const val AUDIO = "audio"
    }
}

/** The person's clips, and whether they may send to Catbird ([catbird]: whether Catbird is set up at all). */
@Serializable
data class ApiClipList(
    val clips: List<ApiClip> = emptyList(),
    @SerialName("can_send") val canSend: Boolean = false,
    val catbird: Boolean = false,
)

@Serializable
data class ApiClipIn(val segments: List<List<Double>>, val joined: Boolean, val kind: String)

/** A signed link to a stored file, for a player or the download manager: no header needed, valid until [expires]. */
@Serializable
data class ApiFileLink(val url: String, @Serializable(InstantIso::class) val expires: Instant? = null)
