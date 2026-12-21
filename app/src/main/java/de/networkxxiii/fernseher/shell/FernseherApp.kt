package de.networkxxiii.fernseher.shell

import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.toRoute
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.ViewModelStore
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.Alignment
import androidx.compose.runtime.key
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.remember
import de.networkxxiii.fernseher.planner.PlannerScreen
import de.networkxxiii.fernseher.account.SignUpReturn
import de.networkxxiii.fernseher.planner.SharedPlanScreen
import de.networkxxiii.fernseher.guide.PickActions
import de.networkxxiii.fernseher.guide.LocalPickActions
import de.networkxxiii.fernseher.guide.LocalPlannedBefore
import de.networkxxiii.fernseher.guide.PlannedBeforeMarks
import de.networkxxiii.fernseher.planner.KeptSearchesScreen
import de.networkxxiii.fernseher.planner.PastPlansScreen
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
import de.networkxxiii.fernseher.account.startSignIn
import de.networkxxiii.fernseher.core.data.AccountState
import de.networkxxiii.fernseher.core.data.BroadcastDay
import de.networkxxiii.fernseher.core.data.DataStatus
import de.networkxxiii.fernseher.core.data.FernseherData
import de.networkxxiii.fernseher.guide.ChannelScreen
import de.networkxxiii.fernseher.guide.GuideScreen
import de.networkxxiii.fernseher.now.NowScreen
import de.networkxxiii.fernseher.library.ClipsScreen
import de.networkxxiii.fernseher.library.DownloadsScreen
import de.networkxxiii.fernseher.library.EditorScreen
import de.networkxxiii.fernseher.search.SearchScreen
import de.networkxxiii.fernseher.settings.SettingsScreen
import de.networkxxiii.fernseher.programme.ProgrammeScreen
import de.networkxxiii.fernseher.core.ui.StationColors
import java.time.Instant

/** From this width on the tabs move into a rail on the start side. */
private val RailFrom = 600.dp

/** From this width on a programme opens in a pane beside the list or grid it was chosen from. */
private val PaneFrom = 840.dp

/** Pages of one column (lists, the programme page, settings) stay this wide at most, centred. */
private val ReadingWidth = 720.dp

object ShellTags {
    const val PANE = "programme_pane"
}

/** The app's frame: the tab navigation and the screen of the current tab. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun FernseherApp(
    navController: NavHostController = rememberNavController(),
    data: DataViewModel = viewModel(),
    opened: OpenRequest? = null,
    onOpened: () -> Unit = {},
) {
    // Televisor is off for this person: only the off-air page, nothing from the cache.
    val air by data.air.collectAsStateWithLifecycle()
    if (air.refused) {
        OffAirGate(data, air, opened, onOpened)
        return
    }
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
    // The programme shown in the pane beside the screen (wide windows only), and the airings opened
    // from it on top, so a window that narrows can show the same pages full size.
    var pane by rememberSaveable { mutableStateOf<Long?>(null) }
    var paneStack by rememberSaveable { mutableStateOf<List<Long>>(emptyList()) }
    Tab.entries.firstOrNull { tab -> entry?.destination?.hasRoute(tab.route::class) == true }?.let { current = it }
    val select: (Tab) -> Unit = { tab ->
        pane = null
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
    val context = LocalContext.current
    LaunchedEffect(opened) {
        when (opened) {
            null -> return@LaunchedEffect
            // Tapping the same reminder again doesn't stack the page once more.
            is OpenRequest.Programme -> navController.navigate(ProgrammeRoute(opened.id, opened.play)) { launchSingleTop = true }
            is OpenRequest.Channel ->
                navController.navigate(ChannelRoute(opened.slug, (opened.day ?: BroadcastDay.of(data.clock.instant())).toEpochDay()))
            is OpenRequest.Shared -> navController.navigate(SharedPlanRoute(opened.code))
            is OpenRequest.ToTab -> select(opened.tab)
            // An open past-plans page keeps its day: the link's day replaces it.
            is OpenRequest.PastPlans -> navController.navigate(PastPlansRoute(opened.day?.toEpochDay())) {
                if (navController.currentBackStackEntry?.destination?.hasRoute<PastPlansRoute>() == true) {
                    popUpTo<PastPlansRoute> { inclusive = true }
                }
            }
            is OpenRequest.KeptSearches -> navController.navigate(KeptSearchesRoute) { launchSingleTop = true }
            // Back from the sign-in: finish it, and show how it went where it was started.
            is OpenRequest.SignIn -> {
                data.completeSignIn(opened)
                select(Tab.Settings)
            }
            // Back from creating an account: on to the sign-in, which asks for the new password once;
            // only for a sign-up started here, and not while signed in or finishing a sign-in.
            is OpenRequest.Registered -> {
                select(Tab.Settings)
                val fernseher = FernseherData.get(context)
                val ours = SignUpReturn.take(context, fernseher.clock)
                val account = fernseher.account
                if (ours && account.state.value !is AccountState.SignedIn && !account.working.value) startSignIn(context)
            }
        }
        onOpened()
    }
    val picked by data.picked.collectAsStateWithLifecycle()
    val pickActions = remember(picked) { PickActions(picked, data::pick) }
    val signedIn by data.signedIn.collectAsStateWithLifecycle()
    val marks by data.plannedBefore.collectAsStateWithLifecycle()
    val plannedBefore = remember(signedIn, marks) { if (signedIn) PlannedBeforeMarks(marks, data.wantPlannedBefore) else null }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(StationColors.Background)
            .semantics { testTagsAsResourceId = true },
    ) {
        val wide = maxWidth >= PaneFrom
        // Narrowed (rotated, a window resized) with a programme in the pane: it becomes the page.
        LaunchedEffect(wide) {
            if (!wide) pane?.let { root ->
                val pages = paneStack.takeIf { it.firstOrNull() == root } ?: listOf(root)
                pane = null
                pages.forEach { navController.navigate(ProgrammeRoute(it)) }
            }
        }
        val openProgramme: (Long) -> Unit = { id -> if (wide) pane = id else navController.navigate(ProgrammeRoute(id)) }
        val screens: @Composable () -> Unit = {
            CompositionLocalProvider(LocalPickActions provides pickActions, LocalPlannedBefore provides plannedBefore) {
                Screens(navController, status, now, data::refresh, select, openProgramme)
            }
        }
        if (maxWidth >= RailFrom) {
            val paneWidth = (maxWidth * 0.42f).coerceIn(360.dp, 480.dp)
            Row(Modifier.fillMaxSize()) {
                StationNavigationRail(current, select)
                Row(
                    Modifier
                        .weight(1f)
                        .windowInsetsPadding(
                            WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End),
                        ),
                ) {
                    // The screen keeps its place in the composition whether the pane is open or not.
                    Box(Modifier.weight(1f)) { screens() }
                    pane?.let { id ->
                        CompositionLocalProvider(LocalPickActions provides pickActions, LocalPlannedBefore provides plannedBefore) {
                            ProgrammePane(
                                id, now,
                                onStack = { paneStack = it },
                                onClose = { pane = null },
                                onChannel = { slug, day -> navController.navigate(ChannelRoute(slug, day.toEpochDay())) },
                                onPlanner = { select(Tab.Planner) },
                                onDownloads = { navController.toLibrary(DownloadsRoute) },
                                onPast = { day -> navController.navigate(PastPlansRoute(day.toEpochDay())) },
                                modifier = Modifier.width(paneWidth).fillMaxHeight(),
                            )
                        }
                    }
                }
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

/**
 * A programme in the pane: a small navigation of its own, so its page works as the full one and other
 * airings opened from it stack there. Back steps back in the pane, then closes it.
 */
@Composable
private fun ProgrammePane(
    id: Long,
    now: Instant,
    onStack: (List<Long>) -> Unit,
    onClose: () -> Unit,
    onChannel: (String, java.time.LocalDate) -> Unit,
    onPlanner: () -> Unit,
    onDownloads: () -> Unit,
    onPast: (java.time.LocalDate) -> Unit,
    modifier: Modifier,
) {
    key(id) {
        // The pane's pages keep their view models only while it is open (its own navigation would
        // otherwise leave them in the activity's store when it closes).
        val store = remember { ViewModelStore() }
        DisposableEffect(store) { onDispose { store.clear() } }
        val owner = remember(store) { object : ViewModelStoreOwner { override val viewModelStore = store } }
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
            PaneNavigation(id, now, onStack, onClose, onChannel, onPlanner, onDownloads, onPast, modifier)
        }
    }
}

@Composable
private fun PaneNavigation(
    id: Long,
    now: Instant,
    onStack: (List<Long>) -> Unit,
    onClose: () -> Unit,
    onChannel: (String, java.time.LocalDate) -> Unit,
    onPlanner: () -> Unit,
    onDownloads: () -> Unit,
    onPast: (java.time.LocalDate) -> Unit,
    modifier: Modifier,
) {
    val paneNav = rememberNavController()
    // The page on top, after the pane's first: what a narrower window opens (with the first under it).
    val top by paneNav.currentBackStackEntryAsState()
    LaunchedEffect(top) {
        val shown = top?.takeIf { it.destination.hasRoute(ProgrammeRoute::class) }?.toRoute<ProgrammeRoute>()?.id
        onStack(listOfNotNull(id, shown).distinct())
    }
    // Before the pane's own navigation: that one takes Back while it has pages to go back to.
    BackHandler(onBack = onClose)
    Box(
        modifier
            .drawBehind { drawLine(StationColors.Line, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx()) }
            .padding(start = 1.dp)
            .testTag(ShellTags.PANE),
    ) {
        NavHost(paneNav, startDestination = ProgrammeRoute(id), modifier = Modifier.fillMaxSize()) {
            composable<ProgrammeRoute> {
                ProgrammeScreen(
                    now,
                    onBack = { if (!paneNav.popBackStack()) onClose() },
                    onProgramme = { paneNav.navigate(ProgrammeRoute(it)) },
                    onChannel = onChannel,
                    onPlanner = onPlanner,
                    onDownloads = onDownloads,
                    onPast = onPast,
                )
            }
        }
    }
}

/**
 * Opens the downloads or clips page: back to it when it is already on the way back (never twice
 * on the stack, whichever way round the two pages were opened), else on top.
 */
private inline fun <reified T : Any> NavHostController.toLibrary(route: T) {
    if (!popBackStack<T>(inclusive = false)) navigate(route) { launchSingleTop = true }
}

/** A page of one column: at most [ReadingWidth] wide, centred in a wide window. */
@Composable
private fun Readable(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = ReadingWidth).fillMaxSize()) { content() }
    }
}

@Composable
private fun Screens(
    navController: NavHostController,
    status: DataStatus?,
    now: Instant,
    onRefresh: () -> Unit,
    onTab: (Tab) -> Unit,
    openProgramme: (Long) -> Unit,
) {
    val toSettings = { onTab(Tab.Settings) }
    NavHost(navController, startDestination = NowRoute, modifier = Modifier.fillMaxSize()) {
        composable<NowRoute> { Readable { NowScreen(status, now, onRefresh, onProgramme = openProgramme) } }
        composable<GuideRoute> {
            GuideScreen(
                status, now, onRefresh,
                onChannel = { slug, day -> navController.navigate(ChannelRoute(slug, day.toEpochDay())) },
                onProgramme = openProgramme,
                onSettings = toSettings,
            )
        }
        composable<ChannelRoute> {
            Readable {
                ChannelScreen(
                    status, now,
                    onBack = { navController.popBackStack() },
                    onProgramme = openProgramme,
                    onSettings = toSettings,
                )
            }
        }
        composable<ProgrammeRoute> {
            Readable {
                ProgrammeScreen(
                    now,
                    onBack = { navController.popBackStack() },
                    onProgramme = { navController.navigate(ProgrammeRoute(it)) },
                    onChannel = { slug, day -> navController.navigate(ChannelRoute(slug, day.toEpochDay())) },
                    onPlanner = { onTab(Tab.Planner) },
                    onDownloads = { navController.toLibrary(DownloadsRoute) },
                    onPast = { day -> navController.navigate(PastPlansRoute(day.toEpochDay())) },
                )
            }
        }
        composable<SearchRoute> {
            Readable {
                SearchScreen(
                    status, now, onProgramme = openProgramme, onSettings = toSettings,
                    onKeptSearches = { navController.navigate(KeptSearchesRoute) { launchSingleTop = true } },
                )
            }
        }
        composable<PlannerRoute> {
            Readable {
                PlannerScreen(
                    now,
                    onProgramme = openProgramme,
                    onGuide = { onTab(Tab.Guide) },
                    onPast = { navController.navigate(PastPlansRoute()) { launchSingleTop = true } },
                    onKeptSearches = { navController.navigate(KeptSearchesRoute) { launchSingleTop = true } },
                )
            }
        }
        composable<SharedPlanRoute> {
            Readable {
                SharedPlanScreen(
                    now,
                    onProgramme = openProgramme,
                    onGuide = { onTab(Tab.Guide) },
                    onOwn = {
                        navController.popBackStack()
                        onTab(Tab.Planner)
                    },
                )
            }
        }
        composable<SettingsRoute> {
            Readable {
                SettingsScreen(
                    status, now, onSync = onRefresh,
                    onDownloads = { navController.toLibrary(DownloadsRoute) },
                    onClips = { navController.toLibrary(ClipsRoute) },
                )
            }
        }
        composable<DownloadsRoute> {
            Readable {
                DownloadsScreen(
                    now,
                    onBack = { navController.popBackStack() },
                    onProgramme = openProgramme,
                    onCut = { navController.navigate(EditorRoute(it)) },
                    onClips = { navController.toLibrary(ClipsRoute) },
                )
            }
        }
        composable<ClipsRoute> {
            Readable {
                ClipsScreen(
                    now,
                    onBack = { navController.popBackStack() },
                    onProgramme = openProgramme,
                    onDownloads = { navController.toLibrary(DownloadsRoute) },
                )
            }
        }
        composable<PastPlansRoute> {
            Readable {
                PastPlansScreen(
                    now,
                    onBack = { navController.popBackStack() },
                    onProgramme = openProgramme,
                )
            }
        }
        composable<KeptSearchesRoute> {
            Readable {
                KeptSearchesScreen(
                    now,
                    onBack = { navController.popBackStack() },
                    onProgramme = openProgramme,
                    onSearch = { onTab(Tab.Search) },
                )
            }
        }
        composable<EditorRoute> {
            Readable {
                EditorScreen(
                    onBack = { navController.popBackStack() },
                    // The new clip is on the clips page; Back from there returns to the downloads.
                    onCut = {
                        navController.popBackStack<EditorRoute>(inclusive = true)
                        navController.toLibrary(ClipsRoute)
                    },
                )
            }
        }
    }
}
