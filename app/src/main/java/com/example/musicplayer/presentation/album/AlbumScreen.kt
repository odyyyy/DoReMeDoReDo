package com.example.musicplayer.presentation.album

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicplayer.domain.model.Album
import com.example.musicplayer.presentation.components.ArtworkImage
import com.example.musicplayer.presentation.components.LocalArtworkRevision
import com.example.musicplayer.presentation.components.MessageStatus
import com.example.musicplayer.presentation.components.PlaybackErrorBanner
import com.example.musicplayer.presentation.components.TrackRow
import com.example.musicplayer.presentation.components.formatDuration
import com.example.musicplayer.presentation.components.rememberTrackRowStyle
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.StateFlow

/**
 * Album Details screen displaying an album's artwork, metadata, play action, and
 * its track list.
 *
 * Selecting another track starts an album queue. The current row toggles playback.
 */
@Composable
internal fun AlbumScreen(
    albumIndex: StateFlow<AlbumIndex?>,
    onBackClicked: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: AlbumViewModel = hiltViewModel(),
) {
    val index by albumIndex.collectAsStateWithLifecycle()
    val uiState = index?.get(viewModel.albumId) ?: AlbumUiState.Loading
    // Kept as a `State` object: it is read per row (through a derived value), so
    // a track change does not invalidate the album header or the whole screen.
    val playbackHighlight = viewModel.playbackHighlight.collectAsStateWithLifecycle()
    val playbackError by viewModel.playbackError.collectAsStateWithLifecycle()

    // Stable wrappers: method references allocate on every composition, which
    // would invalidate the action passed to each visible row.
    val onTrackSelected = remember(viewModel) { viewModel::onTrackSelected }
    val onPlayNext = remember(viewModel) { viewModel::onPlayNext }
    val onAddToQueue = remember(viewModel) { viewModel::onAddToQueue }
    val onDismissPlaybackError = remember(viewModel) { viewModel::dismissPlaybackError }
    // Resolved once for the album's list instead of once per row.
    val rowStyle = rememberTrackRowStyle()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        TopBar(onBackClicked = onBackClicked)

        Spacer(modifier = Modifier.height(8.dp))

        if (playbackError != null) {
            PlaybackErrorBanner(
                message = playbackError.orEmpty(),
                onDismiss = onDismissPlaybackError,
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        // Rendered directly instead of through Crossfade: the state is already
        // warm when returning from Now Playing, and an extra animated wrapper
        // started a transition (and a second content frame) during the Back
        // navigation animation.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            when (val state = uiState) {
                is AlbumUiState.Loading -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 2.dp,
                    )
                }

                is AlbumUiState.NotFound -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    MessageStatus(
                        title = "Album Not Found",
                        message = "This album is no longer in the library.",
                        actionLabel = "Back to Library",
                        onAction = onBackClicked,
                        isError = true,
                    )
                }

                is AlbumUiState.Ready -> Column(modifier = Modifier.fillMaxSize()) {
                    AlbumHeader(
                        album = state.album,
                        totalDurationMs = state.totalDurationMs,
                        onPlayClicked = { viewModel.playAlbum(state.tracks) },
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        // Key lookups include offscreen neighbours. Format only composed rows.
                        items(
                            count = state.tracks.size,
                            key = { index -> state.tracks[index].uri },
                            contentType = { "albumTrack" },
                        ) { index ->
                            val row = state.rows[index]
                            // Per-row filter: a track change invalidates only the
                            // row that stopped being current and the one that
                            // became current, not every visible row.
                            val rowHighlight by remember(row.uri) {
                                derivedStateOf {
                                    playbackHighlight.value?.takeIf { it.trackUri == row.uri }
                                }
                            }
                            val track = state.tracks[index]
                            TrackRow(
                                row = row,
                                style = rowStyle,
                                isCurrent = rowHighlight != null,
                                isPlaying = rowHighlight?.isPlaying == true,
                                onClick = { onTrackSelected(state.tracks, index) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopBar(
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
            text = "Album",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun AlbumHeader(
    album: Album,
    totalDurationMs: Long,
    onPlayClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val hasArtwork = album.artworkUri != null || album.fullArtworkUri != null
    var showArtwork by rememberSaveable(album.id) { mutableStateOf(false) }
    val artworkModifier = Modifier.size(104.dp)
    val coverModifier = if (hasArtwork) {
        artworkModifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = "View album cover") { showArtwork = true }
    } else {
        artworkModifier
    }

    if (showArtwork && hasArtwork) {
        AlbumArtworkDialog(album = album, onDismiss = { showArtwork = false })
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkImage(
            artworkUri = album.artworkUri ?: album.fullArtworkUri,
            title = album.title,
            modifier = coverModifier,
            cornerRadius = 12.dp,
            textStyle = MaterialTheme.typography.headlineMedium,
        )

        Spacer(modifier = Modifier.width(16.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = album.title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = album.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "${album.trackCount} tracks · ${formatDuration(totalDurationMs)}",
                style = MaterialTheme.typography.labelMedium,
                color = colors.primary.copy(alpha = 0.85f),
            )

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                onClick = onPlayClicked,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )

                Spacer(modifier = Modifier.width(6.dp))

                Text("Play Album")
            }
        }
    }
}

@Composable
private fun AlbumArtworkDialog(album: Album, onDismiss: () -> Unit) {
    val fullArtwork = album.fullArtworkUri
    val thumbnail = album.artworkUri
    val artworkRevision = LocalArtworkRevision.current
    var artworkUri by remember(fullArtwork, thumbnail, artworkRevision) {
        mutableStateOf(fullArtwork ?: thumbnail)
    }

    val dismiss by rememberUpdatedState(onDismiss)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    var dragDistance = 0f
                    val dismissDistance = 72.dp.toPx()
                    detectVerticalDragGestures(
                        onDragStart = { dragDistance = 0f },
                        onVerticalDrag = { _, amount -> dragDistance += amount },
                        onDragEnd = { if (dragDistance <= -dismissDistance) dismiss() },
                    )
                }
                .pointerInput(Unit) { detectTapGestures { dismiss() } },
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 56.dp),
                contentAlignment = Alignment.Center,
            ) {
                val currentArtwork = artworkUri
                if (currentArtwork == null) {
                    Text("Album cover unavailable", color = Color.White)
                } else {
                    var aspectRatio by remember(currentArtwork, artworkRevision) {
                        mutableStateOf<Float?>(null)
                    }
                    AsyncImage(
                        model = currentArtwork,
                        contentDescription = "Cover for ${album.title}",
                        contentScale = ContentScale.Fit,
                        onSuccess = { state ->
                            val image = state.result.image
                            if (image.width > 0 && image.height > 0) {
                                aspectRatio = image.width.toFloat() / image.height
                            }
                        },
                        onError = {
                            if (artworkUri == currentArtwork) {
                                artworkUri = thumbnail?.takeUnless { it == currentArtwork }
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Fit can leave empty space inside the image layout. Consume
                    // taps only within the rectangle occupied by the artwork.
                    aspectRatio?.let { ratio ->
                        val width = minOf(maxWidth, maxHeight * ratio)
                        Box(
                            modifier = Modifier
                                .size(width, width / ratio)
                                .pointerInput(Unit) { detectTapGestures {} },
                        )
                    }
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 16.dp, top = 8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close album cover",
                    tint = Color.White,
                )
            }
        }
    }
}