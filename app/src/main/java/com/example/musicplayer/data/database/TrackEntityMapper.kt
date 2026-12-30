package com.example.musicplayer.data.database

import com.example.musicplayer.domain.model.DiscoveredAudioFile
import com.example.musicplayer.domain.model.TrackMetadata

/**
 * Combines a discovered file with its extracted metadata into a persistable
 * row.
 *
 * @param dateAdded Timestamp to record as the track's first-seen time. Callers
 *   preserve the existing value for tracks that are already indexed.
 * @param artworkUri Optional reference to the bounded thumbnail artwork stored
 *   outside the database.
 * @param fullArtworkUri Optional reference to the full-resolution artwork stored
 *   outside the database. It may equal [artworkUri] for small source images.
 * @param artworkFileLastModified Last modified timestamp of the folder cover
 *   document, or `0` when the folder has no cover.
 * @param artworkScanned Whether artwork extraction has been attempted for this
 *   file. A freshly read file has always been tried, even when it produced no
 *   artwork.
 * @param fullArtworkScanned Whether full-resolution artwork extraction has been
 *   attempted for this file.
 * @param orderScanned Whether track-position extraction has been attempted for
 *   this file. A freshly read file has always been tried, even when no number
 *   could be resolved.
 */
fun DiscoveredAudioFile.toTrackEntity(
    metadata: TrackMetadata,
    dateAdded: Long,
    artworkUri: String? = null,
    fullArtworkUri: String? = null,
    artworkFileLastModified: Long = 0,
    artworkScanned: Boolean = true,
    fullArtworkScanned: Boolean = true,
    orderScanned: Boolean = true,
): TrackEntity = TrackEntity(
    uri = uri.toString(),
    title = metadata.title,
    artist = metadata.artist,
    album = metadata.album,
    durationMs = metadata.durationMs,
    trackNumber = metadata.trackNumber,
    discNumber = metadata.discNumber,
    albumId = metadata.albumId,
    albumArtist = metadata.albumArtist,
    artworkUri = artworkUri,
    fullArtworkUri = fullArtworkUri,
    cueStartOffsetMs = cueStartOffsetMs,
    artworkScanned = artworkScanned,
    fullArtworkScanned = fullArtworkScanned,
    orderScanned = orderScanned,
    folderUri = parentFolderUri.toString(),
    fileSize = size,
    lastModified = lastModified,
    dateAdded = dateAdded,
    artworkFileLastModified = artworkFileLastModified,
    sidecarFingerprint = sidecarFingerprint,
)
