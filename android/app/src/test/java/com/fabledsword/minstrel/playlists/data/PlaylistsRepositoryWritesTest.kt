package com.fabledsword.minstrel.playlists.data

import com.fabledsword.minstrel.api.endpoints.AppendTracksRequest
import com.fabledsword.minstrel.api.endpoints.CreatePlaylistRequest
import com.fabledsword.minstrel.api.endpoints.PlaylistsApi
import com.fabledsword.minstrel.api.endpoints.ReorderTracksRequest
import com.fabledsword.minstrel.auth.AuthController
import com.fabledsword.minstrel.cache.db.dao.CachedPlaylistDao
import com.fabledsword.minstrel.cache.db.dao.CachedPlaylistTrackDao
import com.fabledsword.minstrel.cache.db.entities.CachedPlaylistEntity
import com.fabledsword.minstrel.cache.mutations.MutationQueue
import com.fabledsword.minstrel.cache.mutations.PlaylistAppendPayload
import com.fabledsword.minstrel.cache.mutations.PlaylistCreatePayload
import com.fabledsword.minstrel.cache.mutations.PlaylistRemoveTrackPayload
import com.fabledsword.minstrel.cache.mutations.PlaylistReorderPayload
import com.fabledsword.minstrel.cache.mutations.WriteOutcome
import com.fabledsword.minstrel.models.UserRef
import com.fabledsword.minstrel.models.wire.PlaylistsListWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import retrofit2.HttpException
import retrofit2.Response
import retrofit2.Retrofit
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * A listener's playlist changes are offline-first: the device shows each at
 * once, sends it, and queues it when the server can't be reached.
 */
class PlaylistsRepositoryWritesTest {
    private val api: PlaylistsApi = mockk(relaxed = true)
    private val playlistDao: CachedPlaylistDao = mockk(relaxed = true)
    private val trackDao: CachedPlaylistTrackDao = mockk(relaxed = true)
    private val queue: MutationQueue = mockk(relaxed = true)
    private val auth: AuthController =
        mockk {
            every { currentUser } returns MutableStateFlow(UserRef(id = "me", username = "me"))
        }
    private val retrofit: Retrofit =
        mockk {
            every { create(PlaylistsApi::class.java) } returns api
        }
    private val repo = PlaylistsRepository(playlistDao, trackDao, queue, auth, retrofit)

    @Test
    fun `a new playlist is shown at once and sent under the id the device made`() =
        runTest {
            val sent = slot<CreatePlaylistRequest>()
            coEvery { api.create(capture(sent)) } returns Unit
            val shown = slot<List<CachedPlaylistEntity>>()
            coEvery { playlistDao.upsertAll(capture(shown)) } returns Unit

            val (id, outcome) = repo.createPlaylist("Road Songs")

            assertEquals(WriteOutcome.Synced, outcome)
            assertEquals(id, sent.captured.id)
            assertEquals(listOf(id), shown.captured.map { it.id })
            assertEquals("me", shown.captured.single().userId)
            coVerify(exactly = 0) { queue.enqueuePlaylistCreate(any()) }
        }

    @Test
    fun `a new playlist made offline is queued under the same id`() =
        runTest {
            coEvery { api.create(any()) } throws IOException("offline")
            val queued = slot<PlaylistCreatePayload>()
            coEvery { queue.enqueuePlaylistCreate(capture(queued)) } returns 1L

            val (id, outcome) = repo.createPlaylist("Road Songs")

            assertEquals(WriteOutcome.Queued, outcome)
            assertEquals(PlaylistCreatePayload(id = id, name = "Road Songs"), queued.captured)
        }

    @Test
    fun `an append whose reply is lost is queued under the request id it was sent with`() =
        runTest {
            val sent = slot<AppendTracksRequest>()
            coEvery { api.appendTracks("p1", capture(sent)) } throws IOException("reply lost")
            val queued = slot<PlaylistAppendPayload>()
            coEvery { queue.enqueuePlaylistAppend(capture(queued)) } returns 1L

            val outcome = repo.appendTrack("p1", "t1")

            assertEquals(WriteOutcome.Queued, outcome)
            assertNotNull(sent.captured.requestId)
            assertEquals(PlaylistAppendPayload("p1", listOf("t1"), sent.captured.requestId), queued.captured)
        }

    @Test
    fun `a removal made offline is queued with the song expected at that place`() =
        runTest {
            coEvery { api.removeTrack(any(), any(), any()) } throws IOException("offline")

            repo.removeTrack("p1", position = 2, trackId = "t3")

            coVerify { trackDao.deleteTracksFromPlaylist("p1", listOf("t3")) }
            coVerify { queue.enqueuePlaylistRemoveTrack(PlaylistRemoveTrackPayload("p1", 2, "t3")) }
        }

    @Test
    fun `a reorder sends the songs in their new order`() =
        runTest {
            repo.reorderTracks("p1", listOf("t2", "t1"))

            coVerify { api.reorder("p1", ReorderTracksRequest(trackIds = listOf("t2", "t1"))) }
            coVerify(exactly = 0) { queue.enqueuePlaylistReorder(any()) }
        }

    @Test
    fun `a reorder made offline is queued`() =
        runTest {
            coEvery { api.reorder(any(), any()) } throws IOException("offline")

            repo.reorderTracks("p1", listOf("t2", "t1"))

            coVerify { queue.enqueuePlaylistReorder(PlaylistReorderPayload("p1", listOf("t2", "t1"))) }
        }

    @Test
    fun `a change the server refuses is not queued`() =
        runTest {
            coEvery { api.delete("p1") } throws HttpException(Response.error<Unit>(403, "".toResponseBody()))

            val result = runCatching { repo.deletePlaylist("p1") }

            assertTrue(result.exceptionOrNull() is HttpException)

            coVerify(exactly = 0) { queue.enqueuePlaylistDelete(any()) }
        }

    @Test
    fun `a list refresh keeps a playlist whose create hasn't been sent`() =
        runTest {
            coEvery { api.list(any()) } returns PlaylistsListWire()
            coEvery { queue.pendingPlaylistCreateIds() } returns setOf("made-offline")

            repo.refreshList()

            coVerify { playlistDao.replaceList("me", listOf("made-offline"), emptyList()) }
        }
}
