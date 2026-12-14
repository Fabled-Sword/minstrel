package com.fabledsword.minstrel.notifications.data

import com.fabledsword.minstrel.api.endpoints.NotificationKindSettingWire
import com.fabledsword.minstrel.api.endpoints.NotificationSettingChangeWire
import com.fabledsword.minstrel.api.endpoints.NotificationSettingsWire
import com.fabledsword.minstrel.api.endpoints.NotificationsApi
import com.fabledsword.minstrel.api.endpoints.PutNotificationSettingsBody
import com.fabledsword.minstrel.cache.db.dao.CachedMutationDao
import com.fabledsword.minstrel.cache.db.dao.CachedNotificationDao
import com.fabledsword.minstrel.cache.db.entities.CachedNotificationSettingsEntity
import com.fabledsword.minstrel.cache.mutations.MutationKind
import com.fabledsword.minstrel.cache.mutations.MutationQueue
import com.fabledsword.minstrel.cache.mutations.NotificationSettingPayload
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import retrofit2.Retrofit
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Settings are offline-first: shown at once, never overwritten or reordered by an older change. */
class NotificationSettingsRepositoryTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val api: NotificationsApi = mockk(relaxed = true)
    private val dao: CachedNotificationDao = mockk(relaxed = true)
    private val mutationDao: CachedMutationDao = mockk()
    private val queue: MutationQueue = mockk(relaxed = true)
    private val retrofit: Retrofit =
        mockk {
            every { create(NotificationsApi::class.java) } returns api
        }
    private val repo = NotificationSettingsRepository(retrofit, dao, mutationDao, queue, json)

    private val settings =
        NotificationSettingsWire(
            kinds =
                listOf(
                    NotificationKindSettingWire("new_music", false, inbox = true, phone = true, email = true),
                ),
            emailAvailable = true,
        )

    private fun cached() {
        coEvery { dao.getSettings() } returns
            CachedNotificationSettingsEntity(
                json = json.encodeToString(NotificationSettingsWire.serializer(), settings),
            )
    }

    @Test
    fun `a toggle is shown at once and sends only that channel`() =
        runTest {
            cached()
            coEvery { mutationDao.hasPending(MutationKind.NOTIFICATION_SETTING_SET) } returns false
            val saved = mutableListOf<CachedNotificationSettingsEntity>()
            coEvery { dao.upsertSettings(capture(saved)) } returns Unit
            val body = slot<PutNotificationSettingsBody>()
            coEvery { api.putSettings(capture(body)) } returns settings

            repo.set("new_music", NotificationChannel.EMAIL, false)

            val optimistic = json.decodeFromString(NotificationSettingsWire.serializer(), saved.first().json)
            assertFalse(optimistic.kinds.single().email)
            assertEquals(
                listOf(NotificationSettingChangeWire(kind = "new_music", email = false)),
                body.captured.kinds,
            )
            coVerify(exactly = 0) { queue.enqueueNotificationSettingSet(any()) }
        }

    @Test
    fun `a toggle that cannot reach the server is queued`() =
        runTest {
            cached()
            coEvery { mutationDao.hasPending(MutationKind.NOTIFICATION_SETTING_SET) } returns false
            coEvery { api.putSettings(any()) } throws IOException("offline")

            repo.set("new_music", NotificationChannel.PHONE, false)

            coVerify {
                queue.enqueueNotificationSettingSet(NotificationSettingPayload("new_music", "phone", false))
            }
        }

    @Test
    fun `a toggle behind a queued one queues too`() =
        runTest {
            cached()
            coEvery { mutationDao.hasPending(MutationKind.NOTIFICATION_SETTING_SET) } returns true

            repo.set("new_music", NotificationChannel.INBOX, false)

            coVerify(exactly = 0) { api.putSettings(any()) }
            coVerify {
                queue.enqueueNotificationSettingSet(NotificationSettingPayload("new_music", "inbox", false))
            }
        }

    @Test
    fun `refresh leaves a queued change on screen`() =
        runTest {
            coEvery { api.getSettings() } returns settings
            coEvery { mutationDao.hasPending(MutationKind.NOTIFICATION_SETTING_SET) } returns true

            repo.refresh()

            coVerify(exactly = 0) { dao.upsertSettings(any()) }
        }
}
