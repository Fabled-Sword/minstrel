package com.fabledsword.minstrel.cache.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.datetime.Instant

/**
 * Single-row table that tracks where the SyncController left off.
 *
 * There is only ever one row at `id = 0`; the SyncController upserts it
 * on every successful `/api/library/sync` call.
 */
@Entity(tableName = "sync_metadata")
data class SyncMetadataEntity(
    @PrimaryKey val id: Int = 0,
    /** Server-issued cursor used as `cursor` query param on the next sync. */
    val cursor: Long = 0,
    /** Wall-clock time of the last successful sync — diagnostic only. */
    val lastSyncAt: Instant? = null,
)
