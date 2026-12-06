package com.example.musicplayer.presentation.queue

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.musicplayer.player.PlaybackQueue
import com.example.musicplayer.player.PlaybackTrack
import com.example.musicplayer.presentation.components.ArtworkImage
import com.example.musicplayer.presentation.components.ArtworkTileStyle
import com.example.musicplayer.presentation.components.MessageStatus
import com.example.musicplayer.presentation.components.PlayingEqualizer
import com.example.musicplayer.presentation.components.extractAudioFormat
import com.example.musicplayer.presentation.components.formatDuration
import com.example.musicplayer.presentation.components.rememberArtworkTileStyle

/** Fixed row and spacing geometry so drag reordering can convert pixels to rows. */
private val QueueRowHeight = 68.dp
private val QueueRowSpacing = 6.dp
private val QueueArtworkCornerRadius = 6.dp

/** Constant shapes, shared by every row instead of allocated per recomposition. */
private val QueueRowShape = RoundedCornerShape(12.dp)
private val FormatBadgeShape = RoundedCornerShape(4.dp)

/**
 * Colours and text styles one queue row needs, resolved once per list instead of
 * once per row.
 *
 * The queue can be long and is dragged/scrolled frequently; hoisting the theme
 * reads, the three row background variants and the artwork placeholder keeps the
 * per-row composition down to its content.
 */
@Immutable
private class QueueRowStyle(
    val containerColor: Color,
    val currentContainerColor: Color,
    val draggingContainerColor: Color,
    val titleColor: Color,
    val currentTitleColor: Color,
    val subtitleColor: Color,
    val durationColor: Color,
    val accentColor: Color,
    val dragHandleColor: Color,
    val badgeBackground: Color,
    val titleStyle: TextStyle,
    val subtitleStyle: TextStyle,
    val badgeStyle: TextStyle,
    val durationStyle: TextStyle,
    val artworkTextStyle: TextStyle,
    val artworkBackground: Color,
    val artworkTileStyle: ArtworkTileStyle,
)

/** Resolves the theme-dependent values of a queue row once per composition. */
@Composable
private fun rememberQueueRowStyle(): QueueRowStyle {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val artworkTileStyle = rememberArtworkTileStyle(QueueArtworkCornerRadius)
    return remember(colors, typography, artworkTileStyle) {
        QueueRowStyle(
            containerColor = colors.surfaceContainer,
            currentContainerColor = colors.primary.copy(alpha = 0.12f),
            draggingContainerColor = colors.surfaceContainerHigh,
            titleColor = colors.onSurface,
            currentTitleColor = colors.primary,
            subtitleColor = colors.onSurfaceVariant,
            durationColor = colors.onSurfaceVariant,
            accentColor = colors.primary,
            dragHandleColor = colors.onSurfaceVariant.copy(alpha = 0.7f),
            badgeBackground = colors.primary.copy(alpha = 0.12f),
            titleStyle = typography.bodyLarge,
            subtitleStyle = typography.bodySmall,
            badgeStyle = typography.labelSmall,
            durationStyle = typography.labelMedium,
            artworkTextStyle = typography.titleMedium,
            artworkBackground = colors.surfaceContainerHigh,
            artworkTileStyle = artworkTileStyle,
        )
    }
}

/**
 * Queue screen: the player's playlist in order, with the current item
 * highlighted.
 *
 * Tapping a row jumps playback to that item. Long-press a row to drag it to a new
 * position; the reorder is written back to Media3 on drop, and each row can be
 * removed. The list scrolls to the current item when the screen opens.
 */
@Composable
fun QueueScreen(
    onBackClicked: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: QueueViewModel = hiltViewModel(),
) {
    val queue by viewModel.queue.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val shuffleModeEnabled by viewModel.shuffleModeEnabled.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var initialScrollDone by remember { mutableStateOf(false) }

    // Stable action wrappers: method references allocate on every composition,
    // which would invalidate the list and every visible row on any change.
    val onSelect = remember(viewModel) { viewModel::onSelect }
    val onMove = remember(viewModel) { viewModel::onMove }
    val onRemove = remember(viewModel) { viewModel::onRemove }

    // Bring the playing item into view once, when the queue first arrives.
    LaunchedEffect(queue.currentIndex, queue.size) {
        if (!initialScrollDone && queue.currentIndex >= 0 && queue.items.isNotEmpty()) {
            listState.scrollToItem(queue.currentIndex)
            initialScrollDone = true
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))

        QueueTopBar(
            itemCount = queue.size,
            onBackClicked = onBackClicked,
        )

        Spacer(modifier = Modifier.height(12.dp))

        if (queue.isEmpty) {
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                MessageStatus(
                    title = "Queue is Empty",
                    message = "Add tracks with \"Play next\" or \"Add to queue\".",
                    actionLabel = "Back to Library",
                    onAction = onBackClicked,
                )
            }
        } else {
            Text(
                text = if (shuffleModeEnabled) {
                    "Shuffle is on; turn it off to reorder"
                } else {
                    "Long-press a track to reorder"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(10.dp))

            QueueList(
                queue = queue,
                listState = listState,
                isPlaying = isPlaying,
                canReorder = !shuffleModeEnabled,
                onSelect = onSelect,
                onMove = onMove,
                onRemove = onRemove,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun QueueTopBar(
    itemCount: Int,
    onBackClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBackClicked) {
            Icon(
                imageVector = Icons.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = colors.onSurface,
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Queue",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.onSurface,
            )

            Text(
                text = when (itemCount) {
                    0 -> "Nothing queued"
                    1 -> "1 track"
                    else -> "$itemCount tracks"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun QueueList(
    queue: PlaybackQueue,
    listState: androidx.compose.foundation.lazy.LazyListState,
    isPlaying: Boolean,
    canReorder: Boolean,
    onSelect: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemove: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = queue.items
    var draggingIndex by remember { mutableStateOf(-1) }
    var dragOffsetY by remember { mutableStateOf(0f) }
    val rowPitchPx = with(LocalDensity.current) { (QueueRowHeight + QueueRowSpacing).toPx() }
    // Resolved once for the whole list: every row would otherwise read the
    // colour scheme and typography from composition locals on its own.
    val rowStyle = rememberQueueRowStyle()

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(QueueRowSpacing),
    ) {
        // No key: the same track may legitimately appear twice in the queue.
        // The content type still lets Compose reuse row compositions by slot.
        itemsIndexed(
            items = items,
            contentType = { _, _ -> "queueItem" },
        ) { index, item ->
            val isDragging = index == draggingIndex
            val isCurrent = index == queue.currentIndex
            val handleSelect = remember(index, onSelect) { { onSelect(index) } }
            val handleRemove = remember(index, onRemove) { { onRemove(index) } }
            QueueRow(
                item = item,
                style = rowStyle,
                isCurrent = isCurrent,
                // Only the current row draws a state icon, so a play/pause
                // change must not look like a parameter change on every visible
                // row and re-compose the whole list.
                isPlaying = isCurrent && isPlaying,
                isDragging = isDragging,
                onSelect = handleSelect,
                onRemove = handleRemove,
                modifier = Modifier
                    .zIndex(if (isDragging) 1f else 0f)
                    .graphicsLayer {
                        translationY = if (isDragging) dragOffsetY else 0f
                    }
                    .pointerInput(items.size, index, canReorder) {
                        if (!canReorder) return@pointerInput
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                draggingIndex = index
                                dragOffsetY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragOffsetY += dragAmount.y
                            },
                            onDragEnd = {
                                val from = draggingIndex
                                val offset = dragOffsetY
                                draggingIndex = -1
                                dragOffsetY = 0f
                                if (from in items.indices) {
                                    val to = queueDropTargetIndex(from, offset, rowPitchPx, items.size)
                                    if (to != from) onMove(from, to)
                                }
                            },
                            onDragCancel = {
                                draggingIndex = -1
                                dragOffsetY = 0f
                            },
                        )
                    },
            )
        }
    }
}

@Composable
private fun QueueRow(
    item: PlaybackTrack,
    style: QueueRowStyle,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isDragging: Boolean,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(QueueRowHeight)
            .clip(QueueRowShape)
            .background(
                when {
                    isCurrent -> style.currentContainerColor
                    isDragging -> style.draggingContainerColor
                    else -> style.containerColor
                },
            )
            .clickable(onClickLabel = "Play this track", onClick = onSelect)
            .padding(start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.DragHandle,
            contentDescription = "Reorder handle",
            tint = style.dragHandleColor,
            modifier = Modifier.size(20.dp),
        )

        Spacer(modifier = Modifier.width(6.dp))

        val format = remember(item.uri, item.title) {
            extractAudioFormat(item.uri, item.title)
        }

        val durationLabel = remember(item.durationMs) {
            formatDuration(item.durationMs)
        }

        ArtworkImage(
            artworkUri = item.artworkUri,
            title = item.title,
            modifier = Modifier.size(40.dp),
            cornerRadius = QueueArtworkCornerRadius,
            textStyle = style.artworkTextStyle,
            backgroundColor = style.artworkBackground,
            tileStyle = style.artworkTileStyle,
        )

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = item.title,
                    style = style.titleStyle,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isCurrent) style.currentTitleColor else style.titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )

                Spacer(modifier = Modifier.width(6.dp))

                Surface(
                    color = style.badgeBackground,
                    shape = FormatBadgeShape,
                ) {
                    Text(
                        text = format,
                        style = style.badgeStyle,
                        fontWeight = FontWeight.Bold,
                        color = style.accentColor,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }

            if (!item.artist.isNullOrBlank()) {
                Text(
                    text = item.artist,
                    style = style.subtitleStyle,
                    color = style.subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (isCurrent) {
            if (isPlaying) {
                PlayingEqualizer(
                    color = style.accentColor,
                    modifier = Modifier.size(16.dp),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = "Paused",
                    tint = style.accentColor,
                    modifier = Modifier.size(16.dp),
                )
            }

            Spacer(modifier = Modifier.width(10.dp))
        }

        Text(
            text = durationLabel,
            style = style.durationStyle,
            color = style.durationColor,
        )

        IconButton(onClick = onRemove) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Remove from queue",
                tint = style.subtitleColor,
            )
        }
    }
}