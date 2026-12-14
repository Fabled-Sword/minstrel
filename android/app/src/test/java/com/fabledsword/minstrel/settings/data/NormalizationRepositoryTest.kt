package com.fabledsword.minstrel.settings.data

import com.fabledsword.minstrel.api.endpoints.MeApi
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.cache.db.dao.CachedMutationDao
import com.fabledsword.minstrel.cache.mutations.MutationKind
import com.fabledsword.minstrel.cache.mutations.MutationQueue
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import retrofit2.Retrofit
import java.io.IOException

/**
 * The normalization preference is written offline-first: the
 * device shows the change at once, and a change the server has not seen
 * yet is never overwritten or reordered.
 */
class NormalizationRepositoryTest {
    private val api: MeApi = mockk()
    private val authStore: AuthStore =
        mockk(relaxed = true) {
            every { normalization } returns MutableStateFlow(NormalizationPrefs.DEFAULT)
        }
    private val queue: MutationQueue = mockk(relaxed = true)
    private val dao: CachedMutationDao = mockk()
    private val retrofit: Retrofit =
        mockk {
            every { create(MeApi::class.java) } returns api
        }
    private val repo = NormalizationRepository(retrofit, authStore, queue, dao)

    private val album = NormalizationPrefs.DEFAULT.copy(mode = NormalizationMode.ALBUM)

    @Test
    fun `a change is shown at once and sent`() =
        runTest {
            coEvery { dao.hasPending(MutationKind.NORMALIZATION_SET) } returns false
            coEvery { api.putNormalization(album) } returns album

            repo.set(album)

            verify { authStore.setNormalization(album) }
            coVerify { api.putNormalization(album) }
            coVerify(exactly = 0) { queue.enqueueNormalizationSet(any()) }
        }

    @Test
    fun `a change that cannot reach the server is queued`() =
        runTest {
            coEvery { dao.hasPending(MutationKind.NORMALIZATION_SET) } returns false
            coEvery { api.putNormalization(album) } throws IOException("offline")

            repo.set(album)

            verify { authStore.setNormalization(album) }
            coVerify { queue.enqueueNormalizationSet(album) }
        }

    @Test
    fun `a change behind a queued one queues too, so the older one cannot land last`() =
        runTest {
            coEvery { dao.hasPending(MutationKind.NORMALIZATION_SET) } returns true

            repo.set(album)

            coVerify(exactly = 0) { api.putNormalization(any()) }
            coVerify { queue.enqueueNormalizationSet(album) }
        }

    @Test
    fun `refresh takes the server value`() =
        runTest {
            coEvery { api.getNormalization() } returns album
            coEvery { dao.hasPending(MutationKind.NORMALIZATION_SET) } returns false

            repo.refresh()

            verify { authStore.setNormalization(album) }
        }

    @Test
    fun `refresh leaves a queued change on screen`() =
        runTest {
            coEvery { api.getNormalization() } returns NormalizationPrefs.DEFAULT
            coEvery { dao.hasPending(MutationKind.NORMALIZATION_SET) } returns true

            repo.refresh()

            verify(exactly = 0) { authStore.setNormalization(any()) }
        }
}
