package com.fabledsword.minstrel.cache.audiocache

import kotlinx.serialization.Serializable

private const val FIVE_GIB_BYTES = 5L * 1024 * 1024 * 1024
private const val DEFAULT_PREFETCH_WINDOW = 5

/**
 * User-tunable audio cache settings. Persisted as a JSON
 * blob on the auth_session single-row table via [AuthStore].
 *
 * - [likedCapBytes]: the Liked songs budget, for the cached audio of
 *   liked tracks. 0 means unlimited.
 * - [rollingCapBytes]: the Recently played budget, for everything else
 *   streamed or prefetched. 0 means unlimited.
 *   A track that is liked and also recently played counts against Liked
 *   only. Both caps apply as soon as they change ([TwoBucketCacheEvictor]).
 * - [prefetchWindow]: 1..10. Number of next-tracks `AudioPrefetcher`
 *   pre-downloads.
 * - [cacheLikedTracks]: "Keep liked songs offline". When true,
 *   `LikedAudioPinner` downloads liked tracks into the Liked budget on
 *   Wi-Fi, most recently liked first, while the budget has room.
 *
 * Defaults: 5 GiB per bucket, prefetch=5, cache-liked=true.
 */
@Serializable
data class CacheSettings(
    val likedCapBytes: Long = FIVE_GIB_BYTES,
    val rollingCapBytes: Long = FIVE_GIB_BYTES,
    val prefetchWindow: Int = DEFAULT_PREFETCH_WINDOW,
    val cacheLikedTracks: Boolean = true,
) {
    companion object {
        val DEFAULT: CacheSettings = CacheSettings()
    }
}
