package com.fabledsword.minstrel.settings.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The user's loudness-normalization preference. The server
 * holds it, so this device, the web player and casts all level the same
 * way; a copy is kept on the device so offline playback still applies it.
 * Field names and values match `GET/PUT /api/me/normalization`.
 *
 * No constructor defaults, on purpose: the app's Json leaves out any field
 * equal to its default (encodeDefaults is off), and the server refuses a PUT
 * missing a field. Without defaults every field is always sent.
 */
@Serializable
data class NormalizationPrefs(
    val mode: NormalizationMode,
    @SerialName("target_lufs") val targetLufs: Int,
    val boost: NormalizationBoost,
) {
    companion object {
        /** The targets the server accepts, quietest first. */
        val TARGETS: List<Int> = listOf(-18, -16, -14)

        /** Must match library.DefaultNormalizationPrefs on the server. */
        val DEFAULT: NormalizationPrefs =
            NormalizationPrefs(
                mode = NormalizationMode.AUTO,
                targetLufs = -18,
                boost = NormalizationBoost.HEADROOM,
            )
    }
}

@Serializable
enum class NormalizationMode {
    /** Tracks play at their mastered volume. */
    @SerialName("off")
    OFF,

    /** Album gain while an album plays in order, track gain otherwise. */
    @SerialName("auto")
    AUTO,

    @SerialName("track")
    TRACK,

    @SerialName("album")
    ALBUM,
}

@Serializable
enum class NormalizationBoost {
    /** Quiet tracks are raised only as far as their true peak allows. */
    @SerialName("headroom")
    HEADROOM,

    /** Quiet tracks are raised all the way and a limiter holds the peaks. */
    @SerialName("limiter")
    LIMITER,
}
