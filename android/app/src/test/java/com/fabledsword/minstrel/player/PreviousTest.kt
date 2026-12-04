package com.fabledsword.minstrel.player

import com.fabledsword.minstrel.models.TrackRef
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Previous works as the web player's does: past the first 3 seconds it starts
 * the song over; before that it goes back a song. It greys out only in the
 * opening seconds of the queue's first song, where it has nothing to do.
 */
class PreviousTest {
    private val track = TrackRef(id = "t-1", title = "A song", albumId = "al-1", artistId = "ar-1")

    @Test
    fun `past three seconds, Previous starts the song over`() {
        assertTrue(previousRestarts(positionMs = 3_000, hasPrevious = true))
        assertTrue(PlayerUiState(currentTrack = track, positionMs = 45_000, hasPrevious = true).previousRestarts)
    }

    @Test
    fun `in the first three seconds, Previous goes back a song`() {
        assertFalse(previousRestarts(positionMs = 2_999, hasPrevious = true))
    }

    @Test
    fun `with nothing before it, Previous starts the song over`() {
        assertTrue(previousRestarts(positionMs = 500, hasPrevious = false))
    }

    @Test
    fun `Previous greys out only at the very start of the first song`() {
        assertFalse(PlayerUiState(currentTrack = track, positionMs = 1_000, hasPrevious = false).canSkipPrevious)
        assertTrue(PlayerUiState(currentTrack = track, positionMs = 3_000, hasPrevious = false).canSkipPrevious)
        assertTrue(PlayerUiState(currentTrack = track, positionMs = 0, hasPrevious = true).canSkipPrevious)
        assertFalse(PlayerUiState(currentTrack = null, positionMs = 10_000, hasPrevious = false).canSkipPrevious)
    }
}
