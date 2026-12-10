package de.networkxxiii.fernseher.shell

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import de.networkxxiii.fernseher.planner.PlannerScreen
import de.networkxxiii.fernseher.planner.SharedPlanScreen
import de.networkxxiii.fernseher.guide.PickActions
import de.networkxxiii.fernseher.guide.LocalPickActions
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.guide.ChannelScreen
import de.networkxxiii.fernseher.guide.GuideScreen
import de.networkxxiii.fernseher.now.NowScreen
import de.networkxxiii.fernseher.search.SearchScreen
import de.networkxxiii.fernseher.settings.SettingsScreen
import de.networkxxiii.fernseher.programme.ProgrammeScreen
import de.networkxxiii.fernseher.core.ui.StationColors
import java.time.Instant

/** From this width on the tabs move into a rail on the start side. */
private val RailFrom = 600.dp

/** The app's frame: the tab navigation and the screen of the current tab. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FernseherApp(
    navController: NavHostController = rememberNavController(),
    data: DataViewModel = viewModel(),
    opened: OpenRequest? = null,
    onOpened: () -> Unit = {},
) {
    val status by data.status.collectAsStateWithLifecycle()
    val now by rememberNow(data.clock)
    // Each time the app comes to the front: sync unless the last sync is recent; then, while it stays
    // there, read the account once a minute, so changes made on the website show (as the website does).
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(data, owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            data.syncIfDue()
            data.followAccount()
        }
    }
    // The current tab follows the tab screens; a channel or programme page opened from a tab belongs
    // to it, and the tab keeps that stack when the user switches away and back.
    val entry by navController.currentBackStackEntryAsState()
    var current by rememberSaveable { mutableStateOf(Tab.Now) }
    Tab.entries.firstOrNull { tab -> entry?.destination?.hasRoute(tab.route::class) == true }?.let { current = it }
    val select: (Tab) -> Unit = { tab ->
        navController.navigate(tab.route) {
            // Android's tab pattern: each tab keeps its own stack; Back from another tab returns to Now,
            // Back on Now leaves the app.
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    // A page asked for from outside (a reminder, a website link) opens on top of the current tab; a
    // tab asked for is selected.
    LaunchedEffect(opened) {
        when (opened) {
            null -> return@LaunchedEffect
            // Tapping the same reminder again doesn't stack the page once more.
            is OpenRequest.Programme -> navController.navigate(ProgrammeRoute(opened.id, opened.play)) { launchSingleTop = true }
            is OpenRequest.Channel ->
                navController.navigate(ChannelRoute(opened.slug, (opened.day ?: BroadcastDay.of(data.clock.instant())).toEpochDay()))
            is OpenRequest.Shared -> navController.navigate(SharedPlanRoute(opened.code))
            is OpenRequest.ToTab -> select(opened.tab)
            // Back from the sign-in: finish it, and show how it went where it was started.
            is OpenRequest.SignIn -> {
                data.completeSignIn(opened)
                select(Tab.Settings)
            }
        }
        onOpened()
    }
    val picked by data.picked.collectAsStateWithLifecycle()
    val pickActions = remember(picked) { PickActions(picked, data::pick) }
    val screens: @Composable () -> Unit = {
        CompositionLocalProvider(LocalPickActions provides pickActions) { Screens(navController, status, now, data::refresh, select) }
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
                ) { screens() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .weight(1f)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                        ),
                ) { screens() }
                StationNavigationBar(current, select)
            }
        }
    }
}

@Composable
private fun Screens(navController: NavHostController, status: DataStatus?, now: Instant, onRefresh: () -> Unit, onTab: (Tab) -> Unit) {
    val toSettings = { onTab(Tab.Settings) }
    NavHost(navController, startDestination = NowRoute, modifier = Modifier.fillMaxSize()) {
        composable<NowRoute> { NowScreen(status, now, onRefresh, onProgramme = { navController.navigate(ProgrammeRoute(it)) }) }
        composable<GuideRoute> {
            GuideScreen(
                status, now, onRefresh,
                onChannel = { slug, day -> navController.navigate(ChannelRoute(slug, day.toEpochDay())) },
                onProgramme = { navController.navigate(ProgrammeRoute(it)) },
                onSettings = toSettings,
            )
        }
        composable<ChannelRoute> {
            ChannelScreen(
                status, now,
                onBack = { navController.popBackStack() },
                onProgramme = { navController.navigate(ProgrammeRoute(it)) },
                onSettings = toSettings,
            )
        }
        composable<ProgrammeRoute> {
            ProgrammeScreen(
                now,
                onBack = { navController.popBackStack() },
                onProgramme = { navController.navigate(ProgrammeRoute(it)) },
                onChannel = { slug, day -> navController.navigate(ChannelRoute(slug, day.toEpochDay())) },
                onPlanner = { onTab(Tab.Planner) },
            )
        }
        composable<SearchRoute> { SearchScreen(status, now, onProgramme = { navController.navigate(ProgrammeRoute(it)) }, onSettings = toSettings) }
        composable<PlannerRoute> {
            PlannerScreen(
                now,
                onProgramme = { navController.navigate(ProgrammeRoute(it)) },
                onGuide = { onTab(Tab.Guide) },
            )
        }
        composable<SharedPlanRoute> {
            SharedPlanScreen(
                now,
                onProgramme = { navController.navigate(ProgrammeRoute(it)) },
                onGuide = { onTab(Tab.Guide) },
                onOwn = {
                    navController.popBackStack()
                    onTab(Tab.Planner)
                },
            )
        }
        composable<SettingsRoute> { SettingsScreen(status, now, onSync = onRefresh) }
    }
}
