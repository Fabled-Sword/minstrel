package com.fabledsword.minstrel.models.wire

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One track's entry in `GET /api/tracks/replay-gain`. Decode-only. */
@Serializable
data class ReplayGainWire(
    @SerialName("track_gain") val trackGain: Float? = null,
    @SerialName("track_peak") val trackPeak: Float? = null,
    @SerialName("album_gain") val albumGain: Float? = null,
    @SerialName("album_peak") val albumPeak: Float? = null,
)

@Serializable
data class ReplayGainResponseWire(
    val items: Map<String, ReplayGainWire> = emptyMap(),
)
