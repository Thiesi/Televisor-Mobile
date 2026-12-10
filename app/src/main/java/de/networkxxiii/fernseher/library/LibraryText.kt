package de.networkxxiii.fernseher.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import de.networkxxiii.fernseher.R
import de.networkxxiii.fernseher.core.api.ApiDownload
import de.networkxxiii.fernseher.core.data.Done
import java.util.Locale

/** How the website writes sizes and names states (web/base.py `size`, `quality`, the pages' status names). */
object LibraryText {
    /** "850 MB", "1.4 GB" (German "1,4 GB"), "?" when unknown. */
    fun size(bytes: Long?, lang: String): String {
        if (bytes == null) return "?"
        val mb = bytes / 1024.0 / 1024.0
        val gb = mb / 1024.0
        val text = when {
            mb < 1000 -> String.format(Locale.ROOT, "%.0f MB", mb)
            gb >= 100 -> String.format(Locale.ROOT, "%.0f GB", gb)
            else -> String.format(Locale.ROOT, "%.1f GB", gb)
        }
        // Number and unit never part at a line end.
        return (if (lang == "de") text.replace('.', ',') else text).replace(' ', ' ')
    }
}

@Composable
fun qualityName(quality: String): String = when (quality) {
    "hd" -> stringResource(R.string.library_quality_hd)
    "normal" -> stringResource(R.string.library_quality_normal)
    "small" -> stringResource(R.string.library_quality_small)
    else -> quality
}

@Composable
fun downloadStatusName(status: String): String = when (status) {
    ApiDownload.QUEUED -> stringResource(R.string.library_status_queued)
    ApiDownload.RUNNING -> stringResource(R.string.library_status_running)
    ApiDownload.DONE -> stringResource(R.string.library_status_done)
    ApiDownload.FAILED -> stringResource(R.string.library_status_failed)
    ApiDownload.CANCELLED -> stringResource(R.string.library_status_cancelled)
    else -> status
}

@Composable
fun clipStatusName(status: String): String =
    if (status == ApiDownload.RUNNING) stringResource(R.string.library_status_cutting) else downloadStatusName(status)

@Composable
fun sendStatusName(status: String): String? = when (status) {
    "queued" -> stringResource(R.string.library_send_queued)
    "sending" -> stringResource(R.string.library_send_sending)
    "sent" -> stringResource(R.string.library_send_sent)
    "failed" -> stringResource(R.string.library_send_failed)
    else -> null
}

/** What a refused action says: the server's sentence where it gave one. */
@Composable
fun Done.No.text(): String = message ?: stringResource(if (offline) R.string.library_offline else R.string.library_failed)
