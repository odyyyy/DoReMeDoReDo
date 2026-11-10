package com.example.musicplayer.domain.usecase

import com.example.musicplayer.domain.model.Album
import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.domain.model.albumGroupingKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Groups indexed library tracks into domain [Album] models.
 *
 * Grouping rule:
 *  - Uses [Track.albumId] when available (synthetic key derived during scan).
 *  - Fallbacks to normalized album title and artist (`album|artist`).
 *  - Keeps albums by different artists with the same title distinct.
 */
class GetAlbumsUseCase @Inject constructor(
    private val getTracksUseCase: GetTracksUseCase,
) {
    /** Observes every album grouped from indexed tracks, sorted by title. */
    operator fun invoke(): Flow<List<Album>> = invoke(getTracksUseCase())

    /**
     * Groups albums from an already-subscribed track stream.
     *
     * A caller that also needs the tracks themselves (search, sorting) shares one
     * Room subscription and one entity-to-domain mapping this way, instead of
     * starting a second query and a second mapping pass per library change.
     */
    operator fun invoke(tracks: Flow<List<Track>>): Flow<List<Album>> =
        tracks
            .map { groupTracksIntoAlbums(it) }
            // Grouping and sorting the whole library is O(n); keep it off the
            // main thread so typing in search cannot drop frames on a large
            // collection.
            .flowOn(Dispatchers.Default)
}

/** Pure grouping helper for domain tracks into albums. */
fun groupTracksIntoAlbums(tracks: List<Track>): List<Album> {
    if (tracks.isEmpty()) return emptyList()

    // One pass with an accumulator instead of groupBy + a per-album
    // mapNotNull list: grouping a 10,000-track library no longer allocates an
    // intermediate track list per album and a list of artwork URIs per album.
    val grouped = LinkedHashMap<String, AlbumAccumulator>(minOf(tracks.size, 512))
    for (track in tracks) {
        val key = track.getAlbumGroupingKey()
        val existing = grouped[key]
        if (existing == null) {
            grouped[key] = AlbumAccumulator(
                id = key,
                title = track.album,
                artist = track.artist,
                trackCount = 1,
                artworkUri = track.artworkUri,
            )
        } else {
            existing.trackCount += 1
            if (existing.artworkUri == null) existing.artworkUri = track.artworkUri
        }
    }

    val albums = ArrayList<Album>(grouped.size)
    for (accumulator in grouped.values) {
        albums += Album(
            id = accumulator.id,
            title = accumulator.title,
            artist = accumulator.artist,
            trackCount = accumulator.trackCount,
            artworkUri = accumulator.artworkUri,
        )
    }
    albums.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
    return albums
}

/** Mutable album being accumulated during one grouping pass. */
private class AlbumAccumulator(
    val id: String,
    val title: String,
    val artist: String,
    var trackCount: Int,
    var artworkUri: String?,
)

/** Determines the stable grouping key for a track. */
fun Track.getAlbumGroupingKey(): String = albumGroupingKey(albumId, album, artist)
