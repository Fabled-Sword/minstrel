package com.fabledsword.minstrel.diagnostics

import com.fabledsword.minstrel.player.TransportObservation
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The rule deciding when renderer transport changes are worth recording as an
 * episode. Worth pinning because both failure directions are costly: too eager
 * and every track transition writes a summary that buries the real one, too
 * shy and a real stutter goes unmeasured.
 */
class TransportFlapDetectorTest {
    private fun obs(
        state: String,
        atMs: Long,
        track: Int = 1,
        posMs: Long = 0L,
    ) = TransportObservation(
        state = state,
        statusOk = true,
        trackNumber = track,
        positionMs = posMs,
        playIntent = true,
        atElapsedMs = atMs,
    )

    /**
     * PLAYING -> TRANSITIONING -> PLAYING is what a queue advance looks like.
     * It happens on every single track and must never be recorded as a fault.
     */
    @Test
    fun `an ordinary track transition is not an episode`() {
        val d = TransportFlapDetector()
        assertNull(d.onChange(obs("PLAYING", 0)))
        assertNull(d.onChange(obs("TRANSITIONING", 1_000)))
        assertNull(d.onChange(obs("PLAYING", 2_000)))
    }

    @Test
    fun `four changes inside the window is an episode`() {
        val d = TransportFlapDetector()
        d.onChange(obs("PLAYING", 0))
        d.onChange(obs("STOPPED", 500))
        d.onChange(obs("PLAYING", 1_000))
        // assertNotNull returns the value, so the asserts below need no cast.
        val episode = assertNotNull(d.onChange(obs("STOPPED", 1_500)))
        assertEquals(4, episode.size)
        assertEquals(
            listOf("PLAYING", "STOPPED", "PLAYING", "STOPPED"),
            episode.map { it.state },
        )
    }

    /**
     * Changes spread thinly are normal listening — a few track advances over
     * a couple of minutes must not accumulate into a false episode.
     */
    @Test
    fun `changes spread beyond the window never accumulate`() {
        val d = TransportFlapDetector()
        repeat(20) { i ->
            assertNull(d.onChange(obs("PLAYING", i * 10_000L)))
        }
    }

    /** The window slides: old readings age out rather than counting forever. */
    @Test
    fun `readings older than the window are dropped`() {
        val d = TransportFlapDetector()
        d.onChange(obs("PLAYING", 0))
        d.onChange(obs("STOPPED", 1_000))
        // Long gap — the two above are now stale.
        assertNull(d.onChange(obs("PLAYING", 30_000)))
        assertNull(d.onChange(obs("STOPPED", 30_500)))
        // Only three fresh readings so far.
        assertNull(d.onChange(obs("PLAYING", 31_000)))
        assertNotNull(d.onChange(obs("STOPPED", 31_500)))
    }

    /**
     * A fault that persists produces a change every poll. Without the cooldown
     * every one of them would write a summary, which is exactly the noise that
     * makes a diagnostics dump unreadable.
     */
    @Test
    fun `a sustained fault reports one episode, not one per reading`() {
        val d = TransportFlapDetector()
        var episodes = 0
        repeat(40) { i ->
            if (d.onChange(obs(if (i % 2 == 0) "PLAYING" else "STOPPED", i * 500L)) != null) {
                episodes++
            }
        }
        assertEquals(1, episodes)
    }

    /** Past the cooldown, a fresh episode is worth recording again. */
    @Test
    fun `a later episode reports again once the cooldown has passed`() {
        val d = TransportFlapDetector()
        repeat(4) { d.onChange(obs("PLAYING", it * 500L)) }
        val second = (0 until 4).map { d.onChange(obs("STOPPED", 90_000 + it * 500L)) }
        assertEquals(1, second.count { it != null })
    }

    @Test
    fun `reset forgets the window and the cooldown`() {
        val d = TransportFlapDetector()
        repeat(4) { d.onChange(obs("PLAYING", it * 500L)) }
        d.reset()
        repeat(3) { d.onChange(obs("PLAYING", 3_000 + it * 500L)) }
        // A 4th change after reset is a new episode, cooldown notwithstanding.
        assertNotNull(d.onChange(obs("STOPPED", 5_000)))
    }

    /** The episode is a snapshot — later readings must not mutate it. */
    @Test
    fun `a returned episode is not mutated by later readings`() {
        val d = TransportFlapDetector()
        d.onChange(obs("PLAYING", 0))
        d.onChange(obs("STOPPED", 500))
        d.onChange(obs("PLAYING", 1_000))
        val episode = assertNotNull(d.onChange(obs("STOPPED", 1_500)))
        val sizeAtCapture = episode.size
        repeat(5) { d.onChange(obs("PLAYING", 2_000 + it * 500L)) }
        assertEquals(sizeAtCapture, episode.size)
    }
}
