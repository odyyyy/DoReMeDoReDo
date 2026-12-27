package com.example.musicplayer.presentation.album

import com.example.musicplayer.domain.model.Album
import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.domain.usecase.AlbumDetail
import com.example.musicplayer.presentation.components.TrackRowUi
import com.example.musicplayer.presentation.library.TrackLibrary

/** The grid and its destinations use the same unfiltered library snapshot. */
internal class AlbumIndex(library: TrackLibrary, details: List<AlbumDetail>) {
    val albums = details.map { it.album }
    private val byId = details.associate { detail ->
        detail.album.id to AlbumUiState.Ready(
            album = detail.album,
            tracks = detail.tracks,
            rows = library.rowsFor(detail.tracks),
            totalDurationMs = detail.tracks.sumOf { it.durationMs },
        )
    }

    operator fun get(id: String): AlbumUiState = byId[id] ?: AlbumUiState.NotFound
}

/** UI state for the Album Detail screen. */
sealed interface AlbumUiState {
    data object Loading : AlbumUiState
    data object NotFound : AlbumUiState

    /**
     * One album and its tracks, ready to draw.
     *
     * @property album Summary of the album (title, artist, count, artwork).
     * @property tracks The album's tracks in album order; used as the playback
     *   queue when a row is tapped. Never read by the list itself.
     * @property rows Display models of [tracks], in the same order, so drawing a
     *   row does no string work.
     * @property totalDurationMs Sum of the track durations.
     */
    data class Ready(
        val album: Album,
        val tracks: List<Track>,
        val rows: List<TrackRowUi>,
        val totalDurationMs: Long,
    ) : AlbumUiState
}
