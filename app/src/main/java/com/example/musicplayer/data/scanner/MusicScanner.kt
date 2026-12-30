package com.example.musicplayer.data.scanner

import android.content.Context
import android.database.Cursor
import android.os.CancellationSignal
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.example.musicplayer.domain.model.DiscoveredAudioFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import java.security.MessageDigest
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Traverses Storage Access Framework (SAF) document trees off the main thread
 * to discover supported audio files.
 */
@Singleton
class MusicScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AudioFileDiscovery {
    companion object {
        val SUPPORTED_EXTENSIONS = setOf(
            "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus"
        )

        /** Image extensions accepted as a folder cover. */
        private val ARTWORK_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp")

        /**
         * Conventional cover file base names, preferred order. Used only when
         * a folder holds more than one image and none of the conventional names
         * match; the first image alphabetically is used as a last resort so any
         * image file (e.g. Cover.jpg, folder.png, my-cover.webp) can serve as
         * the folder cover instead of being silently ignored.
         */
        private val PREFERRED_ARTWORK_NAMES = listOf(
            "cover", "folder", "front", "album", "albumart", "artwork", "thumb",
        )

        /** Cue sheet extension. */
        private const val CUE_EXTENSION = "cue"

        /** Guard against unbounded recursion on providers with cyclic trees. */
        private const val MAX_DIRECTORY_DEPTH = 20

        /**
         * Columns requested for one directory child cursor. One query returns
         * everything a child needs, replacing the several per-document
         * round-trips of `DocumentFile.name`, `type`, `length`, `lastModified`
         * and `isDirectory`.
         */
        private val DIRECTORY_PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )

        /**
         * Chooses the cover image of one folder from its file names.
         *
         * A single image in the folder is always treated as the cover. When
         * several exist, a conventionally named one is preferred in
         * [PREFERRED_ARTWORK_NAMES] order; otherwise the first image
         * alphabetically is used. Pure so the rule can be unit tested without a
         * document provider.
         */
        internal fun chooseFolderArtworkName(fileNames: List<String>): String? {
            val images = fileNames.filter { name ->
                name.substringAfterLast('.', "").lowercase(Locale.ROOT) in ARTWORK_EXTENSIONS
            }
            if (images.isEmpty()) return null
            if (images.size == 1) return images.first()

            for (preferred in PREFERRED_ARTWORK_NAMES) {
                images.firstOrNull { name ->
                    name.substringBeforeLast('.').trim().lowercase(Locale.ROOT) == preferred
                }?.let { return it }
            }

            return images.sorted().first()
        }
    }

    /**
     * Scans the specified folder tree recursively for supported audio candidates.
     *
     * @param folderUri The SAF tree URI of the folder to scan.
     * @return A [ScanResult.Success] containing discovered audio files, or [ScanResult.Failure] if unreadable.
     */
    override suspend fun scanFolder(folderUri: Uri): ScanResult = withContext(ioDispatcher) {
        val rootDoc = try {
            DocumentFile.fromTreeUri(context, folderUri)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext ScanResult.Failure(
                folderUri = folderUri,
                error = e,
                message = "Could not open the folder. Select it again."
            )
        }

        if (rootDoc == null || !rootDoc.exists() || !rootDoc.isDirectory) {
            return@withContext ScanResult.Failure(
                folderUri = folderUri,
                error = IllegalArgumentException("Invalid folder URI or folder does not exist"),
                message = "Selected folder does not exist or is not a directory."
            )
        }

        if (!rootDoc.canRead()) {
            return@withContext ScanResult.Failure(
                folderUri = folderUri,
                error = SecurityException("Permission denied for folder URI"),
                message = "Read permission for the selected folder is no longer available."
            )
        }

        suspendCancellableCoroutine<ScanResult> { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            val checkpoint = { continuation.context.ensureActive() }
            val result = scanVerifiedTree(folderUri, rootDoc.uri, checkpoint) { uri, projection ->
                checkpoint()
                context.contentResolver.query(uri, projection, null, null, null, signal)
            }
            continuation.resume(result)
        }
    }

    /** Traverses an already verified tree using the provider's document cursors. */
    internal fun scanVerifiedTree(
        folderUri: Uri,
        rootDocumentUri: Uri,
        checkpoint: () -> Unit = {},
        loadCueText: (Uri, () -> Unit) -> String = ::readCueText,
        query: (Uri, Array<String>?) -> Cursor?,
    ): ScanResult {
        val startTime = System.currentTimeMillis()
        val discoveredFiles = mutableListOf<DiscoveredAudioFile>()
        val unresolvedCueSources = mutableSetOf<String>()
        var hasCueWarnings = false
        var totalFilesScanned = 0

        fun traverse(dirUri: Uri, currentDepth: Int) {
            checkpoint()
            if (currentDepth > MAX_DIRECTORY_DEPTH) {
                throw DepthLimitException()
            }
            val entries = try {
                listChildren(folderUri, dirUri, checkpoint, query)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw IOException("Failed to list folder contents", e)
            }

            totalFilesScanned += entries.size

            // One lookup per folder: all audio files in it share the same cover.
            val cover = selectFolderArtwork(entries)
            val coverKey by lazy {
                    try {
                        cover?.let { coverFingerprint(it, checkpoint) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // A single unreadable cover must not block audio discovery.
                        null
                    }
                }

            // A cue sheet next to the audio files can define the album order
            // even when the files themselves carry no track number.
            val (cueHints, hasCueErrors) = readCueHints(entries, checkpoint, loadCueText)
            if (hasCueErrors) hasCueWarnings = true

            for (entry in entries) {
                checkpoint()
                if (entry.isDirectory) {
                    traverse(entry.uri, currentDepth + 1)
                } else if (isAudioCandidateByNameAndMime(entry.name, entry.mimeType)) {
                    val cueFile = if (cueHints.isEmpty()) null else {
                        cueHints[CueSheetParser.normalizeFileName(entry.name)]
                    }
                    if (cueFile == null && hasCueErrors) unresolvedCueSources += entry.uri.toString()
                    val fingerprint = if (cover == null && cueFile == null) null
                        else "${coverKey.orEmpty()}|${cueFile?.fingerprint.orEmpty()}"
                    // A cue FILE block with several tracks describes a
                    // single-file album: emit one DiscoveredAudioFile per
                    // cue track so each becomes a separate playable entry.
                    if (cueFile != null && cueFile.tracks.size > 1) {
                        for (cueTrack in cueFile.tracks) {
                            checkpoint()
                            // Give every split track a unique URI so it
                            // persists as its own Room row instead of
                            // collapsing onto the shared audio file. The
                            // cue fragment is dropped before playback.
                            val splitUri = entry.uri.buildUpon()
                                .fragment("cue/${cueTrack.number}")
                                .build()
                            discoveredFiles.add(
                                DiscoveredAudioFile(
                                    uri = splitUri,
                                    name = entry.name,
                                    mimeType = entry.mimeType,
                                    size = entry.size,
                                    lastModified = entry.lastModified,
                                    parentFolderUri = dirUri,
                                    artworkFileUri = cover?.uri,
                                    artworkFileLastModified = cover?.lastModified ?: 0L,
                                    sidecarFingerprint = fingerprint,
                                    artworkReadFailed = cover != null && coverKey == null,
                                    cueTrackNumber = cueTrack.number,
                                    cueDiscNumber = cueFile.discNumber,
                                    cueTitle = cueTrack.title,
                                    cueAlbum = cueFile.albumTitle,
                                    cueArtist = cueFile.performer,
                                    cueStartOffsetMs = cueTrack.startOffsetMs,
                                )
                            )
                        }
                    } else {
                        val track = cueFile?.tracks?.singleOrNull()
                        discoveredFiles.add(
                            DiscoveredAudioFile(
                                uri = entry.uri,
                                name = entry.name,
                                mimeType = entry.mimeType,
                                size = entry.size,
                                lastModified = entry.lastModified,
                                parentFolderUri = dirUri,
                                artworkFileUri = cover?.uri,
                                artworkFileLastModified = cover?.lastModified ?: 0L,
                                sidecarFingerprint = fingerprint,
                                artworkReadFailed = cover != null && coverKey == null,
                                cueTrackNumber = track?.number,
                                cueDiscNumber = cueFile?.discNumber,
                                cueAlbum = cueFile?.albumTitle,
                                cueArtist = cueFile?.performer,
                            )
                        )
                    }
                }
            }
        }

        try {
            traverse(rootDocumentUri, 0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ScanResult.Failure(
                folderUri = folderUri,
                error = e,
                message = when (e) {
                    is DepthLimitException -> "Exceeded maximum directory depth. Select a smaller folder."
                    else -> "Could not read the entire folder. Check access and retry."
                }
            )
        }

        val durationMs = System.currentTimeMillis() - startTime
        return ScanResult.Success(
            folderUri = folderUri,
            audioFiles = discoveredFiles,
            totalFilesScanned = totalFilesScanned,
            durationMs = durationMs,
            warnings = if (hasCueWarnings) listOf("Some CUE sheets could not be used. Check their tracks and timestamps.") else emptyList(),
            unresolvedCueSources = unresolvedCueSources,
        )
    }

    /**
     * Fall back to an ID-only projection if a provider rejects the batched query.
     * DocumentFile.listFiles can swallow a provider exception and return a partial
     * list, which cannot safely be used to reconcile the library.
     */
    private fun listChildren(
        treeUri: Uri,
        dirUri: Uri,
        checkpoint: () -> Unit,
        query: (Uri, Array<String>?) -> Cursor?,
    ): List<ScannedDocument> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            DocumentsContract.getDocumentId(dirUri),
        )
        val batched = try {
            query(childrenUri, DIRECTORY_PROJECTION)
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
        val listing = batched ?: query(
            childrenUri,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
        ) ?: throw IOException("Provider did not return a child listing for $dirUri")

        return listing.use { cursor ->
            checkpoint()
            requireCompleteCursor(cursor)
            val idIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val readEntry = documentReader(cursor)
            val documents = ArrayList<ScannedDocument>(cursor.count)
            while (true) {
                checkpoint()
                if (!cursor.moveToNext()) break
                val id = cursor.getString(idIndex)?.takeIf { it.isNotBlank() }
                    ?: throw IOException("Missing document ID in $dirUri")
                val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                val document = readEntry(uri) ?: query(uri, null)?.use { details ->
                    requireCompleteCursor(details)
                    if (details.moveToFirst()) documentReader(details)(uri) else null
                } ?: throw IOException("Missing name or type for $uri")
                documents += document
            }
            documents
        }
    }

    private fun requireCompleteCursor(cursor: Cursor) {
        if (cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING) ||
            cursor.extras.containsKey(DocumentsContract.EXTRA_ERROR)
        ) {
            throw IOException("Document provider returned an incomplete listing")
        }
    }

    private fun documentReader(cursor: Cursor): (Uri) -> ScannedDocument? {
        val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
        val sizeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
        val modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

        return read@{ uri ->
            val name = nameIndex.takeIf { it >= 0 }?.let(cursor::getString)
                ?.takeIf { it.isNotBlank() } ?: return@read null
            val mimeType = mimeIndex.takeIf { it >= 0 }?.let(cursor::getString)
                ?.takeIf { it.isNotBlank() } ?: return@read null
            ScannedDocument(
                uri = uri,
                name = name,
                mimeType = mimeType,
                size = cursor.readNonNegativeLong(sizeIndex),
                lastModified = cursor.readNonNegativeLong(modifiedIndex),
                isDirectory = mimeType == DocumentsContract.Document.MIME_TYPE_DIR,
            )
        }
    }

    private fun Cursor.readNonNegativeLong(index: Int): Long =
        if (index >= 0 && !isNull(index)) getLong(index).coerceAtLeast(0L) else 0L

    /**
     * Reads the cue sheets of one folder and maps each audio file name to the
     * cue tracks declared for it.
     *
     * `FILE` blocks with exactly one track are used as ordering hints (the app
     * plays the whole file as one item). `FILE` blocks with several tracks
     * describe a single-file album: each track in the block becomes a separate
     * playable library entry, split from the shared audio file.
     */
    private fun readCueHints(
        files: List<ScannedDocument>,
        checkpoint: () -> Unit,
        loadCueText: (Uri, () -> Unit) -> String,
    ): CueHints {
        val hints = mutableMapOf<String, CueFileInfo>()
        val conflicts = mutableSetOf<String>()
        var hasErrors = false

        for (file in files) {
            checkpoint()
            if (file.isDirectory) continue
            if (file.name.substringAfterLast('.', "").lowercase(Locale.ROOT) != CUE_EXTENSION) {
                continue
            }

            try {
                val text = loadCueText(file.uri, checkpoint)
                val sheet = CueSheetParser.parse(text, strict = true)
                val fingerprint = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).toHexString()

                for (cueFile in sheet.files) {
                    if (cueFile.tracks.isEmpty()) continue
                    val key = CueSheetParser.normalizeFileName(cueFile.fileName)
                    if (key.isEmpty()) {
                        hasErrors = true
                        continue
                    }
                    if (key in conflicts) continue
                    val hint = CueFileInfo(
                        fingerprint = fingerprint,
                        fileName = cueFile.fileName,
                        discNumber = sheet.discNumber,
                        albumTitle = sheet.albumTitle,
                        performer = sheet.performer,
                        tracks = cueFile.tracks.map { track ->
                            CueTrackInfo(
                                number = track.number,
                                title = track.title,
                                startOffsetMs = track.startOffsetMs,
                            )
                        },
                    )
                    val previous = hints.putIfAbsent(key, hint)
                    if (previous != null && previous.copy(fingerprint = fingerprint, fileName = hint.fileName) != hint) {
                        // Two sheets disagree about the same source. Keep a
                        // previously indexed split or fall back to the full file.
                        conflicts += key
                        hints.remove(key)
                        hasErrors = true
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                hasErrors = true
            }
        }

        return CueHints(hints, hasErrors)
    }

    /** Reads a cue sheet within the existing scan size limit. */
    private fun readCueText(uri: Uri, checkpoint: () -> Unit): String {
        val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
            CueSheetParser.readBytes(stream, checkpoint)
        } ?: throw IOException("Could not read cue sheet '${uri.lastPathSegment}'")

        return decodeCueText(bytes)
    }

    /**
     * Decodes cue text. UTF-8 (with or without BOM) is the common case; legacy
     * single-byte sheets fall back to Latin-1, which keeps the ASCII keywords,
     * numbers, and file names the parser needs intact.
     */
    internal fun decodeCueText(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }

        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            String(bytes, Charsets.ISO_8859_1)
        }
    }

    /**
     * Resolves the folder cover document. Returns the cover URI and its
     * last-modified timestamp (or `null` and `0` when the folder has no usable
     * image).
     */
    private fun selectFolderArtwork(files: List<ScannedDocument>): ScannedDocument? {
        val images = files.filter { file ->
            !file.isDirectory &&
                file.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in ARTWORK_EXTENSIONS
        }

        val chosenName = chooseFolderArtworkName(images.map { it.name }) ?: return null
        return images.firstOrNull { it.name == chosenName }
    }

    // Some providers preserve both size and timestamp on replacement. Stream once per directory.
    private fun coverFingerprint(cover: ScannedDocument, checkpoint: () -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("${cover.uri}|${cover.size}|".toByteArray())
        context.contentResolver.openInputStream(cover.uri)?.use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                checkpoint()
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) throw IOException()
                digest.update(buffer, 0, count)
            }
        } ?: throw IOException()
        return digest.digest().toHexString()
    }

    private class DepthLimitException : IOException()
    private data class CueHints(val files: Map<String, CueFileInfo>, val hasErrors: Boolean)

    /**
     * Pure function to determine audio candidacy from file name and MIME type.
     */
    fun isAudioCandidateByNameAndMime(name: String, mimeType: String?): Boolean {
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension == CUE_EXTENSION) return false
        val isAudioMime = mimeType?.startsWith("audio/", ignoreCase = true) == true
        val isSupportedExt = extension in SUPPORTED_EXTENSIONS

        return isAudioMime || isSupportedExt
    }

    /** One child returned by a complete directory listing. */
    private data class ScannedDocument(
        val uri: Uri,
        val name: String,
        val mimeType: String?,
        val size: Long,
        val lastModified: Long,
        val isDirectory: Boolean,
    )

    /** Ordering hint declared for one audio file by a folder cue sheet. */
    private data class CueTrackHint(
        val trackNumber: Int,
        val discNumber: Int?,
    )

    /**
     * Full cue description for one audio file referenced by a cue sheet.
     *
     * When a `FILE` block holds exactly one track, [tracks] has one entry and the
     * file is played as one item (the cue only supplies an ordering hint). When a
     * `FILE` block holds several tracks, the audio file is a single-file album:
     * [MusicScanner] emits one [DiscoveredAudioFile] per cue track so each cue
     * track becomes a separate playable library entry.
     */
    private data class CueFileInfo(
        val fingerprint: String,
        val fileName: String,
        val discNumber: Int?,
        val albumTitle: String?,
        val performer: String?,
        val tracks: List<CueTrackInfo>,
    )

    /**
     * One cue track declared inside a `FILE` block, including the start offset
     * and title needed to split a single-file album into separate playable tracks.
     */
    private data class CueTrackInfo(
        val number: Int,
        val title: String?,
        val startOffsetMs: Long,
    )
}
