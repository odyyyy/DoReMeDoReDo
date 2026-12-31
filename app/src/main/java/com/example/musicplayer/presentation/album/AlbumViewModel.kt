package com.example.musicplayer.presentation.album

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.presentation.library.PlaybackHighlight
import com.example.musicplayer.player.PlayerController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** Playback actions for the album shown by this navigation entry. */
@HiltViewModel
class AlbumViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val playerController: PlayerController,
) : ViewModel() {

    // Navigation has already decoded the route argument.
    val albumId: String = checkNotNull(savedStateHandle["albumId"])

    val playbackHighlight: StateFlow<PlaybackHighlight?> = playerController.state
        .map { playback ->
            playback.currentTrack?.let { track ->
                PlaybackHighlight(trackUri = track.mediaId, isPlaying = playback.isPlaying)
            }
        }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = playerController.state.value.let { playback ->
                playback.currentTrack?.let { PlaybackHighlight(it.mediaId, playback.isPlaying) }
            },
        )

    /** User-facing playback failure message, if any. */
    val playbackError: StateFlow<String?> = playerController.state
        .map { it.playbackError }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = playerController.state.value.playbackError,
        )

    fun onTrackSelected(tracks: List<Track>, index: Int) {
        playerController.selectTrack(tracks, index)
    }

    fun playAlbum(tracks: List<Track>) {
        playerController.setQueue(tracks, 0)
    }

    /** Appends [track] to the end of the playback queue. */
    fun onAddToQueue(track: Track) {
        playerController.addToQueue(track)
    }

    /** Inserts [track] immediately after the current item. */
    fun onPlayNext(track: Track) {
        playerController.playNext(track)
    }

    fun dismissPlaybackError() {
        playerController.dismissPlaybackError()
    }
}
