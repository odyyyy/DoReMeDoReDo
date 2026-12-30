package com.example.musicplayer.data.database

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.example.musicplayer.domain.model.TrackArtwork
import kotlinx.coroutines.flow.Flow

/**
 * Data access for the persisted track library.
 *
 * All suspend functions are executed by Room on its own background executor,
 * so callers do not need to dispatch them manually.
 */
@Dao
interface TrackDao {

    /**
     * Observes every indexed track, ordered by title.
     */
    @Query("SELECT * FROM tracks ORDER BY title COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<TrackEntity>>

    /**
     * Observes tracks belonging to the given [folderUri], ordered by title.
     */
    @Query(
        "SELECT * FROM tracks WHERE folderUri = :folderUri " +
            "ORDER BY title COLLATE NOCASE ASC",
    )
    fun observeByFolder(folderUri: String): Flow<List<TrackEntity>>

    /**
     * Observes the tracks tagged with [albumId].
     *
     * Album details use this instead of observing the whole library and
     * filtering it on every open, so only the album's rows are read and
     * mapped.
     */
    @Query(
        "SELECT * FROM tracks WHERE albumId = :albumId " +
            "ORDER BY title COLLATE NOCASE ASC",
    )
    fun observeByAlbumId(albumId: String): Flow<List<TrackEntity>>

    // Match Kotlin's Char.isWhitespace for legacy blank IDs. Current scans
    // store either a generated ID or null.
    @Query(
        "SELECT * FROM tracks WHERE albumId IS NULL OR trim(albumId, " +
            "char(9,10,11,12,13,28,29,30,31,32,160,5760,8192,8193,8194,8195," +
            "8196,8197,8198,8199,8200,8201,8202,8232,8233,8239,8287,12288)) = '' " +
            "ORDER BY title COLLATE NOCASE ASC",
    )
    fun observeWithoutAlbumId(): Flow<List<TrackEntity>>

    /**
     * Returns tracks belonging to the given [folderUri].
     */
    @Query("SELECT * FROM tracks WHERE folderUri = :folderUri")
    suspend fun getByFolder(folderUri: String): List<TrackEntity>

    /**
     * Returns the URIs of tracks belonging to the given [folderUri]. Used to
     * detect records whose files disappeared after a completed scan.
     */
    @Query("SELECT uri FROM tracks WHERE folderUri = :folderUri")
    suspend fun getUrisByFolder(folderUri: String): List<String>

    /**
     * Returns every indexed track. Used to reconcile a completed scan against
     * what is already stored.
     */
    @Query("SELECT * FROM tracks")
    suspend fun getAll(): List<TrackEntity>

    /**
     * Returns the track with [uri], or `null` when it is no longer indexed.
     * Used to rebuild the last played item after a process restart.
     */
    @Query("SELECT * FROM tracks WHERE uri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): TrackEntity?

    @Query("SELECT uri, artworkUri, fullArtworkUri FROM tracks WHERE uri IN (:uris)")
    suspend fun getArtworkForUris(uris: List<String>): List<TrackArtwork>

    /**
     * Returns the number of indexed tracks.
     */
    @Query("SELECT COUNT(*) FROM tracks")
    suspend fun count(): Int

    /**
     * Returns every artwork URI referenced by the library, covering both the
     * thumbnail and the full-resolution variant. Used to delete stored artwork
     * that no track points at any more.
     */
    @Query(
        "SELECT artworkUri FROM tracks WHERE artworkUri IS NOT NULL " +
            "UNION " +
            "SELECT fullArtworkUri FROM tracks WHERE fullArtworkUri IS NOT NULL",
    )
    suspend fun getArtworkUris(): List<String>

    /**
     * Number of indexed tracks whose artwork (thumbnail or full-resolution) has
     * never been read. Rows indexed before the artwork pipeline or the
     * full-resolution variant existed count here until a rescan backfills them.
     */
    @Query(
        "SELECT COUNT(*) FROM tracks " +
            "WHERE artworkScanned = 0 OR fullArtworkScanned = 0",
    )
    suspend fun countWithoutArtworkScan(): Int

    /**
     * Reconciles a complete scan atomically, staying below legacy SQLite bind limits.
     */
    @Transaction
    suspend fun applyScan(rows: List<TrackEntity>, removed: List<String>) {
        if (rows.isNotEmpty()) upsertAll(rows)
        for (batch in removed.chunked(900)) deleteByUris(batch)
    }

    @Upsert
    suspend fun upsertAll(tracks: List<TrackEntity>)

    /**
     * Inserts or updates a single track.
     */
    @Upsert
    suspend fun upsert(track: TrackEntity)

    /**
     * Deletes the given [track].
     */
    @Delete
    suspend fun delete(track: TrackEntity)

    /**
     * Deletes the tracks with the given [uris].
     */
    @Query("DELETE FROM tracks WHERE uri IN (:uris)")
    suspend fun deleteByUris(uris: List<String>)

    /**
     * Deletes every track that belongs to [folderUri].
     */
    @Query("DELETE FROM tracks WHERE folderUri = :folderUri")
    suspend fun deleteByFolder(folderUri: String)
}
