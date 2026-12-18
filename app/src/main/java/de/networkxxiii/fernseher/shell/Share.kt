package de.networkxxiii.fernseher.shell

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent

/** Website links to share: anyone can open them, and they open the app where it is installed. */
object Share {
    fun programmeUrl(id: Long) = "https://${OpenRequest.SHOWN_HOST}/event/$id"

    /** The system's share sheet for [text] (a link, or a line and a link). */
    fun send(context: Context, text: String, subject: String? = null) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        if (subject != null) send.putExtra(Intent.EXTRA_SUBJECT, subject)
        val chooser = Intent.createChooser(send, null)
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            // Nothing to share with.
        }
    }
}
