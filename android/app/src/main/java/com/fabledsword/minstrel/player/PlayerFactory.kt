package com.fabledsword.minstrel.player

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.BitmapLoader
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CacheBitmapLoader
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.cache.audiocache.TwoBucketCacheEvictor
import com.fabledsword.minstrel.player.gain.GainAudioProcessor
import com.fabledsword.minstrel.player.gain.ReplayGainStore
import com.fabledsword.minstrel.player.output.ActiveUpnpHolder
import com.fabledsword.minstrel.player.output.SingleTrackLoader
import com.fabledsword.minstrel.player.output.SonosQueueLoader
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds the process-singleton player with our shared OkHttp +
 * SimpleCache chain. MinstrelPlayerService calls `build()` once during
 * onCreate.
 *
 * `simpleCache` is exposed as a val for what needs the on-disk bytes:
 * the cached-track ids, the offline pools, the prefetcher and the
 * Storage card. [TwoBucketCacheEvictor] bounds it by two budgets, Liked
 * songs and Recently played.
 *
 * `build()` returns a [MinstrelForwardingPlayer] wrapping the internal
 * ExoPlayer. When the UPnP route drops (the poll loop's consecutive-
 * failure threshold), [dropEvents] emits the route name so the
 * NowPlaying surface can show a snackbar. The MutableSharedFlow uses
 * DROP_OLDEST with capacity=1 so a burst of failures during a single
 * tear-down surfaces as one event rather than queueing N.
 */
@Singleton
class PlayerFactory
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val okHttpClient: OkHttpClient,
        private val cacheEvictor: TwoBucketCacheEvictor,
        private val activeUpnpHolder: ActiveUpnpHolder,
        private val remoteState: RemotePlayerState,
        private val serverHealth: com.fabledsword.minstrel.connectivity.NetworkStatusController,
        private val authStore: AuthStore,
        private val replayGains: ReplayGainStore,
        private val sonosQueue: SonosQueueLoader,
        private val singleTrack: SingleTrackLoader,
    ) {
        private val cacheDir: File = File(context.cacheDir, "audio_cache").apply { mkdirs() }

        val simpleCache: SimpleCache =
            SimpleCache(
                cacheDir,
                cacheEvictor,
                StandaloneDatabaseProvider(context),
            ).also(cacheEvictor::attach)

        // MutableSharedFlow with extraBufferCapacity=1 + DROP_OLDEST so a burst
        // of drop events (rapid SOAP failures during a single tear-down) surfaces
        // as one snackbar rather than queueing N.
        private val dropEventsInternal =
            MutableSharedFlow<String>(
                replay = 0,
                extraBufferCapacity = 1,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )
        val dropEvents: SharedFlow<String> = dropEventsInternal.asSharedFlow()

        // Track ids whose remote playback stalled and could not be resumed. Same
        // buffering rationale as dropEvents: a burst is one problem, not N.
        private val stallEventsInternal =
            MutableSharedFlow<String>(
                replay = 0,
                extraBufferCapacity = 1,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )
        val stallEvents: SharedFlow<String> = stallEventsInternal.asSharedFlow()

        // Fires when the renderer is found to have reached the end of a queue
        // shorter than ours -- i.e. part of the queue load never landed. The
        // controller owns queue loading, so it collects this and rebuilds.
        // Same one-is-enough buffering: repeated notices are the same problem.
        private val queueRepairInternal =
            MutableSharedFlow<Unit>(
                replay = 0,
                extraBufferCapacity = 1,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )
        val queueRepairEvents: SharedFlow<Unit> = queueRepairInternal.asSharedFlow()

        // Raw renderer transport readings, change-gated. Unlike the flows above
        // this one carries a SEQUENCE — the diagnostics flap detector needs
        // several readings in a row to tell oscillation from a normal track
        // transition — so it buffers more than one and drops oldest under
        // pressure rather than collapsing to the latest.
        private val transportInternal =
            MutableSharedFlow<TransportObservation>(
                replay = 0,
                extraBufferCapacity = TRANSPORT_EVENT_BUFFER,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )
        val transportEvents: SharedFlow<TransportObservation> = transportInternal.asSharedFlow()

        fun build(): Player {
            val exo = buildExoPlayer()
            return MinstrelForwardingPlayer(
                delegate = exo,
                holder = activeUpnpHolder,
                remoteState = remoteState,
                castNetworkLock = CastNetworkLock(context),
                networkStatus = serverHealth,
                singleTrack = singleTrack,
                events =
                    MinstrelForwardingPlayer.RemoteEvents(
                        onDrop = { name -> emitDrop(name) },
                        onStalled = { trackId -> stallEventsInternal.tryEmit(trackId) },
                        onQueueTruncated = { queueRepairInternal.tryEmit(Unit) },
                        onTransport = { transportInternal.tryEmit(it) },
                        onRendererTrack = { sonosQueue.onRendererTrack(it) },
                    ),
            )
        }

        private fun buildExoPlayer(): ExoPlayer {
            val httpDataSource = OkHttpDataSource.Factory(okHttpClient)
            // Gate network reads on ServerHealth so a cache miss while offline
            // fails fast with an OfflineException instead of hitting an OkHttp
            // timeout. CacheDataSource only consults the upstream factory on a
            // cache miss, so playback of cached audio is unaffected.
            val gatedUpstream = OfflineGatedDataSourceFactory(httpDataSource, serverHealth)
            val cacheDataSource =
                CacheDataSource
                    .Factory()
                    .setCache(simpleCache)
                    .setUpstreamDataSourceFactory(gatedUpstream)
                    .setCacheWriteDataSinkFactory(
                        CacheDataSink
                            .Factory()
                            .setCache(simpleCache)
                            .setFragmentSize(C.LENGTH_UNSET.toLong()),
                    )
            val mediaSourceFactory =
                DefaultMediaSourceFactory(context)
                    .setDataSourceFactory(cacheDataSource)

            // Loudness normalization runs inside the audio sink so
            // each track's gain starts on its first sample. Audio offload would
            // bypass the sink's processors; ExoPlayer leaves it off unless asked
            // (TrackSelectionParameters.audioOffloadPreferences), and nothing here
            // asks, so leveling always applies.
            val gainProcessor =
                GainAudioProcessor(
                    prefs = { authStore.normalization.value },
                    store = replayGains,
                )
            val renderersFactory =
                object : DefaultRenderersFactory(context) {
                    override fun buildAudioSink(
                        context: Context,
                        enableFloatOutput: Boolean,
                        enableAudioOutputPlaybackParams: Boolean,
                    ): AudioSink =
                        DefaultAudioSink
                            .Builder(context)
                            .setEnableFloatOutput(enableFloatOutput)
                            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                            .setAudioProcessors(arrayOf<AudioProcessor>(gainProcessor))
                            .build()
                }

            val exo =
                ExoPlayer
                    .Builder(context, renderersFactory)
                    .setMediaSourceFactory(mediaSourceFactory)
                    .setAudioAttributes(
                        AudioAttributes
                            .Builder()
                            .setUsage(C.USAGE_MEDIA)
                            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                            .build(),
                        // handleAudioFocus =
                        true,
                    ).setHandleAudioBecomingNoisy(true)
                    .build()
            // The processor finds a track's neighbours in play order, which
            // depends on shuffle mode.
            gainProcessor.shuffleEnabled = exo.shuffleModeEnabled
            exo.addListener(
                object : Player.Listener {
                    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                        gainProcessor.shuffleEnabled = shuffleModeEnabled
                    }
                },
            )
            return exo
        }

        /**
         * BitmapLoader for the MediaSession's notification / lock-screen art.
         * Backed by the shared [okHttpClient] so it inherits the same
         * BaseUrlInterceptor placeholder rewrite + auth cookie that Coil uses
         * for in-app covers — without it the default DefaultHttpDataSource
         * loader can't resolve `http://placeholder.invalid/...` and would 401
         * on the cover endpoint. Wrapped in CacheBitmapLoader so a cover the
         * notification already fetched isn't re-loaded on every metadata
         * refresh. Lets the album-cover artworkUri set in
         * [PlayerController.toMediaItem] actually render on the media card.
         */
        fun buildBitmapLoader(): BitmapLoader =
            CacheBitmapLoader(
                DataSourceBitmapLoader
                    .Builder(context)
                    .setDataSourceFactory(OkHttpDataSource.Factory(okHttpClient))
                    .build(),
            )

        private companion object {
            // Enough readings to hold a whole flap episode plus the normal
            // transitions around it; the detector's window is only a few seconds.
            const val TRANSPORT_EVENT_BUFFER = 32
        }

        private fun emitDrop(routeName: String) {
            dropEventsInternal.tryEmit(routeName)
        }
    }
