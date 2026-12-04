package com.fabledsword.minstrel.models.wire

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire shape for `TrackRef` as the server emits it; the keys are
 * snake_case because the server is Go (json:"album_id" etc.).
 *
 * Mappers in feature packages translate this to the domain TrackRef
 * data class and the `cached_tracks` Room entity. Fields default to
 * 0 / "" so sparse server responses still decode.
 */
@Serializable
data class TrackWire(
    val id: String,
    val title: String,
    @SerialName("album_id") val albumId: String,
    @SerialName("album_title") val albumTitle: String = "",
    @SerialName("artist_id") val artistId: String,
    @SerialName("artist_name") val artistName: String = "",
    @SerialName("track_number") val trackNumber: Int? = null,
    @SerialName("disc_number") val discNumber: Int? = null,
    @SerialName("duration_sec") val durationSec: Int = 0,
    @SerialName("stream_url") val streamUrl: String = "",
    // Omitted by the server when false, so the default carries most rows.
    // True only from the direct-lookup surfaces — album detail and
    // search — which return a track the user asked for by name or container
    // rather than one Minstrel chose.
    val unavailable: Boolean = false,
)
