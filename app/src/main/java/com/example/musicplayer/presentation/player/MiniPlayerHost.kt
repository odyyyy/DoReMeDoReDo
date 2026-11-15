package com.example.musicplayer.presentation.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val progress = viewModel.progress.collectAsStateWithLifecycle()
    val miniPlayerState = state ?: return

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
        modifier = modifier,
        // Deferred read: only the thin progress line recomposes per tick.
        progress = { progress.value },
    )
}