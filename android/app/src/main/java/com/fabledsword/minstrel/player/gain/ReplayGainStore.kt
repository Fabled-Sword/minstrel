package com.fabledsword.minstrel.player.gain

import com.fabledsword.minstrel.api.endpoints.ReplayGainApi
import com.fabledsword.minstrel.cache.db.dao.CachedTrackDao
import com.fabledsword.minstrel.connectivity.NetworkStatusController
import com.fabledsword.minstrel.connectivity.ServerHealth
import com.fabledsword.minstrel.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.Retrofit
import retrofit2.create
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The gains the player levels by, looked up per track and
 * held for the life of the process. The audio thread reads them with [get];
 * [request] fills them in the background.
 *
 * Sources, most to least preferred:
 *  1. the library cache, synced with the gains, so cached audio levels
 *     offline;
 *  2. the server's replay-gain lookup, for a track not cached yet or
 *     measured since the last sync;
 *  3. none: the track plays as mastered, and the player picks the gain up
 *     the moment it lands.
 */
@Singleton
class ReplayGainStore internal constructor(
    private val scope: CoroutineScope,
    private val trackDao: CachedTrackDao,
    private val api: ReplayGainApi,
    private val serverHealth: () -> ServerHealth,
    private val clock: () -> Long,
) {
    @Inject
    constructor(
        @ApplicationScope scope: CoroutineScope,
        trackDao: CachedTrackDao,
        retrofit: Retrofit,
        network: NetworkStatusController,
    ) : this(
        scope = scope,
        trackDao = trackDao,
        api = retrofit.create(),
        serverHealth = { network.state.value },
        clock = System::currentTimeMillis,
    )

    private val gains = ConcurrentHashMap<String, ReplayGain>()
    private val inflight: MutableSet<String> = ConcurrentHashMap.newKeySet()

    // When the server last said it had nothing for a track. Not cached for
    // good: the backfill may measure it minutes later.
    private val missedAt = ConcurrentHashMap<String, Long>()

    /** The track's gains, or null while they are unknown. Safe from any thread. */
    fun get(trackId: String): ReplayGain? = gains[trackId]

    /** Starts loading gains for any of [trackIds] not already known or loading. */
    fun request(trackIds: Collection<String>) {
        val now = clock()
        val wanted =
            trackIds.filter { id ->
                !gains.containsKey(id) &&
                    (missedAt[id]?.let { now - it > MISS_RETRY_MS } ?: true) &&
                    inflight.add(id)
            }
        if (wanted.isEmpty()) return
        scope.launch {
            try {
                load(wanted)
            } finally {
                inflight.removeAll(wanted.toSet())
            }
        }
    }

    internal suspend fun load(ids: List<String>) {
        fromCache(ids)
        val rest = ids.filter { !gains.containsKey(it) }
        val health = serverHealth()
        if (rest.isEmpty() || health == ServerHealth.Offline || health == ServerHealth.ServerDown) return
        for (batch in rest.chunked(MAX_IDS_PER_REQUEST)) {
            // A failed lookup leaves the batch unknown; the next request asks again.
            if (!fromServer(batch)) return
        }
    }

    private suspend fun fromCache(ids: List<String>) {
        val rows =
            try {
                trackDao.replayGains(ids)
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Throwable,
            ) {
                Timber.w(e, "replay gain: cache read failed")
                emptyList()
            }
        for (row in rows) {
            // A cached row without a track gain is not an answer: the server
            // may have measured the track since this device last synced.
            if (row.trackGain == null) continue
            gains[row.id] = ReplayGain(row.trackGain, row.trackPeak, row.albumGain, row.albumPeak)
        }
    }

    /** Asks the server about [batch]; false when it could not be asked. */
    private suspend fun fromServer(batch: List<String>): Boolean {
        val res =
            try {
                withTimeoutOrNull(REQUEST_TIMEOUT_MS) { api.getReplayGain(batch.joinToString(",")) }
            } catch (e: CancellationException) {
                throw e
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Throwable,
            ) {
                Timber.w(e, "replay gain: lookup failed")
                null
            } ?: return false
        val now = clock()
        for (id in batch) {
            val w = res.items[id]
            if (w == null) {
                missedAt[id] = now
            } else {
                gains[id] = ReplayGain(w.trackGain, w.trackPeak, w.albumGain, w.albumPeak)
            }
        }
        return true
    }

    private companion object {
        const val MAX_IDS_PER_REQUEST = 200 // the endpoint's limit
        const val REQUEST_TIMEOUT_MS = 10_000L
        const val MISS_RETRY_MS = 5 * 60_000L
    }
}
