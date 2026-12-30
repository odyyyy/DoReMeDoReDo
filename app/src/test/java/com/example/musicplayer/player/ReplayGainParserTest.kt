package com.example.musicplayer.player

import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.CommentFrame
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(UnstableApi::class)
class ReplayGainParserTest {

    @Test
    fun parseGainDb_parsesNegativeAndPositiveFloats() {
        assertEquals(-6.5f, ReplayGainParser.parseGainDb("-6.50 dB")!!, 0.001f)
        assertEquals(2.1f, ReplayGainParser.parseGainDb("+2.1 dB")!!, 0.001f)
        assertEquals(-4.5f, ReplayGainParser.parseGainDb("-4.5")!!, 0.001f)
        assertNull(ReplayGainParser.parseGainDb("invalid"))
        assertNull(ReplayGainParser.parseGainDb("NaN dB"))
        assertNull(ReplayGainParser.parsePeak("Infinity"))
    }

    @Test
    fun parseR128Gain_parsesQ78AndFloat() {
        assertEquals(-1.0f, ReplayGainParser.parseR128Gain("-256")!!, 0.001f)
        assertEquals(-5.2f, ReplayGainParser.parseR128Gain("-5.2 dB")!!, 0.001f)
    }

    @Test
    fun parseITunNorm_parsesHexVolume() {
        val iTunNormText = " 0000049C 0000049C 0000185C 0000185C 0002A3C0 0002A3C0 00007FFF 00007FFF 0002A3C0 0002A3C0"
        val info = ReplayGainParser.parseITunNorm(iTunNormText)
        assertNotNull(info)
        assertEquals(-0.7188f, info!!.gainDb!!, 0.01f)
    }

    @Test
    fun soundCheckUsesBothChannelsAndLimitsBoostToTheLargerPeak() {
        val metadata = Metadata(
            InternalFrame("com.apple.iTunes", "iTunNORM",
                "000000FA 000001F4 00000000 00000000 00000000 00000000 00004000 00007000 00000000 00000000"),
        )
        val info = ReplayGainParser.parse(metadata)
        assertEquals(3.0103f, info.gainDb!!, 0.001f)
        assertEquals(0.875f, info.peak!!, 0.001f)
        assertEquals(1.1598f, normalizationGainDb(info), 0.001f)
    }

    @Test
    fun r128UsesReplayGainReferenceAndPrefersTrackOverAlbum() {
        val album = VorbisComment("R128_ALBUM_GAIN", "-2048")
        val track = VorbisComment("R128_TRACK_GAIN", "-2816")
        assertEquals(ReplayGainInfo(-3f), ReplayGainParser.parse(Metadata(album)))
        assertEquals(ReplayGainInfo(-6f), ReplayGainParser.parse(Metadata(track, album)))
    }

    @Test
    fun parse_extractsTrackGainFromID3TextFrame() {
        val metadata = Metadata(
            TextInformationFrame("TXXX", "REPLAYGAIN_TRACK_GAIN", listOf("-5.20 dB")),
            TextInformationFrame("TXXX", "REPLAYGAIN_TRACK_PEAK", listOf("0.987654")),
        )
        val info = ReplayGainParser.parse(metadata)
        assertEquals(-5.20f, info.gainDb!!, 0.001f)
        assertEquals(0.987654f, info.peak!!, 0.0001f)
    }

    @Test
    fun parse_extractsTrackGainFromVorbisComment() {
        val metadata = Metadata(
            VorbisComment("REPLAYGAIN_TRACK_GAIN", "-3.8 dB"),
            VorbisComment("REPLAYGAIN_TRACK_PEAK", "0.95"),
        )
        val info = ReplayGainParser.parse(metadata)
        assertEquals(-3.8f, info.gainDb!!, 0.001f)
        assertEquals(0.95f, info.peak!!, 0.0001f)
    }

    @Test
    fun parse_extractsITunNormFromCommentFrame() {
        val metadata = Metadata(
            CommentFrame("eng", "iTunNORM", " 0000049C 0000049C 0000185C 0000185C 0002A3C0 0002A3C0 00007FFF 00007FFF 0002A3C0 0002A3C0"),
        )
        val info = ReplayGainParser.parse(metadata)
        assertNotNull(info.gainDb)
        assertEquals(-0.7188f, info.gainDb!!, 0.01f)
    }

    @Test
    fun parse_pairsAlbumGainWithAlbumPeakAndIgnoresInvalidDuplicates() {
        val metadata = Metadata(
            VorbisComment("REPLAYGAIN_ALBUM_GAIN", "+5 dB"),
            VorbisComment("REPLAYGAIN_ALBUM_GAIN", "NaN"),
            VorbisComment("REPLAYGAIN_ALBUM_PEAK", "0.9"),
            VorbisComment("REPLAYGAIN_TRACK_PEAK", "0.5"),
        )

        assertEquals(ReplayGainInfo(5f, 0.9f), ReplayGainParser.parse(metadata))
    }

    @Test
    fun parse_readsITunNormFromMp4FreeformMetadata() {
        val metadata = Metadata(
            InternalFrame("com.apple.iTunes", "iTunNORM", "0000049C 0000049C 0000185C 0000185C 0002A3C0 0002A3C0 00007FFF 00007FFF 0002A3C0 0002A3C0"),
        )

        assertEquals(-0.7188f, ReplayGainParser.parse(metadata).gainDb!!, 0.01f)
    }
}
