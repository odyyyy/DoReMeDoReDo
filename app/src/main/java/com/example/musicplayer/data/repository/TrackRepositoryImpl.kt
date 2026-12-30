package com.example.musicplayer.data.repository

import com.example.musicplayer.data.database.TrackDao
import com.example.musicplayer.data.database.TrackEntity
import com.example.musicplayer.domain.model.TrackArtwork
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Room-backed implementation of [TrackRepository].
 *
 * Room executes suspend queries and Flow queries on its own background
 * executor, so no additional dispatcher switching is required here.
 */
@Singleton
class TrackRepositoryImpl @Inject constructor(
    private val trackDao: TrackDao,
) : TrackRepository {

    override fun observeAll(): Flow<List<TrackEntity>> = trackDao.observeAll()

    override fun observeByFolder(folderUri: String): Flow<List<TrackEntity>> =
        trackDao.observeByFolder(folderUri)

    override fun observeByAlbumId(albumId: String): Flow<List<TrackEntity>> =
        trackDao.observeByAlbumId(albumId)

    override fun observeWithoutAlbumId(): Flow<List<TrackEntity>> =
        trackDao.observeWithoutAlbumId()

    override suspend fun getByFolder(folderUri: String): List<TrackEntity> =
        trackDao.getByFolder(folderUri)

    override suspend fun getUrisByFolder(folderUri: String): List<String> =
        trackDao.getUrisByFolder(folderUri)

    override suspend fun getAll(): List<TrackEntity> = trackDao.getAll()

    override suspend fun getByUri(uri: String): TrackEntity? = trackDao.getByUri(uri)

    override suspend fun getArtworkForUris(uris: Set<String>): List<TrackArtwork> = buildList {
        // Stay below the bind limit on older Android SQLite versions.
        for (batch in uris.chunked(900)) {
            addAll(trackDao.getArtworkForUris(batch))
        }
    }

    override suspend fun count(): Int = trackDao.count()

    override suspend fun getArtworkUris(): List<String> = trackDao.getArtworkUris()

    override suspend fun hasTracksWithoutArtworkScan(): Boolean =
        trackDao.countWithoutArtworkScan() > 0

    override suspend fun applyScan(rows: List<TrackEntity>, removed: List<String>) =
        trackDao.applyScan(rows, removed)

    override suspend fun upsertAll(tracks: List<TrackEntity>) {
        if (tracks.isNotEmpty()) {
            trackDao.upsertAll(tracks)
        }
    }

    override suspend fun deleteByUris(uris: List<String>) {
        if (uris.isNotEmpty()) {
            for (batch in uris.chunked(900)) trackDao.deleteByUris(batch)
        }
    }

    override suspend fun deleteByFolder(folderUri: String) {
        trackDao.deleteByFolder(folderUri)
    }
}
