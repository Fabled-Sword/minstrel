package com.fabledsword.minstrel.player

import com.fabledsword.minstrel.player.output.upnp.TransportState
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RemoteStallWatchdogTest {
    private val uri = "http://server/api/tracks/t-1/stream.flac"
    private val other = "http://server/api/tracks/t-2/stream.flac"

    /** Feed one poll, defaulting everything to "playing normally". */
    private fun RemoteStallWatchdog.poll(
        trackUri: String = uri,
        state: TransportState = TransportState.PLAYING,
        statusOk: Boolean = true,
        playIntent: Boolean = true,
        positionMs: Long = 0L,
        nowMs: Long = 0L,
        queue: RemoteStallWatchdog.QueueState = RemoteStallWatchdog.QueueState.UNKNOWN,
    ) = onPoll(
        RemoteStallWatchdog.Poll(
            trackUri = trackUri,
            state = state,
            statusOk = statusOk,
            playIntent = playIntent,
            positionMs = positionMs,
            nowMs = nowMs,
            queue = queue,
        ),
    )

    /** Drive [n] stopped polls and return the last decision. */
    private fun RemoteStallWatchdog.stopFor(
        n: Int,
        nowMs: Long = 0L,
        queue: RemoteStallWatchdog.QueueState = RemoteStallWatchdog.QueueState.UNKNOWN,
        trackUri: String = uri,
    ): RemoteStallWatchdog.Decision {
        var last: RemoteStallWatchdog.Decision = RemoteStallWatchdog.Decision.None
        repeat(n) {
            last =
                poll(
                    trackUri = trackUri,
                    state = TransportState.STOPPED,
                    nowMs = nowMs,
                    queue = queue,
                )
        }
        return last
    }

    @Test
    fun `playing normally asks for nothing`() {
        val w = RemoteStallWatchdog()
        repeat(10) { assertIs<RemoteStallWatchdog.Decision.None>(w.poll(positionMs = it * 1000L)) }
    }

    @Test
    fun `a stop we asked for is not a stall`() {
        val w = RemoteStallWatchdog()
        repeat(10) {
            assertIs<RemoteStallWatchdog.Decision.None>(
                w.poll(state = TransportState.STOPPED, playIntent = false),
            )
        }
    }

    /**
     * Sonos passes through STOPPED between queue items. One or two readings
     * must never trigger a resume or every track change would fight itself.
     */
    @Test
    fun `a brief stop during a track transition is ignored`() {
        val w = RemoteStallWatchdog()
        assertIs<RemoteStallWatchdog.Decision.None>(w.stopFor(2))
    }

    @Test
    fun `a sustained unrequested stop asks for a resume`() {
        val w = RemoteStallWatchdog()
        val decision = w.stopFor(3)
        assertIs<RemoteStallWatchdog.Decision.Resume>(decision)
        assertEquals(1, decision.attempt)
    }

    /** The point of the resume: come back where the listener was. */
    @Test
    fun `resume carries the last position seen while playing`() {
        val w = RemoteStallWatchdog()
        w.poll(state = TransportState.PLAYING, positionMs = 113_000L)
        val decision = w.stopFor(3)
        assertIs<RemoteStallWatchdog.Decision.Resume>(decision)
        assertEquals(113_000L, decision.resumeAtMs)
    }

    /**
     * Someone pausing from the Sonos app or a wall controller owns the
     * transport. Grabbing it back would be a fight the user always loses.
     */
    @Test
    fun `a pause from elsewhere is left alone`() {
        val w = RemoteStallWatchdog()
        repeat(10) {
            assertIs<RemoteStallWatchdog.Decision.None>(w.poll(state = TransportState.PAUSED))
        }
    }

    @Test
    fun `transitioning is not treated as a stall`() {
        val w = RemoteStallWatchdog()
        repeat(10) {
            assertIs<RemoteStallWatchdog.Decision.None>(
                w.poll(state = TransportState.TRANSITIONING),
            )
        }
    }

    /**
     * A renderer reporting ERROR_OCCURRED is the unambiguous signal, and it
     * should not have to also say STOPPED before we act.
     */
    @Test
    fun `a transport reporting an error counts as a stall`() {
        val w = RemoteStallWatchdog()
        var last: RemoteStallWatchdog.Decision = RemoteStallWatchdog.Decision.None
        repeat(3) { last = w.poll(state = TransportState.PLAYING, statusOk = false) }
        assertIs<RemoteStallWatchdog.Decision.Resume>(last)
    }

    @Test
    fun `retries are spaced out rather than fired every poll`() {
        val w = RemoteStallWatchdog()
        assertIs<RemoteStallWatchdog.Decision.Resume>(w.stopFor(3, nowMs = 0L))
        // Immediately after, still stopped: too soon to try again.
        assertIs<RemoteStallWatchdog.Decision.None>(w.stopFor(1, nowMs = 1_000L))
        assertIs<RemoteStallWatchdog.Decision.None>(w.stopFor(1, nowMs = 4_999L))
        // Past the spacing, the next attempt goes out.
        val second = w.stopFor(1, nowMs = 5_000L)
        assertIs<RemoteStallWatchdog.Decision.Resume>(second)
        assertEquals(2, second.attempt)
    }

    /**
     * The failure this guards against is an unplayable file turning into an
     * endless retry loop against the renderer.
     */
    @Test
    fun `attempts are capped and then it gives up exactly once`() {
        val w = RemoteStallWatchdog()
        assertIs<RemoteStallWatchdog.Decision.Resume>(w.stopFor(3, nowMs = 0L))
        assertIs<RemoteStallWatchdog.Decision.Resume>(w.stopFor(1, nowMs = 5_000L))
        assertIs<RemoteStallWatchdog.Decision.Resume>(w.stopFor(1, nowMs = 10_000L))
        assertIs<RemoteStallWatchdog.Decision.GiveUp>(w.stopFor(1, nowMs = 15_000L))
        // Reported once; after that it stays quiet instead of spamming.
        repeat(20) {
            assertIs<RemoteStallWatchdog.Decision.None>(w.stopFor(1, nowMs = 20_000L + it * 5_000L))
        }
    }

    @Test
    fun `moving to another track restores the attempt budget`() {
        val w = RemoteStallWatchdog()
        assertIs<RemoteStallWatchdog.Decision.Resume>(w.stopFor(3, nowMs = 0L))
        assertIs<RemoteStallWatchdog.Decision.Resume>(w.stopFor(1, nowMs = 5_000L))
        assertIs<RemoteStallWatchdog.Decision.Resume>(w.stopFor(1, nowMs = 10_000L))
        assertIs<RemoteStallWatchdog.Decision.GiveUp>(w.stopFor(1, nowMs = 15_000L))

        // A different track is a different problem.
        w.poll(trackUri = other, state = TransportState.PLAYING, nowMs = 16_000L)
        w.poll(trackUri = other, state = TransportState.STOPPED, nowMs = 20_000L)
        w.poll(trackUri = other, state = TransportState.STOPPED, nowMs = 20_000L)
        // Held in a val: a var mutated inside a lambda can't be smart-cast.
        val onNewTrack = w.poll(trackUri = other, state = TransportState.STOPPED, nowMs = 20_000L)
        assertIs<RemoteStallWatchdog.Decision.Resume>(onNewTrack)
        assertEquals(1, onNewTrack.attempt)
    }

    /**
     * A track that stalls, recovers and stalls again later gets the full
     * budget the second time — otherwise one bad patch early in a long track
     * would leave it defenceless for the rest.
     */
    @Test
    fun `recovering to playing restores the attempt budget`() {
        val w = RemoteStallWatchdog()
        assertIs<RemoteStallWatchdog.Decision.Resume>(w.stopFor(3, nowMs = 0L))
        w.poll(state = TransportState.PLAYING, positionMs = 60_000L, nowMs = 6_000L)

        val again = w.stopFor(3, nowMs = 30_000L)
        assertIs<RemoteStallWatchdog.Decision.Resume>(again)
        assertEquals(1, again.attempt)
        assertEquals(60_000L, again.resumeAtMs)
    }

    // A stopped renderer can mean three different things. Before QueueState
    // they were indistinguishable, and all three were treated as a stall.

    /**
     * The regression that mattered most: reaching the end of the queue is how
     * every listening session ends. Treating it as a stall meant retrying the
     * last track three times and then raising a `stalled` error for playback
     * that finished perfectly normally.
     */
    @Test
    fun `reaching the end of the queue is not a stall`() {
        val w = RemoteStallWatchdog()
        repeat(20) {
            assertIs<RemoteStallWatchdog.Decision.None>(
                w.stopFor(1, nowMs = it * 1_000L, queue = RemoteStallWatchdog.QueueState.COMPLETE),
            )
        }
    }

    /** And it must not quietly spend the budget it never needed. */
    @Test
    fun `a completed queue leaves the attempt budget untouched`() {
        val w = RemoteStallWatchdog()
        w.stopFor(5, queue = RemoteStallWatchdog.QueueState.COMPLETE)
        // Same track, now genuinely stalled: full budget, first attempt.
        val decision = w.stopFor(3, nowMs = 30_000L)
        assertIs<RemoteStallWatchdog.Decision.Resume>(decision)
        assertEquals(1, decision.attempt)
    }

    /**
     * The bug behind all of this: the renderer stopped because it reached the
     * end of a queue we failed to fully load. Re-playing the finished track is
     * the wrong remedy — the queue is what's broken.
     */
    @Test
    fun `running off the end of a truncated queue asks for a repair`() {
        val w = RemoteStallWatchdog()
        val decision = w.stopFor(3, queue = RemoteStallWatchdog.QueueState.TRUNCATED)
        assertIs<RemoteStallWatchdog.Decision.RepairQueue>(decision)
        assertEquals(1, decision.attempt)
    }

    /** A renderer with tracks left that stopped anyway really has stalled. */
    @Test
    fun `stopping mid-queue is still a stall`() {
        val w = RemoteStallWatchdog()
        val decision = w.stopFor(3, queue = RemoteStallWatchdog.QueueState.HAS_MORE)
        assertIs<RemoteStallWatchdog.Decision.Resume>(decision)
    }

    /**
     * A renderer that doesn't report NrTracks usefully must keep the old
     * behaviour rather than being told its queue is fine or broken.
     */
    @Test
    fun `an unknown queue state falls back to resuming`() {
        val w = RemoteStallWatchdog()
        assertIs<RemoteStallWatchdog.Decision.Resume>(
            w.stopFor(3, queue = RemoteStallWatchdog.QueueState.UNKNOWN),
        )
    }

    /** Repairs are bounded by the same budget, so a renderer that will not
     *  grow its queue stops being asked. */
    @Test
    fun `repairs are capped and then it gives up`() {
        val w = RemoteStallWatchdog()
        val truncated = RemoteStallWatchdog.QueueState.TRUNCATED
        assertIs<RemoteStallWatchdog.Decision.RepairQueue>(
            w.stopFor(3, nowMs = 0L, queue = truncated),
        )
        assertIs<RemoteStallWatchdog.Decision.RepairQueue>(
            w.stopFor(1, nowMs = 5_000L, queue = truncated),
        )
        assertIs<RemoteStallWatchdog.Decision.RepairQueue>(
            w.stopFor(1, nowMs = 10_000L, queue = truncated),
        )
        assertIs<RemoteStallWatchdog.Decision.GiveUp>(
            w.stopFor(1, nowMs = 15_000L, queue = truncated),
        )
    }

    /**
     * A successful repair adds tracks, so the renderer moves on to one it had
     * never seen. That is a new track, which restores the budget by the same
     * rule any other track change does.
     */
    @Test
    fun `a repair that works hands the next track a full budget`() {
        val w = RemoteStallWatchdog()
        assertIs<RemoteStallWatchdog.Decision.RepairQueue>(
            w.stopFor(3, queue = RemoteStallWatchdog.QueueState.TRUNCATED),
        )
        w.poll(trackUri = other, state = TransportState.PLAYING, nowMs = 6_000L)
        val next = w.stopFor(3, nowMs = 30_000L, trackUri = other)
        assertIs<RemoteStallWatchdog.Decision.Resume>(next)
        assertEquals(1, next.attempt)
    }

    @Test
    fun `reset forgets everything`() {
        val w = RemoteStallWatchdog()
        assertIs<RemoteStallWatchdog.Decision.Resume>(w.stopFor(3, nowMs = 0L))
        w.reset()
        val afterReset = w.stopFor(3, nowMs = 1_000L)
        assertIs<RemoteStallWatchdog.Decision.Resume>(afterReset)
        assertEquals(1, afterReset.attempt)
        assertTrue(afterReset.resumeAtMs == 0L)
    }
}
