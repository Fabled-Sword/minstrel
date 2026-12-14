package com.fabledsword.minstrel.cache.account

import com.fabledsword.minstrel.auth.AuthController
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.models.UserRef
import com.fabledsword.minstrel.player.PlayerController
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OwnerStepTest {
    @Test
    fun `waits until the owner has loaded and someone is signed in`() {
        assertEquals(OwnerStep.WAIT, ownerStep(loaded = false, signedInUserId = "a", ownerUserId = "a"))
        assertEquals(OwnerStep.WAIT, ownerStep(loaded = true, signedInUserId = null, ownerUserId = "a"))
    }

    @Test
    fun `adopts the account when the cache has no owner, and clears another account's cache`() {
        assertEquals(OwnerStep.ADOPT, ownerStep(loaded = true, signedInUserId = "a", ownerUserId = null))
        assertEquals(OwnerStep.SWITCH, ownerStep(loaded = true, signedInUserId = "b", ownerUserId = "a"))
        assertEquals(OwnerStep.OWNED, ownerStep(loaded = true, signedInUserId = "a", ownerUserId = "a"))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AccountCacheTest {
    private val loaded = MutableStateFlow(true)
    private val user = MutableStateFlow<UserRef?>(null)
    private val owner = MutableStateFlow<String?>(null)

    private val authStore =
        mockk<AuthStore> {
            every { settingsLoaded } returns loaded
            every { cacheOwnerUserId } returns owner
            coEvery { setCacheOwnerUserId(any()) } coAnswers { owner.value = firstArg() }
            coEvery { clearNotifiedUpTo() } returns Unit
        }
    private val authController = mockk<AuthController> { every { currentUser } returns user }
    private val tables = mockk<AccountTables>(relaxed = true)
    private val player = mockk<PlayerController>(relaxed = true)

    private fun TestScope.accountCache() =
        AccountCache(
            authStore,
            authController,
            tables,
            { player },
            TestScope(UnconfinedTestDispatcher(testScheduler)),
        )

    private fun signIn(id: String) {
        user.value = UserRef(id = id, username = id, isAdmin = false)
    }

    @Test
    fun `another account signing in clears the last one's data before it owns the cache`() =
        runTest {
            owner.value = "anna"
            val cache = accountCache()
            signIn("ben")

            coVerify(exactly = 1) { tables.clear() }
            coVerify(exactly = 1) { authStore.clearNotifiedUpTo() }
            verify(exactly = 1) { player.clearQueue() }
            assertEquals("ben", owner.value)
            assertTrue(cache.ownedBySignedInUser.value, "ben owns the cache once it is cleared")
        }

    @Test
    fun `the same account signing back in keeps everything, queued writes included`() =
        runTest {
            owner.value = "anna"
            val cache = accountCache()
            signIn("anna")
            user.value = null
            assertFalse(cache.ownedBySignedInUser.value, "nobody owns it while signed out")
            signIn("anna")

            coVerify(exactly = 0) { tables.clear() }
            verify(exactly = 0) { player.clearQueue() }
            assertTrue(cache.ownedBySignedInUser.value)
        }

    @Test
    fun `an install from before owners adopts the signed-in account without clearing`() =
        runTest {
            val cache = accountCache()
            signIn("anna")

            coVerify(exactly = 0) { tables.clear() }
            assertEquals("anna", owner.value)
            assertTrue(cache.ownedBySignedInUser.value)
        }

    @Test
    fun `nothing is owned until the stored owner has loaded`() =
        runTest {
            loaded.value = false
            owner.value = null
            val cache = accountCache()
            signIn("ben")
            assertFalse(cache.ownedBySignedInUser.value)
            coVerify(exactly = 0) { authStore.setCacheOwnerUserId(any()) }

            // The stored row arrives naming another account: that one's data goes.
            owner.value = "anna"
            loaded.value = true
            coVerify(exactly = 1) { tables.clear() }
            assertEquals("ben", owner.value)
        }
}
