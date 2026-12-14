package com.fabledsword.minstrel.cache.audiocache

import java.util.TreeSet

/** Which budget a cached track's bytes count against. */
enum class CacheBucket { LIKED, RECENT }

/**
 * The bookkeeping behind [TwoBucketCacheEvictor]: which budget each cached
 * span counts against, how full each budget is, and which span to drop
 * next. It knows nothing of Media3, so it is tested directly.
 *
 * A span belongs to [CacheBucket.LIKED] when its key (the track id) is in
 * the liked set, and to [CacheBucket.RECENT] otherwise. A track that is
 * liked and also recently played is therefore charged to Liked only; the
 * two budgets never count the same bytes. Each bucket drops its own
 * least-recently-used span first, so filling one never evicts the other.
 *
 * Nothing is evicted until [setLiked] has been called once. Before then
 * every span would read as Recently played, and trimming at the Recently
 * played cap would throw away liked audio at startup.
 *
 * Not thread-safe; the evictor serialises every call.
 */
class BucketLedger<S : Any>(
    private val keyOf: (S) -> String,
    private val lengthOf: (S) -> Long,
    lruOrder: Comparator<S>,
) {
    private val spans =
        mapOf(
            CacheBucket.LIKED to TreeSet(lruOrder),
            CacheBucket.RECENT to TreeSet(lruOrder),
        )
    private val bytes = mutableMapOf(CacheBucket.LIKED to 0L, CacheBucket.RECENT to 0L)
    private val spansByKey = HashMap<String, MutableSet<S>>()
    private val bucketByKey = HashMap<String, CacheBucket>()
    private var liked: Set<String> = emptySet()
    private var armed = false

    /** Cap on Liked bytes; 0 means unlimited. */
    var likedCapBytes: Long = 0L

    /** Cap on Recently played bytes; 0 means unlimited. */
    var recentCapBytes: Long = 0L

    fun bucketOf(key: String): CacheBucket = if (key in liked) CacheBucket.LIKED else CacheBucket.RECENT

    fun bytesIn(bucket: CacheBucket): Long = bytes.getValue(bucket)

    /** Bytes the Liked budget can still take; [Long.MAX_VALUE] when unlimited. */
    fun likedRoomBytes(): Long =
        when {
            likedCapBytes <= 0L -> Long.MAX_VALUE
            else -> (likedCapBytes - bytesIn(CacheBucket.LIKED)).coerceAtLeast(0L)
        }

    fun add(span: S) {
        val key = keyOf(span)
        val bucket = bucketByKey[key] ?: bucketOf(key).also { bucketByKey[key] = it }
        if (spans.getValue(bucket).add(span)) {
            bytes[bucket] = bytesIn(bucket) + lengthOf(span)
            spansByKey.getOrPut(key) { HashSet() }.add(span)
        }
    }

    fun remove(span: S) {
        val key = keyOf(span)
        val bucket = bucketByKey[key] ?: return
        if (spans.getValue(bucket).remove(span)) {
            bytes[bucket] = bytesIn(bucket) - lengthOf(span)
        }
        val forKey = spansByKey[key] ?: return
        forKey.remove(span)
        if (forKey.isEmpty()) {
            spansByKey.remove(key)
            bucketByKey.remove(key)
        }
    }

    /**
     * Replace the liked set and move every cached track whose bucket
     * changed: a newly liked track's bytes leave Recently played for Liked,
     * an unliked track's go the other way. Arms eviction.
     */
    fun setLiked(ids: Set<String>) {
        liked = ids
        armed = true
        val moves = bucketByKey.filter { (key, bucket) -> bucketOf(key) != bucket }.keys.toList()
        for (key in moves) {
            val from = bucketByKey.getValue(key)
            val to = bucketOf(key)
            for (span in spansByKey[key].orEmpty()) {
                if (spans.getValue(from).remove(span)) {
                    bytes[from] = bytesIn(from) - lengthOf(span)
                    spans.getValue(to).add(span)
                    bytes[to] = bytesIn(to) + lengthOf(span)
                }
            }
            bucketByKey[key] = to
        }
    }

    /**
     * The span to drop next, or null when both budgets fit. [pendingKey] and
     * [pendingBytes] describe a write about to start, so room is made for it
     * in its own bucket first. Recently played is trimmed before Liked.
     */
    fun nextEviction(
        pendingKey: String? = null,
        pendingBytes: Long = 0L,
    ): S? {
        if (!armed) return null
        val pendingBucket = pendingKey?.let(::bucketOf)
        return listOf(CacheBucket.RECENT, CacheBucket.LIKED).firstNotNullOfOrNull { bucket ->
            val incoming = if (bucket == pendingBucket) pendingBytes.coerceAtLeast(0L) else 0L
            oldestIfOver(bucket, incoming)
        }
    }

    private fun oldestIfOver(
        bucket: CacheBucket,
        incoming: Long,
    ): S? {
        val cap = if (bucket == CacheBucket.LIKED) likedCapBytes else recentCapBytes
        val over = cap > 0L && bytesIn(bucket) + incoming > cap
        return if (over) spans.getValue(bucket).firstOrNull() else null
    }
}
