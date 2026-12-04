package com.fabledsword.minstrel.cache.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/**
 * Cache row for one track.
 *
 * [missing] carries the server's missing-file mark. Every read that
 * can put a track in front of the user — or in a queue — must exclude it, and
 * the DAO queries do that rather than each call site remembering to.
 */
@Entity(tableName = "cached_tracks")
data class CachedTrackEntity(
    @PrimaryKey val id: String,
    val albumId: String,
    val artistId: String,
    val title: String,
    val durationMs: Int = 0,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val filePath: String? = null,
    val fileFormat: String? = null,
    val genre: String? = null,
    val missing: Boolean = false,
    // ReplayGain 2.0 track values, kept so cached audio levels
    // offline. Null until the server has measured the track.
    val trackGain: Float? = null,
    val trackPeak: Float? = null,
    val fetchedAt: Instant = Clock.System.now(),
)
