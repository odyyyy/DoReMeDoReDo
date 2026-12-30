package com.example.musicplayer.presentation.queue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.musicplayer.player.PlaybackQueue
import com.example.musicplayer.player.PlaybackTrack
import com.example.musicplayer.player.PlaybackState
import com.example.musicplayer.player.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class QueueUiState(
    val queue: PlaybackQueue,
    val isPlaying: Boolean,
    val shuffleModeEnabled: Boolean,
)

internal fun PlaybackState.toQueueUiState() = QueueUiState(queue, isPlaying, shuffleModeEnabled)

/**
 * ViewModel for the Queue screen.
 *
 * The queue is read directly from [PlayerController.state] and never copied, so
 * reorders, removals and item selection are written straight back to Media3 and
 * any change that originates in the service is reflected automatically. All
 * screens observing playback therefore stay in sync.
 */
@HiltViewModel
class QueueViewModel @Inject constructor(
    private val playerController: PlayerController,
) : ViewModel() {

    // Subscribe once and keep the three fields from the same player snapshot.
    val uiState: StateFlow<QueueUiState> = playerController.state
        .map { it.toQueueUiState() }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = playerController.state.value.toQueueUiState(),
        )

    /** Jumps playback to the queue item at [index]. */
    fun onSelect(index: Int) {
        playerController.seekToQueueItem(index)
    }

    /** Moves the queue item at [fromIndex] to [toIndex]. */
    fun onMove(fromIndex: Int, toIndex: Int, items: List<PlaybackTrack>) {
        playerController.moveQueueItem(fromIndex, toIndex, items)
    }

    /** Removes the queue item at [index]. */
    fun onRemove(index: Int) {
        playerController.removeQueueItem(index)
    }
}