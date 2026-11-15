package com.example.musicplayer.player

import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlin.math.pow

/**
 * Normalizes audio volume across playback items to maintain a consistent volume balance.
 *
 * Integrates ReplayGain (ID3/Vorbis tags, R128, iTunNORM) with Android's [LoudnessEnhancer]
 * audio effect on the player's audio session ID. When a track carries ReplayGain metadata,
 * player volume and target gain are dynamically adjusted to target standard loudness (-14 LUFS / 89 dB SPL).
 * For tracks without metadata, [LoudnessEnhancer] provides fallback loudness leveling.
 */
@UnstableApi
class VolumeNormalizer(
    private val player: Player,
) {
    private companion object {
        private const val TAG = "VolumeNormalizer"
        /** Default target gain (+2.5 dB in mB) for tracks without ReplayGain tags. */
        private const val DEFAULT_TARGET_GAIN_MB = 250
    }

    var isEnabled: Boolean = true
        set(value) {
            field = value
            applyNormalizerState()
        }

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var currentReplayGain: ReplayGainInfo? = null

    /**
     * Updates the audio session ID when ExoPlayer notifies an audio session ID change.
     */
    fun onAudioSessionIdChanged(audioSessionId: Int) {
        if (currentSessionId == audioSessionId) return
        currentSessionId = audioSessionId
        setupLoudnessEnhancer(audioSessionId)
    }

    /**
     * Resets item-specific metadata state on track transition.
     */
    fun onMediaItemTransition(mediaItem: MediaItem?) {
        currentReplayGain = null
        applyNormalizerState()
    }

    /**
     * Parses metadata emitted during playback and applies volume normalization.
     */
    fun onMetadata(metadata: Metadata) {
        val parsed = ReplayGainParser.parse(metadata)
        if (parsed.gainDb != null || parsed.peak != null) {
            currentReplayGain = parsed
            applyNormalizerState()
        }
    }

    private fun setupLoudnessEnhancer(audioSessionId: Int) {
        releaseLoudnessEnhancer()
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId == 0) return

        runCatching {
            val enhancer = LoudnessEnhancer(audioSessionId)
            enhancer.enabled = isEnabled
            loudnessEnhancer = enhancer
            applyNormalizerState()
        }.onFailure { e ->
            Log.w(TAG, "LoudnessEnhancer initialization failed: ${e.message}")
            loudnessEnhancer = null
        }
    }

    private fun applyNormalizerState() {
        val enhancer = loudnessEnhancer

        if (!isEnabled) {
            runCatching { enhancer?.enabled = false }
            player.volume = 1.0f
            return
        }

        val gainInfo = currentReplayGain
        if (gainInfo?.gainDb != null) {
            val gainDb = gainInfo.gainDb
            val peak = gainInfo.peak ?: 1.0f

            // Calculate linear gain multiplier: 10^(gainDb / 20)
            val rawLinearGain = 10.0f.pow(gainDb / 20.0f)
            val maxLinear = if (peak > 0f) 1.0f / peak else 1.0f
            val targetLinear = minOf(rawLinearGain, maxLinear)

            if (targetLinear <= 1.0f) {
                // Attenuate loud track via player volume
                player.volume = targetLinear.coerceIn(0.05f, 1.0f)
                runCatching {
                    enhancer?.setTargetGain(0)
                    enhancer?.enabled = true
                }
            } else {
                // Boost quiet track up to 1.0, and pass remaining gain to LoudnessEnhancer
                player.volume = 1.0f
                val extraGainDb = gainDb.coerceAtLeast(0f)
                val gainmB = (extraGainDb * 100f).toInt()
                runCatching {
                    enhancer?.setTargetGain(gainmB)
                    enhancer?.enabled = true
                }
            }
        } else {
            // Fallback for tracks without ReplayGain tags
            player.volume = 1.0f
            runCatching {
                enhancer?.setTargetGain(DEFAULT_TARGET_GAIN_MB)
                enhancer?.enabled = true
            }
        }
    }

    /**
     * Releases any active AudioFX resources.
     */
    fun release() {
        releaseLoudnessEnhancer()
    }

    private fun releaseLoudnessEnhancer() {
        loudnessEnhancer?.let { enhancer ->
            runCatching {
                enhancer.enabled = false
                enhancer.release()
            }
        }
        loudnessEnhancer = null
    }
}
