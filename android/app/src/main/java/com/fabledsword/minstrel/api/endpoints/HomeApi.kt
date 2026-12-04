package com.fabledsword.minstrel.api.endpoints

import com.fabledsword.minstrel.models.wire.HomeIndexWire
import retrofit2.http.GET

/**
 * Retrofit interface for the Home discovery endpoint. Only the ID-only
 * `/api/home/index` variant is used. The server also serves a heavier
 * `/api/home` (full embedded payload); we don't use it because
 * the per-item hydration path (sync controller → Room → Flow) is
 * the only one the native client needs.
 */
interface HomeApi {
    @GET("api/home/index")
    suspend fun getHomeIndex(): HomeIndexWire
}
