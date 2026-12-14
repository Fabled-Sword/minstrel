package com.fabledsword.minstrel.playlists.data

import com.fabledsword.minstrel.models.PlaylistTrackRef
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A playlist row can outlive its audio two ways — the track was removed
 * from the library, or the track is still there but its file is missing
 *. Both must be unplayable, and neither may be silently dropped
 * from the list the user curated.
 */
class PlaylistTrackAvailabilityTest {
    private fun row(
        position: Int = 0,
        trackId: String? = "t-$position",
        streamUrl: String? = "/api/tracks/t-$position/stream",
        unavailable: Boolean = false,
    ) = PlaylistTrackRef(
        position = position,
        trackId = trackId,
        title = "Track $position",
        albumId = "a-1",
        albumTitle = "Album",
        artistId = "ar-1",
        artistName = "Artist",
        durationSec = 137,
        streamUrl = streamUrl,
        unavailable = unavailable,
    )

    @Test
    fun `a playable row is available`() {
        assertTrue(row().isAvailable)
    }

    @Test
    fun `a removed track is unavailable`() {
        assertFalse(row(trackId = null, streamUrl = null).isAvailable)
    }

    @Test
    fun `a missing file is unavailable even though the track id survives`() {
        assertFalse(row(unavailable = true, streamUrl = null).isAvailable)
    }

    /**
     * The flag has to stand on its own. The server also withholds the
     * stream URL, but a cached detail fetched before the file went missing
     * can still carry a stale URL, and that must not resurrect the row.
     */
    @Test
    fun `the flag disqualifies a row that still has a stream url`() {
        assertFalse(row(unavailable = true).isAvailable)
    }

    @Test
    fun `queue building drops both kinds of dead row and keeps the rest`() {
        val queue =
            listOf(
                row(position = 0),
                row(position = 1, trackId = null, streamUrl = null),
                row(position = 2, unavailable = true, streamUrl = null),
                row(position = 3),
            ).toPlayableTrackRefs()

        assertEquals(listOf("t-0", "t-3"), queue.map { it.id })
    }
}
