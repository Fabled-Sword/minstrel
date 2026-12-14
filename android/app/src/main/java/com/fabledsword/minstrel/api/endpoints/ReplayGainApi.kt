package com.fabledsword.minstrel.api.endpoints

import com.fabledsword.minstrel.models.wire.ReplayGainResponseWire
import retrofit2.http.GET
import retrofit2.http.Query

/** The player's loudness lookup, kept apart from the browse surface in [LibraryApi]. */
interface ReplayGainApi {
    /**
     * ReplayGain values for up to 200 comma-separated track ids. An id
     * missing from `items` has not been measured yet.
     */
    @GET("api/tracks/replay-gain")
    suspend fun getReplayGain(
        @Query("ids") ids: String,
    ): ReplayGainResponseWire
}
