package com.example.musicplayer.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.domain.model.Track

/**
 * The library caches each requested row for the lifetime of its snapshot.
 * Sorting, filtering and opening an album reuse those labels.
 *
 * A flat model of `String` values is stable, so a row whose model instance is
 * unchanged can be skipped entirely. The placeholder initial is precomputed for
 * the same reason: a missing cover must not parse the title per row.
 */
data class TrackRowUi(
    val uri: String,
    val title: String,
    val artist: String,
    val format: String,
    val durationLabel: String,
    val artworkUri: String?,
    val artworkInitial: String,
)

/**
 * Builds the display model of a track.
 *
 * Pure and allocation-only: safe to call on a background dispatcher.
 */
fun Track.toTrackRowUi(): TrackRowUi = TrackRowUi(
    uri = uri,
    title = title,
    artist = artist,
    format = extractAudioFormat(uri, title),
    durationLabel = formatDuration(durationMs),
    artworkUri = artworkUri,
    artworkInitial = artworkInitialOf(title),
)

/** Row geometry, shared by every row of every list. */
private val RowHeight = 60.dp
private val ArtworkSize = 44.dp
private const val ArtworkCornerRadiusDp = 6
private val FormatBadgeShape = RoundedCornerShape(4.dp)
private val OverflowIconShape = RoundedCornerShape(18.dp)

/**
 * Colours and text styles one track row needs, resolved once per list instead of
 * once per row.
 *
 * Resolving `MaterialTheme` values inside a lazy item costs a composition-local
 * lookup per field per item, and subscribes every item to theme changes. Passing
 * the resolved values down keeps the row free of theme reads.
 */
@Immutable
class TrackRowStyle(
    val titleStyle: TextStyle,
    val subtitleStyle: TextStyle,
    val badgeStyle: TextStyle,
    val durationStyle: TextStyle,
    val titleColor: Color,
    val currentTitleColor: Color,
    val subtitleColor: Color,
    val durationColor: Color,
    val accentColor: Color,
    val badgeBackground: Color,
    val artworkBackground: Color,
    val artworkTileStyle: ArtworkTileStyle,
)

/** Resolves the theme-dependent values of a track row once per composition. */
@Composable
fun rememberTrackRowStyle(): TrackRowStyle {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val artworkTileStyle = rememberArtworkTileStyle(ArtworkCornerRadiusDp.dp)
    return remember(colors, typography, artworkTileStyle) {
        TrackRowStyle(
            titleStyle = typography.bodyLarge,
            subtitleStyle = typography.bodySmall,
            badgeStyle = typography.labelSmall,
            durationStyle = typography.labelMedium,
            titleColor = colors.onSurface,
            currentTitleColor = colors.primary,
            subtitleColor = colors.onSurfaceVariant,
            durationColor = colors.onSurfaceVariant,
            accentColor = colors.primary,
            badgeBackground = colors.primary.copy(alpha = 0.12f),
            artworkBackground = colors.surfaceContainerHigh,
            artworkTileStyle = artworkTileStyle,
        )
    }
}

/**
 * One row of a track list: artwork cover, title, format badge, artist, duration,
 * and an overflow menu with queue actions.
 *
 * Tapping the row starts playback from that track. The loaded track is marked
 * with the accent colour plus a state icon, so it is identifiable without
 * relying on colour alone.
 *
 * All inputs are primitives or pre-resolved theme values: composing a row
 * allocates nothing beyond its layout nodes and reads no composition locals
 * except the artwork revision used by [ArtworkImage].
 */
@Composable
fun TrackRow(
    row: TrackRowUi,
    style: TrackRowStyle,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    onClick: () -> Unit = {},
    onPlayNext: (() -> Unit)? = null,
    onShowTitle: ((String) -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(RowHeight)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ArtworkImage(
            artworkUri = row.artworkUri,
            title = row.title,
            modifier = Modifier.size(ArtworkSize),
            cornerRadius = ArtworkCornerRadiusDp.dp,
            textStyle = style.subtitleStyle,
            backgroundColor = style.artworkBackground,
            tileStyle = style.artworkTileStyle,
            artworkInitial = row.artworkInitial,
        )

        // Vertical spacing comes from the arrangement instead of dedicated
        // spacer nodes, which keeps the per-row node count down in a list that
        // can be thousands of items long.
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                val titleModifier = Modifier.weight(1f, fill = false).padding(end = 6.dp)
                val titleWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium
                val titleColor = if (isCurrent) style.currentTitleColor else style.titleColor
                if (onShowTitle != null) {
                    TruncatableTitle(
                        onShowTitle = onShowTitle,
                        text = row.title,
                        style = style.titleStyle,
                        fontWeight = titleWeight,
                        color = titleColor,
                        maxLines = 1,
                        modifier = titleModifier,
                    )
                } else {
                    Text(
                        text = row.title,
                        style = style.titleStyle,
                        fontWeight = titleWeight,
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = titleModifier,
                    )
                }

                Text(
                    text = row.format,
                    style = style.badgeStyle,
                    fontWeight = FontWeight.Bold,
                    color = style.accentColor,
                    modifier = Modifier
                        .background(style.badgeBackground, FormatBadgeShape)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }

            Text(
                text = row.artist,
                style = style.subtitleStyle,
                color = style.subtitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (isCurrent) {
            if (isPlaying) {
                PlayingEqualizer(
                    color = style.accentColor,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(16.dp),
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Pause,
                    contentDescription = "Paused",
                    tint = style.accentColor,
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(16.dp),
                )
            }
        }

        Text(
            text = row.durationLabel,
            style = style.durationStyle,
            color = style.durationColor,
            modifier = Modifier.padding(end = 4.dp),
        )

        if (hasQueueActions(onPlayNext, onAddToQueue)) {
            TrackOverflowMenu(
                onPlayNext = onPlayNext,
                onAddToQueue = onAddToQueue,
                iconTint = style.subtitleColor,
            )
        }
    }
}

@Composable
internal fun TruncatableTitle(
    onShowTitle: (String) -> Unit,
    text: String,
    style: TextStyle,
    color: Color,
    maxLines: Int,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight? = null,
) {
    var truncated by remember(text) { mutableStateOf(false) }

    // Leave taps to the parent track row when the title already fits.
    val titleModifier = if (truncated) {
        modifier.clickable(onClickLabel = "Show full title") {
            onShowTitle(text)
        }
    } else {
        modifier
    }
    Text(
        text = text,
        modifier = titleModifier,
        style = style,
        color = color,
        fontWeight = fontWeight,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { truncated = it.hasVisualOverflow },
    )
}

/** Cheap guard so the overflow menu is only composed when it has an action. */
private fun hasQueueActions(
    onPlayNext: (() -> Unit)?,
    onAddToQueue: (() -> Unit)?,
): Boolean = when {
    onPlayNext != null -> true
    onAddToQueue != null -> true
    else -> false
}

/** Compact overflow menu with per-track queue actions. */
@Composable
internal fun TrackOverflowMenu(
    onPlayNext: (() -> Unit)?,
    onAddToQueue: (() -> Unit)?,
    iconTint: Color,
) {
    var expanded by remember { mutableStateOf(value = false) }

    Box {
        Icon(
            imageVector = Icons.Rounded.MoreVert,
            contentDescription = "Track actions",
            tint = iconTint,
            modifier = Modifier
                .size(36.dp)
                .clip(OverflowIconShape)
                .clickable { expanded = true }
                .padding(6.dp),
        )

        if (expanded) {
            DropdownMenu(
                expanded = true,
                onDismissRequest = { expanded = false },
            ) {
                if (onPlayNext != null) {
                    DropdownMenuItem(
                        text = { Text("Play next") },
                        leadingIcon = {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        },
                        onClick = {
                            expanded = false
                            onPlayNext()
                        },
                    )
                }

                if (onAddToQueue != null) {
                    DropdownMenuItem(
                        text = { Text("Add to queue") },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Rounded.PlaylistAdd,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            expanded = false
                            onAddToQueue()
                        },
                    )
                }
            }
        }
    }
}

