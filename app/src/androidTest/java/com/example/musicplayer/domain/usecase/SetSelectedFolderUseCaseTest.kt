package com.example.musicplayer.domain.usecase

import android.content.ContentResolver
import android.content.ContextWrapper
import android.net.Uri
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.data.repository.FolderRepositoryImpl
import com.example.musicplayer.data.repository.SettingsRepositoryImpl
import com.example.musicplayer.domain.model.LastPlaybackState
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetSelectedFolderUseCaseTest {
    @Test
    fun positionWritesDoNotProbeFolderAndExplicitRefreshDoes() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val calls = AtomicInteger()
        val context = object : ContextWrapper(app) {
            override fun getContentResolver(): ContentResolver {
                calls.incrementAndGet()
                return super.getContentResolver()
            }
        }
        val file = File(app.cacheDir, "access-${System.nanoTime()}.preferences_pb")
        val storeJob = Job()
        val store = PreferenceDataStoreFactory.create(
            scope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + storeJob),
            produceFile = { file },
        )
        val repository = FolderRepositoryImpl(context, store)
        val settings = SettingsRepositoryImpl(store)
        val folderUpdates = Channel<Unit>(Channel.UNLIMITED)
        val gainUpdates = Channel<Boolean>(Channel.UNLIMITED)
        val uri = Uri.parse("content://test.documents/tree/Music")
        val folders = launch(start = CoroutineStart.LAZY) {
            repository.selectedFolder.collect { folderUpdates.send(Unit) }
        }
        val gain = launch(start = CoroutineStart.LAZY) {
            settings.isVolumeNormalizationEnabled.collect { gainUpdates.send(it) }
        }
        try {
            val started = android.os.SystemClock.elapsedRealtime()
            fun mark(stage: String) {
                val elapsed = android.os.SystemClock.elapsedRealtime() - started
                android.util.Log.i("FolderAccessTest", "$stage at ${elapsed}ms")
            }
            withTimeout(5_000) {
                mark("start")
                repository.setSelectedFolder(uri, "Music")
                mark("selected")
                folders.start()
                gain.start()
                folderUpdates.receive()
                assertTrue(gainUpdates.receive())
                mark("initial emissions")
                val beforeWrites = calls.get()
                repeat(3) { settings.setLastPlaybackState(LastPlaybackState("track", it.toLong())) }
                mark("position writes")
                assertEquals(null, withTimeoutOrNull(300) { folderUpdates.receive() })
                assertEquals(null, gainUpdates.tryReceive().getOrNull())
                assertEquals(beforeWrites, calls.get())

                mark("quiet window complete")
                repository.refreshSelectedFolderAccess()
                folderUpdates.receive()
                assertTrue(calls.get() > beforeWrites)
                mark("access refreshed")

                repository.setSelectedFolder(uri, "Music")
                folderUpdates.receive()
                mark("folder reselected")
                settings.setVolumeNormalizationEnabled(false)
                assertFalse(gainUpdates.receive())
                mark("gain received")
            }
        } finally {
            folders.cancelAndJoin()
            gain.cancelAndJoin()
            storeJob.cancelAndJoin()
            file.delete()
        }
        Unit
    }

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
            assertFalse(saved.canRead)
            val inaccessible = Uri.parse("content://test.documents/tree/Other")
            assertFalse(withContext(Dispatchers.Main) { select(inaccessible) })
            assertEquals(saved, repository.selectedFolder.first())
        } finally {
            job.cancelAndJoin()
            file.delete()
        }
        Unit
    }
}
