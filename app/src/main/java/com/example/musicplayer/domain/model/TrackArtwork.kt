package com.example.musicplayer.domain.model

/** Artwork references indexed for a single track, including CUE track IDs. */
data class TrackArtwork(
    val uri: String,
    val artworkUri: String?,
    val fullArtworkUri: String?,
)
