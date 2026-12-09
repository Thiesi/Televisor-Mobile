package de.networkxxiii.fernseher.shell

import android.content.Context
import android.content.Intent
import android.net.Uri
import de.networkxxiii.fernseher.MainActivity
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** A page to open when the app is started from outside: a reminder, or a link to the website. */
sealed interface OpenRequest {
    /** A programme's page; with [play], it plays the Mediathek once its entries are in (a reminder). */
    data class Programme(val id: Long, val play: Boolean = false) : OpenRequest {
        /**
         * The intent that opens it. [tag] keeps intents for different notifications and actions apart
         * (their pending intents would otherwise be one and the same).
         */
        fun intent(context: Context, tag: String): Intent = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.fromParts("open", tag, null))
            .putExtra(EXTRA_PROGRAMME, id)
            .putExtra(EXTRA_PLAY, play)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    /** One channel's broadcast day; [day] null is today's. */
    data class Channel(val slug: String, val day: LocalDate?) : OpenRequest

    /** A shared planner selection (`/planner?p=…`), in the website's selection code. */
    data class Shared(val code: String) : OpenRequest

    /** A main tab (the guide for the start page, the planner for `/planner`). */
    data class ToTab(val tab: Tab) : OpenRequest

    companion object {
        /** The website's host: its links open in the app (App Links). */
        const val HOST = "televisor.networkxxiii.de"

        private const val EXTRA_PROGRAMME = "de.networkxxiii.fernseher.extra.PROGRAMME"
        private const val EXTRA_PLAY = "de.networkxxiii.fernseher.extra.PLAY"
        private val SLUG = Regex("^[a-z0-9-]{1,64}$")

        /** What an intent asks to open: a reminder's extras, or a website link; null for neither. */
        fun from(intent: Intent?): OpenRequest? {
            intent ?: return null
            val id = intent.getLongExtra(EXTRA_PROGRAMME, -1L)
            if (id >= 0) return Programme(id, intent.getBooleanExtra(EXTRA_PLAY, false))
            if (intent.action != Intent.ACTION_VIEW) return null
            return intent.data?.let(::fromLink)
        }

        /**
         * The page for a website link, as the website's own routes read it: `/event/<id>`,
         * `/channel/<slug>?d=<date>`, `/planner?p=<code>`, `/planner` and the start page. Anything
         * else, or another host, is null.
         */
        fun fromLink(uri: Uri): OpenRequest? {
            if (uri.scheme != "https" || uri.host != HOST) return null
            val parts = uri.pathSegments.orEmpty()
            return when {
                parts.isEmpty() -> ToTab(Tab.Guide)
                parts.size == 2 && parts[0] == "event" -> parts[1].toLongOrNull()?.takeIf { it > 0 }?.let { Programme(it) }
                parts.size == 2 && parts[0] == "channel" && SLUG.matches(parts[1]) -> Channel(parts[1], date(uri.getQueryParameter("d")))
                parts.size == 1 && parts[0] == "planner" -> uri.getQueryParameter("p")?.let(::Shared) ?: ToTab(Tab.Planner)
                else -> null
            }
        }

        private fun date(s: String?): LocalDate? = try {
            s?.let(LocalDate::parse)
        } catch (_: DateTimeParseException) {
            null
        }
    }
}
