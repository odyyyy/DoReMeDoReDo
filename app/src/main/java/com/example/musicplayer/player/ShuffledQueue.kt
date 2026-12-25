package com.example.musicplayer.player

import com.example.musicplayer.domain.model.Track
import kotlin.random.Random

/**
 * Builds a new playback queue from [tracks] in a fresh random order.
 *
 * The first element is the track that should start playing and the remaining
 * elements are the tracks that follow it in the queue. A Fisher-Yates shuffle
 * is used so every permutation is equally likely and the work is a single O(n)
 * pass with one list copy, which keeps it cheap to run off the main thread for
 * large libraries.
 */
fun shuffledPlaybackQueue(
    tracks: List<Track>,
    random: Random = Random.Default,
): List<Track> {
    if (tracks.size < 2) return tracks
    val order = tracks.toMutableList()
    for (index in order.lastIndex downTo 1) {
        val swapWith = random.nextInt(index + 1)
        val current = order[index]
        order[index] = order[swapWith]
        order[swapWith] = current
    }
    return order
}
