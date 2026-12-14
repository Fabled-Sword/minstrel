package com.fabledsword.minstrel.cache.db.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/**
 * Cache row for one playlist (user or system).
 *
 * `systemVariant` is null for user playlists and one of
 * "for_you" / "songs_like_artist" / "discover" / "todays_mix" / etc.
 * for system-generated mixes. Lets the add-to-playlist sheet filter
 * system playlists locally without a REST round-trip.
 */
@Entity(tableName = "cached_playlists")
data class CachedPlaylistEntity(
    @PrimaryKey val id: String,
    val userId: String,
    val name: String,
    val description: String = "",
    val isPublic: Boolean = false,
    val coverPath: String? = null,
    val trackCount: Int = 0,
    val durationSec: Int = 0,
    val systemVariant: String? = null,
    val fetchedAt: Instant = Clock.System.now(),
    /**
     * The playlist's cover albums, comma-joined (album ids are UUIDs and
     * carry no commas). Empty until the list is next refreshed.
     */
    @ColumnInfo(defaultValue = "''")
    val coverAlbumIds: String = "",
    /**
     * ISO-8601, the server's updated_at: for a system mix, when it was last
     * rebuilt. The column keeps its first name, createdAt, so the cache's
     * schema is unchanged.
     */
    @ColumnInfo(name = "createdAt", defaultValue = "''")
    val refreshedAt: String = "",
    /** Place on its Home shelf, 1 first; 0 when unranked. */
    @ColumnInfo(defaultValue = "0")
    val shelfRank: Int = 0,
)
