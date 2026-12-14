package com.fabledsword.minstrel.models

/**
 * Lightweight reference to one playlist (user or system-generated).
 *
 * `systemVariant` discriminates user vs. system playlists — null for
 * user-owned, one of "for_you" / "discover" / "songs_like_artist" / etc.
 * for server-generated mixes. The UI gates "edit / delete / append
 * tracks" affordances on `isSystem` so user playlists are the only
 * mutable ones.
 */
data class PlaylistRef(
    val id: String,
    val userId: String,
    val name: String,
    val description: String = "",
    val isPublic: Boolean = false,
    val systemVariant: String? = null,
    val trackCount: Int = 0,
    val coverUrl: String = "",
    val ownerUsername: String = "",
    /** All member tracks resident in the audio cache — playable fully offline. */
    val fullyCached: Boolean = false,
    /**
     * Albums whose covers can stand for this playlist, in playlist order. Home
     * gives each tile one the tiles before it do not already show.
     */
    val coverAlbumIds: List<String> = emptyList(),
    /**
     * ISO-8601, the server's updated_at. A person can't edit a system mix,
     * so for one this is when it was last rebuilt; its created_at is only the
     * day it first appeared, since each rebuild refills the same playlist.
     */
    val refreshedAt: String = "",
    /** Place on its Home shelf, 1 first; 0 when the app orders it itself. See playlists/Shelf.kt byShelfRank. */
    val shelfRank: Int = 0,
) {
    val isSystem: Boolean get() = systemVariant != null

    /**
     * Whether the "Regenerate" affordance applies: every system playlist
     * EXCEPT the kinds with several playlists per user (songs_like_artist,
     * genre_mix), which the server can't address by kind; those rebuild on
     * the daily schedule and play by playlist id.
     */
    val refreshable: Boolean get() = isSystem && systemVariant !in PER_PLAYLIST_SYSTEM_VARIANTS

    /**
     * Can't be relied on while offline — either it needs the live server to
     * (re)generate (a refreshable system mix) or not all its tracks are cached.
     * Callers combine this with the current offline state to grey the tile.
     */
    val unavailableOffline: Boolean get() = refreshable || !fullyCached
}

/** System kinds with several playlists per user, played by playlist id. */
private val PER_PLAYLIST_SYSTEM_VARIANTS = setOf("songs_like_artist", "genre_mix")

/**
 * One row of a playlist's tracks.
 *
 * `trackId` and `streamUrl` are nullable because the upstream track can
 * be removed from the library while the row stays in the playlist —
 * those tiles render grey + unplayable. [unavailable] is the second,
 * softer case: the track is
 * still there but its file is missing. Both render grey and refuse to
 * play; only the second is worth explaining to the user, because it
 * can fix itself.
 */
data class PlaylistTrackRef(
    val position: Int,
    val trackId: String?,
    val title: String,
    val albumId: String?,
    val albumTitle: String = "",
    val artistId: String?,
    val artistName: String = "",
    val durationSec: Int = 0,
    val streamUrl: String? = null,
    /**
     * The track is still in the library but its file is missing from
     * disk. Unlike a null [trackId] this is expected to be
     * temporary — the scanner clears it when the file returns, and
     * adopts the row if it returns under a new name — so the
     * row keeps its identity, its likes and its play history.
     */
    val unavailable: Boolean = false,
) {
    /**
     * Playable-ness, covering both ways a row can outlive its audio.
     * Everything that greys a row or refuses to queue it reads this, so
     * neither concern has to be re-derived at a call site.
     */
    val isAvailable: Boolean get() = trackId != null && !unavailable

    /**
     * Cover URL derived from the parent album's `/api/albums/{id}/cover`
     * endpoint, using the placeholder host that `BaseUrlInterceptor`
     * rewrites to the live server URL. Same mechanism as
     * [TrackRef.coverUrl] — Coil shares the OkHttp client. Empty when
     * the row has no album binding (rare; usually only for tracks
     * whose upstream album was deleted).
     */
    val coverUrl: String
        get() = albumCoverPath(albumId.orEmpty())
}
