package com.kevinxu.rimlight.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.ImageLoader
import coil3.compose.LocalPlatformContext
import coil3.compose.setSingletonImageLoaderFactory
import coil3.network.ktor3.KtorNetworkFetcherFactory
import coil3.request.crossfade
import com.kevinxu.rimlight.AppGraph
import com.kevinxu.rimlight.LocalAppGraph
import com.kevinxu.rimlight.ui.detail.CoverViewerScreen
import com.kevinxu.rimlight.ui.detail.SongDetailScreen
import com.kevinxu.rimlight.ui.main.LocalSystemBar
import com.kevinxu.rimlight.ui.main.MainScreen
import com.kevinxu.rimlight.ui.main.SystemBarState
import com.kevinxu.rimlight.ui.main.SystemBottomBar
import com.kevinxu.rimlight.ui.main.hasSystemBottomBar
import com.kevinxu.rimlight.ui.navigation.LocalNavigator
import com.kevinxu.rimlight.ui.navigation.Navigator
import com.kevinxu.rimlight.ui.navigation.Route
import com.kevinxu.rimlight.ui.home.BoardPage
import com.kevinxu.rimlight.ui.home.LooksScreen
import com.kevinxu.rimlight.ui.home.warmUpHome
import com.kevinxu.rimlight.ui.scores.Best50PictureScreen
import com.kevinxu.rimlight.ui.scores.ChangesScreen
import com.kevinxu.rimlight.ui.scores.LoginScreen
import com.kevinxu.rimlight.ui.scores.PatternScreen
import com.kevinxu.rimlight.ui.scores.ScoresScreen
import com.kevinxu.rimlight.ui.scores.ShortScreen
import com.kevinxu.rimlight.ui.scores.StrengthsScreen
import com.kevinxu.rimlight.ui.scores.SuggestionsScreen
import com.kevinxu.rimlight.ui.settings.AboutScreen
import com.kevinxu.rimlight.ui.align.AlignScreen
import com.kevinxu.rimlight.ui.components.LocalToaster
import com.kevinxu.rimlight.ui.components.ToastHost
import com.kevinxu.rimlight.ui.contest.ContestDrawScreen
import com.kevinxu.rimlight.ui.contest.ContestEntryScreen
import com.kevinxu.rimlight.ui.contest.ContestMatchScreen
import com.kevinxu.rimlight.ui.contest.ContestPlayersScreen
import com.kevinxu.rimlight.ui.contest.ContestPoolScreen
import com.kevinxu.rimlight.ui.contest.ContestPoolsScreen
import com.kevinxu.rimlight.ui.contest.ContestScreen
import com.kevinxu.rimlight.ui.contest.ContestSetupScreen
import com.kevinxu.rimlight.ui.components.Toaster
import com.kevinxu.rimlight.ui.theme.AppTheme
import com.kevinxu.rimlight.ui.tools.FinaleConverterScreen
import com.kevinxu.rimlight.ui.tools.LevelProgressScreen
import com.kevinxu.rimlight.ui.tools.LevelScreen
import com.kevinxu.rimlight.ui.tools.PlateScreen
import com.kevinxu.rimlight.ui.tools.RandomPickScreen
import com.kevinxu.rimlight.ui.tools.RatingCalculatorScreen
import com.kevinxu.rimlight.ui.tools.VersionProgressScreen
import top.yukonga.miuix.kmp.nav.core.NavCornerClipMode
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import top.yukonga.miuix.kmp.theme.MiuixTheme

val LocalAppVersion = staticCompositionLocalOf { "" }

@Composable
fun App(appVersion: String) {
    val graph = remember { AppGraph.instance }
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val loaded by graph.ready.collectAsStateWithLifecycle()
    val context = LocalPlatformContext.current
    // Not again when the system recreates the activity.
    var ready by remember { mutableStateOf(graph.opened.isCompleted) }
    LaunchedEffect(loaded) {
        if (!loaded || ready) return@LaunchedEffect
        warmUpHome(graph, context)
        ready = true
    }

    setSingletonImageLoaderFactory { context ->
        ImageLoader.Builder(context)
            .components { add(KtorNetworkFetcherFactory(httpClient = { graph.api.client })) }
            .crossfade(180)
            .build()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_START) { graph.onReturn() }

    val toaster = remember { Toaster() }
    val systemBar = remember { SystemBarState() }
    var opened by rememberSaveable { mutableStateOf(false) }

    CompositionLocalProvider(
        LocalAppGraph provides graph,
        LocalAppVersion provides appVersion,
        LocalToaster provides toaster,
        LocalSystemBar provides systemBar,
    ) {
        AppTheme(themeMode = settings.themeMode) {
            Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
                Opening(
                    ready = ready,
                    onOpened = {
                        opened = true
                        graph.opened.complete(Unit)
                    },
                ) { AppNavHost() }
                if (ready && hasSystemBottomBar) SystemBottomBar(systemBar, opened, Modifier.align(Alignment.BottomCenter))
                ToastHost(toaster)
            }
        }
    }
}

@Composable
private fun AppNavHost() {
    val backStack = rememberNavBackStack<Route>(Route.Main)
    val navigator = remember(backStack) { Navigator(backStack) }
    val swipeBack = if (LocalLayoutDirection.current == LayoutDirection.Rtl) {
        NavSwipeDirection.RightToLeft
    } else {
        NavSwipeDirection.LeftToRight
    }
    val effects = NavDisplayEffects(
        cornerClipRadius = rememberNavSystemCornerRadius(),
        cornerClipMode = NavCornerClipMode.Leading,
        dimAmount = 0.25f,
        backdropColor = MiuixTheme.colorScheme.surface,
    )

    CompositionLocalProvider(LocalNavigator provides navigator) {
        NavDisplay(
            backStack = backStack,
            onBack = { navigator.pop() },
            transition = NavTransitions.MiuixDefault,
            effects = effects,
        ) {
            entry<Route.Main> { MainScreen() }
            entry<Route.SongDetail>(swipeDismiss = swipeBack) { SongDetailScreen(it.songId, it.chart) }
            entry<Route.CoverViewer>(
                transition = NavTransitions.Modal,
                swipeDismiss = NavSwipeDirection.TopToBottom,
            ) { CoverViewerScreen(it.songId) }
            entry<Route.Login>(transition = NavTransitions.Modal) { BoardPage { LoginScreen() } }
            entry<Route.Best50Picture>(swipeDismiss = swipeBack) { route -> BoardPage { Best50PictureScreen(route.of) } }
            entry<Route.Scores>(swipeDismiss = swipeBack) { BoardPage { ScoresScreen() } }
            entry<Route.Changes>(swipeDismiss = swipeBack) { BoardPage { ChangesScreen() } }
            entry<Route.Suggestions>(swipeDismiss = swipeBack) { BoardPage { SuggestionsScreen() } }
            entry<Route.Strengths>(swipeDismiss = swipeBack) { BoardPage { StrengthsScreen() } }
            entry<Route.Pattern>(swipeDismiss = swipeBack) { route -> BoardPage { PatternScreen(route.id) } }
            entry<Route.Short>(swipeDismiss = swipeBack) { route -> BoardPage { ShortScreen(route.by) } }
            entry<Route.RatingCalculator>(swipeDismiss = swipeBack) { BoardPage { RatingCalculatorScreen() } }
            entry<Route.FinaleConverter>(swipeDismiss = swipeBack) { BoardPage { FinaleConverterScreen() } }
            entry<Route.VersionProgress>(swipeDismiss = swipeBack) { BoardPage { VersionProgressScreen() } }
            entry<Route.LevelProgress>(swipeDismiss = swipeBack) { BoardPage { LevelProgressScreen() } }
            entry<Route.Plate>(swipeDismiss = swipeBack) { route -> BoardPage { PlateScreen(route.set, route.goal) } }
            entry<Route.Level>(swipeDismiss = swipeBack) { route -> BoardPage { LevelScreen(route.level, route.goal) } }
            entry<Route.RandomPick>(swipeDismiss = swipeBack) { RandomPickScreen(it.from) }
            entry<Route.Align>(swipeDismiss = swipeBack) { BoardPage { AlignScreen() } }
            entry<Route.Contest>(swipeDismiss = swipeBack) { BoardPage { ContestScreen() } }
            entry<Route.ContestPlayers>(swipeDismiss = swipeBack) { BoardPage { ContestPlayersScreen() } }
            entry<Route.ContestSetup>(swipeDismiss = swipeBack) { BoardPage { ContestSetupScreen() } }
            entry<Route.ContestPools>(swipeDismiss = swipeBack) { BoardPage { ContestPoolsScreen() } }
            entry<Route.ContestPool>(swipeDismiss = swipeBack) { route -> BoardPage { ContestPoolScreen(route.id, route.level) } }
            entry<Route.ContestMatch>(swipeDismiss = swipeBack) { route -> BoardPage { ContestMatchScreen(route.id) } }
            entry<Route.ContestDraw>(swipeDismiss = swipeBack) { ContestDrawScreen(it.match, it.place) }
            entry<Route.ContestEntry>(swipeDismiss = swipeBack) { route -> BoardPage { ContestEntryScreen(route) } }
            entry<Route.Looks>(swipeDismiss = swipeBack) { BoardPage { LooksScreen() } }
            entry<Route.About>(swipeDismiss = swipeBack) { BoardPage { AboutScreen() } }
        }
    }
}
