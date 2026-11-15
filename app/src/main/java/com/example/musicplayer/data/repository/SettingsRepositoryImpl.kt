package com.example.musicplayer.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.example.musicplayer.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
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
        val KEY_VOLUME_NORMALIZATION = booleanPreferencesKey("volume_normalization_enabled")
    }

    override val isVolumeNormalizationEnabled: Flow<Boolean> = dataStore.data
        .map { prefs -> prefs[KEY_VOLUME_NORMALIZATION] ?: true }
        .flowOn(ioDispatcher)
        .catch { emit(true) }

    override suspend fun setVolumeNormalizationEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_VOLUME_NORMALIZATION] = enabled
        }
    }
}
