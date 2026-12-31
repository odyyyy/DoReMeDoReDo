package com.example.musicplayer.domain.repository

import com.example.musicplayer.domain.model.LastPlaybackState
import kotlinx.coroutines.flow.Flow

/**
 * Repository for managing application playback and general settings.
 */
interface SettingsRepository {
    val compactAlbumLayout: Flow<Boolean>
    suspend fun setCompactAlbumLayout(compact: Boolean)

    val isStartupAnimationEnabled: Flow<Boolean>
    suspend fun setStartupAnimationEnabled(enabled: Boolean)

    /** Whether playback applies volume adjustments from loudness tags. */
    val isVolumeNormalizationEnabled: Flow<Boolean>

    /**
     * Toggles or sets volume normalization.
     */
    suspend fun setVolumeNormalizationEnabled(enabled: Boolean)

    /**
     * The track and position to restore on the next launch, or `null` when
     * nothing has been played yet or the queue was cleared.
     */
    val lastPlaybackState: Flow<LastPlaybackState?>

    /**
     * Persists the playback state to restore on the next launch, or clears it
     * when [state] is `null`.
     */
    suspend fun setLastPlaybackState(state: LastPlaybackState?)
}
