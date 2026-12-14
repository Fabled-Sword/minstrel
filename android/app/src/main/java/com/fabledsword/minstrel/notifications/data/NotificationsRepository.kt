package com.fabledsword.minstrel.notifications.data

import com.fabledsword.minstrel.api.endpoints.NotificationWire
import com.fabledsword.minstrel.api.endpoints.NotificationsApi
import com.fabledsword.minstrel.api.endpoints.ReadAllBody
import com.fabledsword.minstrel.cache.db.dao.CachedNotificationDao
import com.fabledsword.minstrel.cache.db.entities.CachedNotificationEntity
import com.fabledsword.minstrel.cache.mutations.MutationQueue
import com.fabledsword.minstrel.cache.mutations.WriteOutcome
import com.fabledsword.minstrel.cache.mutations.sendOrQueue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.create
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds

/**
 * The notifications inbox. The newest page lives in Room so the bell's
 * badge and the Notifications screen work offline. Reads are
 * offline-first: the device marks the row at once, the call is best
 * effort, and a failed call is queued for the MutationReplayer.
 */
@Singleton
class NotificationsRepository
    @Inject
    constructor(
        retrofit: Retrofit,
        private val dao: CachedNotificationDao,
        private val mutationQueue: MutationQueue,
    ) {
        private val api: NotificationsApi = retrofit.create()

        val notifications: Flow<List<CachedNotificationEntity>> = dao.observeAll().distinctUntilChanged()

        /** Unread notices in the cached page, which is what the badge shows. */
        val unreadCount: Flow<Int> = dao.observeUnreadCount().distinctUntilChanged()

        /**
         * Replaces the cache with the server's newest page. A read made on this
         * device and not yet replayed stays read: a read never goes back to
         * unread, so the device's mark wins over the server's older view.
         * Throws on a network failure; the cache then stands.
         */
        suspend fun refresh() {
            val page = api.list(limit = PAGE_SIZE)
            val localReads = dao.getAll().associate { it.id to it.readAt }
            dao.replaceAll(page.items.mapNotNull { it.toEntity(localReads[it.id]) })
        }

        suspend fun markRead(id: String) {
            dao.markRead(id, Clock.System.now())
            // A refusal (404: trimmed or gone server-side) leaves nothing to mark.
            sendOrQueue(
                send = { api.markRead(id) },
                queue = { mutationQueue.enqueueNotificationRead(id) },
                onRefused = { e -> refused("mark read", e) },
            )
        }

        /**
         * Marks everything the device holds read. The server is asked to mark
         * only what existed up to the newest notice shown here, so a replay that
         * lands later leaves anything newer unread.
         */
        suspend fun markAllRead() {
            val upTo = readAllCutoff(dao.getAll().map { it.createdAt })?.toString()
            dao.markAllRead(Clock.System.now())
            sendOrQueue(
                send = { api.readAll(ReadAllBody(upTo = upTo)) },
                queue = { mutationQueue.enqueueNotificationsReadAll(upTo) },
                onRefused = { e -> refused("mark all read", e) },
            )
        }

        private fun refused(
            what: String,
            e: HttpException,
        ): WriteOutcome {
            Timber.i(e, "notifications: %s refused (%d)", what, e.code())
            return WriteOutcome.Refused
        }

        /** The page the device holds, newest first. */
        suspend fun cachedPage(): List<CachedNotificationEntity> = dao.getAll()

        /** On sign-out: the next account on this device must not see these. */
        suspend fun clearLocal() {
            dao.clear()
        }

        companion object {
            /** The newest page the device keeps; older notices stay on the server. */
            const val PAGE_SIZE = 50
        }
    }

/**
 * The newest notice shown, rounded up a millisecond. Room keeps milliseconds
 * and the server microseconds, so the stored time can sit just before the
 * server's; without rounding up, the newest notice would stay unread.
 */
internal fun readAllCutoff(createdAts: List<Instant>): Instant? = createdAts.maxOrNull()?.plus(1.milliseconds)

/** Null for a row whose timestamp will not parse, rather than failing the page. */
internal fun NotificationWire.toEntity(localReadAt: Instant?): CachedNotificationEntity? {
    val created = runCatching { Instant.parse(createdAt) }.getOrNull() ?: return null
    val serverRead = readAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
    return CachedNotificationEntity(
        id = id,
        kind = kind,
        title = title,
        body = body,
        link = link,
        createdAt = created,
        readAt = serverRead ?: localReadAt,
    )
}
