package com.example.musicplayer.player

import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.example.musicplayer.domain.model.Track

/**
 * Key under which the track's album grouping key travels with the media item.
 *
 * The player surfaces need it to open the album of the currently playing track.
 * It is carried in [MediaMetadata] extras because Media3 has no dedicated album
 * ID field and the media ID is already the track URI.
 */
internal const val EXTRA_ALBUM_ID = "com.example.musicplayer.extra.ALBUM_ID"

/**
 * Key under which the track's full-resolution artwork URI travels with the
 * media item.
 *
 * Media3 only carries one artwork reference, and the system notification needs
 * the small thumbnail. Now Playing reads this extra to draw the sharp cover
 * instead of the thumbnail.
 */
internal const val EXTRA_FULL_ARTWORK_URI = "com.example.musicplayer.extra.FULL_ARTWORK_URI"

/**
 * Key under which a CUE split track's start offset (ms within the shared audio
 * file) travels with the media item.
 *
 * ExoPlayer is limited to the track's cue interval through a clipping window
 * (see [Track.toMediaItem]); this extra is kept so a cue split can be recognised
 * from the media item alone (in addition to its `#cue/` media ID) without a
 * second lookup in the library.
 */
internal const val EXTRA_CUE_START_OFFSET_MS = "com.example.musicplayer.extra.CUE_START_OFFSET_MS"

/**
 * True when the URI identifies a CUE split track.
 *
 * A split track's URI carries a `#cue/<n>` fragment marking its ordinal within
 * the shared audio file. `Uri.toString()` percent-encodes the `/`, so the value
 * that actually reaches the database (and the media item's media ID) is
 * `#cue%2F<n>`. Checking the literal `#cue/` alone silently misses every split,
 * which matters most for the first split of an album: its start offset is `0`, so
 * an offset check cannot identify it either. Both encodings are recognised.
 */
internal fun String.isCueSplitUri(): Boolean =
    contains("#cue/") || contains("#cue%2F", ignoreCase = true)

/**
 * Converts a library track into a Media3 [MediaItem].
 *
 * The track's document URI is both the media URI and the stable media ID, so
 * the player playlist and the library share one identity and queue operations
 * can be reconciled later. The indexed duration is carried in the media
 * metadata so every queue item can be rendered without querying the library.
 * The optional album ID is copied into metadata extras so Now Playing can
 * navigate back to the album the current track belongs to, and the
 * full-resolution cover URI is carried there too so Now Playing can draw a sharp
 * image while Media3 keeps the thumbnail for the notification.
 *
 * CUE split tracks carry a `#cue/<n>` fragment on their URI so each split track
 * persists as a unique Room row. The fragment is dropped before playback so
 * ExoPlayer opens the underlying audio file.
 *
 * A CUE split track also gets a clipping window spanning
 * `[cueStartOffsetMs, cueStartOffsetMs + durationMs)`. ExoPlayer then starts
 * each split at its own offset and advances to the next item when the window
 * ends, for the first split exactly like the rest. Relying on the player's
 * window (instead of seeking after a transition) also keeps split boundaries
 * correct while playback continues in the background or with the screen off.
 */
internal fun Track.toMediaItem(): MediaItem {
    val isCueSplit = cueStartOffsetMs > 0L || uri.isCueSplitUri()

    val metadata = MediaMetadata.Builder()
        .setTitle(title)
        .setArtist(artist)
        .setAlbumTitle(album)
        .setArtworkUri(artworkUri?.toUri())
        .setDurationMs(durationMs.takeIf { it > 0L })

    val extras = Bundle().apply {
        if (!albumId.isNullOrBlank()) putString(EXTRA_ALBUM_ID, albumId)
        if (!fullArtworkUri.isNullOrBlank()) {
            putString(EXTRA_FULL_ARTWORK_URI, fullArtworkUri)
        }
        // Omitted for regular tracks: the extra is only meaningful for a CUE
        // split, and adding it to every item allocates a bundle key even for the
        // thousands of ordinary tracks a large queue can hold. `isCueSplit`
        // still recognises split tracks by their `#cue/` media ID.
        if (cueStartOffsetMs > 0L) putLong(EXTRA_CUE_START_OFFSET_MS, cueStartOffsetMs)
    }
    if (!extras.isEmpty()) metadata.setExtras(extras)

    // CUE split tracks carry a `#cue/<n>` fragment for uniqueness; drop it so
    // ExoPlayer opens the underlying audio file.
    val mediaUri = uri.takeIf { it.contains('#') }
        ?.substringBefore('#')
        ?: uri

    val builder = MediaItem.Builder()
        .setMediaId(uri)
        .setUri(mediaUri.toUri())
        .setMediaMetadata(metadata.build())

    if (isCueSplit) {
        val clipping = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(cueStartOffsetMs.coerceAtLeast(0L))
        // A known duration bounds the clip at the next cue track. The last split
        // (or an unknown duration) is left open so it runs to the file's end.
        if (durationMs > 0L) {
            clipping.setEndPositionMs(cueStartOffsetMs.coerceAtLeast(0L) + durationMs)
        }
        builder.setClippingConfiguration(clipping.build())
    }

    return builder.build()
}
