package com.example.musicplayer.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.musicplayer.presentation.album.AlbumScreen
import com.example.musicplayer.presentation.library.AlbumsScreen
import com.example.musicplayer.presentation.library.LibraryViewModel
import com.example.musicplayer.presentation.library.TracksScreen
import com.example.musicplayer.presentation.player.MiniPlayerHost
import com.example.musicplayer.presentation.player.NowPlayingScreen
import com.example.musicplayer.presentation.player.PlayerViewModel
import com.example.musicplayer.presentation.queue.QueueScreen
import com.example.musicplayer.presentation.settings.SettingsScreen

/**
 * Root navigation host for the application.
 *
 * The shared [Scaffold] owns the two pieces of persistent chrome:
 * - the bottom navigation bar with the Tracks, Albums and Settings tabs,
 * - the Mini Player, which sits directly above the tabs.
 *
 * Both are decided per destination (see [shouldShowBottomBar] and
 * [shouldShowMiniPlayer]) and the Scaffold reserves their height as content
 * padding, so screen content is never covered.
 *
 * Two ViewModels live at this level and are shared by every destination:
 * - [LibraryViewModel], so switching tabs never re-triggers a folder check or a
 *   scan,
 * - [PlayerViewModel], so the Mini Player and Now Playing observe one playback
 *   projection instead of one per destination.
 */
@Composable
fun AppNavigation(
    modifier: Modifier = Modifier,
    libraryViewModel: LibraryViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel = hiltViewModel(),
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // Navigation callbacks are hoisted: the NavHost re-composes on every
    // back-stack change, and a fresh lambda on each pass would invalidate the
    // whole destination screen, list content included.
    val onOpenQueue = remember(navController) {
        { navController.navigate(Routes.QUEUE) }
    }
    val onOpenNowPlaying = remember(navController) {
        {
            navController.navigate(Routes.NOW_PLAYING) {
                // Repeated taps on the panel must not stack screens.
                launchSingleTop = true
            }
        }
    }
    val onNavigateTab = remember(navController) {
        { destination: TopLevelDestination -> navController.navigateToTab(destination) }
    }
    val onAlbumSelected = remember(navController) {
        { albumId: String -> navController.navigate(Routes.albumDetail(albumId)) }
    }

    Scaffold(
        // imePadding keeps the Mini Player and the tabs reachable while the
        // search field has the keyboard open.
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        bottomBar = {
            // The bar and the Mini Player animate on their own (tab indicator,
            // playback progress line). A dedicated graphics layer keeps those
            // invalidations inside the bar, so a nav-bar animation frame
            // re-records this strip instead of the whole library screen behind
            // it.
            Column(
                modifier = Modifier
                    .windowInsetsPadding(
                        WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),
                    )
                    .graphicsLayer(),
            ) {
                if (shouldShowMiniPlayer(currentRoute)) {
                    MiniPlayerHost(
                        viewModel = playerViewModel,
                        onOpenNowPlaying = onOpenNowPlaying,
                    )
                }

                AnimatedVisibility(
                    visible = shouldShowBottomBar(currentRoute),
                    enter = fadeIn(animationSpec = tween(NAVIGATION_ANIMATION_MS)),
                    exit = fadeOut(animationSpec = tween(NAVIGATION_ANIMATION_MS)),
                ) {
                    AppBottomBar(
                        currentRoute = currentRoute,
                        onNavigate = onNavigateTab,
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.TRACKS,
            // No graphicsLayer() here: a permanent layer for the whole host
            // would keep a full-screen RenderNode alive and re-record it on
            // every frame, while the transition animations already provide the
            // layers they need.
            modifier = Modifier.padding(innerPadding),
            // Tab switches swap instantly. Cross-fading (or sliding) between tabs
            // means every transition frame draws both screens, and the previous
            // tab would be visible behind the incoming one. Detail screens keep
            // the push slide; Back stays instant.
            enterTransition = {
                if (isTabChange()) EnterTransition.None else pushEnter()
            },
            exitTransition = {
                if (isTabChange()) ExitTransition.None else pushExit()
            },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            composable(Routes.TRACKS) {
                DestinationSurface {
                    TracksScreen(
                        viewModel = libraryViewModel,
                        onOpenQueue = onOpenQueue,
                    )
                }
            }

            composable(Routes.ALBUMS) {
                DestinationSurface {
                    AlbumsScreen(
                        viewModel = libraryViewModel,
                        onAlbumSelected = onAlbumSelected,
                        onOpenQueue = onOpenQueue,
                    )
                }
            }

            composable(Routes.SETTINGS) {
                DestinationSurface {
                    SettingsScreen(
                        viewModel = libraryViewModel,
                    )
                }
            }

            composable(
                route = Routes.ALBUM_DETAIL,
                arguments = listOf(
                    navArgument("albumId") { type = NavType.StringType },
                ),
            ) {
                DestinationSurface {
                    AlbumScreen(
                        onBackClicked = { navController.popBackStack() },
                    )
                }
            }

            composable(Routes.NOW_PLAYING) {
                DestinationSurface {
                    NowPlayingScreen(
                        viewModel = playerViewModel,
                        onBackClicked = { navController.popBackStack() },
                        onOpenQueue = { navController.navigate(Routes.QUEUE) },
                        onOpenAlbum = { albumKey ->
                            navController.navigate(Routes.albumDetail(albumKey))
                        },
                    )
                }
            }

            composable(Routes.QUEUE) {
                DestinationSurface {
                    QueueScreen(
                        onBackClicked = { navController.popBackStack() },
                    )
                }
            }
        }
    }
}

/**
 * Opaque backing of one navigation destination.
 *
 * Navigation keeps the outgoing destination composed underneath the incoming
 * one for at least the arrival frame of every transition, and for the whole push
 * slide. The screens deliberately do not paint a background of their own (the
 * shared `Scaffold` used to do it), so without this layer the previous
 * destination is visible through row gaps, list padding and empty areas while
 * the new one arrives. That reads as two screens stacked on top of each other;
 * painting the window background here makes every destination solid.
 *
 * It is one full-screen fill per destination, which is the minimum needed to
 * make overlapping screens opaque.
 */
@Composable
private fun DestinationSurface(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        content()
    }
}

/**
 * Switches between the bottom-navigation tabs.
 *
 * Tab state is saved and restored, so returning to a tab keeps its scroll
 * position, and the back stack never grows while hopping between tabs.
 */
private fun NavHostController.navigateToTab(destination: TopLevelDestination) {
    navigate(destination.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * True when the pending transition moves between bottom-navigation tabs.
 *
 * A null initial route is treated as a tab switch too: it only happens while the
 * host is settling (for example after state restoration), and sliding from an
 * unknown screen between two tabs is always the wrong motion.
 */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabChange(): Boolean =
    isTabSwitch(initialState.destination.route, targetState.destination.route)

/** Entrance of a detail screen: a short slide in from the right. */
private fun pushEnter(): EnterTransition = slideInHorizontally(
    animationSpec = tween(NAVIGATION_ANIMATION_MS, easing = FastOutSlowInEasing),
) { fullWidth -> fullWidth / PUSH_SLIDE_FRACTION } + fadeIn(
    animationSpec = tween(NAVIGATION_ANIMATION_MS, easing = LinearOutSlowInEasing),
)

/** Exit of the screen a detail screen is opened from: the opposite slide. */
private fun pushExit(): ExitTransition = slideOutHorizontally(
    animationSpec = tween(NAVIGATION_ANIMATION_MS, easing = FastOutSlowInEasing),
) { fullWidth -> -fullWidth / PUSH_SLIDE_FRACTION } + fadeOut(
    animationSpec = tween(NAVIGATION_ANIMATION_MS),
)

/**
 * True when both destinations are bottom-navigation tabs, i.e. the navigation
 * is a lateral tab switch rather than opening a detail screen.
 */
private fun isTabSwitch(initialRoute: String?, targetRoute: String?): Boolean {
    if (targetRoute !in TopLevelRoutes) return false
    return initialRoute == null || initialRoute in TopLevelRoutes
}

/** Duration of the horizontal screen slide used for push navigation. */
private const val NAVIGATION_ANIMATION_MS = 220

/**
 * Divisor applied to the screen width for the push slide. A fifth-width
 * travel keeps the motion readable while drawing far less off-screen content
 * than a full-width slide.
 */
private const val PUSH_SLIDE_FRACTION = 5
