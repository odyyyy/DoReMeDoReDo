package com.example.musicplayer.presentation.library

import com.example.musicplayer.domain.model.Album

/** UI state for the Albums view in Library. */
sealed interface AlbumsUiState {
    data object Loading : AlbumsUiState
    data class Error(val message: String) : AlbumsUiState

    /**
     * The grouped library with the current search applied.
     *
     * Deliberately *not* a data class, for the same reason as
     * [TracksUiState.Ready]: each instance is a fresh projection, and structural
     * equality would walk (and compare the strings of) every album on the main
     * thread each time the state is published, while a `StateFlow` and a Compose
     * parameter check only need identity.
     *
     * @property albums Albums matching the query, ordered by title.
     * @property totalAlbums Size of the whole grouped library.
     * @property isFiltered True when [albums] is narrowed down by the query.
     */
    class Ready(
        val albums: List<Album>,
        val totalAlbums: Int,
        val isFiltered: Boolean,
    ) : AlbumsUiState
}
