package com.example.musicplayer.presentation.components

/**
 * Formats milliseconds as `m:ss` (or `h:mm:ss`), truncating to whole seconds.
 *
 * A missing or zero duration renders as `0:00`, matching how the seek bar shows
 * an unknown length. Truncating (rather than rounding) keeps the elapsed and
 * total labels consistent: the clock reads `m:ss` only once that second has
 * fully elapsed.
 *
 * Kept as a plain function so list projections can precompute their duration
 * labels off the main thread (`toTrackRowUi`) instead of formatting inside the
 * composition.
 */
internal fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00"
    val totalSeconds = durationMs / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    val m1 = (minutes / 10).toString()
    val m2 = (minutes % 10).toString()
    val s1 = (seconds / 10).toString()
    val s2 = (seconds % 10).toString()
    return if (hours > 0L) {
        "$hours:$m1$m2:$s1$s2"
    } else {
        "$minutes:$s1$s2"
    }
}
