package com.example.musicplayer.domain.repository

import android.net.Uri
import com.example.musicplayer.domain.model.SelectedFolder
import kotlinx.coroutines.flow.Flow

/**
 * Repository managing selected music folder preferences and SAF permissions.
 */
interface FolderRepository {
    /** The service supplies a snapshot of the playlist, including paused items. */
    fun setQueueUsage(check: (String) -> Boolean)
    suspend fun releaseUnused()

    /**
     * Emits the currently selected folder, or null if no folder has been selected.
     */
    val selectedFolder: Flow<SelectedFolder?>

    /** Requests a fresh access check for the current selection. */
    fun refreshSelectedFolderAccess() = Unit

    /**
     * Persists read permissions for the given tree [uri] (if supported) and saves it with [displayName].
     *
     * @return True if read permission is valid after saving.
     */
    suspend fun setSelectedFolder(uri: Uri, displayName: String): Boolean

    /**
     * Clears any saved folder selection preferences.
     */
    suspend fun clearSelectedFolder()

    /**
     * Checks whether the system holds a persisted read grant.
     */
    fun hasValidPermission(uriString: String): Boolean
}
