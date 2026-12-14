package com.fabledsword.minstrel.likes.data

import com.fabledsword.minstrel.api.endpoints.LikesApi
import com.fabledsword.minstrel.auth.AuthController
import com.fabledsword.minstrel.cache.db.dao.CachedAlbumDao
import com.fabledsword.minstrel.cache.db.dao.CachedArtistDao
import com.fabledsword.minstrel.cache.db.dao.CachedLikeDao
import com.fabledsword.minstrel.cache.db.dao.CachedTrackDao
import com.fabledsword.minstrel.cache.db.entities.CachedLikeEntity
import com.fabledsword.minstrel.cache.mutations.MutationQueue
import com.fabledsword.minstrel.cache.mutations.likeToggleKey
import com.fabledsword.minstrel.models.UserRef
import com.fabledsword.minstrel.models.wire.LikedIdsWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import retrofit2.Retrofit
import java.io.IOException
import kotlin.test.assertEquals

/**
 * A like or unlike is offline-first, and the user's last action wins: one
 * made while an older toggle for the same entity is still queued queues
 * behind it, and a refresh keeps what is still queued over the server's
 * answer.
 */
class LikesRepositoryTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val api: LikesApi = mockk(relaxed = true)
    private val likeDao: CachedLikeDao = mockk(relaxed = true)
    private val queue: MutationQueue = mockk(relaxed = true)
    private val auth: AuthController =
        mockk {
            every { currentUser } returns MutableStateFlow(UserRef(id = "u1", username = "listener"))
        }
    private val retrofit: Retrofit =
        mockk {
            every { create(LikesApi::class.java) } returns api
        }
    private val repo =
        LikesRepository(
            likeDao,
            mockk<CachedAlbumDao>(),
            mockk<CachedArtistDao>(),
            mockk<CachedTrackDao>(),
            queue,
            auth,
            scope,
            retrofit,
        )

    @AfterEach
    fun teardown() = scope.cancel()

    @Test
    fun `a toggle with nothing queued goes live`() =
        runTest {
            coEvery { queue.pendingLikeStates() } returns emptyMap()

            repo.toggleLike(LikesRepository.ENTITY_TRACK, "t1", desiredState = false)

            coVerify { api.unlike("tracks", "t1") }
            coVerify(exactly = 0) { queue.enqueueLikeToggle(any(), any(), any()) }
        }

    @Test
    fun `a toggle behind a queued one queues too, so the older one cannot land last`() =
        runTest {
            coEvery { queue.pendingLikeStates() } returns
                mapOf(likeToggleKey(LikesRepository.ENTITY_TRACK, "t1") to true)

            repo.toggleLike(LikesRepository.ENTITY_TRACK, "t1", desiredState = false)

            coVerify(exactly = 0) { api.unlike(any(), any()) }
            coVerify { queue.enqueueLikeToggle(LikesRepository.ENTITY_TRACK, "t1", false) }
        }

    @Test
    fun `a toggle that cannot reach the server is queued`() =
        runTest {
            coEvery { queue.pendingLikeStates() } returns emptyMap()
            coEvery { api.like(any(), any()) } throws IOException("offline")

            repo.toggleLike(LikesRepository.ENTITY_TRACK, "t1", desiredState = true)

            coVerify { queue.enqueueLikeToggle(LikesRepository.ENTITY_TRACK, "t1", true) }
        }

    @Test
    fun `refresh keeps the likes and unlikes still queued over the server's list`() =
        runTest {
            coEvery { api.ids() } returns LikedIdsWire(trackIds = listOf("kept", "unliked-here"))
            coEvery { queue.pendingLikeStates() } returns
                mapOf(
                    likeToggleKey(LikesRepository.ENTITY_TRACK, "unliked-here") to false,
                    likeToggleKey(LikesRepository.ENTITY_TRACK, "liked-here") to true,
                )
            val rows = slot<List<CachedLikeEntity>>()
            coEvery { likeDao.replaceAllForUser("u1", capture(rows)) } returns Unit

            repo.refreshIds()

            assertEquals(setOf("kept", "liked-here"), rows.captured.map { it.entityId }.toSet())
        }
}
