package com.example.musicplayer.presentation.player

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicplayer.presentation.components.artworkGradient
import com.example.musicplayer.player.PlaybackRepeatMode
import com.example.musicplayer.presentation.components.ArtworkImage
import com.example.musicplayer.presentation.components.extractAudioFormat
import com.example.musicplayer.presentation.components.formatDuration
import kotlin.math.abs


/**
 * Now Playing: the full playback surface.
 *
 * Every control is forwarded to [PlayerViewModel] and therefore to the single
 * player owned by `PlaybackService`; the screen never holds a player of its own.
 * It reads two state streams: [PlayerUiState] for track, transport and mode
 * changes, and [PlaybackProgress] for the seek bar, which is collected inside the
 * seek-bar composable only (via the deferred [NowPlayingContent] `progress`
 * lambda) so position ticks do not recompose the whole screen.
 */
@Composable
fun NowPlayingScreen(
    onBackClicked: () -> Unit,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenAlbum: (String) -> Unit = {},
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val progress = viewModel.progress.collectAsStateWithLifecycle()

    // One reference per action: rebuilt only when the ViewModel changes, so the
    // transport controls receive identical lambdas across state updates.
    val onTogglePlayPause = remember(viewModel) { viewModel::onTogglePlayPause }
    val onNext = remember(viewModel) { viewModel::onNext }
    val onPrevious = remember(viewModel) { viewModel::onPrevious }
    val onToggleShuffle = remember(viewModel) { viewModel::onToggleShuffle }
    val onCycleRepeatMode = remember(viewModel) { viewModel::onCycleRepeatMode }
    val onSeekTo = remember(viewModel) { viewModel::onSeekTo }

    NowPlayingContent(
        state = state,
        // Deferred read: only the seek bar recomposes on a position tick.
        progress = { progress.value },
        onBackClicked = onBackClicked,
        onOpenQueue = onOpenQueue,
        onOpenAlbum = onOpenAlbum,
        onTogglePlayPause = onTogglePlayPause,
        onNext = onNext,
        onPrevious = onPrevious,
        onToggleShuffle = onToggleShuffle,
        onCycleRepeatMode = onCycleRepeatMode,
        onSeekTo = onSeekTo,
        modifier = modifier,
    )
}

/**
 * Stateless Now Playing layout.
 *
 * @param state Track, transport and mode state, or `null` when nothing is loaded.
 * @param progress Deferred seek-bar state; reading it inside the seek bar keeps
 *   position updates from recomposing the artwork and metadata.
 */
@Composable
fun NowPlayingContent(
    state: PlayerUiState?,
    progress: () -> PlaybackProgress?,
    onBackClicked: () -> Unit,
    onOpenQueue: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onOpenAlbum: (String) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        val scrollControls = maxHeight < 540.dp || LocalDensity.current.fontScale > 1.3f ||
            state?.errorMessage != null
        Spacer(
            Modifier.fillMaxSize().artworkGradient(
                uri = state?.artworkUri ?: state?.fullArtworkUri,
                compact = false,
            ),
        )

        val scrollState = rememberScrollState()
        val navigateBack by rememberUpdatedState(onBackClicked)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (scrollControls) Modifier.verticalScroll(scrollState) else Modifier)
                .pointerInput(scrollControls) {
                    val threshold = 64.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // A swipe that reveals more controls must never dismiss the player.
                        if (scrollControls && scrollState.canScrollForward) return@awaitEachGesture
                        val drag = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                            if (over < 0f) change.consume()
                        } ?: return@awaitEachGesture
                        var distance = down.position.y - drag.position.y
                        val completed = verticalDrag(drag.id) { change ->
                            distance -= change.positionChange().y
                            change.consume()
                        }
                        if (completed && distance >= threshold) navigateBack()
                    }
                }
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            NowPlayingHeader(onBackClicked = onBackClicked)

            Spacer(modifier = Modifier.height(8.dp))

            if (state == null) {
                EmptyPlayerContent()
                return@Column
            }

            val format = remember(state.trackUri, state.title) {
                extractAudioFormat(state.trackUri, state.title)
            }

            // Compact windows reduce the cover height so controls stay reachable.
            SwipeableTrackArtwork(
                state = state,
                onNext = onNext,
                onPrevious = onPrevious,
                onOpenAlbum = onOpenAlbum,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (scrollControls) Modifier.height(160.dp) else Modifier.weight(1f)),
            )

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )

                        Spacer(modifier = Modifier.width(8.dp))

                        TrackFormatBadge(format = format)
                    }

                    Text(
                        text = state.artistLabel(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Text(
                        text = state.albumLabel(),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(
                            onClickLabel = "Open album",
                            onClick = { onOpenAlbum(state.albumGroupingKey) },
                        ),
                    )
                }

                // Buffering is a silent indicator, never a caption that would
                // stay on screen after the user moves elsewhere in the track.
                if (state.isBuffering) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .size(18.dp)
                            .semantics { contentDescription = "Buffering" },
                        strokeWidth = 2.dp,
                        color = colors.primary,
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            SeekBar(
                progress = { progress()?.takeIf { it.matches(state) } },
                onSeekTo = onSeekTo,
            )

            if (state.errorMessage != null) {
                Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            } else if (state.hasEnded) {
                Text(
                    text = "Playback finished",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            TransportControls(
                state = state,
                onTogglePlayPause = onTogglePlayPause,
                onNext = onNext,
                onPrevious = onPrevious,
                onToggleShuffle = onToggleShuffle,
                onCycleRepeatMode = onCycleRepeatMode,
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(onClick = onOpenQueue) {
                    Icon(
                        imageVector = Icons.Rounded.QueueMusic,
                        contentDescription = "Queue",
                        tint = colors.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun SwipeableTrackArtwork(
    state: PlayerUiState,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val currentState by rememberUpdatedState(state)
    val next by rememberUpdatedState(onNext)
    val previous by rememberUpdatedState(onPrevious)
    var offset by remember { mutableFloatStateOf(0f) }
    var settling by remember { mutableStateOf(false) }
    var outgoing by remember { mutableStateOf<PlayerUiState?>(null) }
    var exitOffset by remember { mutableStateOf<Float?>(null) }

    fun settleArtwork(swipe: Float, width: Float, startTrack: PlayerUiState) {
        if (settling) return
        settling = true
        if (swipe != 0f) outgoing = startTrack

        scope.launch {
            try {
                if (swipe != 0f) {
                    if (swipe < 0f) next() else previous()

                    // Previous can restart the current track. Move to a second
                    // cover only once the player reports a different occurrence.
                    val changed = withTimeoutOrNull(200L) {
                        snapshotFlow {
                            currentState.trackUri != startTrack.trackUri ||
                                currentState.occurrence != startTrack.occurrence
                        }.first { it }
                    } == true
                    if (changed) exitOffset = if (swipe < 0f) -width else width
                }

                animate(
                    initialValue = offset,
                    targetValue = exitOffset ?: 0f,
                    animationSpec = tween(durationMillis = 220),
                ) { value, _ -> offset = value }
            } finally {
                offset = 0f
                exitOffset = null
                outgoing = null
                settling = false
            }
        }
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .pointerInput(Unit) {
                val threshold = 64.dp.toPx()
                var startTrack = currentState
                detectHorizontalDragGestures(
                    onDragStart = { startTrack = currentState },
                    onDragCancel = { settleArtwork(0f, size.width.toFloat(), startTrack) },
                    onDragEnd = {
                        val sameTrack = startTrack.trackUri == currentState.trackUri &&
                            startTrack.occurrence == currentState.occurrence
                        val swipe = offset.takeIf { sameTrack && abs(it) >= threshold } ?: 0f
                        settleArtwork(swipe, size.width.toFloat(), startTrack)
                    },
                    onHorizontalDrag = { _, amount ->
                        if (!settling) {
                            val limit = size.width.toFloat() / 2f
                            offset = (offset + amount).coerceIn(-limit, limit)
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val travel = exitOffset
        val leaving = outgoing
        // Keep the existing Coil painter composed while its cover slides out.
        val covers = when {
            leaving == null -> listOf(state)
            travel == null -> listOf(leaving)
            else -> listOf(leaving, state)
        }
        covers.forEachIndexed { index, cover ->
            key(cover.trackUri, cover.occurrence) {
                val entryOffset = if (index == 0) 0f else travel ?: 0f
                TrackArtwork(
                    state = cover,
                    modifier = Modifier
                        .graphicsLayer { translationX = offset - entryOffset }
                        .clickable(
                            enabled = !settling,
                            onClickLabel = "Open album",
                            onClick = { onOpenAlbum(cover.albumGroupingKey) },
                        ),
                )
            }
        }
    }
}

@Composable
private fun TrackArtwork(state: PlayerUiState, modifier: Modifier = Modifier) {
    ArtworkImage(
        artworkUri = state.fullArtworkUri ?: state.artworkUri,
        title = state.title,
        modifier = Modifier.fillMaxHeight().aspectRatio(1f).then(modifier),
        cornerRadius = 14.dp,
        textStyle = MaterialTheme.typography.displayMedium,
    )
}



/** Small format pill (MP3, FLAC, OGG ...) shown next to the album line. */
@Composable
private fun TrackFormatBadge(
    format: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme

    Surface(
        color = colors.primary.copy(alpha = 0.12f),
        shape = RoundedCornerShape(4.dp),
        modifier = modifier,
    ) {
        Text(
            text = format,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = colors.primary,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun NowPlayingHeader(
    onBackClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBackClicked) {
            Icon(
                imageVector = Icons.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = "Now Playing",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Seek bar with elapsed/total time.
 *
 * Preview the selected fraction only during a gesture. After release Media3
 * owns the position again, including corrections and seeks from other controls.
 */
@Composable
private fun SeekBar(
    progress: () -> PlaybackProgress?,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val current = progress()
    val durationMs = current?.durationMs ?: 0L
    val isSeekable = current?.isSeekable == true

    var dragging by remember(current?.trackUri, current?.occurrence, isSeekable) {
        mutableStateOf<Float?>(null)
    }
    val fraction = dragging ?: current?.fraction ?: 0f
    val scrubbedMs = dragging?.let { positionForFraction(it, durationMs) }

    Column(modifier = modifier.fillMaxWidth()) {
        key(current?.trackUri, current?.occurrence) {
            val interactions = remember { MutableInteractionSource() }
            LaunchedEffect(interactions) {
                interactions.interactions.collect { event ->
                    if (event is DragInteraction.Cancel) dragging = null
                }
            }
            Slider(
                value = fraction,
                interactionSource = interactions,
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    val target = dragging
                    dragging = null
                    if (target != null && isSeekable) {
                        onSeekTo(positionForFraction(target, durationMs))
                    }
                },
                enabled = isSeekable,
                colors = SliderDefaults.colors(
                    thumbColor = colors.primary,
                    activeTrackColor = colors.primary,
                    inactiveTrackColor = colors.surfaceContainerHigh,
                    disabledThumbColor = colors.onSurfaceVariant,
                    disabledActiveTrackColor = colors.surfaceContainerHigh,
                    disabledInactiveTrackColor = colors.surfaceContainerHigh,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "Playback position" },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Read the elapsed value straight from the reported position instead
            // of reconstructing it from the seek-bar fraction: the fraction is a
            // Float rounded for the thumb, so recovering milliseconds from it
            // can land one millisecond on the wrong side of a second boundary,
            // and an unknown duration would zero the label even when the
            // position is known. Whole seconds keep the label's arguments
            // unchanged between position updates, so Compose skips it and no
            // string is formatted more often than the clock actually changes.
            val elapsedMs = scrubbedMs ?: current?.positionMs ?: 0L
            ElapsedTime(seconds = elapsedMs / 1_000L)

            val totalLabel = remember(durationMs) { formatDuration(durationMs) }

            Text(
                text = totalLabel,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/**
 * Elapsed playback time.
 *
 * Takes the already-truncated whole [seconds] rather than a fractional
 * position, so frames within the same second pass an equal argument and
 * Compose skips this composable (and its string formatting).
 */
@Composable
private fun ElapsedTime(
    seconds: Long,
    modifier: Modifier = Modifier,
) {
    Text(
        text = formatDuration(seconds * 1_000L),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun TransportControls(
    state: PlayerUiState,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeButton(
            icon = Icons.Rounded.Shuffle,
            label = "Shuffle",
            stateDescription = if (state.shuffleModeEnabled) "On" else "Off",
            isActive = state.shuffleModeEnabled,
            onClick = onToggleShuffle,
        )

        IconButton(onClick = onPrevious) {
            Icon(
                imageVector = Icons.Rounded.SkipPrevious,
                contentDescription = "Previous track",
                tint = colors.onSurface,
            )
        }

        FilledIconButton(
            onClick = onTogglePlayPause,
            modifier = Modifier.size(64.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
            ),
        ) {
            Icon(
                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (state.isPlaying) "Pause" else "Play",
                modifier = Modifier.size(32.dp),
            )
        }

        IconButton(
            onClick = onNext,
            enabled = state.hasNext,
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = "Next track",
                tint = if (state.hasNext) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.4f),
            )
        }

        ModeButton(
            icon = if (state.repeatMode == PlaybackRepeatMode.ONE) {
                Icons.Rounded.RepeatOne
            } else {
                Icons.Rounded.Repeat
            },
            label = "Repeat",
            stateDescription = when (state.repeatMode) {
                PlaybackRepeatMode.OFF -> "Off"
                PlaybackRepeatMode.ALL -> "All"
                PlaybackRepeatMode.ONE -> "One"
            },
            isActive = state.repeatMode != PlaybackRepeatMode.OFF,
            onClick = onCycleRepeatMode,
        )
    }
}

/** Toggle button whose active state is exposed to accessibility services. */
@Composable
private fun ModeButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    stateDescription: String,
    isActive: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme

    IconButton(
        onClick = onClick,
        modifier = modifier.semantics {
            contentDescription = label
            this.stateDescription = stateDescription
        },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isActive) colors.primary else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptyPlayerContent(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Nothing is playing",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = "Pick a track from the library to start listening.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}