package com.fabledsword.minstrel.models

/**
 * Caller's ListenBrainz integration state, from the server's
 * `listenBrainzResp`.
 *
 * The token itself is never read back from the server — `tokenSet`
 * is the visible signal. Empty `lastScrobbledAt` means no scrobble
 * has happened (either never enabled, or first play hasn't ended yet).
 */
data class ListenBrainzStatus(
    val enabled: Boolean,
    val tokenSet: Boolean,
    val lastScrobbledAt: String? = null,
)
