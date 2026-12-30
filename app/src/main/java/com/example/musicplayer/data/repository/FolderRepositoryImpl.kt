package com.example.musicplayer.data.repository

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import androidx.documentfile.provider.DocumentFile
import com.example.musicplayer.domain.model.SelectedFolder
import com.example.musicplayer.domain.repository.FolderRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FolderRepositoryImpl @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val dataStore: DataStore<Preferences>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : FolderRepository {

    private companion object {
        val RETIRED = stringSetPreferencesKey("retired_music_folders")
        val KEY_FOLDER_URI = stringPreferencesKey("selected_folder_uri")
        val KEY_FOLDER_NAME = stringPreferencesKey("selected_folder_name")
    }

    private val permissionRevision = MutableStateFlow(0L)

    override fun refreshSelectedFolderAccess() {
        permissionRevision.update { it + 1 }
    }

    override val selectedFolder: Flow<SelectedFolder?> = dataStore.data
        .map { prefs -> prefs[KEY_FOLDER_URI] to prefs[KEY_FOLDER_NAME] }
        .distinctUntilChanged()
        .combine(permissionRevision) { (uriStr, nameStr), _ ->
            if (!uriStr.isNullOrBlank() && !nameStr.isNullOrBlank()) {
                val hasAccess = hasValidPermission(uriStr)
                SelectedFolder(
                    uri = uriStr,
                    displayName = nameStr,
                    isAccessPersisted = hasAccess,
                    canRead = canRead(uriStr.toUri()),
                )
            } else {
                null
            }
        }
        .flowOn(ioDispatcher)
        .retryWhen { cause, _ ->
            if (cause !is java.io.IOException) throw cause
            val failedRevision = permissionRevision.value
            emit(null)
            // Resume on an explicit refresh or picker result, without polling.
            permissionRevision.first { it != failedRevision }
            true
        }

    private val grantMutex = Mutex()
    @Volatile private var queueUses: (String) -> Boolean = { false }

    override fun setQueueUsage(check: (String) -> Boolean) {
        queueUses = check
    }

    override suspend fun setSelectedFolder(uri: Uri, displayName: String): Boolean =
        withContext(ioDispatcher) {
            grantMutex.withLock {
                val previous = dataStore.data.first()[KEY_FOLDER_URI]
                val held = hasValidPermission(uri.toString())
                if (!held) {
                    try {
                        context.contentResolver.takePersistableUriPermission(
                            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    } catch (_: SecurityException) {
                        // Some providers only offer the temporary picker grant.
                    } catch (_: IllegalArgumentException) {
                        // The document provider may have disappeared.
                    }
                }
                val readable = canRead(uri)
                val persisted = hasValidPermission(uri.toString())
                if (!readable && previous != null) {
                    if (!held && persisted && previous != uri.toString()) release(uri)
                    refreshSelectedFolderAccess()
                    return@withLock false
                }
                try {
                    dataStore.edit { prefs ->
                        val retired = prefs[RETIRED].orEmpty() + listOfNotNull(previous)
                        prefs[RETIRED] = retired - uri.toString()
                        prefs[KEY_FOLDER_URI] = uri.toString()
                        prefs[KEY_FOLDER_NAME] = displayName
                    }
                } catch (e: Exception) {
                    if (!held && persisted && previous != uri.toString()) release(uri)
                    throw e
                }
                refreshSelectedFolderAccess()
                readable
            }
        }

    override suspend fun clearSelectedFolder() {
        grantMutex.withLock {
            dataStore.edit { prefs ->
                prefs[KEY_FOLDER_URI]?.let { prefs[RETIRED] = prefs[RETIRED].orEmpty() + it }
                prefs.remove(KEY_FOLDER_URI)
                prefs.remove(KEY_FOLDER_NAME)
            }
        }
        releaseUnused()
    }

    override suspend fun releaseUnused() = withContext(ioDispatcher) {
        grantMutex.withLock {
            try {
                val prefs = dataStore.data.first()
                val retired = prefs[RETIRED].orEmpty()
                if (retired.isEmpty()) return@withLock
                val removed = retired.filter { tree ->
                    tree != prefs[KEY_FOLDER_URI] && !queueUses(tree) && release(tree.toUri())
                }
                if (removed.isNotEmpty()) dataStore.edit { it[RETIRED] = retired - removed.toSet() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("FolderRepository", "Will retry folder permission cleanup")
            }
        }
    }

    private fun release(uri: Uri): Boolean = try {
        context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        true
    } catch (_: SecurityException) {
        !hasValidPermission(uri.toString())
    }

    override fun hasValidPermission(uriString: String): Boolean = try {
        context.contentResolver.persistedUriPermissions.any {
            it.isReadPermission && it.uri.toString() == uriString
        }
    } catch (_: RuntimeException) {
        false
    }

    private fun canRead(uri: Uri): Boolean = try {
        DocumentFile.fromTreeUri(context, uri)?.let { it.exists() && it.canRead() } == true
    } catch (_: Exception) {
        false
    }
}
