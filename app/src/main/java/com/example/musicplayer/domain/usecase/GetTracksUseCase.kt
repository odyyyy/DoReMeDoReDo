package com.example.musicplayer.domain.usecase

import com.example.musicplayer.data.mapper.toTrack
import com.example.musicplayer.data.repository.TrackRepository
import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.domain.model.TrackArtwork
import com.example.musicplayer.domain.model.TrackSort
import com.example.musicplayer.domain.model.albumGroupingKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Provides the indexed library as domain [Track] models.
 *
 * Exists as the presentation-to-data boundary for the library: ViewModels
 * observe domain models and never see Room entities. Re-emits whenever the
 * underlying Room query changes, so the UI updates automatically after scans.
 */
class GetTracksUseCase @Inject constructor(
    private val trackRepository: TrackRepository,
) {

    /**
     * Observes every indexed track, ordered as stored by Room.
     *
     * Mapping 10,000 Room rows into domain models is a visible amount of work,
     * so it runs on [Dispatchers.Default] instead of the collector's thread
     * (normally the main thread). Room still performs the query on its own
     * background executor.
     */
    operator fun invoke(): Flow<List<Track>> =
        trackRepository.observeAll()
            .map { rows -> rows.map { it.toTrack() } }
            .flowOn(Dispatchers.Default)

    /**
     * Observes only the tracks tagged with [albumId].
     *
     * Album details use this so opening an album reads and maps one album's
     * rows instead of the whole library.
     */
    fun byAlbumId(albumId: String): Flow<List<Track>> =
        trackRepository.observeByAlbumId(albumId)
            .map { rows -> rows.map { it.toTrack() } }
            .flowOn(Dispatchers.Default)

    /** Resolves a fallback key with the same normalization as the album grid. */
    fun byFallbackAlbumKey(albumKey: String): Flow<List<Track>> =
        trackRepository.observeWithoutAlbumId()
            .map { rows ->
                rows.mapNotNull { row ->
                    val key = albumGroupingKey(row.albumId, row.album, row.artist)
                    if (key == albumKey) row.toTrack() else null
                }
            }
            .flowOn(Dispatchers.Default)

    /** Reads current artwork directly from Room after a scan. */
    suspend fun currentArtwork(mediaIds: Set<String>): Map<String, TrackArtwork> {
        val indexed = trackRepository.getArtworkForUris(mediaIds).associateBy { it.uri }
        // A missing row means its stored artwork may have been deleted by the scan.
        return mediaIds.associateWith { indexed[it] ?: TrackArtwork(it, null, null) }
    }
}

/**
 * Applies the active search query and sort order to [tracks].
 *
 * Pure and side-effect free, so it can run on any dispatcher (the Tracks view
 * invokes it on [kotlinx.coroutines.Dispatchers.Default] through `flowOn`).
 *
 * - Empty or blank [query] returns every track, just ordered.
 * - [query] matches title, artist, or album, case-insensitively.
 * - The match is done with a case-insensitive `contains` instead of lowercasing
 *   every field first: with a large library that saves three string allocations
 *   per track on every debounced keystroke.
 * - Text comparisons are case-insensitive; `sortedWith` is stable, so tracks
 *   with equal keys keep the storage order (title) provided by Room.
 * - A list that is already in the requested order (the common case for the
 *   default title order, including a filtered subset of it) is returned as the
 *   same instance instead of being copied and sorted again.
 */
fun filterAndSortTracks(
    tracks: List<Track>,
    query: String,
    sort: TrackSort,
    shuffleSeed: Long = 0L,
): List<Track> {
    val needle = query.trim()
    val filtered = if (needle.isEmpty()) {
        tracks
    } else {
        tracks.filter { track ->
            track.title.contains(needle, ignoreCase = true) ||
                track.artist.contains(needle, ignoreCase = true) ||
                track.album.contains(needle, ignoreCase = true)
        }
    }
    val comparator = sort.comparator(shuffleSeed)
    // Room returns the library ordered by title and filtering preserves that
    // order, so the default view is already sorted. Returning the input instead
    // of copying and re-sorting it saves a whole-library allocation plus a sort
    // pass on every search/sort emission (and lets the row cache below hand back
    // its prebuilt list untouched). One linear scan decides this, which is
    // cheaper than the copy it avoids.
    if (filtered.size < 2 || filtered.isOrderedWith(comparator)) return filtered
    return filtered.sortedWith(comparator)
}

/** True when [this] is already non-decreasing under [comparator]. */
private fun List<Track>.isOrderedWith(comparator: Comparator<Track>): Boolean {
    for (index in 1 until size) {
        if (comparator.compare(this[index - 1], this[index]) > 0) return false
    }
    return true
}

private fun TrackSort.comparator(shuffleSeed: Long): Comparator<Track> = when (this) {
    TrackSort.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
    TrackSort.ARTIST -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.artist }
    // Grouping by album also follows the album's own running order, so the
    // Tracks view is not alphabetical inside each album.
    TrackSort.ALBUM -> compareBy<Track, String>(String.CASE_INSENSITIVE_ORDER) { it.album }
        .thenBy { it.discNumber ?: Int.MAX_VALUE }
        .thenBy { it.trackNumber ?: Int.MAX_VALUE }
        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        .thenBy { it.uri }
    TrackSort.DURATION -> compareBy { it.durationMs }
    TrackSort.DATE_ADDED -> compareBy { it.dateAdded }
    TrackSort.SHUFFLE -> compareBy { shuffleRank(it.uri, shuffleSeed) }
}

/**
 * Deterministic pseudo-random rank for [uri] under [seed].
 *
 * A hash rank keeps the shuffle pure: the same seed always produces the same
 * order, so recomposition or a repeat emission does not reshuffle the list. The
 * ViewModel advances the seed when the user picks Shuffle again.
 */
private fun shuffleRank(uri: String, seed: Long): Long {
    var hash = uri.hashCode().toLong() xor (seed * -7046029254386353131L)
    hash = (hash xor (hash ushr 33)) * -49064778989728563L
    hash = (hash xor (hash ushr 33)) * -4265267296055464877L
    return hash xor (hash ushr 33)
}