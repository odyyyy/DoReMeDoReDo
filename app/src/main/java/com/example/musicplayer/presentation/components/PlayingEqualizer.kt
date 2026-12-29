package com.example.musicplayer.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.sin

/** Diagonal phase step between neighbouring bars, so they never move in sync. */
private const val BAR_PHASE_STEP = 1.9f

/**
 * Angular speed of the bars, in radians per second.
 *
 * The wave is driven by elapsed time rather than by a counter of ticks, so the
 * motion stays continuous (and looks the same) whatever frame rate the device
 * draws at.
 */
private const val LEVEL_RADIANS_PER_SECOND = 7.0f

/** Retained tabs can stay composed while their contents are hidden. */
internal val LocalEqualizerVisible = compositionLocalOf { true }

/** Shortest bar height, as a fraction of the icon height. */
private const val MIN_LEVEL = 0.28f

/**
 * Small live equalizer shown next to the track that is currently playing.
 *
 * The phase is advanced once per frame from the frame clock and read in the draw
 * phase, so an update re-records only this icon (it has its own graphics layer)
 * instead of recomposing the surrounding list — the meters glide instead of
 * stepping through a handful of discrete levels. That is why the level is a
 * plain `Float` state read inside `Canvas`: the whole meter costs one small
 * layer invalidation per frame and nothing else.
 *
 * The bars oscillate out of phase, which reads as a live level meter rather than
 * a static "sound" glyph.
 */
@Composable
fun PlayingEqualizer(
    color: Color,
    modifier: Modifier = Modifier,
    barCount: Int = 4,
) {
    val phase = remember { mutableFloatStateOf(0f) }

    val visible = LocalEqualizerVisible.current
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        // Time, not tick count: a dropped frame must not slow the wave down.
        val startNanos = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                val elapsedSeconds = (now - startNanos) / 1_000_000_000f
                phase.floatValue = elapsedSeconds * LEVEL_RADIANS_PER_SECOND
            }
        }
    }

    Canvas(
        // A dedicated layer contains the invalidation from each level update:
        // without it every frame would re-record the whole window display list.
        modifier = modifier
            .graphicsLayer()
            .semantics { contentDescription = "Playing" },
    ) {
        if (size.width <= 0f || size.height <= 0f || barCount <= 0) return@Canvas

        // Reading the phase here keeps the update in the draw phase: no
        // recomposition, no composition, no layout.
        val currentPhase = phase.floatValue

        // Gaps are a fixed fraction of the bar width, so the meter scales with
        // the icon size the caller asks for.
        val gapFraction = 0.4f
        val barWidth = size.width / (barCount + (barCount - 1) * gapFraction)
        val gap = barWidth * gapFraction
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

        for (index in 0 until barCount) {
            val wave = sin(currentPhase + index * BAR_PHASE_STEP)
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