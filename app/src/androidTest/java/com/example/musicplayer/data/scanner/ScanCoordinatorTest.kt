package com.example.musicplayer.data.scanner

import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.musicplayer.core.messages.UserMessageBus
import com.example.musicplayer.data.database.AppDatabase
import com.example.musicplayer.data.artwork.ArtworkStore
import com.example.musicplayer.data.database.TrackDao
import com.example.musicplayer.data.database.TrackEntity
import com.example.musicplayer.data.repository.TrackRepository
import com.example.musicplayer.data.repository.TrackRepositoryImpl
import com.example.musicplayer.domain.model.CompletedScan
import com.example.musicplayer.domain.model.DiscoveredAudioFile
import com.example.musicplayer.domain.model.LastPlaybackState
import com.example.musicplayer.domain.model.SelectedFolder
import com.example.musicplayer.domain.model.TrackArtwork
import com.example.musicplayer.domain.model.TrackMetadata
import com.example.musicplayer.domain.repository.FolderRepository
import com.example.musicplayer.domain.repository.ScanStatusRepository
import com.example.musicplayer.domain.repository.SettingsRepository
import com.example.musicplayer.domain.usecase.GetAlbumsUseCase
import com.example.musicplayer.domain.usecase.GetSelectedFolderUseCase
import com.example.musicplayer.domain.usecase.GetTracksUseCase
import com.example.musicplayer.domain.usecase.ScanMusicFolderUseCase
import com.example.musicplayer.domain.usecase.SetSelectedFolderUseCase
import com.example.musicplayer.player.PlayerController
import com.example.musicplayer.presentation.library.LibraryUiState
import com.example.musicplayer.presentation.library.LibraryViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies Task 8: connecting folder scanning to Room with safe rescanning.
 *
 * Runs against a real in-memory SQLite database with fake discovery and
 * metadata steps, so the reconciliation rules are exercised end to end:
 * duplicates, added/changed/removed files, and the guarantee that a failed
 * scan never wipes existing records.
 */
@RunWith(AndroidJUnit4::class)
class ScanCoordinatorTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private lateinit var database: AppDatabase
    private lateinit var dao: TrackDao
    private lateinit var repository: TrackRepository

    private val metadata = FakeMetadataExtraction()

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        dao = database.trackDao()
        repository = TrackRepositoryImpl(dao)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun confirmingTheSameFolderRetriesItsFailedScanAutomatically() = runBlocking {
        val status = FakeScanStatusRepository()
        val discovery = FakeDiscovery(ScanResult.Failure(FOLDER, IllegalStateException(), "Offline"))
        val scanner = coordinator(discovery, scanStatus = status)
        scanner.scanFolder(FOLDER)

        val folder = SelectedFolder(FOLDER.toString(), "Music", canRead = true, isAccessPersisted = true)
        val folders = object : FolderRepository {
            override val selectedFolder = MutableStateFlow<SelectedFolder?>(folder)
            override fun setQueueUsage(check: (String) -> Boolean) = Unit
            override suspend fun releaseUnused() = Unit
            override fun hasValidPermission(uriString: String) = true
            override suspend fun clearSelectedFolder() { selectedFolder.value = null }
            override suspend fun setSelectedFolder(uri: Uri, displayName: String): Boolean {
                selectedFolder.value = folder
                return true
            }
        }
        val settings = object : SettingsRepository {
            override val compactAlbumLayout = flowOf(false)
            override suspend fun setCompactAlbumLayout(compact: Boolean) = Unit
            override val isStartupAnimationEnabled = flowOf(true)
            override suspend fun setStartupAnimationEnabled(enabled: Boolean) = Unit
            override val isVolumeNormalizationEnabled = flowOf(true)
            override val lastPlaybackState = flowOf(null)
            override suspend fun setVolumeNormalizationEnabled(enabled: Boolean) = Unit
            override suspend fun setLastPlaybackState(state: LastPlaybackState?) = Unit
        }
        val store = ViewModelStore()
        val viewModel = withContext(Dispatchers.Main) {
            val messages = UserMessageBus()
            val tracks = GetTracksUseCase(repository)
            LibraryViewModel(
                getSelectedFolderUseCase = GetSelectedFolderUseCase(folders),
                setSelectedFolderUseCase = SetSelectedFolderUseCase(context, folders, Dispatchers.IO),
                scanMusicFolderUseCase = ScanMusicFolderUseCase(scanner),
                scanStatusRepository = status,
                folderRepository = folders,
                getTracksUseCase = tracks,
                getAlbumsUseCase = GetAlbumsUseCase(tracks),
                playerController = PlayerController(context, messages),
                settingsRepository = settings,
                userMessages = messages,
            ).also { store.put("library", it) }
        }

        try {
            withTimeout(5_000) {
                viewModel.uiState.first { (it as? LibraryUiState.Ready)?.failure != null }
                discovery.result = success(file("a.mp3"))
                withContext(Dispatchers.Main) { viewModel.onFolderSelected(FOLDER) }
                viewModel.uiState.first { (it as? LibraryUiState.Ready)?.scanState is ScanState.Completed }
            }
            assertEquals(2, discovery.calls)
            assertEquals(1, dao.count())
        } finally {
            withContext(Dispatchers.Main) { store.clear() }
        }
    }

    @Test
    fun firstScan_populatesDatabase() = runBlocking {
        val coordinator = coordinator(FakeDiscovery(success(file("a.mp3"), file("b.mp3"), file("c.mp3"))))

        val outcome = coordinator.scanFolder(FOLDER)

        val completed = (outcome as ScanOutcome.Executed).state as ScanState.Completed
        assertEquals(ScanPersistence(added = 3, updated = 0, unchanged = 0, removed = 0), completed.persistence)
        assertEquals(3, completed.summary.audioFileCount)
        assertEquals(3, completed.summary.totalFilesScanned)
        assertEquals(3, dao.count())
        assertEquals("a", dao.getByFolder(PARENT).first { it.uri.endsWith("a.mp3") }.title)
        assertTrue(coordinator.scanState.value is ScanState.Completed)
    }

    @Test
    fun queueArtworkLookupBatchesIdsAndClearsRemovedCovers() = runBlocking {
        val coordinator = coordinator(FakeDiscovery(success(file("a.mp3"), file("b.mp3"))))
        coordinator.scanFolder(FOLDER)
        val rows = dao.getAll().sortedBy { it.uri }
        val queued = rows.first().copy(artworkUri = "thumbnail", fullArtworkUri = "full")
        dao.upsert(queued)
        val ids = (0 until 900).mapTo(linkedSetOf()) { "missing-$it" }
        ids += queued.uri
        val tracks = GetTracksUseCase(repository)

        val artwork = tracks.currentArtwork(ids)
        assertEquals(TrackArtwork(queued.uri, "thumbnail", "full"), artwork[queued.uri])
        assertEquals(TrackArtwork("missing-0", null, null), artwork["missing-0"])
        assertFalse(artwork.containsKey(rows.last().uri))

        dao.delete(queued)
        assertEquals(TrackArtwork(queued.uri, null, null), tracks.currentArtwork(setOf(queued.uri))[queued.uri])
    }

    @Test
    fun unchangedRescan_createsNoDuplicatesAndSkipsMetadataReads() = runBlocking {
        val discovery = FakeDiscovery(success(file("a.mp3"), file("b.mp3")))
        val coordinator = coordinator(discovery)

        coordinator.scanFolder(FOLDER)
        val firstPassDateAdded = dao.getAll().associate { it.uri to it.dateAdded }
        metadata.reads = 0

        val outcome = coordinator.scanFolder(FOLDER)

        val completed = (outcome as ScanOutcome.Executed).state as ScanState.Completed
        assertEquals(ScanPersistence(added = 0, updated = 0, unchanged = 2, removed = 0), completed.persistence)
        assertEquals(2, dao.count())
        // Unchanged files are not re-read and their rows are left untouched.
        assertEquals(0, metadata.reads)
        assertEquals(firstPassDateAdded, dao.getAll().associate { it.uri to it.dateAdded })
        assertEquals(2, discovery.calls)
    }

    @Test
    fun rescan_addsNewUpdatesChangedAndRemovesMissingFiles() = runBlocking {
        val discovery = FakeDiscovery(
            success(file("keep.mp3"), file("changed.mp3", size = 4_096L), file("gone.mp3")),
        )
        val coordinator = coordinator(discovery)
        coordinator.scanFolder(FOLDER)
        val keepDateAdded = dao.getAll().first { it.uri.endsWith("keep.mp3") }.dateAdded
        Thread.sleep(5)

        metadata.titles = mapOf("changed.mp3" to "Renamed Title")
        discovery.result = success(
            file("keep.mp3"),
            file("changed.mp3", size = 8_192L),
            file("new.mp3"),
        )

        val outcome = coordinator.scanFolder(FOLDER)

        val completed = (outcome as ScanOutcome.Executed).state as ScanState.Completed
        assertEquals(ScanPersistence(added = 1, updated = 1, unchanged = 1, removed = 1), completed.persistence)

        val tracks = dao.getAll()
        assertEquals(3, tracks.size)
        assertEquals(setOf("keep.mp3", "changed.mp3", "new.mp3"), tracks.map { it.uri.substringAfterLast('/') }.toSet())

        val changed = tracks.first { it.uri.endsWith("changed.mp3") }
        assertEquals("Renamed Title", changed.title)
        assertEquals(8_192L, changed.fileSize)

        // Unchanged file keeps its original first-indexed time.
        assertEquals(keepDateAdded, tracks.first { it.uri.endsWith("keep.mp3") }.dateAdded)
        assertNull(tracks.firstOrNull { it.uri.endsWith("gone.mp3") })
    }

    @Test
    fun failedTraversal_keepsExistingLibraryAndReportsFailure() = runBlocking {
        val discovery = FakeDiscovery(success(file("a.mp3"), file("b.mp3")))
        val coordinator = coordinator(discovery)
        coordinator.scanFolder(FOLDER)

        discovery.result = ScanResult.Failure(
            folderUri = FOLDER,
            error = SecurityException("revoked"),
            message = "Read permission for the selected folder is no longer available.",
        )

        val outcome = coordinator.scanFolder(FOLDER)

        val failed = (outcome as ScanOutcome.Executed).state as ScanState.Failed
        assertEquals(FOLDER.toString(), failed.folderUri)
        assertEquals(2, dao.count())
        val state = coordinator.scanState.value
        assertTrue(state is ScanState.Failed)
        assertEquals(
            "Read permission for the selected folder is no longer available.",
            (state as ScanState.Failed).message,
        )
    }

    @Test
    fun metadataFailure_keepsIndexedRowAndAddsFallbackForNewFile() = runBlocking {
        val discovery = FakeDiscovery(success(file("keep.mp3")))
        val coordinator = coordinator(discovery)
        coordinator.scanFolder(FOLDER)

        Thread.sleep(5)
        // keep.mp3 now looks changed but cannot be read; broken.mp3 is new and unreadable.
        metadata.failingUris = setOf("keep.mp3", "broken.mp3")
        discovery.result = success(
            file("keep.mp3", size = 9_999L),
            file("broken.mp3"),
        )

        val outcome = coordinator.scanFolder(FOLDER)

        val completed = (outcome as ScanOutcome.Executed).state as ScanState.Completed
        assertEquals(ScanPersistence(added = 1, updated = 0, unchanged = 1, removed = 0), completed.persistence)

        val tracks = dao.getAll()
        assertEquals(2, tracks.size)
        // Existing row keeps its previously indexed metadata.
        assertEquals("keep", tracks.first { it.uri.endsWith("keep.mp3") }.title)
        // Unreadable new file is visible with fallback values.
        val fallback = tracks.first { it.uri.endsWith("broken.mp3") }
        assertEquals("broken", fallback.title)
        assertEquals(TrackMetadata.UNKNOWN_ARTIST, fallback.artist)
        assertEquals(TrackMetadata.UNKNOWN_ALBUM, fallback.album)
        assertEquals(0L, fallback.durationMs)
    }

    @Test
    fun persistenceFailure_reportsFailureWithoutWipingLibrary() = runBlocking {
        val failing = FailingRepository(repository)
        val discovery = FakeDiscovery(success(file("a.mp3"), file("b.mp3")))
        val coordinator = coordinator(
            discovery = discovery,
            repository = failing,
        )
        coordinator.scanFolder(FOLDER)
        assertEquals(2, dao.count())

        Thread.sleep(5)
        discovery.result = success(file("new.mp3"))
        failing.failWrites = true

        val outcome = coordinator.scanFolder(FOLDER)

        val failed = (outcome as ScanOutcome.Executed).state as ScanState.Failed
        assertTrue(failed.message.startsWith("Could not save scan results"))
        assertTrue(coordinator.scanState.value is ScanState.Failed)
        // The library survived the failed persistence step.
        assertEquals(2, dao.count())
    }

    @Test
    fun successfulScan_persistsIndexedFolderMarker() = runBlocking {
        val status = FakeScanStatusRepository()
        val coordinator = coordinator(
            FakeDiscovery(success(file("a.mp3"))),
            scanStatus = status,
        )

        coordinator.scanFolder(FOLDER)

        val marker = status.lastCompletedScan.first()
        assertNotNull(marker)
        assertEquals(FOLDER.toString(), marker!!.folderUri)
        assertTrue(marker.completedAt > 0L)
        assertEquals(1, status.markCount)

        // A later successful rescan of the same folder refreshes the marker.
        Thread.sleep(5)
        coordinator.scanFolder(FOLDER)
        val refreshed = status.lastCompletedScan.first()
        assertEquals(2, status.markCount)
        assertTrue(refreshed!!.completedAt >= marker.completedAt)
    }

    @Test
    fun failedScan_neverMarksFolderAsIndexed() = runBlocking {
        val status = FakeScanStatusRepository()
        val discovery = FakeDiscovery(success(file("a.mp3")))
        // Writes fail, so reconciliation cannot complete for this scan.
        val failing = FailingRepository(repository, failWrites = true)
        val coordinator = coordinator(discovery, repository = failing, scanStatus = status)

        val outcome = coordinator.scanFolder(FOLDER)

        assertTrue((outcome as ScanOutcome.Executed).state is ScanState.Failed)
        assertNull(status.lastCompletedScan.first())
        assertEquals(0, status.markCount)
    }

    @Test
    fun failedTraversalWithoutMarker_keepsLibraryUnmarked() = runBlocking {
        val status = FakeScanStatusRepository()
        val discovery = FakeDiscovery(
            ScanResult.Failure(
                folderUri = FOLDER,
                error = SecurityException("revoked"),
                message = "Read permission for the selected folder is no longer available.",
            ),
        )
        val coordinator = coordinator(discovery, scanStatus = status)

        val outcome = coordinator.scanFolder(FOLDER)

        assertTrue((outcome as ScanOutcome.Executed).state is ScanState.Failed)
        assertNull(status.lastCompletedScan.first())
        assertEquals(0, status.markCount)
    }

    @Test
    fun overlappingScansOfSameFolder_areSkipped() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val discovery = FakeDiscovery(success(file("a.mp3")))
        discovery.beforeResult = {
            started.complete(Unit)
            gate.await()
        }
        val coordinator = coordinator(discovery)

        val first = async(Dispatchers.Default) { coordinator.scanFolder(FOLDER) }
        started.await()

        assertEquals(ScanOutcome.Skipped, coordinator.scanFolder(FOLDER))

        gate.complete(Unit)
        val outcome = first.await()
        assertTrue((outcome as ScanOutcome.Executed).state is ScanState.Completed)
        assertEquals(1, discovery.calls)
        assertEquals(1, dao.count())
    }

    @Test
    fun newFolderCancelsOldTraversalBeforeReconciliation() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val exited = CompletableDeferred<Unit>()
        val next = Uri.parse("content://test/tree/next")
        val status = FakeScanStatusRepository()
        val discovery = FakeDiscovery(success(file("new.mp3")).copy(folderUri = next))
        discovery.beforeResult = {
            if (discovery.calls == 1) {
                started.complete(Unit)
                try {
                    kotlinx.coroutines.awaitCancellation()
                } finally {
                    exited.complete(Unit)
                }
            } else {
                assertTrue(exited.isCompleted)
            }
        }
        val coordinator = coordinator(discovery, scanStatus = status)
        val old = async(Dispatchers.Default) { coordinator.scanFolder(FOLDER) }
        started.await()
        val result = coordinator.scanFolder(next)
        old.join()
        assertTrue(old.isCancelled)
        assertTrue((result as ScanOutcome.Executed).state is ScanState.Completed)
        assertEquals(2, discovery.calls)
        assertEquals(1, metadata.reads)
        assertEquals(1, status.markCount)
        assertEquals(next.toString(), status.lastCompletedScan.first()?.folderUri)
        assertTrue(dao.getAll().single().uri.endsWith("new.mp3"))
    }

    @Test
    fun cancelledListingClosesCursorAndStopsBeforeNestedQuery() {
        val cursor = listing("nested" to Document.MIME_TYPE_DIR, "other" to Document.MIME_TYPE_DIR)
        var calls = 0
        try {
            MusicScanner(context).scanVerifiedTree(FOLDER, Uri.parse(ROOT), {
                if (cursor.position == 0) throw CancellationException()
            }) { _, _ ->
                calls++
                cursor
            }
            error("Expected cancellation")
        } catch (_: CancellationException) {
            assertTrue(cursor.isClosed)
            assertEquals(1, calls)
        }
    }

    // --- artwork pipeline ----------------------------------------------------

    @Test
    fun newTrackWithArtwork_isStoredAndIndexed() = runBlocking {
        val artwork = byteArrayOf(1, 2, 3)
        val store = FakeArtworkStore()
        metadata.artwork = mapOf("a.mp3" to artwork)
        val coordinator = coordinator(FakeDiscovery(success(file("a.mp3"))), artworkStore = store)

        coordinator.scanFolder(FOLDER)

        val uri = dao.getAll().single().artworkUri
        assertNotNull(uri)
        assertEquals(listOf(artwork.toList()), store.stored.values.map { it.toList() })
        assertTrue(store.stored.containsKey(uri))
    }

    @Test
    fun fullResolutionArtwork_isStoredAlongsideTheThumbnail() = runBlocking {
        val thumbnail = byteArrayOf(1, 2, 3)
        val full = byteArrayOf(4, 5, 6, 7)
        val store = FakeArtworkStore()
        metadata.artwork = mapOf("a.mp3" to thumbnail)
        metadata.fullArtwork = mapOf("a.mp3" to full)
        val coordinator = coordinator(FakeDiscovery(success(file("a.mp3"))), artworkStore = store)

        coordinator.scanFolder(FOLDER)

        val row = dao.getAll().single()
        assertNotNull(row.artworkUri)
        assertNotNull(row.fullArtworkUri)
        assertNotEquals(row.artworkUri, row.fullArtworkUri)
        assertTrue(row.artworkScanned)
        assertTrue(row.fullArtworkScanned)
        assertEquals(2, store.stored.size)
        assertTrue(store.stored.containsKey(row.artworkUri))
        assertTrue(store.stored.containsKey(row.fullArtworkUri))
    }

    @Test
    fun identicalThumbnailAndFullArtwork_shareOneStoredFile() = runBlocking {
        val cover = byteArrayOf(8, 8, 8)
        val store = FakeArtworkStore()
        metadata.artwork = mapOf("a.mp3" to cover)
        metadata.fullArtwork = mapOf("a.mp3" to cover)
        val coordinator = coordinator(FakeDiscovery(success(file("a.mp3"))), artworkStore = store)

        coordinator.scanFolder(FOLDER)

        val row = dao.getAll().single()
        assertEquals(row.artworkUri, row.fullArtworkUri)
        assertEquals(1, store.stored.size)
    }

    @Test
    fun trackWithoutArtwork_indexesNoArtworkReference() = runBlocking {
        val store = FakeArtworkStore()
        val coordinator = coordinator(FakeDiscovery(success(file("a.mp3"))), artworkStore = store)

        coordinator.scanFolder(FOLDER)

        val row = dao.getAll().single()
        assertNull(row.artworkUri)
        assertNull(row.fullArtworkUri)
        assertTrue(row.artworkScanned)
        assertTrue(row.fullArtworkScanned)
        assertTrue(store.stored.isEmpty())
    }

    @Test
    fun unchangedTrackIndexedBeforeArtworkPipeline_isReReadAndBackfilled() = runBlocking {
        // A row written before artwork extraction existed: same file stamp as the
        // discovered file, but its artwork was never read.
        dao.upsert(
            TrackEntity(
                uri = "$ROOT/a.mp3",
                title = "a",
                artist = "Artist",
                album = "Album",
                durationMs = 210_000L,
                albumId = "album-key",
                artworkUri = null,
                artworkScanned = false,
                folderUri = PARENT,
                fileSize = 1_024L,
                lastModified = 1_700_000_000_000L,
                dateAdded = 1L,
            ),
        )
        val artwork = byteArrayOf(4, 2)
        val fullArtwork = byteArrayOf(6, 5, 4)
        metadata.artwork = mapOf("a.mp3" to artwork)
        metadata.fullArtwork = mapOf("a.mp3" to fullArtwork)
        val store = FakeArtworkStore()
        val coordinator = coordinator(FakeDiscovery(success(file("a.mp3"))), artworkStore = store)

        coordinator.scanFolder(FOLDER)

        val row = dao.getAll().single()
        assertNotNull(row.artworkUri)
        assertNotNull(row.fullArtworkUri)
        assertTrue("the backfill must be recorded so it is not repeated", row.artworkScanned)
        assertTrue("the full-resolution backfill must be recorded too", row.fullArtworkScanned)
        assertEquals(1L, row.dateAdded)
        assertEquals(1, metadata.reads)
        assertEquals(
            setOf(artwork.toList(), fullArtwork.toList()),
            store.stored.values.map { it.toList() }.toSet(),
        )
    }

    @Test
    fun sharedArtworkAcrossTracks_isStoredOnce() = runBlocking {
        val cover = byteArrayOf(7, 7, 7)
        val store = FakeArtworkStore()
        metadata.artwork = mapOf("a.mp3" to cover, "b.mp3" to cover)
        val coordinator = coordinator(
            FakeDiscovery(success(file("a.mp3"), file("b.mp3"))),
            artworkStore = store,
        )

        coordinator.scanFolder(FOLDER)

        assertEquals(1, store.stored.size)
        assertEquals(1, dao.getAll().mapNotNull { it.artworkUri }.toSet().size)
        // The shared image is still referenced by the library after cleaning.
        assertEquals(1, store.stored.size)
    }

    @Test
    fun changedFile_replacesArtworkAndRemovesTheStaleImage() = runBlocking {
        metadata.artwork = mapOf("a.mp3" to byteArrayOf(1))
        val store = FakeArtworkStore()
        val discovery = FakeDiscovery(success(file("a.mp3")))
        val coordinator = coordinator(discovery, artworkStore = store)
        coordinator.scanFolder(FOLDER)
        val oldArtworkUri = dao.getAll().single().artworkUri
        assertNotNull(oldArtworkUri)
        Thread.sleep(5)

        metadata.artwork = mapOf("a.mp3" to byteArrayOf(9))
        discovery.result = success(file("a.mp3", size = 4_096L))

        coordinator.scanFolder(FOLDER)

        val newArtworkUri = dao.getAll().single().artworkUri
        assertNotNull(newArtworkUri)
        assertNotEquals(oldArtworkUri, newArtworkUri)
        assertFalse("stale artwork must be deleted", store.stored.containsKey(oldArtworkUri))
    }

    @Test
    fun missingArtworkFile_isReReadAndRegenerated() = runBlocking {
        // A restored database can reference artwork whose file is gone: the
        // artwork directory is excluded from auto backup while Room is not.
        // The row otherwise looks unchanged, so the missing image is the only
        // reason to re-read it.
        dao.upsert(
            TrackEntity(
                uri = "$ROOT/a.mp3",
                title = "a",
                artist = "Artist",
                album = "Album",
                durationMs = 210_000L,
                albumId = "album-key",
                artworkUri = "file:///artwork/gone.jpg",
                fullArtworkUri = "file:///artwork/gone-full.jpg",
                artworkScanned = true,
                fullArtworkScanned = true,
                orderScanned = true,
                folderUri = PARENT,
                fileSize = 1_024L,
                lastModified = 1_700_000_000_000L,
                dateAdded = 1L,
            ),
        )
        val artwork = byteArrayOf(3, 1, 4)
        metadata.artwork = mapOf("a.mp3" to artwork)
        val store = FakeArtworkStore()
        val coordinator = coordinator(FakeDiscovery(success(file("a.mp3"))), artworkStore = store)

        coordinator.scanFolder(FOLDER)

        val row = dao.getAll().single()
        assertEquals("a missing cover must force a re-read", 1, metadata.reads)
        assertNotNull(row.artworkUri)
        assertNotEquals("file:///artwork/gone.jpg", row.artworkUri)
        assertTrue(store.stored.containsKey(row.artworkUri))
        assertEquals("the first-indexed time must survive the repair", 1L, row.dateAdded)
    }

    @Test
    fun storedArtworkFile_unchangedTrackIsNotReread() = runBlocking {
        metadata.artwork = mapOf("a.mp3" to byteArrayOf(1))
        val store = FakeArtworkStore()
        val discovery = FakeDiscovery(success(file("a.mp3")))
        val coordinator = coordinator(discovery, artworkStore = store)
        coordinator.scanFolder(FOLDER)
        metadata.reads = 0

        coordinator.scanFolder(FOLDER)

        assertEquals("a present artwork file must not force a re-read", 0, metadata.reads)
    }

    @Test
    fun hasMissingArtwork_tracksTheStoredFiles() = runBlocking {
        metadata.artwork = mapOf("a.mp3" to byteArrayOf(2))
        val store = FakeArtworkStore()
        val coordinator = coordinator(FakeDiscovery(success(file("a.mp3"))), artworkStore = store)
        val library = GetTracksUseCase(repository)()
        assertFalse(coordinator.hasMissingArtwork(library.first()))

        coordinator.scanFolder(FOLDER)
        val snapshot = library.first()
        assertFalse(coordinator.hasMissingArtwork(snapshot))
        val track = snapshot.single()
        // Check the supplied snapshot, including full-size covers absent from Room.
        assertTrue(coordinator.hasMissingArtwork(listOf(track.copy(fullArtworkUri = "missing"))))

        store.stored.clear()
        assertTrue(coordinator.hasMissingArtwork(snapshot))
        assertFalse(coordinator.hasMissingArtwork(listOf(track.copy(artworkUri = null, fullArtworkUri = null))))
    }

    @Test
    fun folderCoverStamp_isPersistedAndACoverChangeTriggersReread() = runBlocking {
        val discovery = FakeDiscovery(success(file("a.mp3", coverModified = 100L)))
        val coordinator = coordinator(discovery)

        coordinator.scanFolder(FOLDER)

        assertEquals(100L, dao.getAll().single().artworkFileLastModified)

        metadata.reads = 0
        coordinator.scanFolder(FOLDER)
        assertEquals("an unchanged cover must not re-read metadata", 0, metadata.reads)

        discovery.result = success(file("a.mp3", coverModified = 200L))
        coordinator.scanFolder(FOLDER)
        assertEquals("a replaced cover must re-read metadata", 1, metadata.reads)
    }

    @Test
    fun removedTrack_dropsBothArtworkVariants() = runBlocking {
        metadata.artwork = mapOf("gone.mp3" to byteArrayOf(5))
        metadata.fullArtwork = mapOf("gone.mp3" to byteArrayOf(6))
        val store = FakeArtworkStore()
        val discovery = FakeDiscovery(success(file("gone.mp3")))
        val coordinator = coordinator(discovery, artworkStore = store)
        coordinator.scanFolder(FOLDER)
        assertEquals(2, store.stored.size)

        // The folder is now empty, so the indexed track and its artwork go away.
        discovery.result = success()

        coordinator.scanFolder(FOLDER)

        assertEquals(0, dao.count())
        assertTrue("both the thumbnail and the full cover must be deleted", store.stored.isEmpty())
    }

    @Test
    fun failedScan_neverCleansUpArtwork() = runBlocking {
        metadata.artwork = mapOf("a.mp3" to byteArrayOf(1))
        val store = FakeArtworkStore()
        val discovery = FakeDiscovery(success(file("a.mp3")))
        val coordinator = coordinator(discovery, artworkStore = store)
        coordinator.scanFolder(FOLDER)
        val written = store.stored.keys.toList()
        val cleanupsAfterSuccessfulScan = store.cleanups

        discovery.result = ScanResult.Failure(
            folderUri = FOLDER,
            error = SecurityException("revoked"),
            message = "Read permission for the selected folder is no longer available.",
        )

        coordinator.scanFolder(FOLDER)

        assertEquals(written, store.stored.keys.toList())
        assertEquals(cleanupsAfterSuccessfulScan, store.cleanups)
    }

    @Test
    fun incompleteNestedListing_preservesIndexUntilCompleteRetry() = runBlocking {
        var failure: String? = null
        var removeTrack = false
        val scanner = MusicScanner(context)
        val discovery = object : AudioFileDiscovery {
            override suspend fun scanFolder(folderUri: Uri): ScanResult =
                scanner.scanVerifiedTree(folderUri, Uri.parse(ROOT)) { uri, projection ->
                    when (DocumentsContract.getDocumentId(uri)) {
                        "music" -> listing("nested" to Document.MIME_TYPE_DIR)
                        "nested" -> when (failure) {
                            "exception" -> throw IllegalStateException("Nested listing failed")
                            "no cursor" -> null
                            "loading" -> listing().apply {
                                extras = Bundle().apply {
                                    putBoolean(DocumentsContract.EXTRA_LOADING, true)
                                }
                            }
                            "error" -> listing().apply {
                                extras = Bundle().apply {
                                    putString(DocumentsContract.EXTRA_ERROR, "Offline")
                                }
                            }
                            "fallback" -> {
                                if (projection?.size != 1) {
                                    throw IllegalArgumentException("Only document IDs are supported")
                                }
                                MatrixCursor(arrayOf(Document.COLUMN_DOCUMENT_ID)).apply {
                                    addRow(arrayOf("keep.mp3"))
                                    addRow(arrayOf("gone.mp3"))
                                }
                            }
                            else -> if (removeTrack) {
                                listing("keep.mp3" to "audio/mpeg")
                            } else {
                                listing("keep.mp3" to "audio/mpeg", "gone.mp3" to "audio/mpeg")
                            }
                        }
                        "keep.mp3", "gone.mp3" -> listing(
                            DocumentsContract.getDocumentId(uri) to "audio/mpeg",
                        )
                        else -> error("Unexpected URI $uri")
                    }
                }
        }
        metadata.artwork = mapOf("gone.mp3" to byteArrayOf(1))
        val status = FakeScanStatusRepository()
        val store = FakeArtworkStore()
        val coordinator = coordinator(discovery, scanStatus = status, artworkStore = store)

        failure = "fallback"
        coordinator.scanFolder(FOLDER)
        val indexed = dao.getAll()
        val artwork = store.stored.keys.toSet()
        assertEquals(2, indexed.size)
        assertFalse(artwork.isEmpty())
        metadata.reads = 0

        for (incomplete in listOf("exception", "no cursor", "loading", "error")) {
            failure = incomplete
            val outcome = coordinator.scanFolder(FOLDER) as ScanOutcome.Executed
            assertTrue(incomplete, outcome.state is ScanState.Failed)
            assertEquals(indexed, dao.getAll())
            assertEquals(artwork, store.stored.keys.toSet())
            assertEquals(1, store.cleanups)
            assertEquals(1, status.markCount)
            assertEquals(0, metadata.reads)
        }

        failure = null
        removeTrack = true
        val retry = coordinator.scanFolder(FOLDER) as ScanOutcome.Executed
        val completed = retry.state as ScanState.Completed
        assertEquals(ScanPersistence(0, 0, 1, 1), completed.persistence)
        assertEquals(indexed.filter { it.uri.endsWith("keep.mp3") }, dao.getAll())
        assertTrue(store.stored.isEmpty())
        assertEquals(2, status.markCount)
        assertEquals(0, metadata.reads)
    }

    @Test
    fun malformedCue_preservesKnownSplitsAndStillIndexesOtherAudio() = runBlocking {
        var cue = """
            FILE "album.flac" WAVE
            TRACK 01 AUDIO
            INDEX 01 00:00:00
            TRACK 02 AUDIO
            INDEX 01 00:10:00
        """.trimIndent()
        var includeAlbum = true
        var includeNewAudio = false
        val scanner = MusicScanner(context)
        val discovery = object : AudioFileDiscovery {
            override suspend fun scanFolder(folderUri: Uri): ScanResult =
                scanner.scanVerifiedTree(
                    folderUri,
                    Uri.parse(ROOT),
                    loadCueText = { _, _ -> cue },
                ) { _, _ ->
                    val entries = buildList {
                        add("album.cue" to "audio/x-cue")
                        if (includeAlbum) add("album.flac" to "audio/flac")
                        if (includeNewAudio) add("new.flac" to "audio/flac")
                    }
                    listing(*entries.toTypedArray())
                }
        }
        val coordinator = coordinator(discovery)
        coordinator.scanFolder(FOLDER)
        val originalSplits = dao.getAll().associateBy { it.uri }
        assertEquals(2, originalSplits.size)
        fun isSplit(uri: String) = Uri.parse(uri).fragment?.startsWith("cue/") == true
        assertEquals(setOf("cue/1", "cue/2"), originalSplits.keys.map { Uri.parse(it).fragment }.toSet())

        cue = cue.replace("00:10:00", "missing")
        includeNewAudio = true
        val outcome = coordinator.scanFolder(FOLDER) as ScanOutcome.Executed
        val completed = outcome.state as ScanState.Completed
        assertTrue(completed.summary.warnings.isNotEmpty())
        assertEquals(ScanPersistence(1, 0, 2, 0), completed.persistence)
        assertEquals(originalSplits, dao.getAll().filter { isSplit(it.uri) }.associateBy { it.uri })
        assertEquals(1, dao.getAll().count { it.uri.endsWith("new.flac") })
        assertEquals(3, dao.count())

        includeAlbum = false
        coordinator.scanFolder(FOLDER)
        assertTrue(dao.getAll().single().uri.endsWith("new.flac"))

        includeAlbum = true
        coordinator.scanFolder(FOLDER)
        assertTrue(dao.getAll().any { it.uri.endsWith("album.flac") })
        assertEquals(2, dao.count())

        cue = cue.replace("missing", "00:10:00")
        coordinator.scanFolder(FOLDER)
        assertEquals(originalSplits.keys, dao.getAll().filter { isSplit(it.uri) }.map { it.uri }.toSet())
        assertEquals(3, dao.count())
    }

    @Test
    fun depthCutoff_isAnIncompleteTraversal() {
        val scanner = MusicScanner(context)
        val result = scanner.scanVerifiedTree(FOLDER, Uri.parse(ROOT)) { uri, _ ->
            val id = DocumentsContract.getDocumentId(uri)
            listing(("d" + id) to Document.MIME_TYPE_DIR)
        }
        assertTrue(result is ScanResult.Failure)
        assertTrue((result as ScanResult.Failure).message.contains("maximum directory depth"))
    }

    private fun listing(vararg entries: Pair<String, String>): MatrixCursor =
        MatrixCursor(
            arrayOf(
                Document.COLUMN_DOCUMENT_ID,
                Document.COLUMN_DISPLAY_NAME,
                Document.COLUMN_MIME_TYPE,
                Document.COLUMN_SIZE,
                Document.COLUMN_LAST_MODIFIED,
            ),
        ).apply {
            for ((id, mime) in entries) {
                addRow(arrayOf<Any>(id, id, mime, 1_024L, 1_700_000_000_000L))
            }
        }

    @Test
    fun cancelledLaterBatch_doesNotReconcileLibraryAndRetryReusesArtwork() = runBlocking {
        val store = FakeArtworkStore()
        val status = FakeScanStatusRepository()
        val discovery = FakeDiscovery(success(file("previous.mp3")))
        val coordinator = coordinator(discovery, scanStatus = status, artworkStore = store)
        coordinator.scanFolder(FOLDER)
        val previous = dao.getAll()

        val files = List(METADATA_BATCH_SIZE + 1) { file("new-$it.mp3") }
        val cover = byteArrayOf(3)
        val fullCover = byteArrayOf(4)
        metadata.artwork = files.associate { it.name to cover }
        metadata.fullArtwork = files.associate { it.name to fullCover }
        discovery.result = success(*files.toTypedArray())
        metadata.beforeBatch = { index ->
            if (index == 1) {
                assertEquals(2, store.stored.size)
                assertEquals(previous, dao.getAll())
                throw CancellationException("Simulated cancellation before the second batch")
            }
        }

        try {
            coordinator.scanFolder(FOLDER)
            error("Expected cancellation")
        } catch (_: CancellationException) {
            assertEquals(previous, dao.getAll())
            assertEquals(1, status.markCount)
            assertEquals(1, store.cleanups)
        }

        val storedUris = store.stored.keys.toSet()
        store.writes = 0
        metadata.beforeBatch = {}
        val retry = coordinator.scanFolder(FOLDER) as ScanOutcome.Executed
        val completed = retry.state as ScanState.Completed
        assertEquals(ScanPersistence(files.size, 0, 0, 1), completed.persistence)
        assertEquals(files.size, dao.count())
        assertEquals(2, store.writes)
        assertEquals(storedUris, store.stored.keys.toSet())
        for (row in dao.getAll()) {
            assertTrue(store.stored.getValue(requireNotNull(row.artworkUri)).contentEquals(cover))
            assertTrue(store.stored.getValue(requireNotNull(row.fullArtworkUri)).contentEquals(fullCover))
        }
        assertEquals(2, status.markCount)
    }

    @Test
    fun unchangedCueSkipsExtractionAndEditedSheetRebuildsSiblings() = runBlocking {
        val source = file("one.flac")
        fun split(number: Int) = source.copy(
            uri = source.uri.buildUpon().fragment("cue/$number").build(),
            cueTrackNumber = number,
            cueStartOffsetMs = number * 1_000L,
            sidecarFingerprint = "sheet1",
        )
        val discovery = FakeDiscovery(success(split(1), split(2)))
        val scanner = coordinator(discovery)
        scanner.scanFolder(FOLDER)
        metadata.reads = 0
        scanner.scanFolder(FOLDER)
        assertEquals(0, metadata.reads)
        discovery.result = success(split(1), split(2).copy(sidecarFingerprint = "sheet2"))
        scanner.scanFolder(FOLDER)
        assertEquals(2, metadata.reads)
    }

    @Test
    fun missingMetadataPreservesCueBoundaries() = runBlocking {
        val source = file("broken.flac")
        metadata.failingUris = setOf(source.name)
        val split = (1..2).map { number ->
            source.copy(
                uri = source.uri.buildUpon().fragment("cue/$number").build(),
                cueTrackNumber = number,
                cueStartOffsetMs = number * 2000L,
            )
        }
        coordinator(FakeDiscovery(success(*split.toTypedArray()))).scanFolder(FOLDER)
        val rows = dao.getAll().sortedBy { it.cueStartOffsetMs }
        assertEquals(2000L, rows.first().durationMs)
        assertEquals(4000L, rows.last().cueStartOffsetMs)
    }

    @Test
    fun fullArtworkWriteFailureIsRetriedWithUnchangedAudio() = runBlocking {
        val store = FakeArtworkStore()
        metadata.artwork = mapOf("a.mp3" to byteArrayOf(1))
        metadata.fullArtwork = mapOf("a.mp3" to byteArrayOf(2))
        store.failFull = true
        val scanner = coordinator(FakeDiscovery(success(file("a.mp3"))), artworkStore = store)
        scanner.scanFolder(FOLDER)
        assertFalse(dao.getAll().single().fullArtworkScanned)
        store.failFull = false
        scanner.scanFolder(FOLDER)
        val repaired = dao.getAll().single()
        assertTrue(repaired.fullArtworkScanned)
        assertNotNull(repaired.fullArtworkUri)
        assertEquals(2, metadata.reads)
    }

    // --- helpers -------------------------------------------------------------

    @Test
    fun repeatedDocumentIsIndexedOnceAndSkippedOnRescan() = runBlocking {
        val audio = file("song.mp3")
        val scanner = coordinator(FakeDiscovery(success(audio, audio)))
        scanner.scanFolder(FOLDER)
        scanner.scanFolder(FOLDER)
        assertEquals(1, metadata.reads)
        assertEquals(1, dao.count())
    }

    private fun coordinator(
        discovery: AudioFileDiscovery,
        metadataExtraction: MetadataExtraction = metadata,
        repository: TrackRepository = this.repository,
        scanStatus: ScanStatusRepository = FakeScanStatusRepository(),
        artworkStore: ArtworkStore = FakeArtworkStore(),
    ) = ScanCoordinator(
        discovery = discovery,
        metadataExtraction = metadataExtraction,
        trackRepository = repository,
        scanStatusRepository = scanStatus,
        artworkStore = artworkStore,
        ioDispatcher = Dispatchers.IO,
    )

    private fun file(
        name: String,
        size: Long = 1_024L,
        modified: Long = 1_700_000_000_000L,
        coverModified: Long = 0L,
    ) = DiscoveredAudioFile(
        uri = Uri.parse("$ROOT/$name"),
        name = name,
        mimeType = "audio/mpeg",
        size = size,
        lastModified = modified,
        parentFolderUri = Uri.parse(PARENT),
        artworkFileUri = if (coverModified > 0L) Uri.parse("$PARENT/cover.jpg") else null,
        artworkFileLastModified = coverModified,
    )

    private fun success(vararg files: DiscoveredAudioFile) = ScanResult.Success(
        folderUri = FOLDER,
        audioFiles = files.toList(),
        totalFilesScanned = files.size,
        durationMs = 7L,
    )

    private class FakeDiscovery(var result: ScanResult) : AudioFileDiscovery {
        var calls = 0
        var beforeResult: suspend () -> Unit = {}

        override suspend fun scanFolder(folderUri: Uri): ScanResult {
            calls++
            beforeResult()
            return result
        }
    }

    private class FakeMetadataExtraction : MetadataExtraction {
        /** Titles to return per file name; anything else falls back to the name. */
        var titles: Map<String, String> = emptyMap()

        /** Files whose metadata read fails. */
        var failingUris: Set<String> = emptySet()

        /** Thumbnail artwork to return per file name. */
        var artwork: Map<String, ByteArray> = emptyMap()

        /** Full-resolution artwork to return per file name. */
        var fullArtwork: Map<String, ByteArray> = emptyMap()

        /** Number of files pushed through metadata extraction. */
        var reads = 0

        var beforeBatch: suspend (Int) -> Unit = {}

        override suspend fun extractInBatches(
            files: List<DiscoveredAudioFile>,
            consume: suspend (List<MetadataResult>) -> Unit,
        ) {
            for ((index, batch) in files.chunked(METADATA_BATCH_SIZE).withIndex()) {
                beforeBatch(index)
                reads += batch.size
                consume(batch.map { file ->
                    if (file.name in failingUris) {
                        MetadataResult.Failure(
                            file = file,
                            error = IllegalStateException("unreadable"),
                            message = "Failed to read metadata for '${file.name}'",
                        )
                    } else {
                        MetadataResult.Success(
                            file = file,
                            metadata = TrackMetadata(
                                title = titles[file.name] ?: file.name.substringBefore('.'),
                                artist = "Artist",
                                album = "Album",
                                durationMs = 210_000L,
                                albumId = "album-key",
                                artworkBytes = artwork[file.name],
                                fullArtworkBytes = fullArtwork[file.name],
                            ),
                        )
                    }
                })
            }
        }
    }

    /** In-memory stand-in for the content-addressed artwork store. */
    private class FakeArtworkStore : ArtworkStore {
        /** Stored artwork by URI, mimicking content addressing via the bytes. */
        val stored = LinkedHashMap<String, ByteArray>()

        /** Number of cleanup passes requested after a completed scan. */
        var cleanups = 0
        var failFull = false

        var writes = 0

        override suspend fun store(artworkBytes: ByteArray): String? {
            writes++
            if (artworkBytes.isEmpty() || (failFull && artworkBytes[0] == 2.toByte())) return null
            stored.entries.firstOrNull { it.value.contentEquals(artworkBytes) }?.let { return it.key }
            val uri = "file:///artwork/${stored.size}.jpg"
            stored[uri] = artworkBytes
            return uri
        }

        override suspend fun isStored(artworkUri: String): Boolean = stored.containsKey(artworkUri)

        override suspend fun deleteUnreferenced(referencedArtworkUris: Collection<String>) {
            cleanups++
            stored.keys.retainAll(referencedArtworkUris.toSet())
        }
    }

    /** In-memory stand-in for the DataStore-backed scan marker. */
    private class FakeScanStatusRepository : ScanStatusRepository {
        private val state = MutableStateFlow<CompletedScan?>(null)

        var markCount = 0
            private set

        override val lastCompletedScan: Flow<CompletedScan?> = state

        override suspend fun invalidate() { state.value = null }

        override suspend fun markCompleted(folderUri: String, completedAt: Long) {
            markCount++
            state.value = CompletedScan(folderUri = folderUri, completedAt = completedAt)
        }
    }

    private class FailingRepository(
        private val delegate: TrackRepository,
        var failWrites: Boolean = false,
    ) : TrackRepository by delegate {

        override suspend fun applyScan(rows: List<TrackEntity>, removed: List<String>) {
            check(!failWrites) { "simulated write failure" }
            delegate.applyScan(rows, removed)
        }
    }

    private companion object {
        val FOLDER: Uri = Uri.parse("content://com.example.musicplayer.documents/tree/music")
        const val PARENT: String =
            "content://com.example.musicplayer.documents/tree/music/document/music"
        const val ROOT: String = PARENT
    }
}