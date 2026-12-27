package com.example.musicplayer.player

import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.example.musicplayer.domain.model.LastPlaybackState
import com.example.musicplayer.domain.model.Track
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Runs on the player's application thread. A playlist edit during either
 * lookup takes precedence, including a queue that was populated and then cleared.
 */
internal suspend fun restoreLastPlaybackState(
    player: Player,
    readSavedState: suspend () -> LastPlaybackState?,
    findTrack: suspend (String) -> Track?,
    onMissingTrack: () -> Unit,
    onRestoring: (LastPlaybackState) -> Unit,
) {
    if (player.mediaItemCount != 0) return

    var playlistChanged = false
    val listener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                playlistChanged = true
            }
        }
    }
    player.addListener(listener)
    try {
        val saved = readSavedState() ?: return
        if (playlistChanged || player.mediaItemCount != 0) return

        val track = findTrack(saved.trackUri)
        currentCoroutineContext().ensureActive()
        if (playlistChanged || player.mediaItemCount != 0) return

        if (track == null) {
            onMissingTrack()
        } else {
            val positionMs = saved.positionFor(track.durationMs)
            onRestoring(LastPlaybackState(saved.trackUri, positionMs))
            player.setMediaItem(track.toMediaItem(), positionMs)
            // Keep the saved position without opening or buffering the audio
            // while paused. Playback commands prepare the idle item on demand.
        }
    } finally {
        player.removeListener(listener)
    }
}
