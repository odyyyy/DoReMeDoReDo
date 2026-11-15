package com.example.musicplayer.domain.repository

import kotlinx.coroutines.flow.Flow

/**
 * Repository for managing application playback and general settings.
 */
interface SettingsRepository {
    /**
     * Observable state indicating whether volume normalization (equal volume balance
     * across all tracks) is enabled.
     */
    val isVolumeNormalizationEnabled: Flow<Boolean>

    /**
     * Toggles or sets volume normalization.
     */
    suspend fun setVolumeNormalizationEnabled(enabled: Boolean)
}
