package com.example.musicplayer.data.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Local library database.
 *
 * Albums are intentionally not persisted as a separate table: they are derived
 * from track metadata. Schema exports are written to `app/schemas` so future
 * schema changes can be expressed as migrations.
 *
 * Version 2 adds `TrackEntity.artworkScanned`. Existing rows default to `0`, so
 * the next scan re-reads their artwork and backfills covers that were indexed
 * before the artwork pipeline existed. The added column only carries a boolean,
 * which is exactly the case Room auto-migrations handle safely.
 *
 * Version 3 adds `TrackEntity.trackNumber` and `TrackEntity.discNumber` (both
 * nullable) plus `orderScanned`, which defaults to `0`. Existing rows therefore
 * stay readable and are re-read once by the next scan to backfill their album
 * position; nothing else about the stored data changes.
 *
 * Version 4 adds `TrackEntity.fullArtworkUri` (nullable) and
 * `TrackEntity.fullArtworkScanned` (defaults to `0`). The next scan re-reads
 * rows whose full-resolution cover was never extracted, so Now Playing can show
 * a sharp cover while lists keep using the small thumbnail. Existing rows stay
 * readable and keep their thumbnail until that backfill runs.
 *
 * Version 5 adds `TrackEntity.artworkFileLastModified` (defaults to `0`). The
 * next scan re-reads rows whose folder cover was replaced on disk, so changed
 * album covers appear in the library even when the audio files themselves are
 * untouched.
 *
 * Version 6 adds `TrackEntity.cueStartOffsetMs` (defaults to `0`) so playback of
 * a track split from a single-file CUE sheet can seek to its start offset.
 * Existing rows stay readable and play from the beginning until rescanned.
 *
 * Version 7 adds an index on `albumId`. Album details filter that column, so
 * without the index every album open scanned the entire library. Only an index
 * is added; no stored data changes.
 *
 * Version 8 matches the title index to the library's explicit NOCASE order.
 */
@Database(
    entities = [TrackEntity::class],
    version = 10,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8, spec = TitleIndexMigration::class),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10, spec = AlbumArtistMigration::class),
    ],
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun trackDao(): TrackDao

    companion object {
        const val NAME = "music_player.db"
    }
}

/**
 * Room does not detect index collation changes. Rebuild only this index so
 * existing rowids (the tie breaker for equal titles) survive the upgrade.
 * Keep COLLATE NOCASE explicit in queries since older tables default to BINARY.
 */
class TitleIndexMigration : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP INDEX IF EXISTS index_tracks_title")
        db.execSQL("CREATE INDEX index_tracks_title ON tracks(title COLLATE NOCASE)")
    }
}

// Refresh legacy grouping keys and split track numbers once on the next scan.
class AlbumArtistMigration : AutoMigrationSpec {
    override fun onPostMigrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE tracks SET orderScanned = 0 WHERE albumId IS NOT NULL OR uri LIKE '%#cue%'")
    }
}
