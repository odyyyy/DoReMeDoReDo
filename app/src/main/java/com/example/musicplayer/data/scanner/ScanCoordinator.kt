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
import java.util.WeakHashMap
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
                message = "Scan failed. Check folder access and retry.",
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
                message = "Could not save scan results. Check free space and retry.",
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
                message = "Could not record the completed scan. Check free space and retry.",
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
        // A bad sidecar does not make its source disappear. Keep the known
        // split tracks and suppress the duplicate whole-file fallback.
        val preservedCueUris = if (scan.unresolvedCueSources.isEmpty()) emptyList() else {
            existingByUri.keys.filter { uri ->
                uri.substringBefore('#') in scan.unresolvedCueSources &&
                    Uri.parse(uri).fragment?.startsWith("cue/") == true
            }
        }
        val preservedCueSources = preservedCueUris.mapTo(HashSet()) { it.substringBefore('#') }
        val discoveredUris = HashSet<String>(scan.audioFiles.size)
        val discovered = scan.audioFiles.filter { file ->
            val uri = file.uri.toString()
            uri !in preservedCueSources && discoveredUris.add(uri)
        }

        // Artwork files can disappear independently of the library: the artwork
        // directory lives in `noBackupFilesDir` (excluded from auto backup) while
        // the Room database is backed up, so a restore or an app-data cleanup
        // leaves rows pointing at images that no longer exist. Check the
        // referenced files once, then re-read every row whose image is gone so
        // the cover is regenerated instead of staying broken forever.
        val referencedArtworkUris = existingByUri.values.flatMapTo(HashSet()) { entity ->
            listOfNotNull(entity.artworkUri, entity.fullArtworkUri)
        }
        val availableArtworkUris = artworkStore.storedReferences(referencedArtworkUris)

        var added = 0
        var updated = 0
        var unchanged = preservedCueUris.size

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
        val changed = discovered.filter { file ->
            val existing = existingByUri[file.uri.toString()]
            existing == null ||
                existing.folderUri != file.parentFolderUri.toString() ||
                file.artworkReadFailed ||
                !existing.artworkScanned ||
                !existing.fullArtworkScanned ||
                !existing.orderScanned ||
                existing.hasMissingArtwork(availableArtworkUris) ||
                !existing.isSameFile(size = file.size, modifiedAt = file.lastModified) ||
                !existing.isSameCover(coverLastModified = file.artworkFileLastModified) ||
                existing.sidecarFingerprint != file.sidecarFingerprint
        }

        // A repaired sibling still needs the next boundary from the complete source group.
        val changedSources = changed.mapNotNullTo(HashSet()) { file ->
            if (file.uri.fragment == null) null else file.uri.toString().substringBefore('#')
        }
        val nextOffsets = mutableMapOf<Uri, Long>()
        val needsExtraction = if (changedSources.isEmpty()) changed else {
            val groups = discovered.filter { it.uri.fragment != null }
                .groupBy { it.uri.toString().substringBefore('#') }
            val files = changed.filterTo(ArrayList()) { it.uri.fragment == null }
            for (source in changedSources) {
                val siblings = groups.getValue(source).sortedBy { it.cueStartOffsetMs }
                for (i in 1 until siblings.size) {
                    nextOffsets[siblings[i - 1].uri] = siblings[i].cueStartOffsetMs
                }
                files.addAll(siblings)
            }
            files
        }

        val now = System.currentTimeMillis()
        val rowsToWrite = ArrayList<TrackEntity>(needsExtraction.size)
        // ByteArray uses identity equality. Reuse successful writes across batches
        // without keeping evicted images alive or caching failed writes.
        val storedArtworkUris = WeakHashMap<ByteArray, String>()
        suspend fun storeArtwork(bytes: ByteArray?): String? {
            if (bytes == null) return null
            storedArtworkUris[bytes]?.let { return it }
            return artworkStore.store(bytes)?.also { storedArtworkUris[bytes] = it }
        }

        metadataExtraction.extractInBatches(needsExtraction) { results ->
            for (result in results) {
                currentCoroutineContext().ensureActive()
                val file = result.file
                val existing = existingByUri[file.uri.toString()]
                when (result) {
                    is MetadataResult.Success -> {
                        val thumbnail = storeArtwork(result.metadata.artworkBytes)
                        val full = storeArtwork(result.metadata.fullArtworkBytes)
                        val retryThumbnail = thumbnail == null &&
                            (result.metadata.artworkBytes != null || file.artworkReadFailed)
                        val retryFull = full == null &&
                            (result.metadata.fullArtworkBytes != null || file.artworkReadFailed)
                        rowsToWrite += file.toTrackEntity(
                            metadata = result.metadata,
                            // Preserve first-indexed time across rescans.
                            dateAdded = existing?.dateAdded ?: now,
                            // Record the cover version this row was read from so a
                            // replaced folder cover is detected on the next scan.
                            artworkFileLastModified = file.artworkFileLastModified,
                            artworkUri = if (retryThumbnail) existing?.artworkUri else thumbnail,
                            fullArtworkUri = if (retryFull) existing?.fullArtworkUri else full,
                            artworkScanned = !retryThumbnail,
                            fullArtworkScanned = !retryFull,
                        )
                        if (existing == null) added++ else updated++
                    }

                    is MetadataResult.Failure -> {
                        if (existing == null) {
                            // Show the file with fallbacks rather than hiding it.
                            rowsToWrite += fallbackEntity(file, now, nextOffsets[file.uri])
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

        // A crash between stores leaves no valid marker, forcing a fresh scan.
        discoveredUris.addAll(preservedCueUris)
        val removedUris = existingByUri.keys - discoveredUris
        currentCoroutineContext().ensureActive()
        val references = if (rowsToWrite.isEmpty() && removedUris.isEmpty()) {
            referencedArtworkUris
        } else {
            scanStatusRepository.invalidate()
            trackRepository.applyScan(rowsToWrite, removedUris.toList())
            trackRepository.getArtworkUris()
        }
        // Orphans can also remain after a cancelled import, even on an unchanged scan.
        currentCoroutineContext().ensureActive()
        artworkStore.deleteUnreferenced(references)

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
        (artworkUri != null && artworkUri !in availableArtworkUris) ||
            (fullArtworkUri != null && fullArtworkUri !in availableArtworkUris)

    /**
     * Row for a newly discovered file whose metadata could not be read, using
     * the same fallbacks the extractor applies to missing tags.
     */
    private fun fallbackEntity(
        file: DiscoveredAudioFile,
        indexedAt: Long,
        nextOffset: Long?,
    ) = TrackEntity(
        uri = file.uri.toString(),
        title = MetadataExtractor.resolveTitle(rawTitle = file.cueTitle, fileName = file.name),
        artist = file.cueArtist ?: TrackMetadata.UNKNOWN_ARTIST,
        album = file.cueAlbum ?: TrackMetadata.UNKNOWN_ALBUM,
        cueStartOffsetMs = file.cueStartOffsetMs,
        durationMs = nextOffset?.minus(file.cueStartOffsetMs) ?: 0L,
        trackNumber = file.cueTrackNumber,
        discNumber = file.cueDiscNumber,
        albumId = MetadataExtractor.buildAlbumId(file.cueAlbum, file.cueArtist),
        albumArtist = file.cueArtist,
        artworkUri = null,
        fullArtworkUri = null,
        artworkScanned = true,
        fullArtworkScanned = true,
        orderScanned = false,
        folderUri = file.parentFolderUri.toString(),
        fileSize = file.size,
        lastModified = file.lastModified,
        dateAdded = indexedAt,
        artworkFileLastModified = file.artworkFileLastModified,
    )
}