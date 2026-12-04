package com.fabledsword.minstrel.api.endpoints

import com.fabledsword.minstrel.models.wire.HistoryPageWire
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * Retrofit interface for `/api/me/history` — history only. The profile,
 * timezone and quarantine endpoints on `/api/me` live with their own
 * features rather than here.
 */
interface HistoryApi {
    @GET("api/me/history")
    suspend fun getHistory(
        @Query("limit") limit: Int = DEFAULT_LIMIT,
        @Query("offset") offset: Int = 0,
    ): HistoryPageWire

    companion object {
        const val DEFAULT_LIMIT: Int = 50
    }
}
