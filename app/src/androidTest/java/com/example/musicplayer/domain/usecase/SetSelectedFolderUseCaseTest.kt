package com.example.musicplayer.domain.usecase

import android.content.ContentResolver
import android.content.ContextWrapper
import android.net.Uri
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.data.repository.FolderRepositoryImpl
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetSelectedFolderUseCaseTest {
    @Test
    fun deniedProviderRunsOffMainAndPreservesFallbackSelection() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val calls = AtomicInteger()
        val denied = object : ContextWrapper(app) {
            override fun getContentResolver(): ContentResolver {
                assertFalse("Provider access on Main", Looper.myLooper() == Looper.getMainLooper())
                calls.incrementAndGet()
                // The synthetic authority has no provider or persistable grant.
                return super.getContentResolver()
            }
        }
        val file = File(app.cacheDir, "selection-${System.nanoTime()}.preferences_pb")
        val job = Job()
        try {
            val store = PreferenceDataStoreFactory.create(
                scope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + job),
                produceFile = { file },
            )
            val repository = FolderRepositoryImpl(denied, store)
            val select = SetSelectedFolderUseCase(denied, repository, Dispatchers.IO)
            val uri = Uri.parse("content://test.documents/tree/Music")
            assertFalse(withContext(Dispatchers.Main) { select(uri) })
            assertTrue(calls.get() >= 3)
            val saved = requireNotNull(repository.selectedFolder.first())
            assertEquals(uri.toString(), saved.uri)
            assertEquals("Music", saved.displayName)
            assertFalse(saved.isAccessPersisted)
        } finally {
            job.cancelAndJoin()
            file.delete()
        }
        Unit
    }
}
