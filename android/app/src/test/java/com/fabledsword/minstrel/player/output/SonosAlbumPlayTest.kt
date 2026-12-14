package com.fabledsword.minstrel.player.output

import com.fabledsword.minstrel.models.TrackRef
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * The Sonos queue plays straight through, so a track's album play is judged
 * from its neighbours in the list sent. The rule itself is GainMath's and is
 * tested there; this checks the queue hands it each track's neighbours, and
 * that a track with no album counts as none.
 */
class SonosAlbumPlayTest {
    private fun t(
        album: String,
        n: Int?,
    ) = TrackRef(id = "$album-$n", title = "", albumId = album, artistId = "", trackNumber = n)

    private fun asAlbum(queue: List<TrackRef>) = queue.indices.map { SonosQueueLoader.playingAsAlbum(queue, it) }

    @Test
    fun `each track is judged by its own neighbours in the queue`() {
        assertEquals(
            listOf(true, true, false, false),
            asAlbum(listOf(t("a", 1), t("a", 2), t("b", 7), t("c", 1))),
        )
        assertEquals(listOf(false, false), asAlbum(listOf(t("", 1), t("", 2))))
    }
}
