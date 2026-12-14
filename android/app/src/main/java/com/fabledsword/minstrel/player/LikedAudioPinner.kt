package com.fabledsword.minstrel.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.cache.audiocache.TwoBucketCacheEvictor
import com.fabledsword.minstrel.cache.db.dao.CachedTrackDao
import com.fabledsword.minstrel.connectivity.ConnectivityObserver
import com.fabledsword.minstrel.connectivity.NetworkStatusController
import com.fabledsword.minstrel.connectivity.ServerHealth
import com.fabledsword.minstrel.di.ApplicationScope
import com.fabledsword.minstrel.library.data.toDomain
import com.fabledsword.minstrel.likes.data.LikesRepository
import com.fabledsword.minstrel.models.TrackRef
import com.fabledsword.minstrel.shared.resolveServerUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

// The Liked budget must have room for a track at CD bitrate (1411 kbps)
// before one is downloaded, so a download never pushes out liked audio that
// is already on the phone. A track of unknown length is assumed to be ten
// minutes.
private const val CD_BYTES_PER_SECOND = 176_400L
private const val UNKNOWN_DURATION_SEC = 600

/**
 * Keeps liked songs on the phone: when "Keep liked songs offline" is on,
 * every liked track's whole audio is downloaded into the cache, where
 * [TwoBucketCacheEvictor] counts it against the Liked songs budget.
 *
 * - Most recently liked first, one track at a time, so the newest likes get
 *   the room and the server is never asked for more than one file at once.
 * - Only on an unmetered network (Wi-Fi or Ethernet) while the server is
 *   reachable. A like made on mobile data downloads once the phone is back
 *   on Wi-Fi.
 * - Stops when the Liked budget cannot fit another track. Liked tracks
 *   played after that are still cached as they stream.
 * - Any change (a like, an unlike, the switch, the network) restarts the
 *   pass, cancelling a download in flight. Tracks already fully on the
 *   phone are skipped without touching the network, and a track whose
 *   download failed is tried again on the next pass.
 *
 * Downloads are keyed by track id exactly like playback and
 * [AudioPrefetcher], so the player reads what this writes.
 *
 * Eager-constructed via the construct-the-singleton trick in
 * `MinstrelApplication`.
 */
@Singleton
class LikedAudioPinner
    @Inject
    constructor(
        @ApplicationScope scope: CoroutineScope,
        likes: LikesRepository,
        authStore: AuthStore,
        connectivity: ConnectivityObserver,
        serverHealth: NetworkStatusController,
        private val playerFactory: PlayerFactory,
        private val evictor: TwoBucketCacheEvictor,
        private val trackDao: CachedTrackDao,
        okHttpClient: OkHttpClient,
    ) {
        private val cacheDataSourceFactory: CacheDataSource.Factory =
            CacheDataSource
                .Factory()
                .setCache(playerFactory.simpleCache)
                .setUpstreamDataSourceFactory(OkHttpDataSource.Factory(okHttpClient))

        private data class Pass(
            val likedNewestFirst: List<String>,
            val enabled: Boolean,
            val canDownload: Boolean,
        )

        init {
            scope.launch(Dispatchers.IO) {
                combine(
                    likes.observeSignedInLikedTrackIdsNewestFirst(),
                    authStore.cacheSettings.map { it.cacheLikedTracks },
                    connectivity.unmetered,
                    serverHealth.state.map { it == ServerHealth.Healthy || it == ServerHealth.Unstable },
                ) { liked, enabled, unmetered, reachable ->
                    Pass(liked, enabled, unmetered && reachable)
                }.distinctUntilChanged()
                    .collectLatest { pass ->
                        if (pass.enabled && pass.canDownload) pinAll(pass.likedNewestFirst)
                    }
            }
        }

        private suspend fun pinAll(likedNewestFirst: List<String>) {
            for (trackId in likedNewestFirst) {
                val track = downloadable(trackId)
                if (track != null) {
                    val durationSec = track.durationSec.takeIf { it > 0 } ?: UNKNOWN_DURATION_SEC
                    if (evictor.usage().likedRoomBytes < durationSec * CD_BYTES_PER_SECOND) return
                    runCatching { runInterruptible { download(track.id, track.streamUrl) } }
                        .onFailure { Timber.d(it, "liked audio: download of %s failed; next pass retries", track.id) }
                }
            }
        }

        /** The track, when it still needs downloading and the server can serve it. */
        private suspend fun downloadable(trackId: String): TrackRef? {
            if (isFullyCached(trackId)) return null
            val track = trackDao.getById(trackId)?.toDomain()
            return track?.takeIf { !it.unavailable && it.streamUrl.isNotBlank() }
        }

        private fun isFullyCached(trackId: String): Boolean {
            val cache = playerFactory.simpleCache
            val length = ContentMetadata.getContentLength(cache.getContentMetadata(trackId))
            return length != C.LENGTH_UNSET.toLong() && cache.isCached(trackId, 0, length)
        }

        private fun download(
            trackId: String,
            streamUrl: String,
        ) {
            val dataSpec =
                DataSpec
                    .Builder()
                    .setUri(Uri.parse(resolveServerUrl(streamUrl) ?: streamUrl))
                    .setKey(trackId)
                    .build()
            CacheWriter(cacheDataSourceFactory.createDataSource(), dataSpec, null, null).cache()
        }
    }
