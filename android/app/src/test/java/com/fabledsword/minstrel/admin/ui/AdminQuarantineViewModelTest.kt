package com.fabledsword.minstrel.admin.ui

import com.fabledsword.minstrel.admin.data.AdminQuarantineRepository
import com.fabledsword.minstrel.connectivity.NetworkStatusController
import com.fabledsword.minstrel.connectivity.ServerHealth
import com.fabledsword.minstrel.events.EventsStream
import com.fabledsword.minstrel.events.LiveEvent
import com.fabledsword.minstrel.models.AdminQuarantineItemRef
import com.fabledsword.minstrel.shared.UiState
import com.fabledsword.minstrel.testutil.MainDispatcherExtension
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import kotlin.test.assertEquals

/** Reports' two removals each reach their own endpoint, and either takes the row off the queue. */
@ExtendWith(MainDispatcherExtension::class)
class AdminQuarantineViewModelTest {
    private val row =
        AdminQuarantineItemRef(
            trackId = "t1",
            trackTitle = "Prismatic",
            artistName = "Fields of Ontario",
            albumTitle = "Geomantic",
            albumId = "al1",
            reportCount = 1,
        )
    private val repository: AdminQuarantineRepository =
        mockk(relaxed = true) {
            coEvery { list() } returns listOf(row)
        }
    private val eventsStream: EventsStream =
        mockk {
            every { events } returns MutableSharedFlow<LiveEvent>()
        }
    private val network: NetworkStatusController =
        mockk {
            every { state } returns MutableStateFlow(ServerHealth.Healthy)
        }

    // Lazy: built inside each test, after the extension has swapped in the test Main dispatcher.
    private val viewModel by lazy { AdminQuarantineViewModel(repository, eventsStream, network) }

    @Test
    fun `remove the file keeps the track and clears the row`() {
        viewModel.removeFile("t1")

        coVerify(exactly = 1) { repository.removeFile("t1") }
        coVerify(exactly = 0) { repository.deleteFile(any()) }
        assertEquals(UiState.Empty, viewModel.uiState.value)
    }

    @Test
    fun `remove from library is the separate full removal`() {
        viewModel.deleteFile("t1")

        coVerify(exactly = 1) { repository.deleteFile("t1") }
        coVerify(exactly = 0) { repository.removeFile(any()) }
        assertEquals(UiState.Empty, viewModel.uiState.value)
    }
}
