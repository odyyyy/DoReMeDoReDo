package com.example.musicplayer.player

import com.example.musicplayer.domain.model.Track
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShuffledQueueTest {

    private fun track(index: Int) = Track(
        uri = "uri://$index",
        title = "Track $index",
        artist = "Artist",
        album = "Album",
        durationMs = 1_000L,
        albumId = null,
        artworkUri = null,
        dateAdded = index.toLong(),
    )

    @Test
    fun `empty and single track queues are preserved`() {
        val empty = emptyList<Track>()
        val single = listOf(track(1))

        assertTrue(shuffledPlaybackQueue(empty).isEmpty())
        assertEquals(single, shuffledPlaybackQueue(single))
    }

    @Test
    fun `shuffled queue contains every track exactly once`() {
        val tracks = (0 until 200).map(::track)

        val shuffled = shuffledPlaybackQueue(tracks, Random(42))

        assertEquals(tracks.size, shuffled.size)
        assertEquals(tracks.map { it.uri }.toSet(), shuffled.map { it.uri }.toSet())
    }

    @Test
    fun `the first track is random and the rest are reordered`() {
        val tracks = (0 until 100).map(::track)
        val originalOrder = tracks.map { it.uri }

        val shuffled = shuffledPlaybackQueue(tracks, Random(7))

        assertNotEquals(originalOrder, shuffled.map { it.uri })
        // The original input is left untouched so callers can reuse the
        // displayed library list as-is.
        assertEquals(originalOrder, tracks.map { it.uri })
    }

    @Test
    fun `same seed produces the same start and order`() {
        val tracks = (0 until 50).map(::track)

        val first = shuffledPlaybackQueue(tracks, Random(123))
        val second = shuffledPlaybackQueue(tracks, Random(123))

        assertEquals(first.map { it.uri }, second.map { it.uri })
    }

    @Test
    fun `different seeds pick different starting tracks`() {
        val tracks = (0 until 50).map(::track)

        val starts = (0 until 10)
            .map { seed -> shuffledPlaybackQueue(tracks, Random(seed)).first().uri }
            .toSet()

        assertTrue("Expected different random starting tracks", starts.size > 1)
    }
}
