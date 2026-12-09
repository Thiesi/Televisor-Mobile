package de.networkxxiii.fernseher.shell

import android.content.Context
import android.content.Intent
import android.net.Uri
import de.networkxxiii.fernseher.MainActivity

/** A page to open when the app is started from outside: a reminder now, links later. */
data class OpenRequest(val programme: Long, val play: Boolean = false) {
    /**
     * The intent that opens it. [tag] keeps intents for different notifications and actions apart
     * (their pending intents would otherwise be one and the same).
     */
    fun intent(context: Context, tag: String): Intent = Intent(context, MainActivity::class.java)
        .setAction(Intent.ACTION_VIEW)
        .setData(Uri.fromParts("open", tag, null))
        .putExtra(EXTRA_PROGRAMME, programme)
        .putExtra(EXTRA_PLAY, play)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    companion object {
        private const val EXTRA_PROGRAMME = "de.networkxxiii.fernseher.extra.PROGRAMME"
        private const val EXTRA_PLAY = "de.networkxxiii.fernseher.extra.PLAY"

        fun from(intent: Intent?): OpenRequest? {
            val id = intent?.getLongExtra(EXTRA_PROGRAMME, -1L) ?: return null
            if (id < 0) return null
            return OpenRequest(id, intent.getBooleanExtra(EXTRA_PLAY, false))
        }
    }
}
