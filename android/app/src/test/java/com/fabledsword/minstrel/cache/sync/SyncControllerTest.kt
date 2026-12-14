package com.fabledsword.minstrel.cache.sync

import com.fabledsword.minstrel.api.endpoints.SyncApi
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.cache.db.dao.CachedAlbumDao
import com.fabledsword.minstrel.cache.db.dao.CachedArtistDao
import com.fabledsword.minstrel.cache.db.dao.CachedTrackDao
import com.fabledsword.minstrel.cache.db.dao.SyncMetadataDao
import com.fabledsword.minstrel.cache.db.entities.SyncMetadataEntity
import com.fabledsword.minstrel.connectivity.NetworkStatusController
import com.fabledsword.minstrel.connectivity.ServerHealth
import com.fabledsword.minstrel.models.wire.SyncDeletesWire
import com.fabledsword.minstrel.models.wire.SyncResponseWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import retrofit2.Response
import retrofit2.Retrofit
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The server returns at most 1000 changes a call. One page per trigger
 * would leave the cache behind the change log, so deletes from duplicate
 * merges would never arrive; a pass pulls pages until the server answers
 * 204.
 */
class SyncControllerTest {
    private val api: SyncApi = mockk()
    private val trackDao: CachedTrackDao = mockk(relaxed = true)
    private val retrofit: Retrofit =
        mockk {
            every { create(SyncApi::class.java) } returns api
        }
    private val authStore: AuthStore =
        mockk {
            every { sessionCookie } returns MutableStateFlow(null)
        }
    private val networkStatus: NetworkStatusController =
        mockk {
            // Offline, so construction starts no pass; each test runs one itself.
            every { state } returns MutableStateFlow(ServerHealth.Offline)
        }

    // The cursor round-trips through the DAO, so it is held for real.
    private var stored: SyncMetadataEntity? = null
    private val metadataDao: SyncMetadataDao =
        mockk {
            coEvery { get() } answers { stored }
            coEvery { upsert(any()) } answers { stored = firstArg() }
        }

    private fun page(
        cursor: Long,
        deletedTracks: List<String> = emptyList(),
    ) = Response.success(SyncResponseWire(cursor = cursor, deletes = SyncDeletesWire(track = deletedTracks)))

    private fun noContent(): Response<SyncResponseWire> = Response.success(204, null as SyncResponseWire?)

    @Test
    fun `pages are pulled until the server has nothing newer`() =
        runTest {
            coEvery { api.sync(0) } returns page(1000)
            coEvery { api.sync(1000) } returns page(2000, deletedTracks = listOf("merged-away"))
            coEvery { api.sync(2000) } returns noContent()

            val controller =
                SyncController(
                    metadataDao,
                    mockk<CachedArtistDao>(relaxed = true),
                    mockk<CachedAlbumDao>(relaxed = true),
                    trackDao,
                    authStore,
                    backgroundScope,
                    networkStatus,
                    retrofit,
                )
            controller.syncSafe()

            assertNull(controller.lastSyncError.value)

            coVerify(exactly = 1) { api.sync(2000) }
            coVerify { trackDao.deleteByIds(listOf("merged-away")) }
            assertEquals(2000L, stored?.cursor)
        }

    @Test
    fun `a cursor that does not advance stops the pass`() =
        runTest {
            stored = SyncMetadataEntity(cursor = 500)
            coEvery { api.sync(500) } returns page(500)

            val controller =
                SyncController(
                    metadataDao,
                    mockk<CachedArtistDao>(relaxed = true),
                    mockk<CachedAlbumDao>(relaxed = true),
                    trackDao,
                    authStore,
                    backgroundScope,
                    networkStatus,
                    retrofit,
                )
            controller.syncSafe()

            assertNull(controller.lastSyncError.value)

            coVerify(exactly = 1) { api.sync(500) }
        }

    @Test
    fun `a stale cursor resets to zero and keeps pulling`() =
        runTest {
            stored = SyncMetadataEntity(cursor = 7)
            coEvery { api.sync(7) } returns Response.error(410, "".toResponseBody())
            coEvery { api.sync(0) } returns page(1000)
            coEvery { api.sync(1000) } returns noContent()

            val controller =
                SyncController(
                    metadataDao,
                    mockk<CachedArtistDao>(relaxed = true),
                    mockk<CachedAlbumDao>(relaxed = true),
                    trackDao,
                    authStore,
                    backgroundScope,
                    networkStatus,
                    retrofit,
                )
            controller.syncSafe()

            assertNull(controller.lastSyncError.value)

            coVerify(exactly = 1) { api.sync(1000) }
            assertEquals(1000L, stored?.cursor)
        }

    @Test
    fun `a second 410 in one pass stops it instead of restarting again`() =
        runTest {
            // The server refuses the cursor it handed out on the first page
            // of the re-read; restarting each time would never end.
            stored = SyncMetadataEntity(cursor = 7)
            coEvery { api.sync(7) } returns Response.error(410, "".toResponseBody())
            coEvery { api.sync(0) } returns page(1000)
            coEvery { api.sync(1000) } returns Response.error(410, "".toResponseBody())

            val controller =
                SyncController(
                    metadataDao,
                    mockk<CachedArtistDao>(relaxed = true),
                    mockk<CachedAlbumDao>(relaxed = true),
                    trackDao,
                    authStore,
                    backgroundScope,
                    networkStatus,
                    retrofit,
                )
            controller.syncSafe()

            coVerify(exactly = 1) { api.sync(0) }
            coVerify(exactly = 1) { api.sync(1000) }
            assertEquals(1000L, stored?.cursor)
        }
}
