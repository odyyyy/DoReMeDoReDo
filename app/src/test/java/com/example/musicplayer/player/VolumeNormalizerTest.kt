package com.example.musicplayer.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

@OptIn(UnstableApi::class)
class VolumeNormalizerTest {

    private fun createTestPlayer(onVolumeChanged: (Float) -> Unit): Player {
        var currentVol = 1.0f
        return Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { _, method, args ->
            when (method.name) {
                "setVolume" -> {
                    val vol = args[0] as Float
                    currentVol = vol
                    onVolumeChanged(vol)
                    null
                }
                "getVolume" -> currentVol
                else -> null
            }
        } as Player
    }

    private fun selectedAudioTracks(metadata: Metadata? = null): Tracks {
        val format = Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_MPEG)
            .setMetadata(metadata)
            .build()
        return Tracks(
            listOf(Tracks.Group(TrackGroup(format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true))),
        )
    }

    @Test
    fun appliesAttenuatedVolumeForLoudTrack() {
        var lastVolume = 1.0f
        val player = createTestPlayer { lastVolume = it }
        val normalizer = VolumeNormalizer(player)

        val metadata = Metadata(
            TextInformationFrame("TXXX", "REPLAYGAIN_TRACK_GAIN", listOf("-6.0 dB")),
        )

        normalizer.onTracksChanged(selectedAudioTracks(metadata))

        // 10^(-6/20) = ~0.501
        assertEquals(0.5011872f, lastVolume, 0.01f)
    }

    @Test
    fun assumesNoHeadroomWhenPeakIsMissing() {
        var lastVolume = 1.0f
        val player = createTestPlayer { lastVolume = it }
        val normalizer = VolumeNormalizer(player)

        val metadata = Metadata(
            TextInformationFrame("TXXX", "REPLAYGAIN_TRACK_GAIN", listOf("+3.0 dB")),
        )

        normalizer.onTracksChanged(selectedAudioTracks(metadata))

        assertEquals(1.0f, lastVolume, 0.001f)
    }

    @Test
    fun capsBoostAtTheReportedPeak() {
        assertEquals(1.9382f, normalizationGainDb(ReplayGainInfo(6f, 0.8f)), 0.001f)
        assertEquals(3f, normalizationGainDb(ReplayGainInfo(3f, 0.5f)), 0.001f)
    }

    @Test
    fun resetsVolumeWhenTheSelectedTrackHasNoTags() {
        var lastVolume = 1.0f
        val normalizer = VolumeNormalizer(createTestPlayer { lastVolume = it })

        normalizer.onTracksChanged(selectedAudioTracks(Metadata(
            TextInformationFrame("TXXX", "REPLAYGAIN_TRACK_GAIN", listOf("-6.0 dB")),
        )))
        assertTrue(lastVolume < 1.0f)

        normalizer.onTracksChanged(selectedAudioTracks())
        assertEquals(1.0f, lastVolume, 0.001f)
    }

    @Test
    fun resetsVolumeWhenDisabled() {
        var lastVolume = 1.0f
        val player = createTestPlayer { lastVolume = it }
        val normalizer = VolumeNormalizer(player)

        val metadata = Metadata(
            TextInformationFrame("TXXX", "REPLAYGAIN_TRACK_GAIN", listOf("-10.0 dB")),
        )

        normalizer.onTracksChanged(selectedAudioTracks(metadata))
        assertTrue(lastVolume < 1.0f)

        normalizer.isEnabled = false
        assertEquals(1.0f, lastVolume, 0.001f)

        normalizer.isEnabled = true
        assertEquals(0.3162f, lastVolume, 0.001f)
    }
}
