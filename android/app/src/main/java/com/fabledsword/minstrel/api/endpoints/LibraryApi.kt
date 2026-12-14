package com.fabledsword.minstrel.api.endpoints

import com.fabledsword.minstrel.models.wire.AlbumDetailWire
import com.fabledsword.minstrel.models.wire.ArtistDetailWire
import com.fabledsword.minstrel.models.wire.ArtistWire
import com.fabledsword.minstrel.models.wire.GenreCountWire
import com.fabledsword.minstrel.models.wire.PagedAlbumsWire
import com.fabledsword.minstrel.models.wire.TrackWire
import com.fabledsword.minstrel.models.wire.YearCountWire
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Retrofit interface for the server's native `/api/...` library surface.
 *
 * Notes on shapes:
 *   - `GET /api/artists/{id}` returns ArtistDetailWire (ArtistRef fields
 *     plus embedded "albums" array)
 *   - `GET /api/artists/{id}/tracks` returns a bare JSON array, not an
 *     enveloped object — Retrofit's `List<TrackWire>` return type
 *     handles that.
 *   - `GET /api/albums/{id}` returns AlbumDetailWire (AlbumRef fields
 *     plus embedded "tracks" array)
 *   - `GET /api/library/shuffle` returns a bare JSON array.
 *
 * Home endpoints (`/api/home`, `/api/home/index`) live in a separate
 * `HomeApi` because they have their own wire types (HomePayload,
 * HomeIndex) that are larger and only used by the Home screen.
 */
interface LibraryApi {
    @GET("api/tracks/{id}")
    suspend fun getTrack(
        @Path("id") id: String,
    ): TrackWire

    @GET("api/artists/{id}")
    suspend fun getArtistDetail(
        @Path("id") id: String,
    ): ArtistDetailWire

    @GET("api/artists/{id}/tracks")
    suspend fun getArtistTracks(
        @Path("id") id: String,
    ): List<TrackWire>

    @GET("api/artists/{id}/similar")
    suspend fun getSimilarArtists(
        @Path("id") id: String,
        @Query("limit") limit: Int = SIMILAR_ARTISTS_LIMIT,
    ): List<ArtistWire>

    @GET("api/artists/{id}/top-tracks")
    suspend fun getArtistTopTracks(
        @Path("id") id: String,
        @Query("limit") limit: Int = TOP_TRACKS_LIMIT,
    ): List<TrackWire>

    @GET("api/albums/{id}")
    suspend fun getAlbumDetail(
        @Path("id") id: String,
    ): AlbumDetailWire

    @GET("api/library/shuffle")
    suspend fun shuffleLibrary(
        @Query("limit") limit: Int = 100,
    ): List<TrackWire>

    // Browse axes. Both indexes are unpaged by design: the client needs
    // the whole set to render a browsable picker, and even a messy library
    // yields hundreds of rows, not thousands.
    //
    // These read the server rather than the local cache on purpose: the
    // server's index leaves out tracks whose files are missing and is the
    // one the web client shows, so the two clients agree. The cache carries
    // the same mark (cached_tracks.missing), but an index built from it
    // would be a second copy of the server's grouping that could drift.
    @GET("api/library/genres")
    suspend fun getGenres(): List<GenreCountWire>

    @GET("api/library/years")
    suspend fun getAlbumYears(): List<YearCountWire>

    /**
     * Albums carrying [genre] on any of their tracks.
     *
     * @Query, never @Path: "Rock/Pop" is a real ID3 tag and a slash cannot
     * survive a path segment. Retrofit percent-encodes query values correctly;
     * a @Path would either 404 or silently address a different genre.
     */
    @GET("api/library/albums")
    suspend fun getAlbumsByGenre(
        @Query("genre") genre: String,
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
    ): PagedAlbumsWire

    /**
     * Albums released in an inclusive year range. Pass the same year twice for
     * a single year. Sending a genre alongside these is a deliberate 400 on the
     * server (`unsupported_filter_combination`) -- they are separate axes.
     */
    @GET("api/library/albums")
    suspend fun getAlbumsByYear(
        @Query("year_from") yearFrom: Int,
        @Query("year_to") yearTo: Int,
        @Query("limit") limit: Int,
        @Query("offset") offset: Int,
    ): PagedAlbumsWire

    private companion object {
        const val SIMILAR_ARTISTS_LIMIT = 12
        const val TOP_TRACKS_LIMIT = 5
    }
}
