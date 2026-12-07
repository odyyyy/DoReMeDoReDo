package com.example.musicplayer.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

/** Unit tests for the persisted last-playback snapshot. */
class LastPlaybackStateTest {

    @Test
    fun `position inside the track is kept`() {
        val state = LastPlaybackState(trackUri = "content://music/1", positionMs = 42_000L)

        assertEquals(42_000L, state.positionFor(durationMs = 200_000L))
    }

    @Test
    fun `position is clamped to the track duration`() {
        val state = LastPlaybackState(trackUri = "content://music/1", positionMs = 250_000L)

        assertEquals(200_000L, state.positionFor(durationMs = 200_000L))
    }

    @Test
    fun `unknown duration leaves the position untouched`() {
        val state = LastPlaybackState(trackUri = "content://music/1", positionMs = 250_000L)

        assertEquals(250_000L, state.positionFor(durationMs = 0L))
    }

    @Test
    fun `negative position restores from the start`() {
        val state = LastPlaybackState(trackUri = "content://music/1", positionMs = -1L)

        assertEquals(0L, state.positionFor(durationMs = 200_000L))
    }
}
