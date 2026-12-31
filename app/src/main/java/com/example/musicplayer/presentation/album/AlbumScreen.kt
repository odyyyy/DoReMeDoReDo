package com.example.musicplayer.presentation.album

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.compose.ui.text.font.FontWeight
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
import com.example.musicplayer.presentation.components.PlayingEqualizer
import com.example.musicplayer.presentation.components.TrackOverflowMenu
import com.example.musicplayer.presentation.components.TrackRow
import com.example.musicplayer.presentation.components.TrackRowStyle
import com.example.musicplayer.presentation.components.TruncatableTitle
import com.example.musicplayer.presentation.components.formatDuration
import com.example.musicplayer.presentation.components.TrackRowUi
import com.example.musicplayer.presentation.components.artworkGradient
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
    onShowTitle: (String) -> Unit = {},
    compact: Boolean = false,
    onCompactChange: (Boolean) -> Unit = {},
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
    val album = (uiState as? AlbumUiState.Ready)?.album

    Column(
        modifier = modifier
            .fillMaxSize()
            .artworkGradient(
                uri = album?.artworkUri ?: album?.fullArtworkUri,
                compact = false,
            )
            .padding(horizontal = 16.dp),
    ) {
        val listState = rememberLazyListState()
        val headerOffscreen by remember(listState) {
            derivedStateOf { listState.firstVisibleItemIndex > 0 }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBackClicked,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.22f), CircleShape),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (headerOffscreen && album != null) {
                TruncatableTitle(
                    text = album.title,
                    onShowTitle = onShowTitle,
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            if (album != null) {
                IconButton(
                    onClick = {
                        listState.requestScrollToItem(0)
                        onCompactChange(!compact)
                    },
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.22f), CircleShape),
                ) {
                    Icon(
                        imageVector = if (compact) Icons.Rounded.CropSquare else Icons.AutoMirrored.Rounded.ViewList,
                        contentDescription = if (compact) "Show large cover" else "Show compact album",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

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

                is AlbumUiState.Ready -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    item(key = "albumHeader", contentType = "albumHeader") {
                        AlbumHeader(
                            album = state.album,
                            compact = compact,
                            onShowTitle = onShowTitle,
                            totalDurationMs = state.totalDurationMs,
                            onPlayClicked = { viewModel.playAlbum(state.tracks) },
                            modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                        )
                    }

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
                        if (compact) {
                            TrackRow(
                                onShowTitle = onShowTitle,
                                row = row,
                                style = rowStyle,
                                isCurrent = rowHighlight != null,
                                isPlaying = rowHighlight?.isPlaying == true,
                                onClick = { onTrackSelected(state.tracks, index) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                            )
                        } else {
                            AlbumTrackRow(
                                position = index + 1,
                                onShowTitle = onShowTitle,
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
private fun AlbumHeader(
    compact: Boolean,
    onShowTitle: (String) -> Unit,
    album: Album,
    totalDurationMs: Long,
    onPlayClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val thumbnail = album.artworkUri?.takeIf { it.isNotBlank() }
    val fullArtwork = album.fullArtworkUri?.takeIf { it.isNotBlank() }
    val hasArtwork = thumbnail != null || fullArtwork != null
    var showArtwork by rememberSaveable(album.id) { mutableStateOf(false) }
    if (showArtwork && hasArtwork) {
        AlbumArtworkDialog(album = album, onDismiss = { showArtwork = false })
    }

    val trackLabel = if (album.trackCount == 1) "track" else "tracks"
    if (compact) {
        Row(
            modifier = modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val cover = Modifier.size(104.dp).clip(RoundedCornerShape(12.dp))
            ArtworkImage(
                artworkUri = thumbnail ?: fullArtwork,
                title = album.title,
                modifier = if (hasArtwork) {
                    cover.clickable(role = Role.Button, onClickLabel = "View album cover") {
                        showArtwork = true
                    }
                } else cover,
                cornerRadius = 12.dp,
                textStyle = MaterialTheme.typography.headlineMedium,
            )
            Column(modifier = Modifier.weight(1f)) {
                TruncatableTitle(
                    text = album.title,
                    onShowTitle = onShowTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    maxLines = 2,
                )
                Text(
                    text = album.artist,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${album.trackCount} $trackLabel · ${formatDuration(totalDurationMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.primary,
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = onPlayClicked) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Play Album")
                }
            }
        }
        return
    }

    val coverShape = RoundedCornerShape(16.dp)
    val artworkModifier = Modifier
        .padding(horizontal = 4.dp)
        .fillMaxWidth()
        .aspectRatio(1f)
    val coverModifier = if (hasArtwork) {
        artworkModifier
            .clip(coverShape)
            .clickable(role = Role.Button, onClickLabel = "View album cover") { showArtwork = true }
    } else {
        artworkModifier
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = coverModifier) {
            // Keep the preview on failure and release it once the larger cover is ready.
            key(fullArtwork, thumbnail, LocalArtworkRevision.current) {
                var fullReady by remember { mutableStateOf(false) }
                if (!fullReady) {
                    ArtworkImage(
                        artworkUri = thumbnail ?: fullArtwork,
                        title = album.title,
                        modifier = Modifier.matchParentSize(),
                        cornerRadius = 16.dp,
                        textStyle = MaterialTheme.typography.displaySmall,
                    )
                }
                if (fullArtwork != null && thumbnail != null && fullArtwork != thumbnail) {
                    AsyncImage(
                        model = fullArtwork,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize(),
                        onSuccess = { fullReady = true },
                        onError = { fullReady = false },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                TruncatableTitle(
                    text = album.title,
                    onShowTitle = onShowTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface,
                    maxLines = 2,
                )
                Text(
                    text = album.artist,
                    modifier = Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledIconButton(
                onClick = onPlayClicked,
                modifier = Modifier.size(60.dp),
                shape = CircleShape,
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Play",
                    modifier = Modifier.size(36.dp),
                )
            }
        }

        val minutes = totalDurationMs / 60_000
        val duration = when {
            minutes >= 60 -> "${minutes / 60} hr ${minutes % 60} min"
            minutes > 0 -> "$minutes min"
            else -> "${totalDurationMs / 1_000} sec"
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "${album.trackCount} $trackLabel",
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurface,
            )
            Text(
                text = duration,
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurfaceVariant,
            )
        }
        HorizontalDivider(
            modifier = Modifier.padding(top = 10.dp),
            color = colors.onSurface.copy(alpha = 0.12f),
        )
    }
}

@Composable
private fun AlbumTrackRow(
    onShowTitle: (String) -> Unit,
    position: Int,
    row: TrackRowUi,
    style: TrackRowStyle,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (isCurrent) style.badgeBackground else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(40.dp), contentAlignment = Alignment.Center) {
            when {
                isPlaying -> PlayingEqualizer(style.accentColor, Modifier.size(18.dp))
                isCurrent -> Icon(
                    imageVector = Icons.Rounded.Pause,
                    contentDescription = "Paused",
                    tint = style.accentColor,
                    modifier = Modifier.size(20.dp),
                )
                else -> Text(
                    text = position.toString(),
                    style = style.durationStyle,
                    color = style.subtitleColor,
                )
            }
        }
        Column(modifier = Modifier.weight(1f).padding(start = 4.dp, end = 12.dp)) {
            TruncatableTitle(
                text = row.title,
                onShowTitle = onShowTitle,
                style = style.titleStyle,
                fontWeight = FontWeight.SemiBold,
                color = if (isCurrent) style.currentTitleColor else style.titleColor,
                maxLines = 1,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.artist,
                    style = style.subtitleStyle,
                    color = style.subtitleColor,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (row.format.isNotBlank()) {
                    Text(
                        text = "  ·  ${row.format}",
                        style = style.badgeStyle,
                        color = style.subtitleColor,
                    )
                }
            }
        }
        Text(
            text = row.durationLabel,
            style = style.durationStyle,
            color = style.durationColor,
            modifier = Modifier.padding(end = 4.dp),
        )
        TrackOverflowMenu(
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            iconTint = style.subtitleColor,
        )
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