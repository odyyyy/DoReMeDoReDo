package com.example.musicplayer.player

import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.domain.model.LastPlaybackState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RestoreLastPlaybackStateTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun newQueueWinsDuringTrackLookup() = verifyPlaylistEdit(clearQueue = false)

    @Test
    fun clearingNewQueueWinsDuringTrackLookup() = verifyPlaylistEdit(clearQueue = true)

    private fun verifyPlaylistEdit(clearQueue: Boolean) = withPlayer { player ->
        val file = TestTracks.wavFile(context, "restore-race-${System.nanoTime()}.wav", 5_000)
        try {
            val track = TestTracks.track(file, "Saved", durationMs = 5_000)
            val lookupStarted = CompletableDeferred<Unit>()
            val finishLookup = CompletableDeferred<Unit>()
            val restore = async {
                restoreLastPlaybackState(
                    player,
                    readSavedState = { LastPlaybackState(track.uri, 1_000L) },
                    findTrack = {
                        lookupStarted.complete(Unit)
                        finishLookup.await()
                        track
                    },
                    onMissingTrack = { error("Saved track exists") },
                    onRestoring = { error("Playlist edit superseded restore") },
                )
            }

            lookupStarted.await()
            player.setMediaItem(
                MediaItem.Builder().setMediaId("selected").setUri(track.uri).build(),
                2_000L,
            )
            if (clearQueue) player.clearMediaItems()
            finishLookup.complete(Unit)
            restore.await()

            if (clearQueue) {
                assertEquals(0, player.mediaItemCount)
            } else {
                assertEquals("selected", player.currentMediaItem?.mediaId)
                assertEquals(2_000L, player.currentPosition)
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun restoresSavedPositionPaused() = withPlayer { player ->
        val file = TestTracks.wavFile(context, "restore-${System.nanoTime()}.wav", 5_000)
        try {
            val track = TestTracks.track(file, "Saved", durationMs = 5_000)
            val saved = LastPlaybackState(track.uri, 1_000L)
            restoreLastPlaybackState(player, { saved }, { track }, { error("Track exists") }) {
                assertEquals(saved, it)
            }

            assertEquals(track.uri, player.currentMediaItem?.mediaId)
            assertEquals(saved.positionMs, player.currentPosition)
            assertFalse(player.playWhenReady)
            assertEquals(androidx.media3.common.Player.STATE_IDLE, player.playbackState)
        } finally {
            file.delete()
        }
    }

    @Test
    fun missingTrackClearsSavedState() = withPlayer { player ->
        var clears = 0
        restoreLastPlaybackState(
            player,
            readSavedState = { LastPlaybackState("missing", 1_000L) },
            findTrack = { null },
            onMissingTrack = { clears++ },
            onRestoring = { error("Track is missing") },
        )
        assertEquals(1, clears)
        assertEquals(0, player.mediaItemCount)
    }

    private fun withPlayer(block: suspend CoroutineScope.(ExoPlayer) -> Unit) =
        runBlocking {
            withContext(Dispatchers.Main) {
                val player = ExoPlayer.Builder(context).build()
                try {
                    withTimeout(5_000L) { block(player) }
                } finally {
                    player.release()
                }
            }
        }
}
