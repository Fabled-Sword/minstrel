package com.fabledsword.minstrel.settings.ui

import com.fabledsword.minstrel.models.MyProfile
import com.fabledsword.minstrel.settings.data.MeRepository
import com.fabledsword.minstrel.testutil.MainDispatcherExtension
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * A profile that failed to load is reported as a load failure, which the
 * card shows as Try again in place of the form. Reported as an ordinary
 * message, it would leave the form up with blank fields that Save would
 * write over the real profile.
 */
@ExtendWith(MainDispatcherExtension::class)
class ProfileViewModelTest {
    private val profile =
        MyProfile(
            id = "u1",
            username = "listener",
            displayName = "A Listener",
            email = "listener@example.com",
            isAdmin = false,
        )

    @Test
    fun `a failed load is a load error, not a form message`() {
        val repository: MeRepository =
            mockk {
                coEvery { getProfile() } throws IOException("unreachable")
            }

        val state = ProfileViewModel(repository).state.value

        assertNotNull(state.loadError)
        assertNull(state.message)
        assertNull(state.loadedProfile)
    }

    @Test
    fun `try again after a failed load fills the form`() {
        val repository: MeRepository = mockk()
        coEvery { repository.getProfile() } throws IOException("unreachable") andThen profile
        val viewModel = ProfileViewModel(repository)

        viewModel.refresh()

        val state = viewModel.state.value
        assertNull(state.loadError)
        assertEquals("A Listener", state.displayName)
        assertEquals("listener@example.com", state.email)
    }
}
