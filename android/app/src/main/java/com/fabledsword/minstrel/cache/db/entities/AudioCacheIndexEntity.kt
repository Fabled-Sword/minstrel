package com.fabledsword.minstrel.cache.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.fabledsword.minstrel.cache.db.CacheSource
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/**
 * One row per track that has played through the audio cache (see
 * `CacheIndexer`); SimpleCache, not this table, says what is on disk.
 *
 * `source` says how the row arrived (see [CacheSource]); eviction does
 * not read it. `cachedAt` = when the row was written. `lastPlayedAt` =
 * when the user last played the track, which orders the offline
 * "recently played" pool. Nullable on brand-new rows until the first
 * post-cache play touches them.
 */
@Entity(tableName = "audio_cache_index")
data class AudioCacheIndexEntity(
    @PrimaryKey val trackId: String,
    val path: String,
    val sizeBytes: Int,
    val cachedAt: Instant = Clock.System.now(),
    val lastPlayedAt: Instant? = null,
    val source: CacheSource,
)
