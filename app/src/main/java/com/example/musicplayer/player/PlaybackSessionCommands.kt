package com.example.musicplayer.player

import android.os.Bundle
import androidx.media3.session.SessionCommand

/**
 * Custom MediaSession commands exchanged between [PlayerController] and
 * [PlaybackService].
 *
 * Media3 deliberately keeps the shuffle order private on [androidx.media3.common.Player],
 * yet the Queue screen must display the order in which shuffled playback will
 * actually traverse the playlist. The service owns the ExoPlayer instance, so it
 * answers a read-only custom command with that order. It also owns the one
 * mutation the controller cannot perform itself: drawing a fresh shuffle order,
 * because Media3 keeps `ExoPlayer.setShuffleOrder` off the player interface the
 * controller sees. The controller never gains access to the raw player.
 */
internal object PlaybackSessionCommands {
    const val ACTION_PLAY_NEXT = "com.example.musicplayer.PLAY_NEXT"
    const val EXTRA_ITEM = "com.example.musicplayer.ITEM"
    val playNext = SessionCommand(ACTION_PLAY_NEXT, Bundle.EMPTY)

    /** Read-only command returning the current Media3 shuffle order. */
    const val ACTION_GET_SHUFFLE_ORDER = "com.example.musicplayer.GET_SHUFFLE_ORDER"

    /** Playlist indices in the order Media3 will play them while shuffling. */
    const val EXTRA_SHUFFLE_ORDER = "com.example.musicplayer.SHUFFLE_ORDER"

    val getShuffleOrder: SessionCommand =
        SessionCommand(ACTION_GET_SHUFFLE_ORDER, Bundle.EMPTY)

    /**
     * Draws a new random shuffle order for the current playlist.
     *
     * Media3 builds the shuffle order once, when the playlist is set, and keeps
     * it while shuffle mode is toggled. Without this command, turning shuffle on
     * again replays the exact same "random" order (and the same first track)
     * for as long as the queue lives.
     */
    const val ACTION_REGENERATE_SHUFFLE_ORDER =
        "com.example.musicplayer.REGENERATE_SHUFFLE_ORDER"

    val regenerateShuffleOrder: SessionCommand =
        SessionCommand(ACTION_REGENERATE_SHUFFLE_ORDER, Bundle.EMPTY)
}

internal fun canUseQueueCommands(
    uid: Int,
    packageName: String,
    trusted: Boolean,
    appUid: Int,
    appPackage: String,
): Boolean = trusted && uid >= 0 && uid == appUid && packageName == appPackage

/** Appending to the playlist keeps existing indices stable, including repeated tracks. */
internal fun orderWithNext(order: IntArray, currentIndex: Int): IntArray? {
    val position = order.indexOf(currentIndex)
    if (position < 0) return null
    val result = IntArray(order.size + 1)
    order.copyInto(result, endIndex = position + 1)
    result[position + 1] = order.size
    order.copyInto(result, destinationOffset = position + 2, startIndex = position + 1)
    return result
}
