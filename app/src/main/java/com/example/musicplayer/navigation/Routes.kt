package com.example.musicplayer.navigation

import android.net.Uri

/**
 * Central definition of navigation destinations.
 */
object Routes {
    /**
     * Host route for the retained bottom-navigation content.
     *
     * The tab screens are composed once by a retained host outside the `NavHost`
     * and this route only marks "the tab host is on screen". Detail screens are
     * pushed on top of it.
     */
    const val HOME = "home"

    /** Bottom-navigation tab: the library's track list. */
    const val TRACKS = "tracks"

    /** Bottom-navigation tab: the album grid. */
    const val ALBUMS = "albums"

    /** Bottom-navigation tab: folder selection, rescan, and library status. */
    const val SETTINGS = "settings"

    const val ALBUM_DETAIL = "album_detail/{albumId}"
    const val NOW_PLAYING = "now_playing"
    const val QUEUE = "queue"

    fun albumDetail(albumId: String): String = "album_detail/${Uri.encode(albumId)}"
}