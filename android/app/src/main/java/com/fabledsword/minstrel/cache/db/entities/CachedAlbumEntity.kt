package com.fabledsword.minstrel.cache.db.entities

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/** Cache row for one album. */
@Entity(tableName = "cached_albums")
data class CachedAlbumEntity(
    @PrimaryKey val id: String,
    val artistId: String,
    val title: String,
    val sortTitle: String,
    val releaseDate: String? = null,
    val coverPath: String? = null,
    val mbid: String? = null,
    // ReplayGain 2.0 album values; null until every track is measured.
    val albumGain: Float? = null,
    val albumPeak: Float? = null,
    val fetchedAt: Instant = Clock.System.now(),
)
