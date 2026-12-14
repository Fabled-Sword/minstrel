package com.fabledsword.minstrel.playlists.data

import com.fabledsword.minstrel.models.PlaylistRef
import com.fabledsword.minstrel.models.PlaylistTrackRef
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/** How the playlist screen shows a change before the server's copy comes back. */
class PlaylistEditsTest {
    private fun row(
        position: Int,
        trackId: String?,
    ) = PlaylistTrackRef(
        position = position,
        trackId = trackId,
        title = trackId ?: "gone",
        albumId = null,
        artistId = null,
    )

    private fun detail(vararg ids: String?) =
        PlaylistDetailRef(
            playlist = PlaylistRef(id = "p", userId = "me", name = "Road Songs", trackCount = ids.size),
            tracks = ids.mapIndexed { i, id -> row(i, id) },
        )

    private fun PlaylistDetailRef.ids() = tracks.map { it.trackId }

    private fun PlaylistDetailRef.positions() = tracks.map { it.position }

    @Test
    fun `removing an entry closes the gap and counts one fewer`() {
        val out = detail("a", "b", "c").withoutEntry(1)
        assertEquals(listOf("a", "c"), out.ids())
        assertEquals(listOf(0, 1), out.positions())
        assertEquals(2, out.playlist.trackCount)
    }

    @Test
    fun `moving an entry down and back up`() {
        val down = detail("a", "b", "c").withEntryMoved(0, 2)
        assertEquals(listOf("b", "c", "a"), down.ids())
        assertEquals(listOf(0, 1, 2), down.positions())
        assertEquals(listOf("a", "b", "c"), down.withEntryMoved(2, 0).ids())
    }

    @Test
    fun `a move nowhere or out of range changes nothing`() {
        val d = detail("a", "b")
        assertSame(d, d.withEntryMoved(1, 1))
        assertSame(d, d.withEntryMoved(0, 5))
        assertSame(d, d.withoutEntry(-1))
    }

    @Test
    fun `the order sent leaves out an entry whose song has left the library`() {
        assertEquals(listOf("a", "b"), detail("a", null, "b").trackOrder())
    }

    @Test
    fun `entry keys stay with the entry when an earlier one goes`() {
        val d = detail("a", "b", "a", null)
        assertEquals(listOf("a#1", "b#1", "a#2", "gone#1"), d.entryKeys())
        assertEquals(listOf("a#1", "a#2", "gone#1"), d.withoutEntry(1).entryKeys())
    }
}
