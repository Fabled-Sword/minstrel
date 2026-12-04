package com.fabledsword.minstrel.models.wire

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Wire shape for `GET /api/client/version`.
 *
 * `apkUrl` falls back to `/api/client/apk` if the server omits it.
 *
 * [code] MUST stay nullable, and this is not a style preference. The app's
 * Json is configured with `coerceInputValues = true`, which replaces a JSON
 * null with the declared default for a NON-nullable property — so writing
 * `val code: Long = 0` would turn "this server reports no ordering key" into
 * "this build's ordering key is 0", silently, with no error anywhere. A
 * nullable type is what keeps absent distinguishable from zero, and the
 * distinction is the whole reason the field exists.
 *
 * A server predating the ordering key sends neither [code] nor [channel];
 * both arrive null and the caller falls back to comparing names.
 */
@Serializable
data class UpdateInfoWire(
    val version: String = "",
    val code: Long? = null,
    val channel: String? = null,
    @SerialName("apk_url") val apkUrl: String = "/api/client/apk",
    @SerialName("size_bytes") val sizeBytes: Long = 0,
    val sha256: String = "",
)
