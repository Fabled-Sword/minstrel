package com.fabledsword.minstrel.cache.db

import androidx.room.TypeConverter
import kotlinx.datetime.Instant

/**
 * How a row reached `audio_cache_index`. `CacheIndexer` writes
 * `INCIDENTAL` (the track was played); the other values are stored names
 * no writer uses. Eviction does not read this: the audio cache's two
 * budgets follow the liked set (see `TwoBucketCacheEvictor`).
 */
enum class CacheSource { MANUAL, AUTO_LIKED, AUTO_PLAYLIST, AUTO_PREFETCH, INCIDENTAL }

/**
 * Cross-cutting Room type converters. Registered on `@Database` via
 * `@TypeConverters(MinstrelTypeConverters::class)`.
 *
 * `kotlinx.datetime.Instant` ↔ `Long` epoch millis: leaner than ISO-8601
 * text, and nothing needs human-readable rows in the SQLite file.
 */
class MinstrelTypeConverters {
    @TypeConverter fun instantToLong(i: Instant?): Long? = i?.toEpochMilliseconds()

    @TypeConverter fun longToInstant(l: Long?): Instant? =
        l?.let { Instant.fromEpochMilliseconds(it) }

    @TypeConverter fun sourceToName(s: CacheSource?): String? = s?.name

    @TypeConverter fun nameToSource(n: String?): CacheSource? =
        n?.let { CacheSource.valueOf(it) }
}
