package com.example.musicplayer.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.musicplayer.R
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Draw over the already composing library. Never wait indefinitely for preferences. */
@Composable
internal fun StartupLogo(enabled: Flow<Boolean>) {
    var finished by remember { mutableStateOf(false) }
    if (finished) return

    val elapsed = remember { Animatable(0f) }
    LaunchedEffect(enabled) {
        if (withTimeoutOrNull(250L) { enabled.first() } == true) {
            elapsed.animateTo(1080f, tween(durationMillis = 1500, easing = LinearEasing))
        }
        finished = true
    }

    Box(
        modifier = Modifier.fillMaxSize()
            .graphicsLayer { alpha = 1f - elapsed.value.phase(910, 1080) }
            .background(colorResource(R.color.solid_launcher_background))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = "Skip startup animation",
            ) { finished = true },
        contentAlignment = Alignment.Center,
    ) {
        // Match the system splash viewport. The disc centre is at (475, 506).
        val layer = Modifier.size(288.dp)
        val center = TransformOrigin(0.5f, 506f / 950f)
        Image(
            painterResource(R.drawable.startup_disc),
            contentDescription = null,
            modifier = layer.graphicsLayer {
                transformOrigin = center
                val t = elapsed.value
                scaleX = 1f - .055f * (t.phase(100, 235) - t.phase(235, 380))
                scaleY = scaleX
            },
        )
        Image(
            painterResource(R.drawable.startup_play),
            contentDescription = null,
            modifier = layer.graphicsLayer {
                transformOrigin = center
                val t = elapsed.value
                scaleX = 1f - .34f * t.phase(95, 235)
                scaleY = scaleX
                alpha = 1f - t.phase(210, 285)
            },
        )
        Image(
            painterResource(R.drawable.startup_pause),
            contentDescription = null,
            modifier = layer.graphicsLayer {
                transformOrigin = center
                val t = elapsed.value
                alpha = t.phase(235, 305)
                scaleX = .65f + .44f * t.phase(235, 380) - .09f * t.phase(380, 465)
                scaleY = scaleX
            },
        )
        Image(
            painterResource(R.drawable.startup_bubble),
            contentDescription = null,
            modifier = layer.graphicsLayer {
                // Pop out from the tail, overshoot, then settle back onto the disc.
                transformOrigin = TransformOrigin(517f / 950f, 355f / 950f)
                val t = elapsed.value
                alpha = t.phase(315, 385)
                scaleX = 1.16f * t.phase(315, 525) - .21f * t.phase(525, 630) +
                    .05f * t.phase(630, 720)
                scaleY = scaleX
                rotationZ = -12f + 16f * t.phase(315, 525) - 4f * t.phase(525, 680)
            },
        )
    }
}

private fun Float.phase(start: Int, end: Int): Float =
    FastOutSlowInEasing.transform(((this - start) / (end - start)).coerceIn(0f, 1f))
