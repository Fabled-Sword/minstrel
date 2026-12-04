package com.fabledsword.minstrel.player

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RemotePlayerStateTest {

    // A renderer error stops playback and is kept to report, but what the
    // listener asked for survives it, so a failed play can resume locally.
    @Test
    fun `an error stops playback and is recorded, and the play intent survives it`() {
        val state = RemotePlayerState()
        state.applyTransportPlaying()
        state.setPlayIntent(true)
        val ex = RuntimeException("connect timeout")
        state.applyError(ex)
        assertFalse(state.isPlaying)
        assertEquals(ex, state.lastError)
        assertTrue(state.lastPlayIntent)
    }

    @Test
    fun `recordPollFailure trips after threshold`() {
        val state = RemotePlayerState()
        // Threshold is 30 -- tolerate ~30s of screen-off WiFi sleep before
        // declaring the remote dropped. Pre-threshold calls all return false.
        repeat(DROP_THRESHOLD - 1) {
            assertFalse(state.recordPollFailure())
        }
        assertTrue(state.recordPollFailure())
    }

    @Test
    fun `recordPollSuccess clears the failure counter`() {
        val state = RemotePlayerState()
        repeat(DROP_THRESHOLD - 1) { state.recordPollFailure() }
        state.recordPollSuccess()
        assertFalse(state.recordPollFailure())
    }

    @Test
    fun `reset clears play intent`() {
        val state = RemotePlayerState()
        state.setPlayIntent(true)
        state.reset()
        assertFalse(state.lastPlayIntent)
    }

    private companion object {
        const val DROP_THRESHOLD = 30
    }
}
