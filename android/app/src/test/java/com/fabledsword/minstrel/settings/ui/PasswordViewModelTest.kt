package com.fabledsword.minstrel.settings.ui

import com.fabledsword.minstrel.auth.PasswordRules
import com.fabledsword.minstrel.settings.data.MeRepository
import com.fabledsword.minstrel.testutil.MainDispatcherExtension
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import kotlin.test.assertEquals

/**
 * A new password is checked as the web app checks it, with the same words,
 * before anything is sent: at least 8 characters, and the same twice.
 */
@ExtendWith(MainDispatcherExtension::class)
class PasswordViewModelTest {
    private val repository: MeRepository = mockk(relaxed = true)

    private fun attempt(
        next: String,
        confirm: String,
    ): PasswordViewModel =
        PasswordViewModel(repository).apply {
            setCurrent("old-password")
            setNext(next)
            setConfirm(confirm)
            change()
        }

    @Test
    fun `a password shorter than 8 characters is refused without asking the server`() {
        val viewModel = attempt(next = "short", confirm = "short")
        assertEquals("Password must be at least 8 characters.", viewModel.state.value.message)
        coVerify(exactly = 0) { repository.changePassword(any(), any(), any()) }
    }

    @Test
    fun `a confirmation that differs says so as the web does`() {
        val viewModel = attempt(next = "long-enough-1", confirm = "long-enough-2")
        assertEquals(PasswordRules.DIFFER, viewModel.state.value.message)
        assertEquals("Passwords do not match.", PasswordRules.DIFFER)
        coVerify(exactly = 0) { repository.changePassword(any(), any(), any()) }
    }
}
