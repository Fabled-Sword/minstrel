package com.fabledsword.minstrel.api.endpoints

import com.fabledsword.minstrel.models.wire.AdminQuarantineItemWire
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path

/**
 * Retrofit interface for `/api/admin/quarantine`.
 *
 * Three resolution endpoints:
 *   - `resolve`     → admin reviewed, no action taken (clears the reports).
 *   - `remove-file` → delete the track's file and keep the track, which waits
 *     for a good copy with its likes and plays.
 *   - `delete-file` → remove the track from the library, file and history.
 */
interface AdminQuarantineApi {
    @GET("api/admin/quarantine")
    suspend fun list(): List<AdminQuarantineItemWire>

    @POST("api/admin/quarantine/{trackId}/resolve")
    suspend fun resolve(
        @Path("trackId") trackId: String,
    )

    @POST("api/admin/quarantine/{trackId}/remove-file")
    suspend fun removeFile(
        @Path("trackId") trackId: String,
    )

    @POST("api/admin/quarantine/{trackId}/delete-file")
    suspend fun deleteFile(
        @Path("trackId") trackId: String,
    )
}
