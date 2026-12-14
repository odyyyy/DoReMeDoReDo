package com.example.musicplayer.data.scanner

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Duration math for tracks split out of a single-file cue sheet.
 *
 * A split track lasts from its own cue start to the next cue start; only the
 * last split needs the container duration. The start must not be clamped to the
 * container duration, because a provider that cannot report that duration
 * (`0`) would otherwise make every track run from the beginning of the file.
 */
class CueDurationTest {

    @Test
    fun `a middle track lasts from its start to the next start`() {
        assertEquals(
            120_000L,
            cueTrackDurationMs(
                startOffsetMs = 60_000L,
                nextStartOffsetMs = 180_000L,
                fileDurationMs = 300_000L,
            ),
        )
    }

    @Test
    fun `the last track runs to the end of the container`() {
        assertEquals(
            100_000L,
            cueTrackDurationMs(
                startOffsetMs = 200_000L,
                nextStartOffsetMs = null,
                fileDurationMs = 300_000L,
            ),
        )
    }

    @Test
    fun `a middle track keeps its own length when the container duration is unknown`() {
        // Regression: the start used to be clamped to fileDurationMs, so a
        // missing container duration turned this into 180_000 (cumulative).
        assertEquals(
            120_000L,
            cueTrackDurationMs(
                startOffsetMs = 60_000L,
                nextStartOffsetMs = 180_000L,
                fileDurationMs = 0L,
            ),
        )
    }

    @Test
    fun `the last track is unknown without a container duration`() {
        assertEquals(
            0L,
            cueTrackDurationMs(
                startOffsetMs = 200_000L,
                nextStartOffsetMs = null,
                fileDurationMs = 0L,
            ),
        )
    }

    @Test
    fun `a container shorter than the last start yields zero instead of a negative length`() {
        assertEquals(
            0L,
            cueTrackDurationMs(
                startOffsetMs = 300_000L,
                nextStartOffsetMs = null,
                fileDurationMs = 280_000L,
            ),
        )
    }

    @Test
    fun `a corrupt next start before the current one yields zero`() {
        assertEquals(
            0L,
            cueTrackDurationMs(
                startOffsetMs = 180_000L,
                nextStartOffsetMs = 60_000L,
                fileDurationMs = 300_000L,
            ),
        )
    }

    @Test
    fun `a negative start offset is treated as the beginning of the file`() {
        assertEquals(
            60_000L,
            cueTrackDurationMs(
                startOffsetMs = -5_000L,
                nextStartOffsetMs = 60_000L,
                fileDurationMs = 300_000L,
            ),
        )
    }
}
