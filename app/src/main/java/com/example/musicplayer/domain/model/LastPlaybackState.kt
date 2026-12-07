package com.example.musicplayer.domain.model

/**
 * The track and position playback should resume from on the next launch.
 *
 * Only the stable track URI and the position inside the track are persisted;
 * the rest of the media item (title, artist, artwork, CUE clipping window) is
 * rebuilt from the library when the state is restored, so metadata changed by a
 * rescan is picked up instead of resurrecting stale values.
 *
 * @property trackUri The track's document URI, which is also its Media3 media ID.
 * @property positionMs Position within the track, in milliseconds. For a CUE
 *   split track this is relative to the track's clipping window, exactly like
 *   the player's own position.
 */
data class LastPlaybackState(
    val trackUri: String,
    val positionMs: Long,
) {
    /**
     * The position clamped into `[0, durationMs]` for restoring.
     *
     * The saved position can exceed the duration when the file changed since it
     * was indexed; an unknown duration (`0`) leaves the position untouched.
     */
    fun positionFor(durationMs: Long): Long {
        val position = positionMs.coerceAtLeast(0L)
        return if (durationMs > 0L) position.coerceAtMost(durationMs) else position
    }
}
