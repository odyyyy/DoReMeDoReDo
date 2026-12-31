package com.example.musicplayer.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.musicplayer.domain.model.LastPlaybackState
import com.example.musicplayer.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SettingsRepository {

    private companion object {
        val KEY_COMPACT_ALBUM = booleanPreferencesKey("compact_album_layout")
        val KEY_STARTUP_ANIMATION = booleanPreferencesKey("startup_animation_enabled")
        val KEY_VOLUME_NORMALIZATION = booleanPreferencesKey("volume_normalization_enabled")
        val KEY_LAST_TRACK_URI = stringPreferencesKey("last_playback_track_uri")
        val KEY_LAST_POSITION_MS = longPreferencesKey("last_playback_position_ms")
    }

    override val compactAlbumLayout: Flow<Boolean> = dataStore.data
        .map { it[KEY_COMPACT_ALBUM] ?: false }
        .catch { error ->
            if (error !is java.io.IOException) throw error
            emit(false)
        }
        .distinctUntilChanged()

    override suspend fun setCompactAlbumLayout(compact: Boolean) {
        dataStore.edit { it[KEY_COMPACT_ALBUM] = compact }
    }

    override val isStartupAnimationEnabled: Flow<Boolean> = dataStore.data
        .map { it[KEY_STARTUP_ANIMATION] ?: true }
        .catch { error ->
            if (error !is java.io.IOException) throw error
            emit(false)
        }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override suspend fun setStartupAnimationEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_STARTUP_ANIMATION] = enabled }
    }

    override val isVolumeNormalizationEnabled: Flow<Boolean> = dataStore.data
        .map { prefs -> prefs[KEY_VOLUME_NORMALIZATION] ?: true }
        .catch { emit(true) }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override suspend fun setVolumeNormalizationEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_VOLUME_NORMALIZATION] = enabled
        }
    }

    override val lastPlaybackState: Flow<LastPlaybackState?> = dataStore.data
        .map { prefs ->
            val trackUri = prefs[KEY_LAST_TRACK_URI] ?: return@map null
            LastPlaybackState(
                trackUri = trackUri,
                positionMs = prefs[KEY_LAST_POSITION_MS] ?: 0L,
            )
        }
        .catch { emit(null) }
        .distinctUntilChanged()
        .flowOn(ioDispatcher)

    override suspend fun setLastPlaybackState(state: LastPlaybackState?) {
        dataStore.edit { prefs ->
            if (state == null) {
                prefs.remove(KEY_LAST_TRACK_URI)
                prefs.remove(KEY_LAST_POSITION_MS)
            } else {
                prefs[KEY_LAST_TRACK_URI] = state.trackUri
                prefs[KEY_LAST_POSITION_MS] = state.positionMs
            }
        }
    }
}
