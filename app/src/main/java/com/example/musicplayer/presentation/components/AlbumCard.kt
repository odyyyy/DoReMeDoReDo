package com.example.musicplayer.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer.domain.model.Album

/** Constant card shape, shared by every grid cell. */
private val AlbumCardShape = RoundedCornerShape(14.dp)

/** Corner radius of the artwork inside a card; kept in sync with the style. */
private val AlbumArtworkCornerRadius = 10.dp

/**
 * Colours and text styles one album card needs, resolved once per grid instead
 * of once per cell.
 *
 * The album grid can show dozens of cells while scrolling; without hoisting,
 * every cell reads `MaterialTheme` for its container, three text styles/colours
 * and the artwork placeholder. Passing one stable style keeps the cells free of
 * theme reads.
 */
@Immutable
class AlbumCardStyle(
    val containerColor: Color,
    val titleStyle: TextStyle,
    val artistStyle: TextStyle,
    val trackCountStyle: TextStyle,
    val titleColor: Color,
    val artistColor: Color,
    val trackCountColor: Color,
    val artworkTextStyle: TextStyle,
    val artworkTileStyle: ArtworkTileStyle,
)

/** Resolves the theme-dependent values of an album card once per composition. */
@Composable
fun rememberAlbumCardStyle(): AlbumCardStyle {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val artworkTileStyle = rememberArtworkTileStyle(AlbumArtworkCornerRadius)
    return remember(colors, typography, artworkTileStyle) {
        AlbumCardStyle(
            containerColor = colors.surfaceContainer,
            titleStyle = typography.bodyMedium,
            artistStyle = typography.bodySmall,
            trackCountStyle = typography.labelSmall,
            titleColor = colors.onSurface,
            artistColor = colors.onSurfaceVariant,
            trackCountColor = colors.primary.copy(alpha = 0.8f),
            artworkTextStyle = typography.headlineLarge,
            artworkTileStyle = artworkTileStyle,
        )
    }
}

/**
 * Grid card for an [Album]: artwork tile, title, artist, and track count.
 *
 * The card is deliberately quiet — a low-contrast surface with no elevation —
 * so the artwork grid reads as one calm surface.
 */
@Composable
fun AlbumCard(
    album: Album,
    style: AlbumCardStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val artworkInitial = remember(album.title) { artworkInitialOf(album.title) }

    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = style.containerColor,
        ),
        shape = AlbumCardShape,
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            ArtworkImage(
                artworkUri = album.artworkUri,
                title = album.title,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f),
                cornerRadius = AlbumArtworkCornerRadius,
                textStyle = style.artworkTextStyle,
                tileStyle = style.artworkTileStyle,
                artworkInitial = artworkInitial,
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = album.title,
                style = style.titleStyle,
                fontWeight = FontWeight.SemiBold,
                color = style.titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = album.artist,
                style = style.artistStyle,
                color = style.artistColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = if (album.trackCount == 1) "1 track" else "${album.trackCount} tracks",
                style = style.trackCountStyle,
                color = style.trackCountColor,
            )
        }
    }
}
