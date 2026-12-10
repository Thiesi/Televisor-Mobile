package de.networkxxiii.fernseher.library

import android.app.Activity
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import androidx.core.net.toUri

/** Hands the files stored in Televisor to the device: a player, or the system's download manager. */
object LibraryFiles {
    const val VIDEO = "video/mp4"
    const val AUDIO = "audio/mp4"

    /** Plays a signed link in a video or audio player; false when no app on the device can. */
    fun play(context: Context, url: String, type: String): Boolean {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(url.toUri(), type)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    /**
     * Saves a signed link (`save=1`) as [name] in the device's Downloads folder, through the system's
     * download manager (it shows the progress and resumes). Before Android 10 that folder needs a
     * storage permission the app does not ask for: there the browser saves it.
     */
    fun save(context: Context, url: String, name: String): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val manager = context.getSystemService(DownloadManager::class.java)
            if (manager != null) {
                try {
                    manager.enqueue(
                        DownloadManager.Request(url.toUri())
                            .setTitle(name)
                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name),
                    )
                    return true
                } catch (_: IllegalStateException) {
                    // No shared storage just now: the browser may still manage.
                } catch (_: SecurityException) {
                }
            }
        }
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    /** A file name from a title: "Tatort – Das Gelübde (HD).mp4", without characters file systems refuse. */
    fun name(title: String, detail: String, extension: String): String {
        val base = title.replace(Regex("""[\/:*?"<>|\p{Cntrl}]"""), " ").replace(Regex("""\s+"""), " ").trim().take(100)
        val tail = if (detail.isNotEmpty()) " ($detail)" else ""
        return (base.ifEmpty { "Televisor" } + tail + "." + extension)
    }
}
