package de.networkxxiii.fernseher.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import de.networkxxiii.fernseher.core.ui.StationColors

/** From this width on the tabs move into a rail on the start side. */
private val RailFrom = 600.dp

/** The app's frame: the tab navigation and the screen of the current tab. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FernseherApp(navController: NavHostController = rememberNavController()) {
    val entry by navController.currentBackStackEntryAsState()
    val current = Tab.entries.firstOrNull { tab ->
        entry?.destination?.hierarchy?.any { it.hasRoute(tab.route::class) } == true
    } ?: Tab.Now
    val select: (Tab) -> Unit = { tab ->
        navController.navigate(tab.route) {
            // Android's tab pattern: each tab keeps its own stack; Back from another tab returns to Now,
            // Back on Now leaves the app.
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(StationColors.Background)
            .semantics { testTagsAsResourceId = true },
    ) {
        if (maxWidth >= RailFrom) {
            Row(Modifier.fillMaxSize()) {
                StationNavigationRail(current, select)
                Box(
                    Modifier
                        .weight(1f)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End),
                        ),
                ) { Screens(navController) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .weight(1f)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                        ),
                ) { Screens(navController) }
                StationNavigationBar(current, select)
            }
        }
    }
}

@Composable
private fun Screens(navController: NavHostController) {
    NavHost(navController, startDestination = NowRoute, modifier = Modifier.fillMaxSize()) {
        composable<NowRoute> { PlaceholderScreen(Tab.Now) }
        composable<GuideRoute> { PlaceholderScreen(Tab.Guide) }
        composable<SearchRoute> { PlaceholderScreen(Tab.Search) }
        composable<PlannerRoute> { PlaceholderScreen(Tab.Planner) }
        composable<SettingsRoute> { PlaceholderScreen(Tab.Settings) }
    }
}
