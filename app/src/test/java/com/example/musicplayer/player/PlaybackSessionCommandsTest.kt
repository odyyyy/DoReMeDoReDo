package com.example.musicplayer.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSessionCommandsTest {
    @Test
    fun onlyTrustedAppIdentityCanChangeShuffle() {
        assertTrue(canUseQueueCommands(10, "app", true, 10, "app"))
        assertFalse(canUseQueueCommands(11, "app", true, 10, "app"))
        assertFalse(canUseQueueCommands(10, "other", true, 10, "app"))
        assertFalse(canUseQueueCommands(10, "app", false, 10, "app"))
        assertFalse(canUseQueueCommands(-1, "app", true, 10, "app"))
    }

    @Test
    fun insertAfterCurrentInTraversalOrder() {
        val order = intArrayOf(2, 0, 3, 1)
        assertArrayEquals(intArrayOf(2, 4, 0, 3, 1), orderWithNext(order, 2))
        assertArrayEquals(intArrayOf(2, 0, 4, 3, 1), orderWithNext(order, 0))
        assertArrayEquals(intArrayOf(2, 0, 3, 1, 4), orderWithNext(order, 1))
        assertNull(orderWithNext(order, -1))
    }
}
