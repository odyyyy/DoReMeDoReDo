package com.example.musicplayer.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PositionUpdateTest {
    @Test
    fun ticksRealignAfterSeekOrDelayedCallback() {
        assertEquals(500L, positionUpdateDelayMs(0L))
        assertEquals(500L, positionUpdateDelayMs(1_500L))
        assertEquals(470L, positionUpdateDelayMs(1_530L))
        assertEquals(50L, positionUpdateDelayMs(59_950L))
    }

    @Test
    fun pollingStaysBoundedNearBoundaryOrWithUnknownPosition() {
        assertEquals(20L, positionUpdateDelayMs(999L))
        assertEquals(500L, positionUpdateDelayMs(Long.MIN_VALUE))
    }
}
