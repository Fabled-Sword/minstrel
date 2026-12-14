package com.fabledsword.minstrel.player

import com.fabledsword.minstrel.models.TrackRef
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The queue filter for server-missing tracks. The index arithmetic is the part worth pinning:
 * getting it wrong starts playback on the wrong track, which is a subtler and
 * more annoying bug than the one being fixed.
 */
class DropUnavailableTest {
    private fun track(
        id: String,
        unavailable: Boolean = false,
    ) = TrackRef(
        id = id,
        title = id,
        albumId = "al-1",
        artistId = "ar-1",
        unavailable = unavailable,
    )

    private fun queue(vararg spec: Pair<String, Boolean>) = spec.map { (id, missing) -> track(id, missing) }

    @Test
    fun `a queue with nothing missing is returned untouched`() {
        val tracks = queue("a" to false, "b" to false, "c" to false)
        val out = dropUnavailable(tracks, initialIndex = 1)
        assertEquals(tracks, out.tracks)
        assertEquals(1, out.initialIndex)
    }

    @Test
    fun `missing tracks are dropped`() {
        val out = dropUnavailable(queue("a" to false, "b" to true, "c" to false), 0)
        assertEquals(listOf("a", "c"), out.tracks.map { it.id })
    }

    /**
     * The whole reason for the index math: two removals ahead of the target
     * would otherwise start playback two tracks early.
     */
    @Test
    fun `the starting index follows its track past earlier removals`() {
        val out =
            dropUnavailable(
                queue("a" to true, "b" to true, "c" to false, "d" to false),
                initialIndex = 2,
            )
        assertEquals(listOf("c", "d"), out.tracks.map { it.id })
        assertEquals(0, out.initialIndex)
        assertEquals("c", out.tracks[out.initialIndex].id)
    }

    @Test
    fun `removals after the starting index leave it alone`() {
        val out =
            dropUnavailable(
                queue("a" to false, "b" to false, "c" to true),
                initialIndex = 1,
            )
        assertEquals("b", out.tracks[out.initialIndex].id)
    }

    /** Tapping a missing track starts the next playable one — it gets skipped. */
    @Test
    fun `asking to start on a missing track starts on the next playable one`() {
        val out =
            dropUnavailable(
                queue("a" to false, "b" to true, "c" to false),
                initialIndex = 1,
            )
        assertEquals("c", out.tracks[out.initialIndex].id)
    }

    @Test
    fun `a missing track at the end cannot push the index out of bounds`() {
        val out =
            dropUnavailable(
                queue("a" to false, "b" to false, "c" to true),
                initialIndex = 2,
            )
        assertTrue(out.initialIndex in out.tracks.indices)
        assertEquals("b", out.tracks[out.initialIndex].id)
    }

    /**
     * The caller treats this as "don't touch the player". Replacing what is
     * currently playing with silence, because a stale list turned out to be
     * entirely missing, would be worse than ignoring the request.
     */
    @Test
    fun `an entirely missing queue comes back empty`() {
        val out = dropUnavailable(queue("a" to true, "b" to true), 0)
        assertTrue(out.tracks.isEmpty())
        assertEquals(0, out.initialIndex)
    }

    @Test
    fun `an empty queue stays empty`() {
        val out = dropUnavailable(emptyList(), 0)
        assertTrue(out.tracks.isEmpty())
    }
}
