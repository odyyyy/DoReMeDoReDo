package com.example.musicplayer.player

import android.content.ComponentName
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.core.messages.UserMessageBus
import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.domain.model.TrackArtwork
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end checks of the service/controller path against the real
 * [PlaybackService] and ExoPlayer on a device: connect, play, pause, seek, and
 * graceful failure for an unreadable URI.
 */
@RunWith(AndroidJUnit4::class)
class PlayerControllerInstrumentedTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var controller: PlayerController
    private val createdFiles = mutableListOf<File>()
    private val mediaStoreUris = mutableListOf<Uri>()

    @Before
    fun setUp() = runBlocking {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val session = withContext(Dispatchers.Main) {
            MediaController.Builder(context, token).buildAsync()
        }
        try {
            val reset = session.get(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            withContext(Dispatchers.Main) {
                reset.pause()
                reset.clearMediaItems()
                reset.shuffleModeEnabled = false
                reset.repeatMode = Player.REPEAT_MODE_OFF
            }
        } finally {
            withContext(Dispatchers.Main) { MediaController.releaseFuture(session) }
        }
        controller = PlayerController(context, UserMessageBus())
        withContext(Dispatchers.Main) { controller.connect() }
    }

    @After
    fun tearDown() = runBlocking {
        if (::controller.isInitialized) {
            withContext(Dispatchers.Main) { controller.pause() }
            controller.release()
        }
        createdFiles.forEach { it.delete() }
        mediaStoreUris.forEach { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
        mediaStoreUris.clear()
    }

    @Test
    fun artworkRefreshRejectsChangedQueueAndUpdatesDuplicateItems() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) { controller.state.first { it.isConnected } }
        val file = TestTracks.wavFile(context, "artwork-${System.nanoTime()}.wav", 5_000)
            .also { createdFiles += it }
        val original = TestTracks.track(file, "Artwork", durationMs = 5_000)
        val track = original.copy(artworkUri = "old")
        controller.addToQueue(track)
        val firstQueue = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { state -> state.queue.items.any { it.mediaId == track.uri } }.queue
        }
        controller.addToQueue(track)
        val secondQueue = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { state -> state.queue.items.count { it.mediaId == track.uri } == 2 }.queue
        }
        val artwork = mapOf(track.uri to TrackArtwork(track.uri, "new", "full"))
        withContext(Dispatchers.Main) {
            assertFalse(controller.updateQueueArtwork(firstQueue.items, artwork))
            assertTrue(controller.updateQueueArtwork(secondQueue.items, artwork))
        }

        val updated = controller.state.value.queue.items.filter { it.mediaId == track.uri }
        assertEquals(2, updated.size)
        assertTrue(updated.all { it.artworkUri == "new" && it.fullArtworkUri == "full" })
        assertFalse(controller.state.value.isPlaying)
    }

    @Test
    fun progressPollingFollowsObserversWhilePlaybackContinues() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) { controller.state.first { it.isConnected } }
        val file = TestTracks.wavFile(context, "progress-${System.nanoTime()}.wav", 15_000)
            .also { createdFiles += it }
        val track = TestTracks.track(file, "Progress", durationMs = 15_000)
        controller.setQueue(listOf(track), startIndex = 0)
        withTimeout(PLAYBACK_TIMEOUT_MS) { controller.state.first { it.isPlaying && it.currentTrack?.uri == track.uri } }

        val observer = launch { controller.progressState.collect {} }
        val advancing = try {
            withTimeout(PLAYBACK_TIMEOUT_MS) { controller.state.first { it.positionMs > 700L } }
        } finally {
            observer.cancelAndJoin()
        }
        delay(1_100)
        assertTrue(controller.state.value.isPlaying)
        assertEquals(advancing.positionMs, controller.state.value.positionMs)

        val resumed = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.progressState.first { it.positionMs > advancing.positionMs }
        }
        assertTrue(resumed.isPlaying)
    }

    @Test
    fun currentRowTogglesPlaybackAcrossListsWithoutReplacingTheQueue() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) { controller.state.first { it.isConnected } }
        val track = wavTrack("current", "Current")
        val other = wavTrack("other", "Other")
        controller.selectTrack(listOf(other, track), 1)
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.isPlaying && it.queue.currentIndex == 1 }
        }
        controller.seekTo(10_000L)
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.isPlaying && it.positionMs >= 10_000L }
        }

        val filtered = listOf(track.copy(title = "Updated"))
        controller.selectTrack(filtered, 0)
        val paused = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { !it.isPlaying && !it.isBuffering }
        }
        assertTrue(paused.positionMs >= 10_000L)
        assertEquals(2, paused.queue.size)
        controller.selectTrack(filtered, 0)
        val resumed = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.isPlaying }
        }
        assertTrue(resumed.positionMs >= paused.positionMs)
        assertEquals(1, resumed.queue.currentIndex)
        assertEquals(2, resumed.queue.size)
    }

    @Test
    fun seekTracksThePlayerClockWhilePlayingAndPaused() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) { controller.state.first { it.isConnected } }
        // The WAV is 30 s. Stale library metadata must not limit the seek range.
        val track = wavTrack("seek", "Seek").copy(durationMs = 12_000L)
        val observer = launch { controller.progressState.collect {} }
        try {
            controller.setQueue(listOf(track), startIndex = 0)
            withTimeout(PLAYBACK_TIMEOUT_MS) {
                controller.state.first { it.isPlaying && it.durationMs == 30_000L }
            }
            controller.seekTo(21_735L)
            withTimeout(PLAYBACK_TIMEOUT_MS) {
                controller.state.first { it.isPlaying && it.positionMs in 22_000L..23_000L }
            }
            controller.pause()
            withTimeout(PLAYBACK_TIMEOUT_MS) {
                controller.state.first { !it.isPlaying && !it.isBuffering }
            }

            for (target in listOf(3_975L, 17_289L, 0L, 8_825L)) {
                controller.seekTo(target)
                withTimeout(PLAYBACK_TIMEOUT_MS) {
                    controller.state.first { !it.isBuffering && it.positionMs == target }
                }
                delay(550L)
                assertFalse(controller.state.value.isPlaying)
                assertEquals(target, controller.state.value.positionMs)
            }

            controller.play()
            withTimeout(PLAYBACK_TIMEOUT_MS) {
                controller.state.first { it.isPlaying && it.positionMs in 9_000L..10_000L }
            }
            controller.seekTo(29_150L)
            val ended = withTimeout(PLAYBACK_TIMEOUT_MS) {
                controller.state.first { it.hasEnded }
            }
            assertEquals(ended.durationMs, ended.positionMs)
        } finally {
            observer.cancelAndJoin()
        }
    }

    @Test
    fun playPauseSeek_andUnreadableUriIsReportedWithoutCrashing() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) {
            controller.state.first { it.isConnected }
        }

        val file = TestTracks.wavFile(
            context = context,
            name = "playback-${System.nanoTime()}.wav",
            durationMs = 5_000,
        ).also { createdFiles += it }
        val track = TestTracks.track(file, "Playback Test", durationMs = 5_000)

        controller.setQueue(listOf(track), startIndex = 0)

        val playing = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.isPlaying }
        }
        assertEquals(track.uri, playing.currentTrack?.uri)
        assertEquals("Playback Test", playing.currentTrack?.title)
        assertEquals("Test Artist", playing.currentTrack?.artist)
        assertTrue("Duration should be known, was ${playing.durationMs}", playing.durationMs > 0L)

        controller.seekTo(1_000L)
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.positionMs >= 900L }
        }

        controller.pause()
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { !it.isPlaying }
        }

        val missingTrack = track.copy(
            uri = Uri.fromFile(File(context.cacheDir, "missing-${System.nanoTime()}.wav")).toString(),
        )
        controller.setQueue(listOf(missingTrack), startIndex = 0)

        val failed = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.playbackError != null }
        }
        assertTrue(!failed.isPlaying)

        // A file that disappears is recoverable: starting something playable
        // again must clear the stale message once audio is running.
        val replacement = TestTracks.wavFile(
            context = context,
            name = "playback-recovery-${System.nanoTime()}.wav",
            durationMs = 5_000,
        ).also { createdFiles += it }
        controller.setQueue(
            listOf(TestTracks.track(replacement, "Recovered", durationMs = 5_000)),
            startIndex = 0,
        )

        val recovered = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.isPlaying }
        }
        assertEquals(null, recovered.playbackError)
    }

    /**
     * A track that cannot be read leaves the player idle. Next must still start
     * the following (playable) track instead of moving the queue silently.
     */
    @Test
    fun nextAfterUnreadableTrack_recoversAndPlaysTheNextItem() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) {
            controller.state.first { it.isConnected }
        }

        val missing = TestTracks.track(
            file = File(context.cacheDir, "gone-${System.nanoTime()}.wav"),
            title = "Missing",
        )
        val playable = wavTrack("recover-playable", "Playable")

        controller.setQueue(listOf(missing, playable), startIndex = 0)
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.playbackError != null }
        }

        controller.seekToNext()

        val recovered = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.isPlaying }
        }
        assertEquals(playable.uri, recovered.currentTrack?.uri)
        assertEquals(null, recovered.playbackError)
    }

    /**
     * A multi-item queue is projected into [PlaybackState.queue] and
     * Next/Previous move the current index while staying in sync with the
     * service-owned player.
     */
    @Test
    fun multiItemQueue_exposesQueueAndNavigatesWithNextAndPrevious() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) {
            controller.state.first { it.isConnected }
        }

        val tracks = (1..3).map { index ->
            val file = TestTracks.wavFile(
                context = context,
                name = "queue-$index-${System.nanoTime()}.wav",
                durationMs = 5_000,
            ).also { createdFiles += it }
            TestTracks.track(file, "Track $index", durationMs = 5_000)
        }

        controller.setQueue(tracks, startIndex = 0)

        val started = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.isPlaying && it.queue.size == 3 }
        }
        assertEquals(0, started.queue.currentIndex)
        assertEquals("Track 1", started.queue.currentItem?.title)
        assertEquals(tracks.map { it.uri }, started.queue.items.map { it.uri })

        controller.seekToNext()
        val second = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.currentIndex == 1 }
        }
        assertEquals("Track 2", second.currentTrack?.title)

        controller.seekToPrevious()
        val backToFirst = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.currentIndex == 0 }
        }
        assertEquals("Track 1", backToFirst.currentTrack?.title)
    }

    /**
     * The queue management operations: append, insert-next, reorder and remove
     * are applied to Media3 and the projected queue/current index stay in sync.
     */
    @Test
    fun queueManagement_addsMovesAndRemovesWithoutDesync() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) {
            controller.state.first { it.isConnected }
        }

        val a = wavTrack("a", "A")
        val b = wavTrack("b", "B")
        val c = wavTrack("c", "C")

        controller.setQueue(listOf(a, b, c), startIndex = 0)
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.size == 3 && it.isPlaying }
        }

        // Add to queue appends to the end and does not change the current item.
        val d = wavTrack("d", "D")
        controller.addToQueue(d)
        val withD = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.size == 4 }
        }
        assertEquals(d.uri, withD.queue.items.last().mediaId)
        assertEquals(0, withD.queue.currentIndex)

        // Play next inserts right after the current item.
        val e = wavTrack("e", "E")
        controller.playNext(e)
        val withE = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.size == 5 }
        }
        assertEquals(e.uri, withE.queue.items[1].mediaId)

        // Moving an item ahead of the current one keeps the current item loaded.
        controller.moveQueueItem(fromIndex = 1, toIndex = 0)
        val moved = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.items.first().mediaId == e.uri }
        }
        assertEquals(1, moved.queue.currentIndex)
        assertEquals(a.uri, moved.queue.currentItem?.mediaId)

        // Removing the current item lets Media3 advance without desync.
        controller.removeQueueItem(moved.queue.currentIndex)
        val removed = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.size == 4 }
        }
        assertEquals(4, removed.queue.size)
        assertEquals(b.uri, removed.queue.currentItem?.mediaId)
    }

    /**
     * Shuffle and repeat modes are written to Media3 and read back from it, so
     * the UI always observes the real player state.
     */
    @Test
    fun shuffleAndRepeatModes_areAppliedAndPublished() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) {
            controller.state.first { it.isConnected }
        }

        val tracks = (1..3).map { index -> wavTrack("mode$index", "Track $index") }
        controller.setQueue(tracks, startIndex = 0)
        val started = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.size == 3 && it.isPlaying }
        }
        assertFalse(started.shuffleModeEnabled)
        assertEquals(PlaybackRepeatMode.OFF, started.repeatMode)

        controller.toggleShuffle()
        val shuffled = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.shuffleModeEnabled }
        }

        // Next still moves through the queue while shuffle is on. Repeat All is
        // enabled for this step because the shuffle order is a random
        // permutation: the current item can legitimately be last in it, and then
        // Media3 correctly reports that there is no next item (the UI disables
        // the button). Wrapping makes the check independent of that permutation.
        controller.setRepeatMode(PlaybackRepeatMode.ALL)
        controller.seekToNext()
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.currentIndex != shuffled.queue.currentIndex }
        }
        controller.setRepeatMode(PlaybackRepeatMode.OFF)
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.repeatMode == PlaybackRepeatMode.OFF }
        }

        // Changing the queue while shuffle is on keeps the playlist coherent
        // and does not disturb the current item.
        val current = controller.state.value
        val appended = wavTrack("mode-extra", "Extra")
        controller.addToQueue(appended)
        val grown = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.size == 4 }
        }
        assertTrue(grown.shuffleModeEnabled)
        assertEquals(current.queue.currentItem?.mediaId, grown.queue.currentItem?.mediaId)
        // While shuffle is on the queue is projected in traversal order, so the
        // appended item can be anywhere; it must at least be present exactly
        // once. Toggling shuffle off below restores playlist order.
        assertEquals(1, grown.queue.items.count { it.mediaId == appended.uri })

        controller.toggleShuffle()
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { !it.shuffleModeEnabled }
        }

        // Repeat cycles Off -> All -> One -> Off and each value is published.
        controller.cycleRepeatMode()
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.repeatMode == PlaybackRepeatMode.ALL }
        }

        controller.cycleRepeatMode()
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.repeatMode == PlaybackRepeatMode.ONE }
        }

        controller.cycleRepeatMode()
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.repeatMode == PlaybackRepeatMode.OFF }
        }

        controller.setRepeatMode(PlaybackRepeatMode.ONE)
        val direct = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.repeatMode == PlaybackRepeatMode.ONE }
        }
        assertEquals(PlaybackRepeatMode.ONE, direct.repeatMode)
    }

    /**
     * With shuffle on, the Queue projection follows the player's real shuffle
     * traversal order while still mapping every displayed row back to its
     * playlist index. This exercises the custom session command that exposes
     * `ExoPlayer.shuffleOrder` to the app.
     */
    @Test
    fun playNextFollowsShuffleOrderWithDuplicates() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) { controller.state.first { it.isConnected } }
        val original = wavTrack("original", "Original")
        val next = wavTrack("inserted", "Inserted")
        controller.setQueue(List(4) { original }, 0)
        controller.setShuffleModeEnabled(true)
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.isPlaying && it.queue.playlistIndices.size == 4 }
            controller.playNext(next)
            controller.state.first {
                it.queue.size == 5 && it.queue.items.getOrNull(it.queue.currentIndex + 1)?.mediaId == next.uri
            }
            controller.seekToNext()
            controller.state.first { it.currentTrack?.mediaId == next.uri }
        }
        Unit
    }

    @Test
    fun commandsDuringConversionFollowReplacement() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) { controller.state.first { it.isConnected } }
        val original = wavTrack("bulk", "Bulk")
        val extra = wavTrack("extra", "Extra")
        // Keep all three calls in one Main turn so conversion cannot finish between them.
        withContext(Dispatchers.Main) {
            controller.setQueue(List(101) { original }, 0)
            controller.addToQueue(extra)
            controller.togglePlayPause()
        }
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first {
                it.queue.size == 102 && !it.isPlaying && it.queue.items.any { row -> row.mediaId == extra.uri }
            }
        }
        Unit
    }

    @Test
    fun shuffleQueue_isProjectedInPlayOrderAndMapsBackToPlaylist() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) {
            controller.state.first { it.isConnected }
        }
        if (controller.state.value.shuffleModeEnabled) {
            controller.setShuffleModeEnabled(false)
            withTimeout(PLAYBACK_TIMEOUT_MS) {
                controller.state.first { !it.shuffleModeEnabled }
            }
        }

        val tracks = (1..4).map { index -> wavTrack("order$index", "Order $index") }
        controller.setQueue(tracks, startIndex = 0)
        val plain = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.size == 4 && it.isPlaying }
        }

        controller.setShuffleModeEnabled(true)
        val shuffled = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first {
                it.shuffleModeEnabled && it.queue.playlistIndices.size == 4
            }
        }

        assertEquals(4, shuffled.queue.items.size)
        assertEquals(
            plain.queue.items.map { it.mediaId }.toSet(),
            shuffled.queue.items.map { it.mediaId }.toSet(),
        )
        // Displayed position -> playlist index must resolve to the same item.
        shuffled.queue.playlistIndices.forEachIndexed { displayIndex, playlistIndex ->
            assertEquals(
                plain.queue.items[playlistIndex].mediaId,
                shuffled.queue.items[displayIndex].mediaId,
            )
        }
        // The highlighted row is the item the player is actually on.
        assertEquals(
            shuffled.currentTrack?.mediaId,
            shuffled.queue.currentItem?.mediaId,
        )

        controller.setShuffleModeEnabled(false)
        val restored = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first {
                !it.shuffleModeEnabled && it.queue.playlistIndices.isEmpty()
            }
        }
        assertEquals(
            plain.queue.items.map { it.mediaId },
            restored.queue.items.map { it.mediaId },
        )
    }

    /**
     * Enabling shuffle always draws a new order.
     *
     * Media3 builds the shuffle order once, when the playlist is set, and keeps
     * it while shuffle mode is toggled. Without an explicit reshuffle, turning
     * shuffle off and on again replays the exact same "random" order (and the
     * same first track) for as long as the queue lives, which makes shuffle look
     * broken.
     */
    @Test
    fun reenablingShuffle_drawsANewOrderEachTime() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) {
            controller.state.first { it.isConnected }
        }
        if (controller.state.value.shuffleModeEnabled) {
            controller.setShuffleModeEnabled(false)
            withTimeout(PLAYBACK_TIMEOUT_MS) {
                controller.state.first { !it.shuffleModeEnabled }
            }
        }

        val tracks = (1..8).map { index -> wavTrack("reshuffle$index", "R$index") }
        controller.setQueue(tracks, startIndex = 0)
        val plain = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.size == 8 && it.isPlaying }
        }

        val orders = mutableListOf<List<Int>>()
        repeat(3) {
            controller.setShuffleModeEnabled(true)
            val shuffled = withTimeout(PLAYBACK_TIMEOUT_MS) {
                controller.state.first {
                    it.shuffleModeEnabled && it.queue.playlistIndices.size == 8
                }
            }

            // The new order is a real permutation of the playlist: every row
            // still maps back to the item it displays.
            shuffled.queue.playlistIndices.forEachIndexed { displayIndex, playlistIndex ->
                assertEquals(
                    plain.queue.items[playlistIndex].mediaId,
                    shuffled.queue.items[displayIndex].mediaId,
                )
            }
            orders += shuffled.queue.playlistIndices

            controller.setShuffleModeEnabled(false)
            withTimeout(PLAYBACK_TIMEOUT_MS) {
                controller.state.first { !it.shuffleModeEnabled }
            }
        }

        assertTrue(
            "Expected a fresh shuffle order on every enable, got $orders",
            orders.toSet().size > 1,
        )
    }

    /**
     * The album grouping key is carried in media metadata extras through the
     * session/controller boundary, which is what lets Now Playing open the
     * album of the current track.
     */
    @Test
    fun albumKey_survivesTheSessionRoundTrip() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) {
            controller.state.first { it.isConnected }
        }

        val file = TestTracks.wavFile(
            context = context,
            name = "album-${System.nanoTime()}.wav",
        ).also { createdFiles += it }
        val track = TestTracks.track(
            file = file,
            title = "Album Test",
            albumId = "album-42",
        )

        controller.setQueue(listOf(track), startIndex = 0)
        val state = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.currentTrack?.mediaId == track.uri }
        }
        assertEquals("album-42", state.currentTrack?.albumId)
    }

    @Test
    fun rapidSelectionsBeforeConnectionNeverPublishTheObsoleteTrack() = runBlocking {
        val obsolete = wavTrack("pending-a", "Obsolete")
        val latest = wavTrack("pending-b", "Latest")
        val published = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val pendingController = withContext(Dispatchers.Main) {
            PlayerController(context, UserMessageBus())
        }
        val observer = launch(Dispatchers.Unconfined) {
            pendingController.state.collect { state ->
                state.currentTrack?.mediaId?.let(published::add)
            }
        }
        try {
            withContext(Dispatchers.Main) {
                pendingController.setQueue(listOf(obsolete), 0)
                pendingController.setQueue(listOf(latest), 0)
            }
            withTimeout(PLAYBACK_TIMEOUT_MS) {
                pendingController.state.first { it.isPlaying && it.currentTrack?.mediaId == latest.uri }
            }
            withContext(Dispatchers.Main) {
                assertTrue("Obsolete selection reached the player: $published", obsolete.uri !in published)
            }
        } finally {
            pendingController.pause()
            observer.cancelAndJoin()
        }
    }

    @Test
    fun rapidQueueReplacementKeepsLatestSelectionAndOrder() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) { controller.state.first { it.isConnected } }
        val first = wavTrack("replace-a", "A")
        val second = wavTrack("replace-b", "B")
        val selection = List(101) { if (it == 42) second else first }
        withContext(Dispatchers.Main) {
            controller.setQueue(List(500) { first }, 0)
            controller.setQueue(selection, 42)
        }
        val state = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.isPlaying && it.queue.size == selection.size }
        }
        assertEquals(second.uri, state.currentTrack?.mediaId)
        assertEquals(selection.map { it.uri }, state.queue.items.map { it.mediaId })
    }

    /**
     * Selecting a queue item jumps playback to it and starts it, and an
     * out-of-bounds index is ignored instead of disturbing playback.
     */
    @Test
    fun selectingAQueueItem_startsThatItem() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) {
            controller.state.first { it.isConnected }
        }

        val first = wavTrack("select-a", "A")
        val second = wavTrack("select-b", "B")
        val third = wavTrack("select-c", "C")
        controller.setQueue(listOf(first, second, third), startIndex = 0)
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.size == 3 && it.isPlaying }
        }

        controller.pause()
        withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { !it.isPlaying }
        }

        controller.seekToQueueItem(2)
        val selected = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.queue.currentIndex == 2 && it.isPlaying }
        }
        assertEquals(third.uri, selected.queue.currentItem?.mediaId)

        // Out-of-bounds selection must not change the current item.
        controller.seekToQueueItem(99)
        controller.pause()
        val afterInvalidSelection = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { !it.isPlaying }
        }
        assertEquals(2, afterInvalidSelection.queue.currentIndex)
        assertEquals(third.uri, afterInvalidSelection.queue.currentItem?.mediaId)
    }

    /**
     * A single-file CUE album is one audio file split into several tracks that
     * share a URI (differing only by a `#cue%2F<n>` fragment) with a start offset
     * in the file. The first split has offset 0, which historically made it play
     * the whole file; every split must instead be bounded to its own interval by
     * the clipping window and advance on its own.
     */
    @Test
    fun cueAlbum_boundsTheFirstSplitAndAdvancesThroughTheSharedFile() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) {
            controller.state.first { it.isConnected }
        }

        // One 3-second file, cut into three 1-second cue tracks.
        val file = TestTracks.wavFile(
            context = context,
            name = "cue-${System.nanoTime()}.wav",
            durationMs = 3_000,
        ).also { createdFiles += it }
        val baseUri = Uri.fromFile(file).toString()
        val tracks = listOf(
            cueTrack(baseUri, index = 1, title = "Split 1", offsetMs = 0L),
            cueTrack(baseUri, index = 2, title = "Split 2", offsetMs = 1_000L),
            cueTrack(baseUri, index = 3, title = "Split 3", offsetMs = 2_000L),
        )

        controller.setQueue(tracks, startIndex = 0)

        val first = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.isPlaying && it.currentTrack?.title == "Split 1" }
        }
        // The first split reports its own ~1 s interval, not the whole 3 s file.
        assertTrue(
            "Expected the first CUE split to be about 1000 ms, was ${first.durationMs}",
            first.durationMs in 800..1_200,
        )

        // It must advance to the second split without a manual skip.
        val second = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.currentTrack?.title == "Split 2" }
        }
        assertEquals(1, second.queue.currentIndex)
        assertTrue(
            "Expected the second CUE split to be about 1000 ms, was ${second.durationMs}",
            second.durationMs in 800..1_200,
        )
    }

    /**
     * Plays a track through a real `content://` (MediaStore) URI, the same kind
     * of URI the scanned library uses, to make sure switching the service to
     * `DefaultMediaSourceFactory` did not break content-provider playback.
     */
    @Test
    @SdkSuppress(minSdkVersion = 29) // MediaStore fixture requires scoped storage.
    fun contentUriTrack_startsPlayback() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) {
            controller.state.first { it.isConnected }
        }

        val uri = insertWavToMediaStore("regular-${System.nanoTime()}.wav", durationMs = 4_000)
        val track = Track(
            uri = uri.toString(),
            title = "Content Track",
            artist = "Test Artist",
            album = "Test Album",
            durationMs = 4_000L,
            albumId = "album-content",
            artworkUri = null,
            dateAdded = 0L,
        )

        controller.setQueue(listOf(track), startIndex = 0)

        val playing = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.isPlaying && it.currentTrack?.title == "Content Track" }
        }
        assertTrue("Expected a positive duration, was ${playing.durationMs}", playing.durationMs > 0L)
        assertEquals(null, playing.playbackError)
    }

    /**
     * The same CUE first-split scenario, but over a `content://` URI. This is the
     * combination the shipped app uses, and clipping needs the source to be
     * seekable for a non-zero clip start.
     */
    @Test
    @SdkSuppress(minSdkVersion = 29) // MediaStore fixture requires scoped storage.
    fun contentUriCueAlbum_boundsAndAdvancesTheFirstSplit() = runBlocking {
        withTimeout(CONNECT_TIMEOUT_MS) {
            controller.state.first { it.isConnected }
        }

        val uri = insertWavToMediaStore("cue-${System.nanoTime()}.wav", durationMs = 3_000)
        val baseUri = uri.toString()
        val tracks = listOf(
            cueTrack(baseUri, index = 1, title = "Split 1", offsetMs = 0L),
            cueTrack(baseUri, index = 2, title = "Split 2", offsetMs = 1_000L),
        )

        controller.setQueue(tracks, startIndex = 0)

        val first = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.isPlaying && it.currentTrack?.title == "Split 1" }
        }
        assertTrue(
            "Expected the first content CUE split to be about 1000 ms, was ${first.durationMs}",
            first.durationMs in 800..1_200,
        )
        assertEquals(null, first.playbackError)

        val second = withTimeout(PLAYBACK_TIMEOUT_MS) {
            controller.state.first { it.currentTrack?.title == "Split 2" }
        }
        assertEquals(1, second.queue.currentIndex)
    }

    /** Inserts a silent WAV into MediaStore and returns its content URI. */
    private fun insertWavToMediaStore(name: String, durationMs: Int): Uri {
        val source = TestTracks.wavFile(context, name, durationMs)
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/DoremeTest")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(collection, values)) { "MediaStore insert failed" }
        try {
            resolver.openOutputStream(uri)?.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            }
            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } finally {
            source.delete()
        }
        mediaStoreUris += uri
        return uri
    }

    /** A silent WAV track so playback never advances mid-test. */
    private fun wavTrack(name: String, title: String): Track {
        val file = TestTracks.wavFile(
            context = context,
            name = "queue-$name-${System.nanoTime()}.wav",
        ).also { createdFiles += it }
        return TestTracks.track(file, title)
    }

    /** One split of [baseUri], mirroring the scanner's `#cue%2F<n>` URI form. */
    private fun cueTrack(
        baseUri: String,
        index: Int,
        title: String,
        offsetMs: Long,
        durationMs: Long = 1_000L,
    ): Track = Track(
        uri = "$baseUri#cue%2F$index",
        title = title,
        artist = "Test Artist",
        album = "Cue Album",
        durationMs = durationMs,
        albumId = "album-cue",
        artworkUri = null,
        dateAdded = 0L,
        cueStartOffsetMs = offsetMs,
    )

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000L
        const val PLAYBACK_TIMEOUT_MS = 10_000L
    }
}
