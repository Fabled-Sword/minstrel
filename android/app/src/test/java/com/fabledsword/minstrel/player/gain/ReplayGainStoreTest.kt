package com.fabledsword.minstrel.player.gain

import com.fabledsword.minstrel.api.endpoints.ReplayGainApi
import com.fabledsword.minstrel.cache.db.dao.CachedReplayGain
import com.fabledsword.minstrel.cache.db.dao.CachedTrackDao
import com.fabledsword.minstrel.connectivity.ServerHealth
import com.fabledsword.minstrel.models.wire.ReplayGainResponseWire
import com.fabledsword.minstrel.models.wire.ReplayGainWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The fallback ladder: the library cache, then the server, then nothing. */
class ReplayGainStoreTest {
    private val dao: CachedTrackDao = mockk()
    private val api: ReplayGainApi = mockk()
    private var health = ServerHealth.Healthy

    private fun store() =
        ReplayGainStore(
            scope = TestScope(),
            trackDao = dao,
            api = api,
            serverHealth = { health },
            clock = { 0L },
        )

    @Test
    fun `cached gains are used and only the rest are asked of the server`() =
        runTest {
            coEvery { dao.replayGains(listOf("a", "b", "c")) } returns
                listOf(
                    CachedReplayGain("a", trackGain = -6f, trackPeak = 1f, albumGain = -4f, albumPeak = 1f),
                    // Cached but unmeasured at the last sync: the server may know more.
                    CachedReplayGain("b", trackGain = null, trackPeak = null, albumGain = null, albumPeak = null),
                )
            coEvery { api.getReplayGain("b,c") } returns
                ReplayGainResponseWire(
                    items = mapOf("b" to ReplayGainWire(trackGain = -3f, trackPeak = 0.9f)),
                )
            val s = store()

            s.load(listOf("a", "b", "c"))

            assertEquals(-4f, s.get("a")?.albumGain)
            assertEquals(-3f, s.get("b")?.trackGain)
            assertNull(s.get("c"), "a track the server has not measured stays unknown")
        }

    @Test
    fun `offline, the cache is all there is`() =
        runTest {
            health = ServerHealth.Offline
            coEvery { dao.replayGains(any()) } returns emptyList()
            val s = store()

            s.load(listOf("a"))

            assertNull(s.get("a"))
            coVerify(exactly = 0) { api.getReplayGain(any()) }
        }

    @Test
    fun `a failed lookup leaves the track unknown, to be asked again`() =
        runTest {
            coEvery { dao.replayGains(any()) } returns emptyList()
            coEvery { api.getReplayGain(any()) } throws IOException("reset")
            val s = store()

            s.load(listOf("a"))

            assertNull(s.get("a"))
        }
}
