package com.fabledsword.minstrel.notifications.data

import com.fabledsword.minstrel.api.endpoints.NotificationWire
import com.fabledsword.minstrel.api.endpoints.NotificationsApi
import com.fabledsword.minstrel.api.endpoints.NotificationsPageWire
import com.fabledsword.minstrel.api.endpoints.ReadAllBody
import com.fabledsword.minstrel.cache.db.dao.CachedNotificationDao
import com.fabledsword.minstrel.cache.db.entities.CachedNotificationEntity
import com.fabledsword.minstrel.cache.mutations.MutationQueue
import com.fabledsword.minstrel.testutil.httpError
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import org.junit.jupiter.api.Test
import retrofit2.Retrofit
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Reads are offline-first: the device marks the row at once, and a
 * read the server has not taken is queued, except when the server says the
 * notice is gone.
 */
class NotificationsRepositoryTest {
    private val api: NotificationsApi = mockk(relaxed = true)
    private val dao: CachedNotificationDao = mockk(relaxed = true)
    private val queue: MutationQueue = mockk(relaxed = true)
    private val retrofit: Retrofit =
        mockk {
            every { create(NotificationsApi::class.java) } returns api
        }
    private val repo = NotificationsRepository(retrofit, dao, queue)

    private fun row(
        id: String,
        created: String,
        readAt: Instant? = null,
    ) = CachedNotificationEntity(
        id = id,
        kind = "new_music",
        title = "t",
        body = "b",
        link = "/",
        createdAt = Instant.parse(created),
        readAt = readAt,
    )

    @Test
    fun `a read is shown at once and sent`() =
        runTest {
            repo.markRead("n1")

            coVerify { dao.markRead("n1", any()) }
            coVerify { api.markRead("n1") }
            coVerify(exactly = 0) { queue.enqueueNotificationRead(any()) }
        }

    @Test
    fun `a read that cannot reach the server is queued`() =
        runTest {
            coEvery { api.markRead("n1") } throws IOException("offline")

            repo.markRead("n1")

            coVerify { dao.markRead("n1", any()) }
            coVerify { queue.enqueueNotificationRead("n1") }
        }

    @Test
    fun `a notice the server no longer has is not queued`() =
        runTest {
            coEvery { api.markRead("n1") } throws httpError(404)

            repo.markRead("n1")

            coVerify(exactly = 0) { queue.enqueueNotificationRead(any()) }
        }

    @Test
    fun `a server error queues the read for later`() =
        runTest {
            coEvery { api.markRead("n1") } throws httpError(503)

            repo.markRead("n1")

            coVerify { queue.enqueueNotificationRead("n1") }
        }

    @Test
    fun `mark all read sends the newest notice shown, rounded up, and queues it offline`() =
        runTest {
            coEvery { dao.getAll() } returns
                listOf(
                    row("a", "2026-10-08T10:00:00.123Z"),
                    row("b", "2026-10-08T11:00:00.456Z"),
                )
            val body = slot<ReadAllBody>()
            coEvery { api.readAll(capture(body)) } throws IOException("offline")

            repo.markAllRead()

            coVerify { dao.markAllRead(any()) }
            assertEquals("2026-10-08T11:00:00.457Z", body.captured.upTo)
            coVerify { queue.enqueueNotificationsReadAll("2026-10-08T11:00:00.457Z") }
        }

    @Test
    fun `refresh keeps a read made here that the server has not seen yet`() =
        runTest {
            val readHere = Instant.parse("2026-10-08T12:00:00Z")
            coEvery { dao.getAll() } returns listOf(row("a", "2026-10-08T10:00:00Z", readAt = readHere))
            coEvery { api.list(any()) } returns
                NotificationsPageWire(
                    items =
                        listOf(
                            NotificationWire("a", "new_music", "t", "b", "/", "2026-10-08T10:00:00Z", null),
                            NotificationWire("b", "new_music", "t", "b", "/", "2026-10-08T11:00:00Z", null),
                        ),
                    unreadCount = 2,
                )
            val saved = slot<List<CachedNotificationEntity>>()
            coEvery { dao.replaceAll(capture(saved)) } returns Unit

            repo.refresh()

            val byId = saved.captured.associateBy { it.id }
            assertEquals(readHere, byId.getValue("a").readAt)
            assertNull(byId.getValue("b").readAt)
        }

    @Test
    fun `a notice with an unreadable timestamp is skipped, not the whole page`() {
        val bad = NotificationWire("x", "k", "t", "b", "/", "yesterday", null)
        assertNull(bad.toEntity(null))
    }

    @Test
    fun `no cutoff when nothing is shown`() {
        assertNull(readAllCutoff(emptyList()))
    }
}
