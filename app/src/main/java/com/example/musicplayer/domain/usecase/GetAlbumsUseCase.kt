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
    internal fun details(tracks: List<Track>): List<AlbumDetail> = indexAlbums(tracks)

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

/** Retain the grouped track references so opening a card needs no second query. */
internal fun indexAlbums(tracks: List<Track>): List<AlbumDetail> =
    tracks.groupBy { it.getAlbumGroupingKey() }
        .mapNotNull { (id, members) -> members.toAlbumDetail(id) }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.album.title })

fun groupTracksIntoAlbums(tracks: List<Track>): List<Album> =
    indexAlbums(tracks).map { it.album }

/** Determines the stable grouping key for a track. */
fun Track.getAlbumGroupingKey(): String = albumGroupingKey(albumId, album, artist)
