package com.example.musicplayer.player

import androidx.media3.common.Metadata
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

    @Test
    fun appliesAttenuatedVolumeForLoudTrack() {
        var lastVolume = 1.0f
        val player = createTestPlayer { lastVolume = it }
        val normalizer = VolumeNormalizer(player)

        val metadata = Metadata(
            TextInformationFrame("TXXX", "REPLAYGAIN_TRACK_GAIN", listOf("-6.0 dB")),
        )

        normalizer.onMetadata(metadata)

        // 10^(-6/20) = ~0.501
        assertEquals(0.5011872f, lastVolume, 0.01f)
    }

    @Test
    fun appliesFullVolumeForQuietTrackWithBoost() {
        var lastVolume = 1.0f
        val player = createTestPlayer { lastVolume = it }
        val normalizer = VolumeNormalizer(player)

        val metadata = Metadata(
            TextInformationFrame("TXXX", "REPLAYGAIN_TRACK_GAIN", listOf("+3.0 dB")),
        )

        normalizer.onMetadata(metadata)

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

        normalizer.onMetadata(metadata)
        assertTrue(lastVolume < 1.0f)

        normalizer.isEnabled = false
        assertEquals(1.0f, lastVolume, 0.001f)
    }
}
