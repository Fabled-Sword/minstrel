package com.fabledsword.minstrel.models.wire

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire shape for `GET /api/me/system-playlists-status`.
 */
@Serializable
data class SystemPlaylistsStatusWire(
    @SerialName("in_flight") val inFlight: Boolean = false,
    @SerialName("last_run_at") val lastRunAt: String? = null,
    @SerialName("last_error") val lastError: String? = null,
)
