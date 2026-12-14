package com.fabledsword.minstrel.cache.audiocache

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The two audio-cache budgets: Liked songs and Recently played. A track
 * that is liked and also played counts against Liked only, and each budget
 * drops its own least-recently-used audio first.
 */
class BucketLedgerTest {
    private data class Span(
        val key: String,
        val position: Long,
        val length: Long,
        val touched: Long,
    )

    private fun ledger(
        likedCap: Long = 0L,
        recentCap: Long = 0L,
    ) = BucketLedger<Span>(
        keyOf = { it.key },
        lengthOf = { it.length },
        lruOrder = compareBy<Span> { it.touched }.thenBy { it.key }.thenBy { it.position },
    ).apply {
        likedCapBytes = likedCap
        recentCapBytes = recentCap
    }

    /** Drop spans the way the evictor does, until both budgets fit. */
    private fun BucketLedger<Span>.drain(): List<Span> {
        val dropped = mutableListOf<Span>()
        while (true) {
            val span = nextEviction() ?: return dropped
            remove(span)
            dropped += span
        }
    }

    @Test
    fun `a liked track's bytes count against Liked only`() {
        val l = ledger()
        l.setLiked(setOf("liked"))
        l.add(Span("liked", 0, 300, touched = 1))
        l.add(Span("other", 0, 200, touched = 2))

        assertEquals(300, l.bytesIn(CacheBucket.LIKED))
        assertEquals(200, l.bytesIn(CacheBucket.RECENT))
    }

    @Test
    fun `filling Recently played drops its oldest audio and never liked audio`() {
        val l = ledger(likedCap = 1_000, recentCap = 250)
        l.setLiked(setOf("liked"))
        val liked = Span("liked", 0, 100, touched = 0)
        val oldest = Span("a", 0, 100, touched = 1)
        l.add(liked)
        l.add(oldest)
        l.add(Span("b", 0, 100, touched = 2))
        l.add(Span("c", 0, 100, touched = 3))

        assertEquals(listOf(oldest), l.drain())
        assertEquals(200, l.bytesIn(CacheBucket.RECENT))
        assertEquals(100, l.bytesIn(CacheBucket.LIKED))
    }

    @Test
    fun `filling Liked drops its least recently played liked audio`() {
        val l = ledger(likedCap = 150, recentCap = 1_000)
        l.setLiked(setOf("x", "y"))
        val older = Span("x", 0, 100, touched = 1)
        l.add(older)
        l.add(Span("y", 0, 100, touched = 2))
        l.add(Span("recent", 0, 500, touched = 0))

        assertEquals(listOf(older), l.drain())
        assertEquals(500, l.bytesIn(CacheBucket.RECENT))
    }

    @Test
    fun `liking a cached track moves its bytes into Liked`() {
        val l = ledger(likedCap = 1_000, recentCap = 150)
        l.setLiked(emptySet())
        l.add(Span("t", 0, 100, touched = 1))
        l.add(Span("t", 100, 50, touched = 2))
        l.add(Span("u", 0, 100, touched = 3))
        assertEquals(250, l.bytesIn(CacheBucket.RECENT))

        l.setLiked(setOf("t"))

        assertEquals(150, l.bytesIn(CacheBucket.LIKED))
        assertEquals(100, l.bytesIn(CacheBucket.RECENT))
        assertEquals(emptyList(), l.drain())
    }

    @Test
    fun `unliking moves the bytes to Recently played, which then trims`() {
        val l = ledger(likedCap = 1_000, recentCap = 150)
        l.setLiked(setOf("t"))
        val unliked = Span("t", 0, 100, touched = 1)
        l.add(unliked)
        l.add(Span("u", 0, 100, touched = 2))

        l.setLiked(emptySet())

        assertEquals(listOf(unliked), l.drain())
        assertEquals(0, l.bytesIn(CacheBucket.LIKED))
    }

    @Test
    fun `shrinking a cap trims at once`() {
        val l = ledger(recentCap = 1_000)
        l.setLiked(emptySet())
        l.add(Span("a", 0, 100, touched = 1))
        l.add(Span("b", 0, 100, touched = 2))
        assertEquals(emptyList(), l.drain())

        l.recentCapBytes = 100

        assertEquals(listOf("a"), l.drain().map { it.key })
    }

    @Test
    fun `a cap of 0 never evicts`() {
        val l = ledger(likedCap = 0, recentCap = 0)
        l.setLiked(setOf("liked"))
        repeat(50) { l.add(Span("k$it", 0, 1_000_000, touched = it.toLong())) }
        l.add(Span("liked", 0, 1_000_000, touched = 99))

        assertNull(l.nextEviction())
    }

    @Test
    fun `nothing is evicted before the liked set is known`() {
        val l = ledger(likedCap = 100, recentCap = 100)
        l.add(Span("maybe-liked", 0, 500, touched = 1))

        assertNull(l.nextEviction())
    }

    @Test
    fun `a write about to start makes room in its own bucket`() {
        val l = ledger(likedCap = 1_000, recentCap = 200)
        l.setLiked(setOf("liked"))
        l.add(Span("a", 0, 150, touched = 1))

        assertNull(l.nextEviction(pendingKey = "liked", pendingBytes = 100))
        assertEquals("a", l.nextEviction(pendingKey = "new", pendingBytes = 100)?.key)
    }

    @Test
    fun `Liked room is what the Liked cap has left`() {
        val l = ledger(likedCap = 500)
        l.setLiked(setOf("x"))
        l.add(Span("x", 0, 200, touched = 1))

        assertEquals(300, l.likedRoomBytes())
        l.likedCapBytes = 0
        assertEquals(Long.MAX_VALUE, l.likedRoomBytes())
    }
}
