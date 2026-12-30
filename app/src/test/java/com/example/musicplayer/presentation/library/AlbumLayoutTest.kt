package com.example.musicplayer.presentation.library

import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Test

class AlbumLayoutTest {
    @Test
    fun spreadAddsColumnsAndPinchReversesEachStep() {
        val modes = listOf(AlbumLayout.Large, AlbumLayout.Grid, AlbumLayout.Compact, AlbumLayout.Covers)
        modes.zipWithNext().forEach { (larger, smaller) ->
            assertEquals(smaller, larger.resized(spread = true))
            assertEquals(larger, smaller.resized(spread = false))
        }
        assertEquals(modes.first(), modes.first().resized(false))
        assertEquals(modes.last(), modes.last().resized(true))
    }

    @Test
    fun columnsFillAvailableWidthIncludingGaps() {
        for ((width, expected) in listOf(329 to 2, 801 to 5)) {
            for ((index, mode) in AlbumLayout.entries.take(4).withIndex()) {
                val gap = mode.spacing.value.toInt()
                val sizes = with(mode.columns) {
                    Density(1f).calculateCrossAxisCellSizes(width, gap)
                }
                assertEquals(expected + index - 1, sizes.size)
                assertEquals(width, sizes.sum() + gap * (sizes.size - 1))
            }
        }
    }
}
