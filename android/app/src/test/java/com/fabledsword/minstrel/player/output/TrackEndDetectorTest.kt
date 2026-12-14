package com.fabledsword.minstrel.player.output

import com.fabledsword.minstrel.player.output.upnp.TransportState
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A one-track renderer says STOPPED both when a track plays out and when it
 * stops partway; only the first should start the next track.
 */
class TrackEndDetectorTest {
    private val d = TrackEndDetector()

    private fun poll(
        state: TransportState,
        positionMs: Long,
        durationMs: Long = 200_000L,
        known: Long = 0L,
    ) = d.onPoll(state, positionMs, durationMs, known)

    @Test
    fun `a stop just after the last playing reading near the end is an ending`() {
        poll(TransportState.PLAYING, 198_000L)
        assertTrue(poll(TransportState.STOPPED, 0L))
    }

    @Test
    fun `a stop partway through is not an ending`() {
        poll(TransportState.PLAYING, 90_000L)
        assertFalse(poll(TransportState.STOPPED, 90_000L))
    }

    @Test
    fun `the stop a renderer passes through while loading a track is not an ending`() {
        // Short track, never seen playing yet: without the playing guard,
        // position 0 would already be within the slack of the end.
        assertFalse(poll(TransportState.STOPPED, 0L, durationMs = 3_000L))
    }

    @Test
    fun `no media present after a track plays out is an ending`() {
        poll(TransportState.PLAYING, 199_500L)
        assertTrue(poll(TransportState.NO_MEDIA, 0L, durationMs = 0L))
    }

    @Test
    fun `a pause near the end is not an ending`() {
        poll(TransportState.PLAYING, 199_000L)
        assertFalse(poll(TransportState.PAUSED, 199_000L))
    }

    @Test
    fun `the library duration stands in for a renderer that reports none`() {
        poll(TransportState.PLAYING, 178_000L, durationMs = 0L, known = 180_000L)
        assertTrue(poll(TransportState.STOPPED, 0L, durationMs = 0L, known = 180_000L))
    }

    @Test
    fun `with no duration from anywhere nothing is judged an ending`() {
        poll(TransportState.PLAYING, 5_000L, durationMs = 0L)
        assertFalse(poll(TransportState.STOPPED, 0L, durationMs = 0L))
    }

    @Test
    fun `reset forgets the track that was playing`() {
        poll(TransportState.PLAYING, 199_000L)
        d.reset()
        assertFalse(poll(TransportState.STOPPED, 0L))
    }
}
