package com.example.musicplayer.player

import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.CommentFrame
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import kotlin.math.log10

/**
 * ReplayGain and loudness normalization metadata extracted from an audio track.
 *
 * @property gainDb Track or album volume gain in decibels, e.g. `-6.5f` or `+2.0f`.
 * @property peak Peak sample amplitude (0.0 .. 1.0 or higher), or `null` if unknown.
 */
data class ReplayGainInfo(
    val gainDb: Float?,
    val peak: Float? = null,
)

/**
 * Parser for ReplayGain (ID3 TXXX, Vorbis comments), R128 track gain, and iTunes
 * iTunNORM metadata entries emitted by Media3 during playback.
 */
@UnstableApi
object ReplayGainParser {

    /**
     * Parses all metadata frames in [metadata] and returns the most specific
     * [ReplayGainInfo] available (track gain preferred over album gain).
     */
    fun parse(metadata: Metadata): ReplayGainInfo {
        var trackGainDb: Float? = null
        var albumGainDb: Float? = null
        var trackPeak: Float? = null
        var albumPeak: Float? = null
        var r128GainDb: Float? = null
        var iTunesGainDb: Float? = null

        for (i in 0 until metadata.length()) {
            val (key, value) = when (val entry = metadata.get(i)) {
                is TextInformationFrame -> entry.description to entry.values.firstOrNull()
                is VorbisComment -> entry.key to entry.value
                is CommentFrame -> entry.description to entry.text
                is InternalFrame -> entry.description to entry.text
                else -> continue
            }
            if (value == null) continue
            when (key?.uppercase()) {
                "REPLAYGAIN_TRACK_GAIN" -> parseGainDb(value)?.let { trackGainDb = it }
                "REPLAYGAIN_ALBUM_GAIN" -> parseGainDb(value)?.let { albumGainDb = it }
                "REPLAYGAIN_TRACK_PEAK" -> parsePeak(value)?.let { trackPeak = it }
                "REPLAYGAIN_ALBUM_PEAK" -> parsePeak(value)?.let { albumPeak = it }
                "R128_TRACK_GAIN" -> parseR128Gain(value)?.let { r128GainDb = it }
                "ITUNNORM" -> parseITunNorm(value)?.let { iTunesGainDb = it.gainDb }
            }
        }

        return when {
            trackGainDb != null -> ReplayGainInfo(trackGainDb, trackPeak ?: albumPeak)
            r128GainDb != null -> ReplayGainInfo(r128GainDb, trackPeak ?: albumPeak)
            albumGainDb != null -> ReplayGainInfo(albumGainDb, albumPeak ?: trackPeak)
            else -> ReplayGainInfo(iTunesGainDb, trackPeak ?: albumPeak)
        }
    }

    fun parseGainDb(raw: String): Float? {
        val trimmed = raw.trim().lowercase()
            .removeSuffix("db")
            .trim()
        return trimmed.toFloatOrNull()?.takeIf { it.isFinite() }
    }

    fun parsePeak(raw: String): Float? {
        return raw.trim().toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
    }

    fun parseR128Gain(raw: String): Float? {
        val trimmed = raw.trim().lowercase()
        if (trimmed.endsWith("db") || trimmed.contains('.')) return parseGainDb(trimmed)
        return trimmed.toIntOrNull()?.takeIf { it in Short.MIN_VALUE..Short.MAX_VALUE }?.div(256f)
    }

    fun parseITunNorm(text: String): ReplayGainInfo? {
        val parts = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (parts.size < 10) return null
        val volumeVal = parts[0].toLongOrNull(16) ?: parts[1].toLongOrNull(16) ?: return null
        if (volumeVal <= 0) return null
        val gainDb = (-10.0 * log10(volumeVal.toDouble() / 1000.0)).toFloat()
        return ReplayGainInfo(gainDb = gainDb, peak = null)
    }

}
