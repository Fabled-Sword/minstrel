package com.fabledsword.minstrel.models.wire

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire shape of one playlist as returned by `/api/playlists` and
 * `/api/playlists/{id}`. Mirrors `internal/api/playlists.go Playlist`.
 *
 * All string fields default to empty so missing keys don't throw.
 * `systemVariant` is nullable — non-null means a system-generated mix.
 */
@Serializable
data class PlaylistWire(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    val name: String = "",
    val description: String = "",
    @SerialName("is_public") val isPublic: Boolean = false,
    @SerialName("system_variant") val systemVariant: String? = null,
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("cover_url") val coverUrl: String = "",
    @SerialName("owner_username") val ownerUsername: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    /**
     * Up to six distinct albums with art, in the order they first appear in
     * the playlist. Home's shelves pick each tile's picture from these.
     */
    @SerialName("cover_album_ids") val coverAlbumIds: List<String> = emptyList(),
    /**
     * A system mix's place on its Home shelf, 1 first: genre mixes are
     * numbered by how much the listener plays each genre. 0 when unranked.
     */
    @SerialName("shelf_rank") val shelfRank: Int = 0,
)

/**
 * `GET /api/playlists?kind=user|system|all` envelope. Server splits
 * the caller's own playlists from public ones owned by others; both
 * are surfaced to the UI as separate sections.
 */
@Serializable
data class PlaylistsListWire(
    val owned: List<PlaylistWire> = emptyList(),
    val public: List<PlaylistWire> = emptyList(),
)

/**
 * One row inside a `PlaylistDetailWire.tracks`. `trackId` / `albumId`
 * / `artistId` / `streamUrl` are nullable because the upstream track
 * may have been removed from the library while the row stays in the
 * playlist with its display fields preserved.
 *
 * [unavailable] is the other way a row outlives its audio: the
 * track is still in the library, with its history and likes, but its
 * file is missing from disk. The server withholds `stream_url` in that
 * case too, so a client that only checked the URL would already skip
 * it — the flag is what lets the UI say WHY instead of rendering a
 * mysteriously dead row. Defaults false so a server that predates the
 * field deserialises cleanly.
 */
@Serializable
data class PlaylistTrackWire(
    val position: Int = 0,
    @SerialName("track_id") val trackId: String? = null,
    val title: String = "",
    @SerialName("album_id") val albumId: String? = null,
    @SerialName("album_title") val albumTitle: String = "",
    @SerialName("artist_id") val artistId: String? = null,
    @SerialName("artist_name") val artistName: String = "",
    @SerialName("duration_sec") val durationSec: Int = 0,
    @SerialName("stream_url") val streamUrl: String? = null,
    val unavailable: Boolean = false,
)

/**
 * `GET /api/playlists/{id}` envelope. The server flattens the playlist
 * fields at the root level and adds a `tracks` array.
 */
@Serializable
data class PlaylistDetailWire(
    val id: String,
    @SerialName("user_id") val userId: String = "",
    val name: String = "",
    val description: String = "",
    @SerialName("is_public") val isPublic: Boolean = false,
    @SerialName("system_variant") val systemVariant: String? = null,
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("cover_url") val coverUrl: String = "",
    @SerialName("owner_username") val ownerUsername: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
    @SerialName("cover_album_ids") val coverAlbumIds: List<String> = emptyList(),
    @SerialName("shelf_rank") val shelfRank: Int = 0,
    val tracks: List<PlaylistTrackWire> = emptyList(),
)
