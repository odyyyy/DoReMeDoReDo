package com.example.musicplayer.domain.usecase

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.musicplayer.domain.repository.FolderRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Persists user selection of a music folder URI and its display name.
 */
class SetSelectedFolderUseCase @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val folderRepository: FolderRepository,
    private val ioDispatcher: CoroutineDispatcher,
) {
    // Keep a slow earlier lookup from overwriting a newer selection.
    private val selectionMutex = Mutex()

    suspend operator fun invoke(uri: Uri): Boolean = selectionMutex.withLock {
        withContext(ioDispatcher) { selectFolder(uri) }
    }

    private suspend fun selectFolder(uri: Uri): Boolean {
        val displayName = try {
            DocumentFile.fromTreeUri(context, uri)?.name ?: uri.lastPathSegment ?: "Selected Folder"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            uri.lastPathSegment ?: "Selected Folder"
        }
        currentCoroutineContext().ensureActive()
        return folderRepository.setSelectedFolder(uri, displayName)
    }

    suspend fun clearFolder() {
        selectionMutex.withLock { folderRepository.clearSelectedFolder() }
    }
}
