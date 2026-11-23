package com.example.musicplayer.player

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.musicplayer.domain.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TrackMediaItemTest {

    @Test
    fun regularTrack_convertsToMediaItem() {
        val track = Track(
            uri = "content://music/song.flac",
            title = "Song Title",
            artist = "Artist Name",
            album = "Album Name",
            durationMs = 200_000L,
            albumId = "album-1",
            artworkUri = null,
            dateAdded = 1000L,
            cueStartOffsetMs = 0L,
        )

        val mediaItem = track.toMediaItem()

        assertEquals("content://music/song.flac", mediaItem.mediaId)
        assertEquals("content://music/song.flac", mediaItem.localConfiguration?.uri?.toString())
        assertEquals("Song Title", mediaItem.mediaMetadata.title?.toString())
        assertEquals(200_000L, mediaItem.mediaMetadata.durationMs)
    }

    @Test
    fun cueSplitUri_isRecognisedInBothEncodedAndLiteralForms() {
        // Production URIs go through Uri.toString(), which percent-encodes the
        // '/' in the fragment as `%2F`.
        assertTrue("content://music/album.flac#cue%2F2".isCueSplitUri())
        assertTrue("content://music/album.flac#cue/2".isCueSplitUri())
        assertFalse("content://music/album.flac".isCueSplitUri())
        assertFalse("content://music/cue/2.flac".isCueSplitUri())
    }

    @Test
    fun cueSplitTrack_carriesCueOffsetExtraAndBaseMediaUri() {
        val track = Track(
            uri = "content://music/album.flac#cue%2F2",
            title = "Cue Track 2",
            artist = "Cue Artist",
            album = "Cue Album",
            durationMs = 240_000L,
            albumId = "album-cue",
            artworkUri = null,
            dateAdded = 1000L,
            cueStartOffsetMs = 180_000L,
        )

        val mediaItem = track.toMediaItem()

        assertEquals("content://music/album.flac#cue%2F2", mediaItem.mediaId)
        assertEquals("content://music/album.flac", mediaItem.localConfiguration?.uri?.toString())
        assertEquals("Cue Track 2", mediaItem.mediaMetadata.title?.toString())
        assertEquals(240_000L, mediaItem.mediaMetadata.durationMs)
        assertNotNull(mediaItem.mediaMetadata.extras)
        assertEquals(180_000L, mediaItem.mediaMetadata.extras?.getLong(EXTRA_CUE_START_OFFSET_MS))
        assertEquals(180_000L, mediaItem.clippingConfiguration.startPositionMs)
        assertEquals(180_000L + 240_000L, mediaItem.clippingConfiguration.endPositionMs)
    }

    @Test
    fun firstCueSplitTrack_startsAtZeroAndClipsToItsDuration() {
        // The first split has offset 0 and therefore no offset extra, so the
        // encoded `#cue%2F1` fragment is the only thing marking it as a split.
        val track = Track(
            uri = "content://music/album.flac#cue%2F1",
            title = "Cue Track 1",
            artist = "Cue Artist",
            album = "Cue Album",
            durationMs = 180_000L,
            albumId = "album-cue",
            artworkUri = null,
            dateAdded = 1000L,
            cueStartOffsetMs = 0L,
        )

        val mediaItem = track.toMediaItem()

        assertEquals("content://music/album.flac#cue%2F1", mediaItem.mediaId)
        assertEquals("content://music/album.flac", mediaItem.localConfiguration?.uri?.toString())
        // The clip bounds the first split to its own interval instead of the
        // whole shared file.
        assertEquals(0L, mediaItem.clippingConfiguration.startPositionMs)
        assertEquals(180_000L, mediaItem.clippingConfiguration.endPositionMs)
    }
}
