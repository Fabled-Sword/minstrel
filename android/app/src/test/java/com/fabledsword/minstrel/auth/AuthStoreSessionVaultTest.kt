package com.fabledsword.minstrel.auth

import com.fabledsword.minstrel.cache.db.dao.AuthSessionDao
import com.fabledsword.minstrel.cache.db.entities.AuthSessionEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The session cookie lives in a Keystore-backed vault, not the Room row.
 * What matters is that nobody is signed out by the move: an install with
 * a cookie still in the row keeps it, a device whose Keystore will not
 * work keeps the row storage, and a sign-in or 401 that lands while the
 * one-time move runs is never overwritten by the value it read.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AuthStoreSessionVaultTest {
    /** A DAO whose single row holds [legacyCookie] in its sessionCookie column. */
    private class RowDao(
        var legacyCookie: String?,
    ) {
        val dao: AuthSessionDao =
            mockk {
                every { observe() } returns flowOf(null)
                coEvery { get() } answers {
                    AuthSessionEntity(baseUrl = "http://music.local", sessionCookie = legacyCookie)
                }
                coEvery { upsert(any()) } answers { legacyCookie = firstArg<AuthSessionEntity>().sessionCookie }
                coEvery { setSessionCookie(any()) } answers { legacyCookie = firstArg() }
            }
    }

    @Test
    fun `an upgrading install keeps its session, moved out of the row into the vault`() =
        runTest {
            val row = RowDao(legacyCookie = "session=abc")
            val vault = FakeSessionVault()

            val store = AuthStore(row.dao, vault, TestScope(UnconfinedTestDispatcher(testScheduler)))
            store.awaitSessionHydrated()

            assertEquals("session=abc", store.sessionCookie.value)
            assertEquals("session=abc", vault.stored)
            assertNull(row.legacyCookie, "the plain-text copy must be cleared from the row")
        }

    @Test
    fun `a cookie already in the vault is loaded without touching the row`() =
        runTest {
            val row = RowDao(legacyCookie = null)
            val vault = FakeSessionVault(stored = "session=xyz")

            val store = AuthStore(row.dao, vault, TestScope(UnconfinedTestDispatcher(testScheduler)))
            store.awaitSessionHydrated()

            assertEquals("session=xyz", store.sessionCookie.value)
            assertEquals(0, vault.writes)
            coVerify(exactly = 0) { row.dao.setSessionCookie(any()) }
        }

    @Test
    fun `when the Keystore will not work the cookie stays in the row instead of being lost`() =
        runTest {
            val row = RowDao(legacyCookie = "session=abc")
            val vault = FakeSessionVault(available = false)

            val store = AuthStore(row.dao, vault, TestScope(UnconfinedTestDispatcher(testScheduler)))
            store.awaitSessionHydrated()
            assertEquals("session=abc", store.sessionCookie.value)
            assertEquals("session=abc", row.legacyCookie)

            store.setSessionCookie("session=new")
            assertEquals("session=new", row.legacyCookie, "fallback writes go to the row")
        }

    @Test
    fun `sign-in and sign-out write the vault, and never the row`() =
        runTest {
            val row = RowDao(legacyCookie = null)
            val vault = FakeSessionVault()
            val store = AuthStore(row.dao, vault, TestScope(UnconfinedTestDispatcher(testScheduler)))
            store.awaitSessionHydrated()

            store.setSessionCookie("session=new")
            assertEquals("session=new", vault.stored)
            assertNull(row.legacyCookie)

            store.setSessionCookie(null)
            assertNull(vault.stored)
            assertNull(store.sessionCookie.value)
        }

    @Test
    fun `a sign-out that lands before hydration finishes is not undone by it`() =
        runTest {
            val row = RowDao(legacyCookie = "session=stale")
            val vault = FakeSessionVault()
            val scope = TestScope(StandardTestDispatcher(testScheduler))

            // Hydration is queued but has not run; a 401 clears the session first.
            val store = AuthStore(row.dao, vault, scope)
            store.setSessionCookie(null)
            scope.advanceUntilIdle()

            assertNull(store.sessionCookie.value, "hydration must not resurrect the stale cookie")
            assertNull(vault.stored)
        }
}
