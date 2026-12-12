package de.networkxxiii.fernseher.shell

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import de.networkxxiii.fernseher.R
import kotlinx.serialization.Serializable

/** Routes of the main tabs (type-safe navigation). */
@Serializable data object NowRoute
@Serializable data object GuideRoute
@Serializable data object SearchRoute
@Serializable data object PlannerRoute
@Serializable data object SettingsRoute

/** One channel's day; [day] is the broadcast day as an epoch day. Opens on top of the current tab. */
@Serializable data class ChannelRoute(val slug: String, val day: Long)

/** A shared planner selection (a `?p=` link), in the website's selection code. Opens on top of the current tab. */
@Serializable data class SharedPlanRoute(val code: String)

/** A programme's page. Opens on top of the current tab; with [play], it plays the Mediathek once loaded. */
@Serializable data class ProgrammeRoute(val id: Long, val play: Boolean = false)

/** The person's downloads to Televisor (M8.5). Opens on top of the current tab. */
@Serializable data object DownloadsRoute

/** The person's clips. Opens on top of the current tab. */
@Serializable data object ClipsRoute

/** The clip editor for a finished download. */
@Serializable data class EditorRoute(val download: Long)

/** Past plans (M9), one broadcast day ([day] as an epoch day; null for the latest with entries). Opens on top of the current tab. */
@Serializable data class PastPlansRoute(val day: Long? = null)

/** Kept searches, their suggestions and additions (M9). Opens on top of the current tab. */
@Serializable data object KeptSearchesRoute

/** The five main tabs, in the order the navigation shows them. */
enum class Tab(val route: Any, @param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    Now(NowRoute, R.string.tab_now, R.drawable.ic_tab_now),
    Guide(GuideRoute, R.string.tab_guide, R.drawable.ic_tab_guide),
    Search(SearchRoute, R.string.tab_search, R.drawable.ic_tab_search),
    Planner(PlannerRoute, R.string.tab_planner, R.drawable.ic_tab_planner),
    Settings(SettingsRoute, R.string.tab_settings, R.drawable.ic_tab_settings),
    ;

    /** Test tag of the tab's control in the navigation. */
    val navTag: String get() = "nav_${name.lowercase()}"

    /** Test tag of the tab's screen. */
    val screenTag: String get() = "screen_${name.lowercase()}"
}
