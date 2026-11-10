package com.example.musicplayer.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import kotlin.math.sin

/**
 * How often the meter levels change while a track is playing.
 *
 * The meter used to run as a frame-driven infinite animation, which is very
 * expensive for a 16 dp decoration: every displayed frame invalidated the whole
 * Compose window, so a phone redrew the entire track list (UI thread recording,
 * render thread sync and a full GPU frame) about 120 times per second for as long
 * as music played. A playlist row is unreadable as a smooth animation anyway, so
 * the meter now refreshes its levels a handful of times per second instead.
 */
private const val LEVEL_INTERVAL_MS = 120L

/** Diagonal phase step between neighbouring bars, so they never move in sync. */
private const val BAR_PHASE_STEP = 1.9f

/** Vertical travel of one bar, in radians per level update. */
private const val LEVEL_PHASE_STEP = 0.85f

/**
 * Small live equalizer shown next to the track that is currently playing.
 *
 * Level updates are driven by a slow timer and read in the draw phase, so a
 * refresh re-records only this icon (it has its own graphics layer) instead of
 * recomposing or redrawing the surrounding list. The bars oscillate out of phase,
 * which reads as a live level meter rather than a static "sound" glyph.
 */
@Composable
fun PlayingEqualizer(
    color: Color,
    modifier: Modifier = Modifier,
    barCount: Int = 4,
) {
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(LEVEL_INTERVAL_MS)
            tick++
        }
    }

    Canvas(
        // A dedicated layer contains the invalidation from each level update:
        // without it every tick would re-record the whole window display list.
        modifier = modifier
            .graphicsLayer()
            .semantics { contentDescription = "Playing" },
    ) {
        if (size.width <= 0f || size.height <= 0f || barCount <= 0) return@Canvas

        // Reading the tick here keeps the update in the draw phase: no
        // recomposition, no composition, no layout.
        val phase = tick.toFloat()

        // Gaps are a fixed fraction of the bar width, so the meter scales with
        // the icon size the caller asks for.
        val gapFraction = 0.4f
        val barWidth = size.width / (barCount + (barCount - 1) * gapFraction)
        val gap = barWidth * gapFraction
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

        for (index in 0 until barCount) {
            val wave = sin(phase * LEVEL_PHASE_STEP + index * BAR_PHASE_STEP)
            val barHeight = size.height * (MIN_LEVEL + (1f - MIN_LEVEL) * (wave + 1f) / 2f)
            drawRoundRect(
                color = color,
                topLeft = Offset(
                    x = index * (barWidth + gap),
                    y = (size.height - barHeight) / 2f,
                ),
                size = Size(barWidth, barHeight),
                cornerRadius = corner,
            )
        }
    }
}

/** Shortest bar height, as a fraction of the icon height. */
private const val MIN_LEVEL = 0.28f
