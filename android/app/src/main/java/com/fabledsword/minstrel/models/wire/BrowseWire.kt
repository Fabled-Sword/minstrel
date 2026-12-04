package com.fabledsword.minstrel.models.wire

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One row of `GET /api/library/genres`.
 *
 * The label is the file tag's own string, split on `[;,]` and trimmed but
 * otherwise untouched by the server — no case folding, no synonym mapping.
 * So "Rock" and "rock" can both appear, as can "Rock/Pop" beside "Rock" and
 * "Pop". Don't normalise it on the client either: the index and the album
 * filter have to agree on the exact string, and the filter matches what the
 * server stored.
 */
@Serializable
data class GenreCountWire(
    val genre: String = "",
    @SerialName("track_count") val trackCount: Int = 0,
)

/**
 * One row of `GET /api/library/years`.
 *
 * Albums with no release date are absent from this axis entirely rather than
 * bucketed under year 0 — "unknown" is not a year, and the UI should say so
 * instead of showing a fake row.
 */
@Serializable
data class YearCountWire(
    val year: Int = 0,
    @SerialName("album_count") val albumCount: Int = 0,
)
