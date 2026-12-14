package com.example.musicplayer.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.musicplayer.core.messages.UserMessageBus
import com.example.musicplayer.presentation.album.AlbumScreen
import com.example.musicplayer.presentation.components.UserMessageHost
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
 * padding, so screen content is never covered. That reservation follows the
 * route immediately — the chrome fades inside it, see [BottomChrome] — because
 * an animated reservation made a freshly opened destination stretch again a
 * moment after it appeared.
 *
 * ## Retained tabs
 *
 * The tab screens are deliberately **not** `NavHost` destinations. A `NavHost`
 * disposes the destination it leaves, so every tab switch used to re-compose the
 * incoming screen from scratch — the Tracks list alone took ~200–250 ms of
 * UI-thread time in a debug build (Tasks 28–29). Instead the three tabs live in
 * [RetainedTabs], a small custom layout that composes each tab the first time it
 * is visited and keeps it composed afterwards. Switching tabs then only moves
 * which already-composed child is placed, so scroll position, lazy-list slots
 * and search-field state survive without being rebuilt.
 *
 * The `NavHost` still owns the detail screens (`album_detail`, `now_playing`,
 * `queue`) and a transparent [Routes.HOME] start destination that represents
 * "the retained tab host is on screen". It is drawn above the tab host so an
 * opaque detail screen covers the tabs; during a transition the tabs stay placed
 * until the incoming screen has fully arrived, then they are unplaced so they no
 * longer overdraw the window. The tab host shifts sideways with the same
 * shared-axis motion, so it is part of the movement instead of only being
 * covered by it (see the shift applied to [RetainedTabs] below).
 *
 * Two ViewModels live at this level and are shared by every destination:
 * - [LibraryViewModel], so switching tabs never re-triggers a folder check or a
 *   scan,
 * - [PlayerViewModel], so the Mini Player and Now Playing observe one playback
 *   projection instead of one per destination.
 */
@Composable
fun AppNavigation(
    userMessages: UserMessageBus,
    modifier: Modifier = Modifier,
    libraryViewModel: LibraryViewModel = hiltViewModel(),
    playerViewModel: PlayerViewModel = hiltViewModel(),
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    // Includes entries that are still transitioning. The home entry stays in
    // this list for the whole push slide, which is how the tab host knows to
    // keep drawing underneath the arriving detail screen.
    val visibleEntries by navController.visibleEntries.collectAsStateWithLifecycle()

    // Saved across process death / configuration changes: the selected tab and
    // the set of tabs that have ever been composed. The bitmask lets a restored
    // session re-create the tab compositions (and their saved scroll positions)
    // without eagerly composing the tabs the user never opened.
    var selectedTabOrdinal by rememberSaveable { mutableIntStateOf(TopLevelDestination.TRACKS.ordinal) }
    var visitedTabMask by rememberSaveable {
        mutableIntStateOf(1 shl TopLevelDestination.TRACKS.ordinal)
    }

    val selectedTab = TopLevelDestination.entries[
        selectedTabOrdinal.coerceIn(0, TopLevelDestination.entries.lastIndex)
    ]

    val focusManager = LocalFocusManager.current

    // Navigation callbacks are hoisted: AppNavigation re-composes on every
    // back-stack change, and a fresh lambda on each pass would invalidate the
    // whole destination screen, list content included.
    //
    // A tab switch also clears focus. The retained tabs keep their search fields
    // composed while hidden; without this, a hidden field could keep the IME,
    // cursor blink and text-field internals running after the visible tab
    // changed.
    val onNavigateTab = remember(focusManager) {
        { destination: TopLevelDestination ->
            focusManager.clearFocus()
            selectedTabOrdinal = destination.ordinal
            visitedTabMask = visitedTabMask or (1 shl destination.ordinal)
        }
    }
    val onOpenQueue: () -> Unit = remember(navController, focusManager) {
        {
            focusManager.clearFocus()
            navController.navigate(Routes.QUEUE)
        }
    }
    val onOpenNowPlaying: () -> Unit = remember(navController, focusManager) {
        {
            focusManager.clearFocus()
            navController.navigate(Routes.NOW_PLAYING) {
                // Repeated taps on the panel must not stack screens.
                launchSingleTop = true
            }
        }
    }
    val onAlbumSelected: (String) -> Unit = remember(navController, focusManager) {
        { albumId: String ->
            focusManager.clearFocus()
            navController.navigate(Routes.albumDetail(albumId))
        }
    }

    // The tab host is the home screen, and it must also stay visible while the
    // home entry is still part of a push transition. A null route is the first
    // frame before the NavHost has resolved its back stack; showing the tabs
    // there avoids a blank frame, but the chrome stays hidden until the route is
    // known so a restored detail screen does not flash the bar.
    val onHome = currentRoute == Routes.HOME
    val showTabHost = currentRoute == null ||
        onHome ||
        visibleEntries.any { it.destination.route == Routes.HOME }

    // While the tabs are showing, the chrome describes the selected tab rather
    // than the empty home route. On a detail screen it describes that detail, so
    // the bar and Mini Player follow the same rules as before.
    val chromeRoute = if (onHome) selectedTab.route else currentRoute

    // Back from Albums/Settings returns to Tracks first; only Tracks exits the
    // app. A pushed detail screen keeps its own back handling in the NavHost.
    BackHandler(enabled = currentRoute == Routes.HOME && selectedTab != TopLevelDestination.TRACKS) {
        focusManager.clearFocus()
        selectedTabOrdinal = TopLevelDestination.TRACKS.ordinal
    }

    Scaffold(
        // imePadding keeps the Mini Player and the tabs reachable while the
        // search field has the keyboard open.
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        // Action feedback (queue actions, rescans, folder access) is shown once
        // for the whole app. Scaffold places this slot above the bottom chrome,
        // so the popup never covers the Mini Player or the tabs and stays
        // reachable above the navigation bar.
        snackbarHost = {
            UserMessageHost(
                messages = userMessages.messages,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 8.dp),
            )
        },
        bottomBar = {
            // The chrome reserves its height from the destination alone, never
            // from an animation: a screen that has just become active is laid
            // out with its final content padding on its first frame, instead of
            // opening one Mini Player short and stretching again once the
            // panel has finished animating out. The pieces hang off the bottom
            // edge of the slot (see [BottomChrome]), so a fading piece keeps
            // its place while the space it used is already gone.
            BottomChrome(
                showMiniPlayer = shouldShowMiniPlayer(chromeRoute),
                showBottomBar = shouldShowBottomBar(chromeRoute),
                // The chrome animates on its own (tab indicator, playback
                // progress line). A dedicated graphics layer keeps those
                // invalidations inside this strip, so a chrome animation frame
                // re-records the strip instead of the whole library behind it.
                modifier = Modifier
                    .windowInsetsPadding(
                        WindowInsets.navigationBars.only(WindowInsetsSides.Bottom),
                    )
                    .graphicsLayer(),
                miniPlayer = {
                    MiniPlayerHost(
                        viewModel = playerViewModel,
                        onOpenNowPlaying = onOpenNowPlaying,
                    )
                },
                bottomBar = {
                    AppBottomBar(
                        currentRoute = selectedTab.route,
                        onNavigate = onNavigateTab,
                    )
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // The tab host takes part in the same shared-axis motion as the
            // destinations: it moves out of the way while a detail screen is
            // pushed and travels back while one leaves, so returning to it is a
            // movement instead of the popped screen simply disappearing. The
            // offset is a fraction applied to the host's own layer, so nothing
            // here needs to know the screen width.
            //
            // The animation is kept as a State object and read inside the
            // graphicsLayer block below (draw phase). A frame therefore only
            // updates that layer's translation: the shared-axis shift adds no
            // composition or layout work to the screen being returned to.
            val tabHostShift = animateFloatAsState(
                targetValue = if (currentRoute == null || onHome) {
                    0f
                } else {
                    -1f / NAVIGATION_SLIDE_FRACTION
                },
                animationSpec = tween(
                    // Popping back to the home screen follows the shorter pop
                    // transition; pushing a detail screen keeps the push timing.
                    durationMillis = if (onHome) POP_SLIDE_MS else NAVIGATION_SLIDE_MS,
                    easing = FastOutSlowInEasing,
                ),
                label = "tabHostShift",
            )

            // Drawn first, i.e. below the NavHost. The detail destinations paint
            // an opaque background (see DestinationSurface) and therefore cover
            // the retained tabs without either side paying for an extra
            // full-screen surface while the home screen is shown.
            RetainedTabs(
                selected = selectedTab,
                visitedMask = visitedTabMask,
                visible = showTabHost,
                libraryViewModel = libraryViewModel,
                onOpenQueue = onOpenQueue,
                onAlbumSelected = onAlbumSelected,
                modifier = Modifier.graphicsLayer {
                    // Draw-phase read: the animation drives this layer directly.
                    translationX = tabHostShift.value * size.width
                },
            )

            NavHost(
                navController = navController,
                startDestination = Routes.HOME,
                modifier = Modifier.fillMaxSize(),
                // Detail screens use one horizontal shared-axis motion in both
                // directions: the arriving screen slides a fifth of the width
                // and fades in, the leaving one slides back the other way and
                // fades out slightly ahead of it. The home destination is empty
                // and transparent, so its own motion is invisible; the tab host,
                // which is not a destination, slides along with it (see the
                // shift applied to [RetainedTabs] below).
                enterTransition = {
                    navigationEnter(
                        initialOffsetX = { fullWidth -> fullWidth / NAVIGATION_SLIDE_FRACTION },
                    )
                },
                exitTransition = {
                    navigationExit(
                        targetOffsetX = { fullWidth -> -fullWidth / NAVIGATION_SLIDE_FRACTION },
                    )
                },
                // Popping is deliberately shorter than pushing. Back is the path
                // that reveals a heavy list underneath the playback screen, and
                // every frame of the transition draws both screens; a 300 ms
                // cross-draw made it feel heavy. The shorter clock cuts the
                // number of double-drawn frames without changing the motion.
                popEnterTransition = {
                    navigationEnter(
                        initialOffsetX = { fullWidth -> -fullWidth / NAVIGATION_SLIDE_FRACTION },
                        slideMillis = POP_SLIDE_MS,
                        fadeMillis = POP_FADE_IN_MS,
                    )
                },
                popExitTransition = {
                    navigationExit(
                        targetOffsetX = { fullWidth -> fullWidth / NAVIGATION_SLIDE_FRACTION },
                        slideMillis = POP_SLIDE_MS,
                        fadeMillis = POP_FADE_OUT_MS,
                    )
                },
            ) {
                composable(Routes.HOME) {
                    // Transparent: the retained tab host below draws the real
                    // content. This destination exists so the NavHost has a
                    // stable start graph and so back/pop semantics are unchanged.
                    Box(modifier = Modifier.fillMaxSize())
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
                            onOpenQueue = onOpenQueue,
                            onOpenAlbum = onAlbumSelected,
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
}

/**
 * Bottom chrome slot: the Mini Player above the bottom navigation bar.
 *
 * The slot's own height is decided by the destination, never by an animation, so
 * a screen that has just become active is laid out with the final content
 * padding on its very first frame. (Animating this height was what made Now
 * Playing open one Mini Player short and then stretch again once the panel had
 * finished leaving.)
 *
 * The pieces are placed hanging off the *bottom* edge of that reserved area and
 * are allowed to draw outside it — nothing in this chain clips. A piece that is
 * leaving therefore keeps the exact position it had while it was still reserved,
 * even though the space it used is already available to the screen above, and a
 * piece that stays slides down as the space below it closes. The navigation bar
 * animates its own size while it comes and goes, so the Mini Player follows that
 * motion instead of jumping by a bar height.
 *
 * Each slot is wrapped in a `Box` so the slot always contributes exactly one
 * measurable. `AnimatedVisibility` composes no node at all while it is hidden,
 * which made the slot's child list empty on the first frame — before the
 * back stack has resolved `chromeRoute` and both pieces are hidden — and the
 * measure policy then indexed a child that did not exist.
 *
 * @param miniPlayer Mini Player content. Must be the slot's first child.
 * @param bottomBar Navigation bar content. Must be the slot's second child.
 *
 * The chrome comes and goes with [CHROME_ANIMATION_MS], which is deliberately
 * shorter than [NAVIGATION_SLIDE_MS] so the strip is already clear by the time
 * the arriving screen has settled.
 */
@Composable
private fun BottomChrome(
    showMiniPlayer: Boolean,
    showBottomBar: Boolean,
    miniPlayer: @Composable () -> Unit,
    bottomBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        modifier = modifier,
        content = {
            Box {
                AnimatedVisibility(
                    visible = showMiniPlayer,
                    // Enter and exit animate alpha and translation only — never
                    // height. A size animation made the slot's reserved height
                    // change on every frame, which re-laid out the retained tab
                    // host and the leaving playback screen for the whole Back
                    // transition. The destination alone now decides the
                    // reservation, and the panel slides inside it.
                    enter = fadeIn(
                        animationSpec = tween(CHROME_ANIMATION_MS, easing = LinearOutSlowInEasing),
                    ) + slideInVertically(
                        animationSpec = tween(CHROME_ANIMATION_MS, easing = FastOutSlowInEasing),
                    ) { halfHeight -> halfHeight / 2 },
                    exit = fadeOut(
                        animationSpec = tween(CHROME_ANIMATION_MS, easing = LinearOutSlowInEasing),
                    ) + slideOutVertically(
                        animationSpec = tween(CHROME_ANIMATION_MS, easing = FastOutSlowInEasing),
                    ) { halfHeight -> halfHeight / 2 },
                ) {
                    miniPlayer()
                }
            }

            Box {
                AnimatedVisibility(
                    visible = showBottomBar,
                    // Same rule as the Mini Player: translation, not size, so the
                    // bar's appearance never re-measures the content above it.
                    enter = fadeIn(
                        animationSpec = tween(CHROME_ANIMATION_MS),
                    ) + slideInVertically(
                        animationSpec = tween(CHROME_ANIMATION_MS, easing = FastOutSlowInEasing),
                    ) { halfHeight -> halfHeight / 2 },
                    exit = fadeOut(
                        animationSpec = tween(CHROME_ANIMATION_MS),
                    ) + slideOutVertically(
                        animationSpec = tween(CHROME_ANIMATION_MS, easing = FastOutSlowInEasing),
                    ) { halfHeight -> halfHeight / 2 },
                ) {
                    bottomBar()
                }
            }
        },
    ) { measurables, constraints ->
        // Both slots always exist, so they can be measured by position.
        val miniPlayerPlaceable = measurables[0].measure(constraints)
        val bottomBarPlaceable = measurables[1].measure(constraints)

        // What the current destination owns. A piece that is still fading out
        // contributes nothing, which is exactly what releases the space while
        // the piece itself is still on screen.
        //
        // The entered pieces are measured at their final size immediately
        // because their animations only translate/fade them, so the reservation
        // is stable for the whole animation. The content above (retained tabs and
        // the destination inside the NavHost) is therefore re-laid out once, on
        // the route change, instead of on every animation frame.
        val reservedHeight =
            (if (showMiniPlayer) miniPlayerPlaceable.height else 0) +
                (if (showBottomBar) bottomBarPlaceable.height else 0)

        layout(constraints.maxWidth, reservedHeight) {
            val bottomBarTop = reservedHeight - bottomBarPlaceable.height
            bottomBarPlaceable.place(0, bottomBarTop)
            miniPlayerPlaceable.place(0, bottomBarTop - miniPlayerPlaceable.height)
        }
    }
}

/**
 * Hosts the three bottom-navigation tabs and keeps each visited tab composed.
 *
 * [Layout] is used instead of a `Box` because a Box would place (and therefore
 * draw and hit-test) every child. Here all visited children are measured, but
 * only the selected tab is placed, and only while the host itself is visible.
 * Unplaced children still keep their composition, lazy-list state and scroll
 * position; they simply cost nothing to draw and cannot receive touches.
 *
 * The tab order is the [TopLevelDestination.entries] order, filtered by
 * [visitedMask], and the same filtered list drives both the content and the
 * measure pass so child order always matches.
 */
@Composable
private fun RetainedTabs(
    selected: TopLevelDestination,
    visitedMask: Int,
    visible: Boolean,
    libraryViewModel: LibraryViewModel,
    onOpenQueue: () -> Unit,
    onAlbumSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // The selected tab is always part of the host even if the restored mask is
    // stale (for example state saved before the mask existed).
    val effectiveMask = visitedMask or (1 shl selected.ordinal)
    val tabOrder = remember(effectiveMask) {
        TopLevelDestination.entries.filter { effectiveMask and (1 shl it.ordinal) != 0 }
    }

    Layout(
        modifier = modifier.fillMaxSize(),
        content = {
            tabOrder.forEach { destination ->
                key(destination) {
                    when (destination) {
                        TopLevelDestination.TRACKS -> TracksScreen(
                            viewModel = libraryViewModel,
                            onOpenQueue = onOpenQueue,
                        )

                        TopLevelDestination.ALBUMS -> AlbumsScreen(
                            viewModel = libraryViewModel,
                            onAlbumSelected = onAlbumSelected,
                            onOpenQueue = onOpenQueue,
                        )

                        TopLevelDestination.SETTINGS -> SettingsScreen(
                            viewModel = libraryViewModel,
                        )
                    }
                }
            }
        },
    ) { measurables, constraints ->
        // Measuring every visited tab keeps their layout valid while hidden;
        // only the selected one pays the extra cost of being drawn. The work is
        // bounded by the number of tabs (three) and happens on tab switches,
        // not on scroll frames.
        val placeables = measurables.map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (!visible) return@layout

            val selectedIndex = tabOrder.indexOf(selected)
            if (selectedIndex in placeables.indices) {
                placeables[selectedIndex].place(0, 0)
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
 * shared `Scaffold` does it for the tab host), so without this layer the retained
 * tabs would be visible through row gaps, list padding and empty areas while a
 * detail screen arrives. Painting the window background here makes every detail
 * destination solid.
 *
 * It is one full-screen fill per detail destination, which is the minimum needed
 * to make overlapping screens opaque.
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
 * Entrance of a screen: a short slide from [initialOffsetX] plus a fade.
 *
 * The slide runs longer than the fade so the screen is already solid while it is
 * still settling, which reads as one continuous movement rather than a
 * cross-fade. Both start on the first frame, so a tap always has an immediate
 * response.
 */
private fun navigationEnter(
    initialOffsetX: (Int) -> Int,
    slideMillis: Int = NAVIGATION_SLIDE_MS,
    fadeMillis: Int = NAVIGATION_FADE_IN_MS,
): EnterTransition =
    slideInHorizontally(
        animationSpec = tween(slideMillis, easing = FastOutSlowInEasing),
        initialOffsetX = initialOffsetX,
    ) + fadeIn(
        animationSpec = tween(fadeMillis, easing = LinearOutSlowInEasing),
    )

/**
 * Exit of the screen being left: the mirrored slide plus a fade.
 *
 * The fade is the shortest of the three because a slide of a fifth of the width
 * cannot take a screen off the display on its own — the fade is what removes it,
 * and it has finished by the time the arriving screen has settled.
 */
private fun navigationExit(
    targetOffsetX: (Int) -> Int,
    slideMillis: Int = NAVIGATION_SLIDE_MS,
    fadeMillis: Int = NAVIGATION_FADE_OUT_MS,
): ExitTransition =
    slideOutHorizontally(
        animationSpec = tween(slideMillis, easing = FastOutSlowInEasing),
        targetOffsetX = targetOffsetX,
    ) + fadeOut(
        animationSpec = tween(fadeMillis, easing = FastOutLinearInEasing),
    )

/** Duration of the horizontal screen slide used for push navigation. */
private const val NAVIGATION_SLIDE_MS = 300

/** Fade of the arriving screen, shorter than its slide so it settles early. */
private const val NAVIGATION_FADE_IN_MS = 200

/** Fade of the leaving screen, the shortest of the three. */
private const val NAVIGATION_FADE_OUT_MS = 160

/**
 * Pop transition durations.
 *
 * Back reveals a full library screen under the playback screen, and every frame
 * of the transition draws both. The motion is deliberately shorter than push so
 * the double draw lasts fewer frames while the movement still reads as the same
 * shared axis.
 */
private const val POP_SLIDE_MS = 220
private const val POP_FADE_IN_MS = 160
private const val POP_FADE_OUT_MS = 140

/**
 * Duration of the bottom chrome's own come-and-go animation.
 *
 * Shorter than the navigation slides: the chrome is a thin strip drawn in front
 * of the arriving screen, so it should be in place before that screen has
 * settled.
 */
private const val CHROME_ANIMATION_MS = 200

/**
 * Divisor applied to the screen width for the slide. A fifth-width travel keeps
 * the motion readable while drawing far less off-screen content than a
 * full-width slide.
 */
private const val NAVIGATION_SLIDE_FRACTION = 5
