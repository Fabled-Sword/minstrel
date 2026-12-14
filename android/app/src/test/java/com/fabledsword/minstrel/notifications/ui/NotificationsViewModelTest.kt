package com.fabledsword.minstrel.notifications.ui

import com.fabledsword.minstrel.cache.db.entities.CachedNotificationEntity
import com.fabledsword.minstrel.connectivity.NetworkStatusController
import com.fabledsword.minstrel.connectivity.ServerHealth
import com.fabledsword.minstrel.notifications.data.NotificationsRepository
import com.fabledsword.minstrel.testutil.MainDispatcherExtension
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.datetime.Instant
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import kotlin.test.assertEquals

/** Showing the inbox reads it: unread notices are marked read once, and keep looking new until the screen goes. */
@ExtendWith(MainDispatcherExtension::class)
class NotificationsViewModelTest {
    private val repository: NotificationsRepository =
        mockk(relaxed = true) {
            every { notifications } returns emptyFlow()
        }
    private val network: NetworkStatusController =
        mockk {
            every { state } returns MutableStateFlow(ServerHealth.Healthy)
        }

    // Lazy: built inside each test, after the extension has swapped in the test Main dispatcher.
    private val viewModel by lazy { NotificationsViewModel(repository, network) }

    private fun row(
        id: String,
        read: Boolean,
    ) = CachedNotificationEntity(
        id = id,
        kind = "new_music",
        title = "t",
        body = "b",
        link = "/",
        createdAt = Instant.parse("2026-10-23T12:00:00Z"),
        readAt = if (read) Instant.parse("2026-10-23T12:05:00Z") else null,
    )

    @Test
    fun `showing unread notices marks them read and keeps them looking new`() {
        viewModel.seen(listOf(row("a", read = false), row("b", read = true)))

        coVerify(exactly = 1) { repository.markAllRead() }
        assertEquals(setOf("a"), viewModel.fresh.value)
    }

    @Test
    fun `the same notices shown again are not marked twice`() {
        viewModel.seen(listOf(row("a", read = false)))
        // The local mark lands and the cache re-emits; a re-emit before it lands repeats the row unread.
        viewModel.seen(listOf(row("a", read = false)))
        viewModel.seen(listOf(row("a", read = true)))

        coVerify(exactly = 1) { repository.markAllRead() }
    }

    @Test
    fun `a notice arriving while the screen is up is marked too`() {
        viewModel.seen(listOf(row("a", read = false)))
        viewModel.seen(listOf(row("new", read = false), row("a", read = true)))

        coVerify(exactly = 2) { repository.markAllRead() }
        assertEquals(setOf("a", "new"), viewModel.fresh.value)
    }

    @Test
    fun `nothing unread marks nothing`() {
        viewModel.seen(listOf(row("a", read = true)))

        coVerify(exactly = 0) { repository.markAllRead() }
    }

    @Test
    fun `leaving the screen stops them looking new`() {
        viewModel.seen(listOf(row("a", read = false)))
        viewModel.left()

        assertEquals(emptySet(), viewModel.fresh.value)
    }
}
