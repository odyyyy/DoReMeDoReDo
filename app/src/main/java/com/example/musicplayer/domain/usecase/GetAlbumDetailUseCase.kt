package com.example.musicplayer.domain.usecase

import com.example.musicplayer.domain.model.Album
import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.domain.model.albumTrackComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/** Result model combining an album summary and its ordered tracks. */
data class AlbumDetail(
    val album: Album,
    val tracks: List<Track>,
)

/**
 * Observes the album summary and tracks for [albumId].
 */
class GetAlbumDetailUseCase @Inject constructor(
    private val getTracksUseCase: GetTracksUseCase,
) {
    operator fun invoke(albumId: String): Flow<AlbumDetail?> =
        albumTracks(albumId)
            .map { tracks -> tracks.toAlbumDetail(albumId) }
            // Filtering, grouping and ordering a large album must not block
            // the frame that shows the screen.
            .flowOn(Dispatchers.Default)

    /**
     * Chooses the narrowest library query for [albumId].
     *
     * Scanner-produced album IDs are SHA-256-derived hex strings, so they
     * match the indexed `albumId` column directly. A key containing `|` is the
     * fallback `album|artist` form. Only rows with missing IDs need Kotlin
     * normalization to resolve that key.
     */
    private fun albumTracks(albumId: String): Flow<List<Track>> =
        if (albumId.contains(FALLBACK_KEY_SEPARATOR)) {
            getTracksUseCase.byFallbackAlbumKey(albumId)
        } else {
            getTracksUseCase.byAlbumId(albumId)
        }
}

/** Separator used by `albumGroupingKey` when no tagged album ID exists. */
private const val FALLBACK_KEY_SEPARATOR = '|'

internal fun List<Track>.toAlbumDetail(albumId: String): AlbumDetail? {
    val first = firstOrNull() ?: return null
    val coverTrack = firstOrNull { !it.artworkUri.isNullOrBlank() }
        ?: firstOrNull { !it.fullArtworkUri.isNullOrBlank() }
    return AlbumDetail(
        album = Album(
            id = albumId,
            title = first.album,
            artist = firstNotNullOfOrNull { it.albumArtist } ?: first.artist,
            trackCount = size,
            artworkUri = coverTrack?.artworkUri?.takeIf { it.isNotBlank() },
            fullArtworkUri = coverTrack?.fullArtworkUri?.takeIf { it.isNotBlank() },
        ),
        tracks = sortedWith(albumTrackComparator),
    )
}
