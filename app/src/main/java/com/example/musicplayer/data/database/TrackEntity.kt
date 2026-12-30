package com.example.musicplayer.data.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A track persisted in the local library.
 *
 * The document URI is the stable identity of a track: rescanning the same file
 * upserts this row instead of creating a duplicate.
 *
 * @property uri Stable document/content URI of the audio file.
 * @property title Display title.
 * @property artist Track artist.
 * @property album Album name.
 * @property durationMs Duration in milliseconds, or `0` when unavailable.
 * @property trackNumber Track position within its disc, or `null` when no
 *   reliable number exists. Used to order an album's tracks.
 * @property discNumber Disc number for multi-disc releases, or `null`.
 * @property albumId Optional album-grouping key derived from tags.
 * @property artworkUri Optional reference to the bounded artwork thumbnail used
 *   by lists and notifications, or `null` when the track has no artwork.
 * @property fullArtworkUri Optional reference to the full-resolution artwork
 *   used by Now Playing. It may be the same file as [artworkUri] when the source
 *   image is already small, and is `null` when the track has no artwork.
 * @property cueStartOffsetMs Start position within a single-file CUE source,
 *   in milliseconds, or `0` when the track is not a CUE split. Playback seeks
 *   here when this track begins.
 * @property artworkScanned True once the scanner has tried to read this track's
 *   artwork. Rows indexed before artwork extraction existed start as `false`,
 *   so the next scan backfills them; a track that genuinely has no artwork is
 *   marked `true` and is not re-read on every rescan.
 * @property fullArtworkScanned True once the scanner has tried to read the
 *   full-resolution artwork. Rows indexed before the full-resolution variant
 *   existed start as `false`, so the next scan backfills them once.
 * @property orderScanned True once the scanner has tried to resolve this
 *   track's position (tag or cue sheet). Rows indexed before ordering existed
 *   start as `false`, so the next scan backfills them; a track that genuinely
 *   has no number is marked `true` and is not re-read on every rescan.
 * @property artworkFileLastModified Last modified timestamp of the folder cover
 *   document when this row was indexed. Changing the cover image while the audio
 *   file itself is untouched forces a re-extraction on the next scan.
 * @property folderUri URI of the parent folder that was scanned.
 * @property fileSize File size in bytes, or `0` when the provider did not
 *   report it.
 * @property lastModified Last modified timestamp in milliseconds since epoch,
 *   or `0` when unavailable.
 * @property dateAdded Timestamp in milliseconds since epoch when the track was
 *   first indexed.
 */
@Entity(
    tableName = "tracks",
    indices = [
        // Used to diff a scanned folder against the persisted library.
        Index(value = ["folderUri"]),
        // Used by the default and selectable track orderings.
        Index(value = ["title"]),
        Index(value = ["artist"]),
        Index(value = ["album"]),
        // Used when opening an album: without it every album open scans the
        // whole library.
        Index(value = ["albumId"]),
        Index(value = ["dateAdded"]),
    ],
)
data class TrackEntity(
    @PrimaryKey val uri: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE)
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val albumId: String?,
    val artworkUri: String?,
    val fullArtworkUri: String? = null,
    @ColumnInfo(defaultValue = "0")
    val cueStartOffsetMs: Long = 0,
    @ColumnInfo(defaultValue = "0")
    val artworkScanned: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val fullArtworkScanned: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val orderScanned: Boolean = false,
    val folderUri: String,
    val fileSize: Long,
    val lastModified: Long,
    val dateAdded: Long,
    @ColumnInfo(defaultValue = "0")
    val artworkFileLastModified: Long = 0,
    val sidecarFingerprint: String? = null,
    val albumArtist: String? = null,
)

/**
 * True when the file stamped [size] / [modifiedAt] is the same version of the
 * file this row was indexed from, so its metadata does not need re-reading.
 *
 * Providers that report no stamp (both values are `0`) never compare equal, so
 * those files are re-read on every scan instead of being wrongly skipped.
 */
fun TrackEntity.isSameFile(size: Long, modifiedAt: Long): Boolean =
    fileSize > 0L && lastModified > 0L && fileSize == size && lastModified == modifiedAt

/**
 * True when the folder cover this row was indexed from is the same version as
 * the one currently on disk.
 *
 * The comparison is exact, so both a replaced cover (different timestamp) and
 * a removed cover (`0` now, a timestamp before) force artwork re-extraction
 * even when the audio file itself is untouched. Rows indexed before the stamp
 * was persisted carry `0`; they are re-read once when the folder now has a
 * cover, which backfills the proper stamp.
 */
fun TrackEntity.isSameCover(coverLastModified: Long): Boolean =
    artworkFileLastModified == coverLastModified
