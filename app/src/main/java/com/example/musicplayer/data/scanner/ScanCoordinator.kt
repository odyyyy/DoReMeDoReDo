package com.example.musicplayer.data.scanner

import android.net.Uri
import com.example.musicplayer.data.artwork.ArtworkStore
import com.example.musicplayer.data.database.TrackEntity
import com.example.musicplayer.data.database.isSameCover
import com.example.musicplayer.data.database.isSameFile
import com.example.musicplayer.data.database.toTrackEntity
import com.example.musicplayer.data.repository.TrackRepository
import com.example.musicplayer.domain.model.DiscoveredAudioFile
import com.example.musicplayer.domain.model.Track
import com.example.musicplayer.domain.repository.ScanStatusRepository
import com.example.musicplayer.domain.model.TrackMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.IdentityHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs the full scan pipeline: SAF traversal, metadata extraction, and
 * reconciliation of the Room library with what was found.
 *
 * Rules enforced here:
 *
 *  - Nothing is written to the database before a traversal has [ScanResult.Success].
 *    A failed or unreadable folder leaves the library exactly as it was.
 *  - Records are only removed after a completed scan no longer reports their
 *    files; deletion always runs last, so a failure during persistence cannot
 *    wipe indexed tracks.
 *  - Unchanged files (same URI, size, and modified time) are not re-read, so
 *    rescanning a large library is cheap. A row that was indexed before its
 *    artwork was ever read (`artworkScanned == false`) or before the
 *    full-resolution variant existed (`fullArtworkScanned == false`) is the
 *    exception: it is re-read once so covers appear without the user clearing
 *    the library.
 *  - Extracted artwork is stored as a content-addressed file before the row is
 *    written, and stored images that the reconciled library no longer references
 *    are deleted afterwards, so the artwork store tracks the library exactly.
 *  - A row whose referenced artwork file has disappeared (for example after a
 *    backup restore, because the artwork directory is excluded from auto backup
 *    while the database is not) is re-read so the cover is regenerated instead
 *    of staying broken forever.
 *  - Repeated requests for one folder are skipped. A different folder
 *    cancels obsolete work and waits for it to leave the scan mutex.
 *  - The persistent "folder indexed" marker ([ScanStatusRepository]) is written
 *    only after traversal succeeded *and* the database was reconciled, so a
 *    failed or interrupted scan never makes a folder look indexed and a
 *    successful one survives process death.
 *  - All work runs on [ioDispatcher]; [scanState] is the single observable
 *    source of truth for Idle / Scanning / Completed / Failed.
 */
@Singleton
class ScanCoordinator @Inject constructor(
    private val discovery: AudioFileDiscovery,
    private val metadataExtraction: MetadataExtraction,
    private val trackRepository: TrackRepository,
    private val scanStatusRepository: ScanStatusRepository,
    private val artworkStore: ArtworkStore,
    private val ioDispatcher: CoroutineDispatcher,
) {

    private val scanMutex = Mutex()
    private var latestScan: Pair<Uri, Job>? = null

    private val _scanState = MutableStateFlow<ScanState>(ScanState.Idle)

    /** Current state of the running or last finished scan. */
    val scanState: StateFlow<ScanState> = _scanState.asStateFlow()

    suspend fun scanFolder(folderUri: Uri): ScanOutcome = coroutineScope {
        val job = coroutineContext.job
        val previous = synchronized(scanMutex) {
            coroutineContext.ensureActive()
            val active = latestScan
            if (active?.first == folderUri && active.second.isActive) {
                return@coroutineScope ScanOutcome.Skipped
            }
            latestScan = folderUri to job
            active?.second
        }
        try {
            previous?.cancel()
            scanMutex.withLock {
                coroutineContext.ensureActive()
                runScan(folderUri)
            }
        } finally {
            synchronized(scanMutex) {
                if (latestScan?.second === job) latestScan = null
            }
        }
    }

    /**
     * True when the indexed library references artwork files that are no longer
     * on disk.
     *
     * Used to detect the state left behind by a backup restore: the Room
     * database is included in auto backup, while the artwork directory lives in
     * `noBackupFilesDir` and is not, so every restored row points at a missing
     * image. The caller can then run the (incremental) scan to regenerate the
     * covers without waiting for a manual rescan.
     */
    suspend fun hasMissingArtwork(tracks: List<Track>): Boolean = withContext(ioDispatcher) {
        val references = HashSet<String>()
        for (track in tracks) {
            track.artworkUri?.let(references::add)
            track.fullArtworkUri?.let(references::add)
        }
        references.isNotEmpty() && artworkStore.hasMissing(references)
    }

    private suspend fun runScan(folderUri: Uri): ScanOutcome {
        val folderString = folderUri.toString()
        _scanState.value = ScanState.Scanning(folderString)

        return try {
            when (val scanResult = discovery.scanFolder(folderUri)) {
                // Traversal did not complete: the existing library must survive.
                is ScanResult.Failure -> fail(folderString, scanResult.message)
                is ScanResult.Success -> persist(folderString, scanResult)
            }
        } catch (e: CancellationException) {
            _scanState.value = ScanState.Idle
            throw e
        } catch (e: Exception) {
            // Unexpected traversal error: fail instead of getting stuck in
            // Scanning, with the library left untouched.
            fail(
                folderUri = folderString,
                message = "Scan failed: ${e.localizedMessage ?: e.message ?: "unknown error"}",
            )
        }
    }

    private suspend fun persist(
        folderUri: String,
        scanResult: ScanResult.Success,
    ): ScanOutcome {
        val persistence = try {
            withContext(ioDispatcher) { reconcile(scanResult) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Persistence failed partway: keep reporting failure, never wipe.
            return fail(
                folderUri = folderUri,
                message = "Could not save scan results: ${e.localizedMessage ?: e.message ?: "unknown error"}",
            )
        }

        // The folder counts as "indexed" only now, after reconciliation wrote
        // the library. If this marker cannot be stored, report failure so the
        // next launch performs the (cheap, unchanged-files-skipping) scan again
        // instead of assuming the folder is up to date.
        try {
            currentCoroutineContext().ensureActive()
            scanStatusRepository.markCompleted(
                folderUri = folderUri,
                completedAt = System.currentTimeMillis(),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return fail(
                folderUri = folderUri,
                message = "Could not record the completed scan: ${e.localizedMessage ?: e.message ?: "unknown error"}",
            )
        }

        val completed = ScanState.Completed(
            folderUri = folderUri,
            summary = ScanSummary(
                audioFileCount = scanResult.audioFiles.size,
                totalFilesScanned = scanResult.totalFilesScanned,
                durationMs = scanResult.durationMs,
                warnings = scanResult.warnings,
            ),
            persistence = persistence,
        )
        _scanState.value = completed
        return ScanOutcome.Executed(completed)
    }

    private fun fail(folderUri: String, message: String): ScanOutcome {
        val failed = ScanState.Failed(folderUri = folderUri, message = message)
        _scanState.value = failed
        return ScanOutcome.Executed(failed)
    }

    /**
     * Brings the library in line with a completed scan: upserts new and
     * changed tracks, keeps unchanged rows untouched, and deletes rows whose
     * files disappeared.
     *
     * Insertions run before deletions: a failure between the two steps leaves
     * extra rows at worst, never a library without the files just scanned.
     */
    private suspend fun reconcile(scan: ScanResult.Success): ScanPersistence {
        val existingByUri = trackRepository.getAll().associateBy { it.uri }
        val discovered = scan.audioFiles

        // Artwork files can disappear independently of the library: the artwork
        // directory lives in `noBackupFilesDir` (excluded from auto backup) while
        // the Room database is backed up, so a restore or an app-data cleanup
        // leaves rows pointing at images that no longer exist. Check the
        // referenced files once, then re-read every row whose image is gone so
        // the cover is regenerated instead of staying broken forever.
        val referencedArtworkUris = existingByUri.values.flatMapTo(HashSet()) { entity ->
            listOfNotNull(entity.artworkUri, entity.fullArtworkUri)
        }
        val availableArtworkUris = referencedArtworkUris.filterTo(HashSet()) { artworkUri ->
            artworkStore.isStored(artworkUri)
        }

        var added = 0
        var updated = 0
        var unchanged = 0

        // Files whose stamp changed (or that were never indexed) are the only
        // ones worth the cost of another metadata read, plus rows indexed before
        // artwork or track-position extraction ran: those still have
        // artworkScanned == false, fullArtworkScanned == false or
        // orderScanned == false and get their covers and album position
        // backfilled by this scan. A changed folder cover also forces re-read,
        // so replaced covers appear in the library even when the audio file
        // itself is untouched. A row whose stored artwork file has disappeared
        // is re-read as well: its image can only be regenerated from the source
        // file.
        val needsExtraction = discovered.filter { file ->
            val existing = existingByUri[file.uri.toString()]
            existing == null ||
                !existing.artworkScanned ||
                !existing.fullArtworkScanned ||
                !existing.orderScanned ||
                existing.hasMissingArtwork(availableArtworkUris) ||
                !existing.isSameFile(size = file.size, modifiedAt = file.lastModified) ||
                !existing.isSameCover(coverLastModified = file.artworkFileLastModified) ||
                // CUE-described tracks are always re-read so the cue sheet's
                // title/artist/album replace stale tags (e.g. Unknown Album)
                // from a previous index of the same file.
                file.cueTitle != null ||
                file.cueAlbum != null ||
                file.cueArtist != null ||
                file.cueTrackNumber != null
        }

        val now = System.currentTimeMillis()
        val rowsToWrite = ArrayList<TrackEntity>(needsExtraction.size)
        metadataExtraction.extractInBatches(needsExtraction) { results ->
            // Tracks that share a cover receive the same cached variant instance
            // from MetadataExtractor. Remember its stored URI so the content hash
            // and the file-system check are not repeated for every track.
            val storedArtworkUris = IdentityHashMap<ByteArray, String?>()
            suspend fun storeArtwork(bytes: ByteArray?): String? {
                if (bytes == null) return null
                if (storedArtworkUris.containsKey(bytes)) return storedArtworkUris[bytes]
                return artworkStore.store(bytes).also { uri -> storedArtworkUris[bytes] = uri }
            }

            for (result in results) {
                currentCoroutineContext().ensureActive()
                val file = result.file
                val existing = existingByUri[file.uri.toString()]
                when (result) {
                    is MetadataResult.Success -> {
                        rowsToWrite += file.toTrackEntity(
                            metadata = result.metadata,
                            // Preserve first-indexed time across rescans.
                            dateAdded = existing?.dateAdded ?: now,
                            // Record the cover version this row was read from so a
                            // replaced folder cover is detected on the next scan.
                            artworkFileLastModified = file.artworkFileLastModified,
                            // This file is being (re)read, so both artwork references
                            // are rebuilt from the freshly extracted bytes. Re-storing
                            // is content addressed: identical bytes keep the same URI
                            // and a changed cover resolves to a new file, while the
                            // stale one is dropped by the cleanup below. A small
                            // source image yields the same bytes for both variants,
                            // so the store writes a single file.
                            artworkUri = storeArtwork(result.metadata.artworkBytes),
                            fullArtworkUri = storeArtwork(result.metadata.fullArtworkBytes),
                        )
                        if (existing == null) added++ else updated++
                    }

                    is MetadataResult.Failure -> {
                        if (existing == null) {
                            // Show the file with fallbacks rather than hiding it.
                            rowsToWrite += fallbackEntity(file, indexedAt = now)
                            added++
                        } else {
                            // Existing row: keep the previously indexed metadata.
                            unchanged++
                        }
                    }
                }
            }
        }
        currentCoroutineContext().ensureActive()

        val unchangedStamps = discovered.size - needsExtraction.size
        unchanged += unchangedStamps

        trackRepository.upsertAll(rowsToWrite)

        // Deletions run only after a completed traversal, and only last.
        val discoveredUris = discovered.mapTo(HashSet(discovered.size)) { it.uri.toString() }
        val removedUris = existingByUri.keys - discoveredUris
        currentCoroutineContext().ensureActive()
        trackRepository.deleteByUris(removedUris.toList())

        // Only once the library is final: every stored image the library no
        // longer references belongs to a removed track or a replaced cover. This
        // is best effort by contract (ArtworkStore never throws), so an artwork
        // problem can never fail an otherwise successful scan.
        currentCoroutineContext().ensureActive()
        artworkStore.deleteUnreferenced(trackRepository.getArtworkUris())

        return ScanPersistence(
            added = added,
            updated = updated,
            unchanged = unchanged,
            removed = removedUris.size,
        )
    }

    /**
     * True when a row references an artwork image that is no longer stored.
     *
     * Such an image can only be regenerated by re-reading its source file, so
     * the row must be treated as needing extraction even when the audio file
     * itself is unchanged.
     */
    private fun TrackEntity.hasMissingArtwork(availableArtworkUris: Set<String>): Boolean =
        listOfNotNull(artworkUri, fullArtworkUri).any { uri -> uri !in availableArtworkUris }

    /**
     * Row for a newly discovered file whose metadata could not be read, using
     * the same fallbacks the extractor applies to missing tags.
     */
    private fun fallbackEntity(file: DiscoveredAudioFile, indexedAt: Long) = TrackEntity(
        uri = file.uri.toString(),
        title = MetadataExtractor.resolveTitle(rawTitle = null, fileName = file.name),
        artist = TrackMetadata.UNKNOWN_ARTIST,
        album = TrackMetadata.UNKNOWN_ALBUM,
        durationMs = 0L,
        trackNumber = file.cueTrackNumber,
        discNumber = file.cueDiscNumber,
        albumId = null,
        artworkUri = null,
        fullArtworkUri = null,
        artworkScanned = true,
        fullArtworkScanned = true,
        orderScanned = true,
        folderUri = file.parentFolderUri.toString(),
        fileSize = file.size,
        lastModified = file.lastModified,
        dateAdded = indexedAt,
        artworkFileLastModified = file.artworkFileLastModified,
    )
}