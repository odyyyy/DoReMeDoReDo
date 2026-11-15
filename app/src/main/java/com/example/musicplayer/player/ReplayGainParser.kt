package com.example.musicplayer.player

import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.CommentFrame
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

        for (i in 0 until metadata.length()) {
            val entry = metadata.get(i)

            when (entry) {
                is TextInformationFrame -> {
                    val desc = entry.description?.uppercase()
                    val value = entry.values.firstOrNull()
                    if (value != null && desc != null) {
                        when (desc) {
                            "REPLAYGAIN_TRACK_GAIN" -> trackGainDb = parseGainDb(value)
                            "REPLAYGAIN_ALBUM_GAIN" -> albumGainDb = parseGainDb(value)
                            "REPLAYGAIN_TRACK_PEAK" -> trackPeak = parsePeak(value)
                        }
                    }
                }
                is VorbisComment -> {
                    val key = entry.key.uppercase()
                    val value = entry.value
                    when (key) {
                        "REPLAYGAIN_TRACK_GAIN" -> trackGainDb = parseGainDb(value)
                        "REPLAYGAIN_ALBUM_GAIN" -> albumGainDb = parseGainDb(value)
                        "REPLAYGAIN_TRACK_PEAK" -> trackPeak = parsePeak(value)
                        "R128_TRACK_GAIN" -> trackGainDb = parseR128Gain(value)
                    }
                }
                is CommentFrame -> {
                    val desc = entry.description
                    if (desc != null && desc.equals("iTunNORM", ignoreCase = true)) {
                        parseITunNorm(entry.text)?.let {
                            if (trackGainDb == null) trackGainDb = it.gainDb
                            if (trackPeak == null) trackPeak = it.peak
                        }
                    }
                }
                else -> {
                    val str = entry.toString()
                    val upperStr = str.uppercase()
                    if (upperStr.contains("ITUNNORM")) {
                        parseITunNormFromGenericString(str)?.let {
                            if (trackGainDb == null) trackGainDb = it.gainDb
                            if (trackPeak == null) trackPeak = it.peak
                        }
                    } else if (upperStr.contains("REPLAYGAIN_TRACK_GAIN")) {
                        parseGainFromGenericString(str)?.let { trackGainDb = it }
                    } else if (upperStr.contains("REPLAYGAIN_TRACK_PEAK")) {
                        parsePeakFromGenericString(str)?.let { trackPeak = it }
                    }
                }
            }
        }

        return ReplayGainInfo(
            gainDb = trackGainDb ?: albumGainDb,
            peak = trackPeak,
        )
    }

    fun parseGainDb(raw: String): Float? {
        val trimmed = raw.trim().lowercase()
            .removeSuffix("db")
            .trim()
        return trimmed.toFloatOrNull()
    }

    fun parsePeak(raw: String): Float? {
        return raw.trim().toFloatOrNull()
    }

    fun parseR128Gain(raw: String): Float? {
        val trimmed = raw.trim().lowercase().removeSuffix("db").trim()
        val floatVal = trimmed.toFloatOrNull() ?: return null
        return if (trimmed.contains('.')) {
            floatVal
        } else {
            floatVal / 256.0f
        }
    }

    fun parseITunNorm(text: String): ReplayGainInfo? {
        val parts = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (parts.size < 10) return null
        val volumeVal = parts[0].toLongOrNull(16) ?: parts[1].toLongOrNull(16) ?: return null
        if (volumeVal <= 0) return null
        val gainDb = (-10.0 * log10(volumeVal.toDouble() / 1000.0)).toFloat()
        return ReplayGainInfo(gainDb = gainDb, peak = null)
    }

    private fun parseITunNormFromGenericString(str: String): ReplayGainInfo? {
        val regex = Regex("([0-9A-Fa-f]{8}(?:\\s+[0-9A-Fa-f]{8}){9})")
        val match = regex.find(str) ?: return null
        return parseITunNorm(match.value)
    }

    private fun parseGainFromGenericString(str: String): Float? {
        val regex = Regex("REPLAYGAIN_TRACK_GAIN[=:]\\s*([+-]?\\d+(?:\\.\\d+)?)\\s*(?:dB)?", RegexOption.IGNORE_CASE)
        val match = regex.find(str) ?: return null
        return match.groupValues[1].toFloatOrNull()
    }

    private fun parsePeakFromGenericString(str: String): Float? {
        val regex = Regex("REPLAYGAIN_TRACK_PEAK[=:]\\s*([+-]?\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
        val match = regex.find(str) ?: return null
        return match.groupValues[1].toFloatOrNull()
    }
}
