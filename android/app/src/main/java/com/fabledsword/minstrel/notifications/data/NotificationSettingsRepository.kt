package com.fabledsword.minstrel.notifications.data

import com.fabledsword.minstrel.api.endpoints.NotificationSettingsWire
import com.fabledsword.minstrel.api.endpoints.NotificationsApi
import com.fabledsword.minstrel.api.endpoints.PutNotificationSettingsBody
import com.fabledsword.minstrel.cache.db.dao.CachedMutationDao
import com.fabledsword.minstrel.cache.db.dao.CachedNotificationDao
import com.fabledsword.minstrel.cache.db.entities.CachedNotificationSettingsEntity
import com.fabledsword.minstrel.cache.mutations.MutationKind
import com.fabledsword.minstrel.cache.mutations.MutationQueue
import com.fabledsword.minstrel.cache.mutations.NotificationSettingPayload
import com.fabledsword.minstrel.cache.mutations.WriteOutcome
import com.fabledsword.minstrel.cache.mutations.notificationSettingChange
import com.fabledsword.minstrel.cache.mutations.sendOrQueue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import retrofit2.Retrofit
import retrofit2.create
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** A notification channel, as the server names it. */
enum class NotificationChannel(
    val wire: String,
) {
    INBOX("inbox"),
    PHONE("phone"),
    EMAIL("email"),
}

/**
 * Per-user notification settings, offline-first: the device copy (a
 * cached JSON row) shows a change at once, the PUT is best effort, and a
 * failed or out-of-order one is queued for the MutationReplayer.
 */
@Singleton
class NotificationSettingsRepository
    @Inject
    constructor(
        retrofit: Retrofit,
        private val dao: CachedNotificationDao,
        private val mutationDao: CachedMutationDao,
        private val mutationQueue: MutationQueue,
        private val json: Json,
    ) {
        private val api: NotificationsApi = retrofit.create()

        val settings: Flow<NotificationSettingsWire?> = dao.observeSettings().map { it?.let(::decode) }

        /**
         * Takes the server's settings unless a change made here is still queued:
         * the server has not seen it, and its older value would undo the change
         * on screen until the replay lands. Throws on a network failure.
         */
        suspend fun refresh() {
            val server = api.getSettings()
            if (mutationDao.hasPending(MutationKind.NOTIFICATION_SETTING_SET)) return
            save(server)
        }

        suspend fun set(
            kind: String,
            channel: NotificationChannel,
            value: Boolean,
        ) {
            current()?.let { save(it.withChannel(kind, channel, value)) }
            val payload = NotificationSettingPayload(kind = kind, channel = channel.wire, value = value)
            // An earlier change still queued would replay after this PUT; queue
            // behind it instead, and the replayer sends the newest per channel.
            if (mutationDao.hasPending(MutationKind.NOTIFICATION_SETTING_SET)) {
                mutationQueue.enqueueNotificationSettingSet(payload)
                return
            }
            val change = notificationSettingChange(payload) ?: return
            sendOrQueue(
                send = { save(api.putSettings(PutNotificationSettingsBody(listOf(change)))) },
                queue = { mutationQueue.enqueueNotificationSettingSet(payload) },
                onRefused = { e ->
                    Timber.i(e, "notification settings: PUT refused (%d)", e.code())
                    WriteOutcome.Refused
                },
            )
        }

        private suspend fun current(): NotificationSettingsWire? = dao.getSettings()?.let(::decode)

        /** Null for an unreadable row: the next refresh writes a good one. */
        private fun decode(row: CachedNotificationSettingsEntity): NotificationSettingsWire? =
            runCatching { json.decodeFromString(NotificationSettingsWire.serializer(), row.json) }.getOrNull()

        private suspend fun save(s: NotificationSettingsWire) {
            val encoded = json.encodeToString(NotificationSettingsWire.serializer(), s)
            dao.upsertSettings(CachedNotificationSettingsEntity(json = encoded))
        }
    }

internal fun NotificationSettingsWire.withChannel(
    kind: String,
    channel: NotificationChannel,
    value: Boolean,
): NotificationSettingsWire =
    copy(
        kinds =
            kinds.map { k ->
                if (k.kind != kind) {
                    k
                } else {
                    when (channel) {
                        NotificationChannel.INBOX -> k.copy(inbox = value)
                        NotificationChannel.PHONE -> k.copy(phone = value)
                        NotificationChannel.EMAIL -> k.copy(email = value)
                    }
                }
            },
    )
