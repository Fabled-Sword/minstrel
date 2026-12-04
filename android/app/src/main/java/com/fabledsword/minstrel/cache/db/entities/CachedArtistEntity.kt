package com.fabledsword.minstrel.cache.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/**
 * Cache row for one artist.
 *
 * Column names follow Kotlin idiom (camelCase) — the schema is purely
 * internal to the app; the sync controller trades snake_case JSON
 * with the server and our mappers translate at the boundary.
 */
@Entity(tableName = "cached_artists")
data class CachedArtistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sortName: String,
    val mbid: String? = null,
    val artistThumbPath: String? = null,
    val artistFanartPath: String? = null,
    val fetchedAt: Instant = Clock.System.now(),
)
