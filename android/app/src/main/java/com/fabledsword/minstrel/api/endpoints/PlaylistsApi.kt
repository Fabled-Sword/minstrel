package com.fabledsword.minstrel.api.endpoints

import com.fabledsword.minstrel.models.wire.PlaylistDetailWire
import com.fabledsword.minstrel.models.wire.PlaylistsListWire
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Retrofit interface for `/api/playlists`.
 */
interface PlaylistsApi {
    /**
     * `kind` = "user" | "system" | "all". Server returns
     * `{"owned": [...], "public": [...]}` — `owned` is the caller's
     * playlists filtered by kind, `public` is other users' shared
     * playlists (not kind-filtered).
     */
    @GET("api/playlists")
    suspend fun list(
        @Query("kind") kind: String = "all",
    ): PlaylistsListWire

    @GET("api/playlists/{id}")
    suspend fun get(
        @Path("id") id: String,
    ): PlaylistDetailWire

    /**
     * POST /api/playlists — make a playlist under the id the app chose,
     * so a create queued offline and sent again finds the same list.
     */
    @POST("api/playlists")
    suspend fun create(
        @Body body: CreatePlaylistRequest,
    )

    /** PATCH /api/playlists/{id} — rename, or make public or private. Null fields stay as they are. */
    @PATCH("api/playlists/{id}")
    suspend fun update(
        @Path("id") id: String,
        @Body body: UpdatePlaylistRequest,
    )

    @DELETE("api/playlists/{id}")
    suspend fun delete(
        @Path("id") id: String,
    )

    /**
     * DELETE /api/playlists/{id}/tracks/{position}. [trackId] is the song
     * expected there; if another song has moved into that place the server
     * removes nothing and answers 409, so a removal sent twice takes out
     * one song, not two.
     */
    @DELETE("api/playlists/{id}/tracks/{position}")
    suspend fun removeTrack(
        @Path("id") id: String,
        @Path("position") position: Int,
        @Query("track_id") trackId: String?,
    )

    /**
     * PUT /api/playlists/{id}/tracks with the songs in their new order.
     * Entries not named keep their places, and the same order sent twice
     * changes nothing the second time.
     */
    @PUT("api/playlists/{id}/tracks")
    suspend fun reorder(
        @Path("id") id: String,
        @Body body: ReorderTracksRequest,
    )

    /** POST /api/playlists/{id}/tracks — append the given track IDs to the owner's playlist. */
    @POST("api/playlists/{id}/tracks")
    suspend fun appendTracks(
        @Path("id") playlistId: String,
        @Body body: AppendTracksRequest,
    )

    /**
     * POST /api/playlists/system/{kind}/refresh — rebuild the caller's
     * system playlist of the given variant ("for_you" / "discover" /
     * etc.). Returns the new playlist UUID (the rebuild rotates the
     * id); playlistId is null when the library is empty / build can't
     * pick seed tracks. The kind is the raw system_variant.
     */
    @POST("api/playlists/system/{kind}/refresh")
    suspend fun refreshSystem(
        @Path("kind") variant: String,
    ): RefreshSystemResponse

    /**
     * GET /api/playlists/system/{kind}/shuffle. Returns
     * the system playlist's tracks in rotation-aware order without
     * rebuilding — used by the Home play-button overlay so taps on For
     * You / Discover / Today's mix advance rotation rather than picking
     * the stored order.
     */
    @GET("api/playlists/system/{kind}/shuffle")
    suspend fun systemShuffle(
        @Path("kind") variant: String,
    ): PlaylistDetailWire
}

/**
 * POST /api/playlists/{id}/tracks body. [requestId] names the append: the
 * server applies an id once per playlist, so sending it again after a lost
 * reply adds nothing more.
 */
@Serializable
data class AppendTracksRequest(
    @SerialName("track_ids") val trackIds: List<String>,
    @SerialName("request_id") val requestId: String? = null,
)

/**
 * Response body for the system-refresh endpoint. `playlistId` is the
 * uuid of the rebuilt playlist, or null when the build had nothing
 * to seed from.
 */
@Serializable
data class RefreshSystemResponse(
    @SerialName("playlist_id") val playlistId: String? = null,
)

@Serializable
data class CreatePlaylistRequest(
    val id: String,
    val name: String,
    @SerialName("is_public") val isPublic: Boolean = false,
)

/** PATCH body; a null field is left out, so the server leaves it alone. */
@Serializable
data class UpdatePlaylistRequest(
    val name: String? = null,
    @SerialName("is_public") val isPublic: Boolean? = null,
)

@Serializable
data class ReorderTracksRequest(
    @SerialName("track_ids") val trackIds: List<String>,
)
