package com.example.musicplayer.presentation.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.foundation.progressSemantics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.presentation.player.PlaybackProgress
import com.example.musicplayer.presentation.player.PlayerUiState
import com.example.musicplayer.presentation.player.artistLabel

/** Height of the panel content, excluding any system-bar padding. */
private val MiniPlayerHeight = 64.dp

/**
 * Persistent compact playback panel shown above the main screens.
 *
 * The panel is purely presentational: it renders a [PlayerUiState] snapshot and
 * reports taps and transport commands upwards, so the single player owned by
 * `PlaybackService` stays the only playback engine. It is not shown at all while
 * nothing is loaded (see `MiniPlayerHost`).
 *
 * System-bar insets are applied by the host that places this panel, so it can sit
 * directly above the bottom navigation without double padding.
 *
 * @param state Current compact playback state.
 * @param onOpenNowPlaying Invoked when the panel body (not a control) is tapped.
 * @param onTogglePlayPause Toggles play/pause on the service player.
 * @param onPrevious Skips to the previous queue item; also triggered by a
 *   rightward swipe over the panel.
 * @param onNext Skips to the next queue item; only offered when [PlayerUiState.hasNext].
 *   Also triggered by a leftward swipe over the panel.
 * @param progress Deferred playback position read only by the background overlay.
 */
@Composable
fun MiniPlayer(
    state: PlayerUiState,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    progress: () -> PlaybackProgress? = { null },
) {
    val colors = MaterialTheme.colorScheme
    val dragOffset = remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .artworkGradient(uri = state.artworkUri ?: state.fullArtworkUri, compact = true),
    ) {
        MiniPlayerProgress(progress, Modifier.matchParentSize())

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(MiniPlayerHeight)
                .pointerInput(Unit) {
                    val swipeThreshold = 32f
                    detectHorizontalDragGestures(
                        onDragCancel = { dragOffset.floatValue = 0f },
                        onDragEnd = {
                            val offset = dragOffset.floatValue
                            dragOffset.floatValue = 0f
                            when {
                                offset.compareTo(-swipeThreshold) < 0 -> onNext()
                                offset.compareTo(swipeThreshold) > 0 -> onPrevious()
                            }
                        },
                        onHorizontalDrag = { _, dragAmount ->
                            dragOffset.floatValue = (dragOffset.floatValue + dragAmount)
                                .coerceIn(-swipeThreshold * 2, swipeThreshold * 2)
                        },
                    )
                }
                .clickable(
                    onClickLabel = "Open Now Playing",
                    onClick = onOpenNowPlaying,
                )
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ArtworkImage(
                artworkUri = state.artworkUri,
                title = state.title,
                modifier = Modifier.size(42.dp),
                cornerRadius = 8.dp,
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Text(
                    text = state.errorMessage ?: state.artistLabel(),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.errorMessage != null) colors.error else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (state.isBuffering) {
                Spacer(modifier = Modifier.width(4.dp))
                CircularProgressIndicator(
                    modifier = Modifier
                        .size(14.dp)
                        .semantics { contentDescription = "Buffering" },
                    strokeWidth = 2.dp,
                    color = colors.primary,
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            FilledIconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier.size(40.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                ),
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(22.dp),
                )
            }

            Spacer(modifier = Modifier.width(10.dp))

            if (state.hasNext) {
                IconButton(onClick = onNext) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        tint = colors.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiniPlayerProgress(
    progress: () -> PlaybackProgress?,
    modifier: Modifier,
) {
    val current = progress()?.takeIf { it.durationMs > 0L } ?: return
    // Start each queue entry at its own position, even when a track repeats.
    val played = key(current.trackUri, current.occurrence, current.isPlaying) {
        animateFloatAsState(
            targetValue = current.fraction,
            // Match the controller's half-second ticks without pausing between samples.
            animationSpec = tween(if (current.isPlaying) 500 else 120, easing = LinearEasing),
            label = "Mini player progress",
        )
    }

    Spacer(
        modifier
            .semantics { contentDescription = "Playback progress" }
            .progressSemantics(current.fraction)
            .drawWithCache {
                val highlight = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.15f), Color.White.copy(alpha = 0.08f)),
                )
                onDrawBehind {
                    val edge = size.width * played.value
                    clipRect(right = edge) { drawRect(highlight) }
                    clipRect(left = edge) { drawRect(Color.Black.copy(alpha = 0.16f)) }
                }
            },
    )
}