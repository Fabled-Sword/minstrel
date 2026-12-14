package com.fabledsword.minstrel.cache.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.fabledsword.minstrel.cache.db.dao.AudioCacheIndexDao
import com.fabledsword.minstrel.cache.db.dao.AuthSessionDao
import com.fabledsword.minstrel.cache.db.dao.CachedAlbumDao
import com.fabledsword.minstrel.cache.db.dao.CachedArtistDao
import com.fabledsword.minstrel.cache.db.dao.CachedHistorySnapshotDao
import com.fabledsword.minstrel.cache.db.dao.CachedHomeIndexDao
import com.fabledsword.minstrel.cache.db.dao.CachedLikeDao
import com.fabledsword.minstrel.cache.db.dao.CachedMutationDao
import com.fabledsword.minstrel.cache.db.dao.CachedNotificationDao
import com.fabledsword.minstrel.cache.db.dao.CachedPlaylistDao
import com.fabledsword.minstrel.cache.db.dao.CachedPlaylistTrackDao
import com.fabledsword.minstrel.cache.db.dao.CachedQuarantineDao
import com.fabledsword.minstrel.cache.db.dao.CachedResumeStateDao
import com.fabledsword.minstrel.cache.db.dao.CachedTrackDao
import com.fabledsword.minstrel.cache.db.dao.DiagnosticEventDao
import com.fabledsword.minstrel.cache.db.dao.SyncMetadataDao
import com.fabledsword.minstrel.cache.db.entities.AudioCacheIndexEntity
import com.fabledsword.minstrel.cache.db.entities.AuthSessionEntity
import com.fabledsword.minstrel.cache.db.entities.CachedAlbumEntity
import com.fabledsword.minstrel.cache.db.entities.CachedArtistEntity
import com.fabledsword.minstrel.cache.db.entities.CachedHistorySnapshotEntity
import com.fabledsword.minstrel.cache.db.entities.CachedHomeIndexEntity
import com.fabledsword.minstrel.cache.db.entities.CachedLikeEntity
import com.fabledsword.minstrel.cache.db.entities.CachedMutationEntity
import com.fabledsword.minstrel.cache.db.entities.CachedNotificationEntity
import com.fabledsword.minstrel.cache.db.entities.CachedNotificationSettingsEntity
import com.fabledsword.minstrel.cache.db.entities.CachedPlaylistEntity
import com.fabledsword.minstrel.cache.db.entities.CachedPlaylistTrackEntity
import com.fabledsword.minstrel.cache.db.entities.CachedQuarantineEntity
import com.fabledsword.minstrel.cache.db.entities.CachedResumeStateEntity
import com.fabledsword.minstrel.cache.db.entities.CachedTrackEntity
import com.fabledsword.minstrel.cache.db.entities.DiagnosticEventEntity
import com.fabledsword.minstrel.cache.db.entities.SyncMetadataEntity

/**
 * Single Room database for the whole app, one entity family per @Entity.
 *
 * The server is the source of truth: the sync controller refills the
 * cache on first launch. Schema bumps land with explicit `Migration`
 * entries; `fallbackToDestructiveMigration` in `DatabaseModule` rebuilds
 * the database from a version that has no migration path.
 */
@Database(
    entities = [
        SyncMetadataEntity::class,
        CachedArtistEntity::class,
        CachedAlbumEntity::class,
        CachedTrackEntity::class,
        CachedLikeEntity::class,
        CachedPlaylistEntity::class,
        CachedPlaylistTrackEntity::class,
        CachedQuarantineEntity::class,
        AudioCacheIndexEntity::class,
        CachedMutationEntity::class,
        CachedResumeStateEntity::class,
        CachedHomeIndexEntity::class,
        CachedHistorySnapshotEntity::class,
        AuthSessionEntity::class,
        DiagnosticEventEntity::class,
        CachedNotificationEntity::class,
        CachedNotificationSettingsEntity::class,
    ],
    // v15: + auth_session.cacheOwnerUserId, the account the cached data
    // belongs to. MIGRATION_14_15 adds it empty; AccountCache adopts the
    // signed-in account.
    // v14: + cached_playlists.shelfRank, a system mix's place on its Home
    // shelf. MIGRATION_13_14 adds it as 0; the next list refresh fills it.
    // v13: + cached_playlists.coverAlbumIds and createdAt, the albums Home's
    // shelves draw each playlist tile's picture from and when a mix was
    // rebuilt. MIGRATION_12_13 adds both empty; the next list refresh fills them.
    // v12: + auth_session.backgroundDelivery and notifiedUpTo, the device's
    // background-delivery choice and its shade high-water mark.
    // v11: + cached_notifications and cached_notification_settings, the
    // notifications inbox and its settings. MIGRATION_10_11 creates
    // both; nothing to backfill, the first refresh fills them.
    // v10: + cached_tracks.trackGain/trackPeak and cached_albums.albumGain/
    // albumPeak, the ReplayGain values the player levels by.
    // MIGRATION_9_10 also rewinds the sync cursor, so the next sync re-sends
    // every row and an existing cache gains its values.
    // v9: + auth_session.normalizationJson, the loudness-normalization
    // preference. The first schema step with an explicit Migration
    // (MIGRATION_8_9): a destructive rebuild would also wipe this row —
    // the server address and theme — and the queued offline writes,
    // which is too much to lose for one added column.
    // v8: + cached_tracks.missing, the server's missing-file mark,
    // so cache-first surfaces stop offering files that cannot stream.
    // v7: + diagnostic_events table and the diagnosticsOptOut column
    // on auth_session. Versions before v8 rebuild destructively, which is
    // right for them: the next sync refills every row with the new
    // columns populated, so there is nothing to migrate by hand.
    version = 15,
    exportSchema = true,
)
@TypeConverters(MinstrelTypeConverters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun syncMetadataDao(): SyncMetadataDao

    abstract fun cachedArtistDao(): CachedArtistDao

    abstract fun cachedAlbumDao(): CachedAlbumDao

    abstract fun cachedTrackDao(): CachedTrackDao

    abstract fun cachedLikeDao(): CachedLikeDao

    abstract fun cachedPlaylistDao(): CachedPlaylistDao

    abstract fun cachedPlaylistTrackDao(): CachedPlaylistTrackDao

    abstract fun cachedQuarantineDao(): CachedQuarantineDao

    abstract fun audioCacheIndexDao(): AudioCacheIndexDao

    abstract fun cachedMutationDao(): CachedMutationDao

    abstract fun cachedResumeStateDao(): CachedResumeStateDao

    abstract fun cachedHomeIndexDao(): CachedHomeIndexDao

    abstract fun cachedHistorySnapshotDao(): CachedHistorySnapshotDao

    abstract fun authSessionDao(): AuthSessionDao

    abstract fun diagnosticEventDao(): DiagnosticEventDao

    abstract fun cachedNotificationDao(): CachedNotificationDao
}

/** v8 → v9: add the nullable normalization preference column. */
val MIGRATION_8_9: Migration =
    object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE auth_session ADD COLUMN normalizationJson TEXT")
        }
    }

/**
 * v9 → v10: the gain columns. Rows synced before this carry no gains,
 * and the sync is incremental, so it would never re-send them: the cursor goes
 * back to 0 and the next sync is a full one, upserting every row in place.
 */
val MIGRATION_9_10: Migration =
    object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE cached_tracks ADD COLUMN trackGain REAL")
            db.execSQL("ALTER TABLE cached_tracks ADD COLUMN trackPeak REAL")
            db.execSQL("ALTER TABLE cached_albums ADD COLUMN albumGain REAL")
            db.execSQL("ALTER TABLE cached_albums ADD COLUMN albumPeak REAL")
            db.execSQL("UPDATE sync_metadata SET cursor = 0")
        }
    }

/**
 * v10 → v11: the notifications inbox cache and its settings. The SQL
 * matches what Room generates for the two entities; Room checks it on open.
 */
val MIGRATION_10_11: Migration =
    object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `cached_notifications` (" +
                    "`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                    "`body` TEXT NOT NULL, `link` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                    "`readAt` INTEGER, PRIMARY KEY(`id`))",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `cached_notification_settings` (" +
                    "`id` INTEGER NOT NULL, `json` TEXT NOT NULL, PRIMARY KEY(`id`))",
            )
        }
    }

/**
 * v11 → v12: background delivery. The device choice defaults on,
 * as the entity's column default says; the high-water mark starts empty, so
 * the first catch-up sets it without announcing anything.
 */
val MIGRATION_11_12: Migration =
    object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE auth_session ADD COLUMN backgroundDelivery INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE auth_session ADD COLUMN notifiedUpTo INTEGER")
        }
    }

/**
 * v12 → v13: a playlist's cover albums and creation time. Both start empty;
 * Home refreshes the playlist list on open, which fills them.
 */
val MIGRATION_12_13: Migration =
    object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE cached_playlists ADD COLUMN coverAlbumIds TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE cached_playlists ADD COLUMN createdAt TEXT NOT NULL DEFAULT ''")
        }
    }

/**
 * v13 → v14: a playlist's place on its Home shelf. Starts at 0 (unranked);
 * Home refreshes the playlist list on open, which fills it.
 */
val MIGRATION_13_14: Migration =
    object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE cached_playlists ADD COLUMN shelfRank INTEGER NOT NULL DEFAULT 0")
        }
    }

/**
 * v14 → v15: the account the cached data belongs to. Starts empty, and
 * AccountCache adopts whoever is signed in without clearing anything, so
 * an update keeps the signed-in person's queued writes and cache.
 */
val MIGRATION_14_15: Migration =
    object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE auth_session ADD COLUMN cacheOwnerUserId TEXT")
        }
    }
