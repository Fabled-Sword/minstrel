package com.fabledsword.minstrel.cache.audiocache

import androidx.media3.common.C
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bytes held against each audio-cache budget, and how much more the Liked
 * budget can take ([Long.MAX_VALUE] when it is unlimited).
 */
data class CacheUsage(
    val likedBytes: Long,
    val recentBytes: Long,
    val likedRoomBytes: Long,
)

/**
 * The audio cache's eviction policy: two budgets, Liked songs and Recently
 * played, each with its own cap and its own least-recently-used order (see
 * [BucketLedger]). SimpleCache takes exactly one evictor, so this one
 * carries both budgets.
 *
 * [CacheBudgetSync] feeds it the signed-in user's liked set and the caps
 * from Storage settings, so a like, an unlike or a cap change applies at
 * once, without restarting the app.
 *
 * Locking: SimpleCache calls every [CacheEvictor] method while holding its
 * own monitor. Outside calls take the cache's monitor first and the
 * ledger's second, the same order as those callbacks, so the two never
 * deadlock.
 */
@Singleton
class TwoBucketCacheEvictor
    @Inject
    constructor() : CacheEvictor {
        private val ledger =
            BucketLedger<CacheSpan>(
                keyOf = { it.key },
                lengthOf = { it.length },
                lruOrder = compareBy<CacheSpan> { it.lastTouchTimestamp }.then(naturalOrder()),
            )

        @Volatile private var cache: Cache? = null

        /** Called once the SimpleCache exists, so updates can trim it. */
        fun attach(cache: Cache) {
            this.cache = cache
        }

        /** Apply a new liked set and caps, then trim whatever no longer fits. */
        fun update(
            likedIds: Set<String>,
            likedCapBytes: Long,
            recentCapBytes: Long,
        ) {
            val c = cache
            val apply = {
                ledger.likedCapBytes = likedCapBytes
                ledger.recentCapBytes = recentCapBytes
                ledger.setLiked(likedIds)
            }
            if (c == null) {
                synchronized(ledger) { apply() }
            } else {
                synchronized(c) {
                    synchronized(ledger) {
                        apply()
                        evict(c, pendingKey = null, pendingBytes = 0L)
                    }
                }
            }
        }

        fun usage(): CacheUsage =
            synchronized(ledger) {
                CacheUsage(
                    likedBytes = ledger.bytesIn(CacheBucket.LIKED),
                    recentBytes = ledger.bytesIn(CacheBucket.RECENT),
                    likedRoomBytes = ledger.likedRoomBytes(),
                )
            }

        override fun requiresCacheSpanTouches(): Boolean = true

        override fun onCacheInitialized() = Unit

        override fun onStartFile(
            cache: Cache,
            key: String,
            position: Long,
            length: Long,
        ) {
            synchronized(ledger) {
                evict(cache, key, if (length == C.LENGTH_UNSET.toLong()) 0L else length)
            }
        }

        override fun onSpanAdded(
            cache: Cache,
            span: CacheSpan,
        ) {
            synchronized(ledger) {
                ledger.add(span)
                evict(cache, pendingKey = null, pendingBytes = 0L)
            }
        }

        override fun onSpanRemoved(
            cache: Cache,
            span: CacheSpan,
        ) {
            synchronized(ledger) { ledger.remove(span) }
        }

        override fun onSpanTouched(
            cache: Cache,
            oldSpan: CacheSpan,
            newSpan: CacheSpan,
        ) {
            synchronized(ledger) {
                ledger.remove(oldSpan)
                ledger.add(newSpan)
                evict(cache, pendingKey = null, pendingBytes = 0L)
            }
        }

        private fun evict(
            cache: Cache,
            pendingKey: String?,
            pendingBytes: Long,
        ) {
            while (true) {
                val span = ledger.nextEviction(pendingKey, pendingBytes) ?: return
                cache.removeSpan(span)
                // removeSpan reports back through onSpanRemoved; removing here as
                // well guarantees the loop advances even if it did not.
                ledger.remove(span)
            }
        }
    }
