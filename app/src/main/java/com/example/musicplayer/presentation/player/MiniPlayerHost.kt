package com.example.musicplayer.presentation.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicplayer.presentation.components.MiniPlayer

/**
 * Stateful entry point for the persistent Mini Player, placed in the app-level
 * Scaffold so every main screen shares one panel.
 *
 * Nothing is rendered while the service player holds no item, which is what
 * keeps the panel absent before playback has started. The panel always reflects
 * the shared playback stream, so track changes and play/pause changes coming
 * from the service (notification, headset, track transition) update in place
 * without recreating the screen.
 */
@Composable
fun MiniPlayerHost(
    onOpenNowPlaying: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlayerViewModel = hiltViewModel(),
    onHeightChanged: (Int) -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val progress = viewModel.progress.collectAsStateWithLifecycle()
    val currentOnHeightChanged by rememberUpdatedState(onHeightChanged)
    val miniPlayerState = state
    if (miniPlayerState == null) {
        // The panel is absent while nothing is loaded; report zero so hosts
        // reserving its height do not keep stale space after the queue empties.
        SideEffect { currentOnHeightChanged(0) }
        return
    }

    // Stable wrappers: the panel sits in the app-level Scaffold, so it is
    // recomposed together with the current destination; fresh method references
    // here would invalidate it on every unrelated navigation change.
    val onTogglePlayPause = remember(viewModel) { viewModel::onTogglePlayPause }
    val onPrevious = remember(viewModel) { viewModel::onPrevious }
    val onNext = remember(viewModel) { viewModel::onNext }

    MiniPlayer(
        state = miniPlayerState,
        onOpenNowPlaying = onOpenNowPlaying,
        onTogglePlayPause = onTogglePlayPause,
        onPrevious = onPrevious,
        onNext = onNext,
        modifier = modifier.onSizeChanged { currentOnHeightChanged(it.height) },
        // Deferred read: only the thin progress line recomposes per tick.
        progress = { progress.value?.takeIf { it.matches(miniPlayerState) } },
    )
}