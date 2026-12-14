package com.fabledsword.minstrel.player.output

import com.fabledsword.minstrel.models.TrackRef
import com.fabledsword.minstrel.player.output.upnp.UpnpRoute
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The pieces that let a renderer without a queue be driven from ours: which
 * renderers get which mode, and mapping the URI it reports back to a queue
 * position.
 */
class SingleTrackQueueTest {
    private fun t(id: String) = TrackRef(id = id, title = "", albumId = "", artistId = "")

    private fun route(
        manufacturer: String,
        zgt: Boolean = false,
    ) = UpnpRoute(
        id = "uuid:x",
        name = "Room",
        manufacturer = manufacturer,
        modelName = "",
        avTransportControlUrl = "http://198.51.100.2:1400/AVTransport/Control".toHttpUrl(),
        renderingControlUrl = null,
        zoneGroupTopologyControlUrl = if (zgt) "http://198.51.100.2:1400/ZGT/Control".toHttpUrl() else null,
    )

    @Test
    fun `a Sonos is driven through its native queue`() {
        assertEquals(QueueMode.NATIVE_QUEUE, QueueMode.forRoute(route("Sonos, Inc.").isSonos))
        assertEquals(QueueMode.NATIVE_QUEUE, QueueMode.forRoute(route("", zgt = true).isSonos))
    }

    @Test
    fun `any other renderer is driven one track at a time`() {
        assertEquals(QueueMode.SINGLE_TRACK, QueueMode.forRoute(route("Yamaha Corporation").isSonos))
        assertEquals(QueueMode.SINGLE_TRACK, QueueMode.forRoute(route("").isSonos))
    }

    @Test
    fun `the track id is read from a stream URL, leveled or not`() {
        assertEquals("abc", streamUriTrackId("http://h:8080/api/tracks/abc/stream.flac?t=tok"))
        assertEquals("abc", streamUriTrackId("http://h/api/tracks/abc/leveled.flac?t=tok"))
    }

    @Test
    fun `a URL that is not ours has no track id`() {
        assertNull(streamUriTrackId("x-rincon-queue:RINCON_ABC#0"))
        assertNull(streamUriTrackId(""))
        assertNull(streamUriTrackId("http://h/api/tracks/"))
    }

    @Test
    fun `a track queued twice resolves to the copy nearest the cursor`() {
        val queue = listOf(t("a"), t("b"), t("a"), t("c"), t("a"))
        assertEquals(2, nearestIndexOf(queue, "a", preferNear = 3))
        assertEquals(0, nearestIndexOf(queue, "a", preferNear = 0))
    }

    @Test
    fun `a track not in the queue has no index`() {
        assertNull(nearestIndexOf(listOf(t("a")), "z", preferNear = 0))
    }
}
