package de.networkxxiii.fernseher.shell

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.edit
import de.networkxxiii.fernseher.MainActivity
import de.networkxxiii.fernseher.core.data.Selection
import de.networkxxiii.fernseher.tv.TvActivity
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
        fun intent(context: Context, tag: String): Intent = Intent(context, screen(context))
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.fromParts("open", tag, null))
            .putExtra(EXTRA_PROGRAMME, id)
            .putExtra(EXTRA_PLAY, play)
            .putExtra(EXTRA_TOKEN, token(context))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    /** One channel's broadcast day; [day] null is today's. */
    data class Channel(val slug: String, val day: LocalDate?) : OpenRequest

    /** A shared planner selection (`/planner?p=…`), in the website's selection code. */
    data class Shared(val code: String) : OpenRequest

    /** The browser came back from a sign-in (`/app/callback`): its code and state, or its error. */
    data class SignIn(val code: String?, val state: String?, val error: String?) : OpenRequest

    /**
     * Back from creating an account (`/app/registered`, where the station's sign-up form returns):
     * the app goes on with its normal sign-in, unless it is signed in already.
     */
    data object Registered : OpenRequest

    /** Past plans of one broadcast day (`/planner/past?d=`); null for the latest with entries. */
    data class PastPlans(val day: LocalDate?) : OpenRequest

    /** Kept searches (`/planner/searches`, the notification of new finds). Harmless, so without a token. */
    data object KeptSearches : OpenRequest {
        fun intent(context: Context): Intent = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.fromParts("open", "kept-searches", null))
            .putExtra(EXTRA_PAGE, PAGE_KEPT)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    /** A main tab (the guide for the start page, the planner for `/planner`; a widget's heading). */
    data class ToTab(val tab: Tab) : OpenRequest {
        fun intent(context: Context): Intent = Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.fromParts("open", "tab-${tab.name}", null))
            .putExtra(EXTRA_TAB, tab.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }

    companion object {
        /**
         * The website's host: its links open in the app (App Links). Links the app makes keep it in
         * lowercase, although the station writes it Televisor.NETWORKXXIII.de: Android checks a link's
         * verified host exactly, so a capitalised one opens the browser. Links read here may come in any case.
         */
        const val HOST = "televisor.networkxxiii.de"

        private const val EXTRA_PROGRAMME = "de.networkxxiii.fernseher.extra.PROGRAMME"
        private const val EXTRA_PLAY = "de.networkxxiii.fernseher.extra.PLAY"
        private const val EXTRA_TOKEN = "de.networkxxiii.fernseher.extra.TOKEN"
        private const val EXTRA_TAB = "de.networkxxiii.fernseher.extra.TAB"
        private const val EXTRA_PAGE = "de.networkxxiii.fernseher.extra.PAGE"
        private const val PAGE_KEPT = "kept-searches"
        private val SLUG = Regex("^[a-z0-9-]{1,64}$")

        /** The app's screen on this device: the TV's on a TV (a reminder opens its programme there). */
        private fun screen(context: Context): Class<*> =
            if (context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) TvActivity::class.java else MainActivity::class.java

        /**
         * The app's own secret for its notifications' intents: the activity is exported (for the
         * launcher and links), and only the app's own reminders may ask it to play something.
         */
        private fun token(context: Context): String {
            val prefs = context.getSharedPreferences("open", Context.MODE_PRIVATE)
            prefs.getString("token", null)?.let { return it }
            val token = java.util.UUID.randomUUID().toString()
            prefs.edit { putString("token", token) }
            return token
        }

        /** What an intent asks to open: one of the app's reminders, or a website link; null for neither. */
        fun from(context: Context, intent: Intent?): OpenRequest? {
            intent ?: return null
            val id = intent.getLongExtra(EXTRA_PROGRAMME, -1L)
            if (id >= 0) {
                if (intent.getStringExtra(EXTRA_TOKEN) != token(context)) return null
                return Programme(id, intent.getBooleanExtra(EXTRA_PLAY, false))
            }
            if (intent.action != Intent.ACTION_VIEW) return null
            // Opening a tab is harmless, so it needs no token.
            intent.getStringExtra(EXTRA_TAB)?.let { name -> return Tab.entries.firstOrNull { it.name == name }?.let(::ToTab) }
            if (intent.getStringExtra(EXTRA_PAGE) == PAGE_KEPT) return KeptSearches
            return intent.data?.let(::fromLink)
        }

        /**
         * The page for a website link, as the website's own routes read it: `/event/<id>`,
         * `/channel/<slug>?d=<date>`, `/planner?p=<code>`, `/planner`, `/planner/past?d=<date>`,
         * `/planner/searches` and the start page; and the
         * sign-in's way back, `/app/callback`, and the sign-up's, `/app/registered`, in any case of the host
         * (the station writes it Televisor.NETWORKXXIII.de). Anything else, or another host, is null.
         */
        fun fromLink(uri: Uri): OpenRequest? {
            if (!"https".equals(uri.scheme, ignoreCase = true) || !HOST.equals(uri.host, ignoreCase = true)) return null
            val parts = uri.pathSegments.orEmpty()
            return when {
                parts.isEmpty() -> ToTab(Tab.Guide)
                parts.size == 2 && parts[0] == "event" -> parts[1].toLongOrNull()?.takeIf { it > 0 }?.let { Programme(it) }
                parts.size == 2 && parts[0] == "channel" && SLUG.matches(parts[1]) -> Channel(parts[1], date(uri.getQueryParameter("d")))
                // A shared selection with nothing readable in it is just the planner.
                parts == listOf("app", "callback") ->
                    SignIn(uri.getQueryParameter("code"), uri.getQueryParameter("state"), uri.getQueryParameter("error"))
                parts == listOf("app", "registered") -> Registered
                parts == listOf("planner", "past") -> PastPlans(date(uri.getQueryParameter("d")))
                parts == listOf("planner", "searches") -> KeptSearches
                parts.size == 1 && parts[0] == "planner" ->
                    uri.getQueryParameter("p")?.takeIf { Selection.decode(it).isNotEmpty() }?.let(::Shared) ?: ToTab(Tab.Planner)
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
