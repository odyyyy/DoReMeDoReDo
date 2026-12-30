package com.example.musicplayer.presentation.queue

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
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
import kotlinx.coroutines.delay

/** Fixed row and spacing geometry so drag reordering can convert pixels to rows. */
private val QueueRowHeight = 68.dp
private val QueueRowSpacing = 6.dp
private val QueueArtworkCornerRadius = 6.dp

/** How long a row takes to slide into the gap the dragged row opens up. */
private const val QUEUE_ROW_SHIFT_MS = 140

/**
 * Grace period a finished drag keeps its arrangement while the player applies
 * the move. It is only a safety net for a rejected move: the arrangement is
 * normally replaced by the player's own order as soon as the playlist changes.
 */
private const val QUEUE_DRAG_SETTLE_MS = 600L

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
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val (queue, isPlaying, shuffleModeEnabled) = state
    val listState = rememberQueueListState(queue)

    // Stable action wrappers: method references allocate on every composition,
    // which would invalidate the list and every visible row on any change.
    val onSelect = remember(viewModel) { viewModel::onSelect }
    val onMove = remember(viewModel) { viewModel::onMove }
    val onRemove = remember(viewModel) { viewModel::onRemove }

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
                canReorder = !shuffleModeEnabled && queue.size > 1,
                onSelect = onSelect,
                onMove = onMove,
                onRemove = onRemove,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/**
 * Starts at the current item before the first lazy layout. If the controller
 * connects after navigation, position the list when its first queue arrives.
 */
@Composable
internal fun rememberQueueListState(queue: PlaybackQueue): androidx.compose.foundation.lazy.LazyListState {
    val currentIndex = queue.currentIndex.takeIf { it in queue.items.indices }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentIndex ?: 0)
    var positioned by remember(listState) {
        mutableStateOf(
            currentIndex != null && listState.firstVisibleItemIndex == currentIndex &&
                listState.firstVisibleItemScrollOffset == 0,
        )
    }

    if (!positioned && currentIndex != null) {
        LaunchedEffect(listState, currentIndex) {
            listState.scrollToItem(currentIndex)
            positioned = true
        }
    }
    return listState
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
internal fun QueueList(
    queue: PlaybackQueue,
    listState: androidx.compose.foundation.lazy.LazyListState,
    isPlaying: Boolean,
    canReorder: Boolean,
    onSelect: (Int) -> Unit,
    onMove: (Int, Int, List<PlaybackTrack>) -> Unit,
    onRemove: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val items = queue.items

    // Drag arrangement. The indices are remembered together with the item list
    // they were computed from, so the moment the player publishes a new order
    // the arrangement is stale and the real queue is drawn again — that is what
    // makes the drop free of a flick back to the old order.
    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragTo by remember { mutableIntStateOf(-1) }
    var dragItems by remember { mutableStateOf<List<PlaybackTrack>?>(null, androidx.compose.runtime.referentialEqualityPolicy()) }
    var settling by remember { mutableStateOf(false) }

    // Written by the gesture and read only inside `graphicsLayer` lambdas, so a
    // drag event moves one row's layer instead of recomposing the list.
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    // The gesture block outlives recompositions that keep the same keys, so the
    // playlist has to be read through an updated reference.
    val currentItems by rememberUpdatedState(items)

    val rowPitchPx = with(LocalDensity.current) { (QueueRowHeight + QueueRowSpacing).toPx() }
    // Resolved once for the whole list: every row would otherwise read the
    // colour scheme and typography from composition locals on its own.
    val rowStyle = rememberQueueRowStyle()

    fun resetDrag() {
        dragFrom = -1
        dragTo = -1
        dragItems = null
        dragOffsetY = 0f
        settling = false
    }

    /** True while the drag arrangement still describes the player's playlist. */
    val dragActive = dragFrom >= 0 && dragItems === items

    // Only reachable when the player refuses the move; a completed move changes
    // the item list and clears the arrangement on its own.
    if (settling) {
        LaunchedEffect(Unit) {
            delay(QUEUE_DRAG_SETTLE_MS)
            resetDrag()
        }
    }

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
            val isDragged = dragActive && index == dragFrom
            val isCurrent = index == queue.currentIndex
            val handleSelect = remember(index, onSelect) { { onSelect(index) } }
            val handleRemove = remember(index, onRemove) { { onRemove(index) } }

            // Idle rows have no animation coroutine or extra translation layer.
            val dragModifier = when {
                !dragActive -> Modifier
                isDragged -> Modifier.zIndex(1f).graphicsLayer { translationY = dragOffsetY }
                else -> {
                    val shiftTarget = when {
                        index > dragFrom && index <= dragTo -> -rowPitchPx
                        index >= dragTo && index < dragFrom -> rowPitchPx
                        else -> 0f
                    }
                    val shift by animateFloatAsState(
                        targetValue = shiftTarget,
                        animationSpec = tween(QUEUE_ROW_SHIFT_MS),
                        label = "queueRowShift",
                    )
                    Modifier.graphicsLayer { translationY = shift }
                }
            }

            QueueRow(
                item = item,
                style = rowStyle,
                isCurrent = isCurrent,
                // Only the current row draws a state icon, so a play/pause
                // change must not look like a parameter change on every visible
                // row and re-compose the whole list.
                isPlaying = isCurrent && isPlaying,
                isDragging = isDragged,
                canReorder = canReorder,
                onSelect = handleSelect,
                onRemove = handleRemove,
                modifier = Modifier
                    .semantics {
                        if (canReorder) {
                            fun move(to: Int): Boolean {
                                if (items !== currentItems) return false
                                onMove(index, to, items)
                                return true
                            }
                            customActions = buildList {
                                if (index > 0) add(CustomAccessibilityAction("Move up") { move(index - 1) })
                                if (index < items.lastIndex) {
                                    add(CustomAccessibilityAction("Move down") { move(index + 1) })
                                }
                            }
                        }
                    }
                    .pointerInput(items.size, index, canReorder, rowPitchPx) {
                        if (!canReorder) return@pointerInput
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                dragFrom = index
                                dragTo = index
                                dragItems = currentItems
                                dragOffsetY = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragOffsetY += dragAmount.y
                                val target = queueDropTargetIndex(
                                    fromIndex = index,
                                    offsetY = dragOffsetY,
                                    rowPitchPx = rowPitchPx,
                                    itemCount = currentItems.size,
                                )
                                // The only state write that recomposes: the
                                // target changes a handful of times per drag,
                                // not once per touch event.
                                if (target != dragTo) dragTo = target
                            },
                            onDragEnd = {
                                val from = dragFrom
                                val to = dragTo
                                val count = currentItems.size
                                if (dragItems === currentItems && from in 0 until count &&
                                    to in 0 until count && to != from
                                ) {
                                    // Park the dragged row exactly on the slot it
                                    // was dropped over and keep the whole
                                    // arrangement until the player reports the
                                    // move, so nothing snaps back in between.
                                    dragOffsetY = (to - from) * rowPitchPx
                                    settling = true
                                    onMove(from, to, currentItems)
                                } else {
                                    resetDrag()
                                }
                            },
                            onDragCancel = { resetDrag() },
                        )
                    }
                    .then(dragModifier),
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
    canReorder: Boolean,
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
        if (canReorder) {
            Icon(
                imageVector = Icons.Rounded.DragHandle,
                contentDescription = null,
                tint = style.dragHandleColor,
                modifier = Modifier.size(20.dp),
            )

            Spacer(modifier = Modifier.width(6.dp))
        }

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

                Text(
                    text = format,
                    style = style.badgeStyle,
                    fontWeight = FontWeight.Bold,
                    color = style.accentColor,
                    modifier = Modifier
                        .background(style.badgeBackground, FormatBadgeShape)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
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