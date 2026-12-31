package com.example.musicplayer.presentation.library

import com.example.musicplayer.navigation.TopLevelDestination
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.musicplayer.domain.model.TrackSort

/** Constant shapes, allocated once instead of per composition of the toolbar. */
private val SearchFieldShape = RoundedCornerShape(20.dp)
private val QueueBadgeShape = RoundedCornerShape(50)

/** Compact footprint of each action in the Tracks quick-action row. */
private val QuickActionSize = 40.dp

/**
 * The explicit sort orders shown as icons next to the play/shuffle actions.
 * Shuffle has its own dedicated button, so it is not repeated here.
 */
private val ExplicitSortOptions = listOf(
    TrackSort.TITLE,
    TrackSort.ARTIST,
    TrackSort.ALBUM,
    TrackSort.DURATION,
    TrackSort.DATE_ADDED,
)

/**
 * Header shared by the Tracks and Albums tabs: the tab title, a result count,
 * and the queue shortcut with its current size.
 */
@Composable
fun LibraryTopBar(
    destination: TopLevelDestination,
    countLabel: String?,
    queueSize: () -> Int,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FlowRow(
            modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { heading() },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MainScreenTitle(
                destination = destination,
                modifier = Modifier.align(Alignment.CenterVertically),
            )
            if (countLabel != null) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = colors.primary.copy(alpha = 0.13f),
                    contentColor = colors.primary,
                    modifier = Modifier.align(Alignment.CenterVertically),
                ) {
                    Text(
                        text = countLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        // The queue count is read inside this leaf (through the provider) so a
        // queue change re-composes the shortcut only, not the tab that hosts it.
        QueueShortcut(
            queueSize = queueSize,
            onOpenQueue = onOpenQueue,
        )
    }
}

@Composable
internal fun MainScreenTitle(destination: TopLevelDestination, modifier: Modifier = Modifier) {
    Row(
        // Match the queue button on Tracks and Albums, including on Settings.
        modifier = modifier.heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = destination.icon,
            contentDescription = null,
            modifier = Modifier.size(32.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = destination.label,
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Queue shortcut with its count badge.
 *
 * The badge is a sibling of the IconButton instead of its content: the button
 * clips its children to a circle, which cut off three-digit queue counts.
 * Drawing the pill outside the button keeps any number (e.g. "305") fully
 * visible. The count is read here, not in the caller, so the surrounding screen
 * is not invalidated when the queue changes length.
 */
@Composable
private fun QueueShortcut(
    queueSize: () -> Int,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val count = queueSize()

    Box(modifier = modifier) {
        IconButton(onClick = onOpenQueue) {
            Icon(
                imageVector = Icons.Rounded.QueueMusic,
                contentDescription = if (count > 0) {
                    "Queue, $count tracks"
                } else {
                    "Queue"
                },
                tint = colors.onSurface,
            )
        }

        if (count > 0) {
            Surface(
                color = colors.primary,
                contentColor = colors.onPrimary,
                shape = QueueBadgeShape,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 6.dp, y = (-2).dp),
            ) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
    }
}

/**
 * Quick actions and sort options for the Tracks tab, placed below the search
 * field and spread evenly across the width of the screen.
 *
 * The five sort icons behave like the previous sort menu entries: tapping one
 * applies that order, and the active option is drawn in the accent colour. A
 * long press shows a tooltip with the option's name. Shuffle reshuffles the
 * displayed track order (selecting the Shuffle sort), and Play starts a fresh
 * randomised queue from the displayed tracks, beginning at a random track.
 */
@Composable
fun TracksQuickActions(
    sort: TrackSort,
    enabled: Boolean,
    onSortChange: (TrackSort) -> Unit,
    onShuffle: () -> Unit,
    onPlayRandom: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shuffleEnabled = sort == TrackSort.SHUFFLE

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ExplicitSortOptions.forEach { option ->
            val onSelect = remember(option, onSortChange) { { onSortChange(option) } }
            SortOptionButton(
                option = option,
                selected = sort == option,
                enabled = enabled,
                onClick = onSelect,
            )
        }

        FilledTonalIconButton(
            onClick = onShuffle,
            enabled = enabled,
            modifier = Modifier.size(QuickActionSize),
        ) {
            Icon(
                imageVector = Icons.Rounded.Shuffle,
                contentDescription = "Shuffle tracks",
                tint = if (shuffleEnabled) colors.primary else colors.onSurfaceVariant,
            )
        }

        FilledIconButton(
            onClick = onPlayRandom,
            enabled = enabled,
            modifier = Modifier.size(QuickActionSize),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
            ),
        ) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Play random track",
            )
        }
    }
}

/** One sort-order icon with a long-press tooltip naming the order. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortOptionButton(
    option: TrackSort,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val tint = if (selected) colors.primary else colors.onSurfaceVariant

    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            TooltipAnchorPosition.Above,
        ),
        tooltip = { PlainTooltip { Text(option.label) } },
        state = rememberTooltipState(),
        modifier = modifier,
    ) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier
                .size(QuickActionSize)
                .semantics {
                    contentDescription = "Sort by ${option.label}"
                    stateDescription = if (selected) "Selected" else "Not selected"
                },
        ) {
            Icon(
                imageVector = option.icon(),
                contentDescription = null,
                tint = if (enabled) tint else tint.copy(alpha = 0.38f),
            )
        }
    }
}

/**
 * Full-width search field, horizontally centred by its symmetric parent
 * padding. There is no trailing action beside it any more: sort options live in
 * [TracksQuickActions] on the row below.
 *
 * @param query Deferred search text. It is read here instead of by the caller so
 *   typing re-composes this bar only, not the list container (and its rows) that
 *   sits below it.
 */
@Composable
fun SearchAndSortBar(
    query: () -> String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val currentQuery = query()
    val focusManager = LocalFocusManager.current

    OutlinedTextField(
        value = currentQuery,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        shape = SearchFieldShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = colors.surfaceContainer,
            focusedContainerColor = colors.surfaceContainerHigh,
            unfocusedBorderColor = colors.surfaceContainer,
            focusedBorderColor = colors.primary.copy(alpha = 0.65f),
            focusedLeadingIconColor = colors.primary,
        ),
        textStyle = MaterialTheme.typography.bodyMedium,
        placeholder = {
            Text(
                text = "Search by title, artist or album",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Search,
                contentDescription = null,
            )
        },
        trailingIcon = {
            if (currentQuery.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear search",
                        tint = colors.onSurfaceVariant,
                    )
                }
            }
        },
    )
}

/** Icon shown next to each sort option. */
internal fun TrackSort.icon(): ImageVector = when (this) {
    TrackSort.TITLE -> Icons.Rounded.SortByAlpha
    TrackSort.ARTIST -> Icons.Rounded.Person
    TrackSort.ALBUM -> Icons.Rounded.Album
    TrackSort.DURATION -> Icons.Rounded.Timer
    TrackSort.DATE_ADDED -> Icons.Rounded.CalendarToday
    TrackSort.SHUFFLE -> Icons.Rounded.Shuffle
}