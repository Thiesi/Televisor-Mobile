package de.networkxxiii.fernseher.shell

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import de.networkxxiii.fernseher.core.data.AirMode
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.core.ui.R as UiR

/** Website links to share: anyone can open them, and they open the app where it is installed. */
object Share {
    fun programmeUrl(id: Long) = "https://${OpenRequest.HOST}/event/$id"

    /**
     * The system's share sheet for [text] (a link, or a line and a link). While Televisor's website is
     * off, a short note first: the link opens only in the app.
     */
    fun send(context: Context, text: String, subject: String? = null) {
        hint(FernseherData.get(context).onAir.state.value.mode)?.let {
            Toast.makeText(context, context.getString(it), Toast.LENGTH_LONG).show()
        }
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

    /** What a shared link does while the website is off (null: it is on). */
    fun hint(mode: AirMode): Int? = when (mode) {
        AirMode.On -> null
        AirMode.AppOnly -> UiR.string.off_air_share_app_only
        AirMode.Off -> UiR.string.off_air_share_off
    }
}
