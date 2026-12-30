package com.example.musicplayer.player

import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import kotlin.math.log10
import kotlin.math.pow

/** Applies gain from the selected audio format's loudness tags. */
@UnstableApi
class VolumeNormalizer(
    private val player: Player,
) {
    private companion object {
        private const val TAG = "VolumeNormalizer"
    }

    var isEnabled: Boolean = true
        set(value) {
            if (field == value) return
            field = value
            applyNormalizerState()
        }

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var gainDb: Float = 0f

    fun onAudioSessionIdChanged(audioSessionId: Int) {
        if (currentSessionId == audioSessionId) return
        currentSessionId = audioSessionId
        release()
        applyNormalizerState()
    }

    fun onTracksChanged(tracks: Tracks) {
        val audioGroup = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
        val selectedIndex = audioGroup?.let { group ->
            (0 until group.length).firstOrNull { group.isTrackSelected(it) }
        }
        val metadata = selectedIndex?.let { audioGroup.getTrackFormat(it).metadata }
        val newGainDb = normalizationGainDb(metadata?.let(ReplayGainParser::parse))
        if (gainDb == newGainDb) return
        gainDb = newGainDb
        applyNormalizerState()
    }

    private fun applyNormalizerState() {
        val effectiveGainDb = if (isEnabled) gainDb else 0f
        player.volume = 10f.pow(effectiveGainDb.coerceAtMost(0f) / 20f)

        // Round boosts toward zero so the effect never exceeds the peak limit.
        val boostMb = (effectiveGainDb.coerceAtLeast(0f) * 100f).toInt()
        if (currentSessionId == C.AUDIO_SESSION_ID_UNSET) return
        if (boostMb == 0 && loudnessEnhancer == null) return
        runCatching {
            val enhancer = loudnessEnhancer ?: LoudnessEnhancer(currentSessionId).also {
                loudnessEnhancer = it
            }
            if (boostMb > 0) enhancer.setTargetGain(boostMb)
            val status = enhancer.setEnabled(boostMb > 0)
            check(status == LoudnessEnhancer.SUCCESS) { "Loudness effect status: $status" }
        }.onFailure {
            // A failed update can leave the previous track's boost active.
            Log.w(TAG, "Could not apply loudness effect", it)
            release()
        }
    }

    fun release() {
        val enhancer = loudnessEnhancer ?: return
        loudnessEnhancer = null
        runCatching { enhancer.release() }
            .onFailure { Log.w(TAG, "Could not release loudness effect", it) }
    }
}

internal fun normalizationGainDb(info: ReplayGainInfo?): Float {
    val gainDb = info?.gainDb?.takeIf { it.isFinite() } ?: return 0f
    // Assume full-scale peaks when the file does not report headroom.
    val peak = info.peak?.takeIf { it.isFinite() && it > 0f } ?: 1f
    return minOf(gainDb, -20f * log10(peak))
}
