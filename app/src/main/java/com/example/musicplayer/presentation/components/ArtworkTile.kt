package com.example.musicplayer.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Everything the neutral [ArtworkTile] needs to draw itself, resolved once per
 * list instead of once per tile.
 *
 * Resolving these inside a lazy item costs a composition-local lookup for the
 * colour scheme, three `Color` copies, a gradient `Brush` allocation and a
 * rounded shape per tile. Passing one [ArtworkTileStyle] down keeps a grid or
 * track list free of that work while scrolling.
 */
@Immutable
class ArtworkTileStyle(
    val shape: Shape,
    val brush: Brush,
    val borderColor: Color,
    val textColor: Color,
)

/** Resolves the theme-dependent values of an artwork tile once per composition. */
@Composable
fun rememberArtworkTileStyle(cornerRadius: Dp = 8.dp): ArtworkTileStyle {
    val colors = MaterialTheme.colorScheme
    return remember(
        cornerRadius,
        colors.surfaceContainerHigh,
        colors.surfaceContainerLow,
        colors.primary,
    ) {
        ArtworkTileStyle(
            shape = RoundedCornerShape(cornerRadius),
            brush = Brush.verticalGradient(
                listOf(colors.surfaceContainerHigh, colors.surfaceContainerLow),
            ),
            borderColor = colors.primary.copy(alpha = 0.22f),
            textColor = colors.primary.copy(alpha = 0.85f),
        )
    }
}

/**
 * Neutral artwork tile: a dark gradient square with a hairline gold edge displaying
 * the title initial when no artwork image is present.
 *
 * [style] and [initial] are optional so one-off callers can keep the themed
 * defaults, while lazy lists pass pre-resolved values and do no theme reads or
 * string work per item.
 */
@Composable
fun ArtworkTile(
    title: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp,
    textStyle: TextStyle = MaterialTheme.typography.titleMedium,
    style: ArtworkTileStyle? = null,
    initial: String? = null,
) {
    val tileStyle = style ?: rememberArtworkTileStyle(cornerRadius)
    val displayedInitial = initial ?: remember(title) { artworkInitialOf(title) }

    Box(
        modifier = modifier
            .clip(tileStyle.shape)
            .background(tileStyle.brush)
            .border(width = 1.dp, color = tileStyle.borderColor, shape = tileStyle.shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = displayedInitial,
            style = textStyle,
            fontWeight = FontWeight.SemiBold,
            color = tileStyle.textColor,
            maxLines = 1,
        )
    }
}

/**
 * First visible character of a title, uppercased, or `?` for a blank title.
 *
 * Pure and allocation-light so it can be precomputed off the composition for
 * every row of a large library.
 */
internal fun artworkInitialOf(title: String): String =
    title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
