@file:Suppress("TooManyFunctions") // one dispatcher per mutation kind + replay helpers

package com.fabledsword.minstrel.cache.mutations

import com.fabledsword.minstrel.api.endpoints.AppendTracksRequest
import com.fabledsword.minstrel.api.endpoints.CreatePlaylistRequest
import com.fabledsword.minstrel.api.endpoints.EventsApi
import com.fabledsword.minstrel.api.endpoints.FlagRequest
import com.fabledsword.minstrel.api.endpoints.LikesApi
import com.fabledsword.minstrel.api.endpoints.MeApi
import com.fabledsword.minstrel.api.endpoints.NotificationsApi
import com.fabledsword.minstrel.api.endpoints.PlaybackErrorReportRequest
import com.fabledsword.minstrel.api.endpoints.PlaybackErrorsApi
import com.fabledsword.minstrel.api.endpoints.PlaylistsApi
import com.fabledsword.minstrel.api.endpoints.PutNotificationSettingsBody
import com.fabledsword.minstrel.api.endpoints.QuarantineApi
import com.fabledsword.minstrel.api.endpoints.ReadAllBody
import com.fabledsword.minstrel.api.endpoints.ReorderTracksRequest
import com.fabledsword.minstrel.api.endpoints.UpdatePlaylistRequest
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.cache.account.AccountCache
import com.fabledsword.minstrel.cache.db.dao.CachedMutationDao
import com.fabledsword.minstrel.cache.db.entities.CachedMutationEntity
import com.fabledsword.minstrel.connectivity.NetworkStatusController
import com.fabledsword.minstrel.connectivity.ServerHealth
import com.fabledsword.minstrel.di.ApplicationScope
import com.fabledsword.minstrel.likes.data.LikesRepository
import com.fabledsword.minstrel.models.wire.PlayEndedRequest
import com.fabledsword.minstrel.models.wire.PlayOfflineRequest
import com.fabledsword.minstrel.settings.data.NormalizationPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.datetime.Clock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.create
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Drains the offline MutationQueue. Reads pending rows in FIFO order,
 * re-fires each call against the raw Retrofit API (NOT the high-level
 * Repository, which would re-enqueue on failure → infinite loop), and
 * resolves each to an [Outcome]:
 *  - SENT  — server accepted (2xx) → delete the row.
 *  - DROP  — permanently un-sendable (4xx, unknown kind/variant, corrupt
 *            payload) → delete the row so it can't wedge the queue forever.
 *  - RETRY — transient (transport, 5xx, 408, 429) → leave queued, bump
 *            attempts, retry on the next trigger.
 *
 * Queued writes belong to the account that made them, and are sent only
 * while [AccountCache] reports that account is the one signed in; when
 * another account signs in, AccountCache clears them instead.
 *
 * Triggered by:
 *   - app start (MinstrelApplication @Inject forces the singleton's init)
 *   - AuthStore.sessionCookie transitioning to non-null (sign-in / cold
 *     start with a persisted cookie)
 *   - AccountCache confirming the signed-in account owns the queue (just
 *     after a sign-in, once the account is known)
 *   - NetworkStatusController recovering to Healthy (server reachable again
 *     mid-session — covers offline→online without needing a cold start)
 *
 * Single in-flight via the [mutex]; back-to-back triggers collapse into one
 * drain pass. No exponential backoff / max-attempts: the rows are few for
 * typical use, and permanent failures are now dropped rather than retried
 * forever.
 */
@Singleton
class MutationReplayer
    @Inject
    constructor(
        private val dao: CachedMutationDao,
        private val authStore: AuthStore,
        private val accountCache: AccountCache,
        private val json: Json,
        @ApplicationScope private val scope: CoroutineScope,
        networkStatus: NetworkStatusController,
        retrofit: Retrofit,
    ) {
        private val likesApi: LikesApi = retrofit.create()
        private val quarantineApi: QuarantineApi = retrofit.create()
        private val playlistsApi: PlaylistsApi = retrofit.create()
        private val eventsApi: EventsApi = retrofit.create()
        private val playbackErrorsApi: PlaybackErrorsApi = retrofit.create()
        private val meApi: MeApi = retrofit.create()
        private val notificationsApi: NotificationsApi = retrofit.create()

        private val mutex = Mutex()

        private enum class Outcome { SENT, DROP, RETRY }

        init {
            scope.launch {
                authStore.sessionCookie
                    .filterNotNull()
                    .distinctUntilChanged()
                    .collect { drainSafe() }
            }
            scope.launch {
                accountCache.ownedBySignedInUser
                    .filter { it }
                    .collect { drainSafe() }
            }
            // Server-reachable-again: replay queued writes the moment the
            // health signal recovers, so an offline→online transition mid-
            // session doesn't wait for the next cold start / re-auth.
            scope.launch {
                networkStatus.state
                    .map { it == ServerHealth.Healthy }
                    .distinctUntilChanged()
                    .filter { it }
                    .collect { drainSafe() }
            }
        }

        /** Public entry-point; coalesces concurrent triggers via a Mutex. */
        suspend fun drainSafe() {
            if (!mutex.tryLock()) return
            try {
                drain()
            } finally {
                mutex.unlock()
            }
        }

        private suspend fun drain() {
            // Another account's writes must not go out under this session.
            if (!accountCache.ownedBySignedInUser.value) return
            val rows = dao.getAll()
            // Collapse superseded toggles (likes, settings): only the latest
            // desired state per entity is replayed; older toggles for the same
            // entity are dropped unsent. Without this, partial-failure +
            // differential retry could replay an older toggle last and invert the
            // final state — an unlike the user already made would be undone.
            val superseded = supersededToggleIds(rows, json)
            // A playlist's changes go out in the order they were made: once one
            // has to wait, the rest for that list wait behind it, so an add
            // never reaches the server before the create of its list.
            val waiting = HashSet<String>()
            for (row in rows) {
                replayRow(row, superseded = row.id in superseded, waiting = waiting)
            }
        }

        /**
         * Sends one row, or drops it when a later row has superseded it, or
         * leaves it queued when an earlier change to the same playlist is still
         * waiting. A row that has to retry makes its playlist wait in [waiting].
         */
        private suspend fun replayRow(
            row: CachedMutationEntity,
            superseded: Boolean,
            waiting: MutableSet<String>,
        ) {
            val playlistId = playlistIdOf(row, json)
            when {
                superseded -> dao.delete(row.id)
                playlistId != null && playlistId in waiting -> Unit
                else ->
                    when (outcomeFor(row)) {
                        Outcome.SENT, Outcome.DROP -> dao.delete(row.id)
                        Outcome.RETRY -> {
                            dao.recordAttempt(row.id, Clock.System.now())
                            playlistId?.let(waiting::add)
                        }
                    }
            }
        }

        private suspend fun outcomeFor(row: CachedMutationEntity): Outcome =
            try {
                dispatch(row)
            } catch (e: HttpException) {
                if (isPermanent(e.code())) Outcome.DROP else Outcome.RETRY
            } catch (
                @Suppress("SwallowedException") e: SerializationException,
            ) {
                // Corrupt / schema-incompatible payload — permanent, drop it.
                Outcome.DROP
            } catch (
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Throwable,
            ) {
                // Transport / unknown — leave queued for the next pass.
                Outcome.RETRY
            }

        /** A refusal that a replay would only get again ([isRetryableStatus]'s complement). */
        private fun isPermanent(code: Int): Boolean = !isRetryableStatus(code)

        /**
         * Returns the outcome of replaying one row. SENT on a 2xx; DROP for an
         * unknown kind/variant. Network / HTTP failures THROW and are classified
         * by [outcomeFor] — dispatchers never swallow them.
         */
        private suspend fun dispatch(row: CachedMutationEntity): Outcome =
            when (row.kind) {
                MutationKind.LIKE_TOGGLE -> dispatchLikeToggle(row.payload)
                MutationKind.QUARANTINE_UNFLAG -> dispatchQuarantineUnflag(row.payload)
                MutationKind.PLAYLIST_APPEND,
                MutationKind.PLAYLIST_CREATE,
                MutationKind.PLAYLIST_UPDATE,
                MutationKind.PLAYLIST_DELETE,
                MutationKind.PLAYLIST_REMOVE_TRACK,
                MutationKind.PLAYLIST_REORDER,
                -> dispatchPlaylist(row)
                MutationKind.QUARANTINE_FLAG -> dispatchQuarantineFlag(row.payload)
                MutationKind.PLAY_OFFLINE -> dispatchPlayOffline(row.payload)
                MutationKind.PLAY_ENDED -> dispatchPlayEnded(row.payload)
                MutationKind.PLAYBACK_ERROR_REPORT -> dispatchPlaybackErrorReport(row.payload)
                MutationKind.NORMALIZATION_SET -> dispatchNormalizationSet(row.payload)
                MutationKind.NOTIFICATION_READ,
                MutationKind.NOTIFICATIONS_READ_ALL,
                MutationKind.NOTIFICATION_SETTING_SET,
                -> dispatchNotification(row)
                // Unknown kind — drop so a stale schema entry can't wedge the queue.
                else -> Outcome.DROP
            }

        /** The notifications inbox's kinds, split out to keep [dispatch] simple. */
        private suspend fun dispatchNotification(row: CachedMutationEntity): Outcome =
            when (row.kind) {
                MutationKind.NOTIFICATION_READ -> dispatchNotificationRead(row.payload)
                MutationKind.NOTIFICATIONS_READ_ALL -> dispatchNotificationsReadAll(row.payload)
                MutationKind.NOTIFICATION_SETTING_SET -> dispatchNotificationSettingSet(row.payload)
                else -> Outcome.DROP
            }

        private suspend fun dispatchLikeToggle(payload: String): Outcome {
            val decoded = json.decodeFromString(LikeTogglePayload.serializer(), payload)
            val kindPath =
                when (decoded.entityType) {
                    LikesRepository.ENTITY_ARTIST -> "artists"
                    LikesRepository.ENTITY_ALBUM -> "albums"
                    LikesRepository.ENTITY_TRACK -> "tracks"
                    else -> return Outcome.DROP
                }
            if (decoded.desiredState) {
                likesApi.like(kindPath, decoded.entityId)
            } else {
                likesApi.unlike(kindPath, decoded.entityId)
            }
            return Outcome.SENT
        }

        private suspend fun dispatchQuarantineUnflag(payload: String): Outcome {
            val decoded = json.decodeFromString(QuarantineUnflagPayload.serializer(), payload)
            quarantineApi.unflag(decoded.trackId)
            return Outcome.SENT
        }

        /**
         * A listener's own playlists, split out to keep [dispatch] simple. A
         * 404 or 409 is a 4xx, so DROP: the list is gone, or has changed since,
         * and nothing is left to do.
         */
        private suspend fun dispatchPlaylist(row: CachedMutationEntity): Outcome {
            val payload = row.payload
            when (row.kind) {
                MutationKind.PLAYLIST_APPEND -> {
                    val p = json.decodeFromString(PlaylistAppendPayload.serializer(), payload)
                    playlistsApi.appendTracks(
                        p.playlistId,
                        AppendTracksRequest(trackIds = p.trackIds, requestId = p.requestId),
                    )
                }
                MutationKind.PLAYLIST_CREATE -> {
                    val p = json.decodeFromString(PlaylistCreatePayload.serializer(), payload)
                    playlistsApi.create(CreatePlaylistRequest(id = p.id, name = p.name, isPublic = p.isPublic))
                }
                MutationKind.PLAYLIST_UPDATE -> {
                    val p = json.decodeFromString(PlaylistUpdatePayload.serializer(), payload)
                    playlistsApi.update(p.playlistId, UpdatePlaylistRequest(name = p.name, isPublic = p.isPublic))
                }
                MutationKind.PLAYLIST_DELETE -> {
                    val p = json.decodeFromString(PlaylistDeletePayload.serializer(), payload)
                    playlistsApi.delete(p.playlistId)
                }
                MutationKind.PLAYLIST_REMOVE_TRACK -> {
                    val p = json.decodeFromString(PlaylistRemoveTrackPayload.serializer(), payload)
                    playlistsApi.removeTrack(p.playlistId, p.position, p.trackId)
                }
                MutationKind.PLAYLIST_REORDER -> {
                    val p = json.decodeFromString(PlaylistReorderPayload.serializer(), payload)
                    playlistsApi.reorder(p.playlistId, ReorderTracksRequest(trackIds = p.trackIds))
                }
                else -> return Outcome.DROP
            }
            return Outcome.SENT
        }

        private suspend fun dispatchQuarantineFlag(payload: String): Outcome {
            val decoded = json.decodeFromString(QuarantineFlagPayload.serializer(), payload)
            quarantineApi.flag(
                FlagRequest(
                    trackId = decoded.trackId,
                    reason = decoded.reason,
                    notes = decoded.notes,
                ),
            )
            return Outcome.SENT
        }

        private suspend fun dispatchPlayOffline(payload: String): Outcome {
            val decoded = json.decodeFromString(PlayOfflinePayload.serializer(), payload)
            eventsApi.playOffline(
                PlayOfflineRequest(
                    trackId = decoded.trackId,
                    clientId = decoded.clientId,
                    at = decoded.atIso,
                    durationPlayedMs = decoded.durationPlayedMs,
                    source = decoded.source,
                    deviceClass = decoded.deviceClass,
                ),
            )
            return Outcome.SENT
        }

        private suspend fun dispatchPlayEnded(payload: String): Outcome {
            val decoded = json.decodeFromString(PlayEndedPayload.serializer(), payload)
            eventsApi.playEnded(
                PlayEndedRequest(
                    playEventId = decoded.playEventId,
                    durationPlayedMs = decoded.durationPlayedMs,
                ),
            )
            return Outcome.SENT
        }

        /**
         * Sends the queued normalization preference. The device already shows
         * it, so the server's echo is not written back: a change made since the
         * row was queued would be a newer row, and the collapse keeps only that.
         */
        private suspend fun dispatchNormalizationSet(payload: String): Outcome {
            meApi.putNormalization(json.decodeFromString(NormalizationPrefs.serializer(), payload))
            return Outcome.SENT
        }

        /** A 404 (the notice was trimmed or already gone) is a 4xx, so DROP: nothing left to do. */
        private suspend fun dispatchNotificationRead(payload: String): Outcome {
            val decoded = json.decodeFromString(NotificationReadPayload.serializer(), payload)
            notificationsApi.markRead(decoded.id)
            return Outcome.SENT
        }

        private suspend fun dispatchNotificationsReadAll(payload: String): Outcome {
            val decoded = json.decodeFromString(NotificationsReadAllPayload.serializer(), payload)
            notificationsApi.readAll(ReadAllBody(upTo = decoded.upToIso))
            return Outcome.SENT
        }

        /** An unknown channel can only come from a corrupt row: DROP it. */
        private suspend fun dispatchNotificationSettingSet(payload: String): Outcome {
            val decoded = json.decodeFromString(NotificationSettingPayload.serializer(), payload)
            val change = notificationSettingChange(decoded) ?: return Outcome.DROP
            notificationsApi.putSettings(PutNotificationSettingsBody(listOf(change)))
            return Outcome.SENT
        }

        private suspend fun dispatchPlaybackErrorReport(payload: String): Outcome {
            val decoded = json.decodeFromString(PlaybackErrorReportPayload.serializer(), payload)
            playbackErrorsApi.report(
                PlaybackErrorReportRequest(
                    trackId = decoded.trackId,
                    kind = decoded.kind,
                    detail = decoded.detail,
                    clientId = decoded.clientId,
                ),
            )
            return Outcome.SENT
        }
    }

/**
 * Row ids of desired-state toggles superseded by a later toggle for the same
 * entity. Applies to every kind whose payload encodes a TARGET state rather
 * than an action — like-toggles, notification settings and the
 * normalization preference — because
 * replaying a stale one last would invert the final state.
 *
 * Top-level and pure so it can be unit-tested without standing up a Retrofit
 * instance. [rows] must be ascending by id (FIFO), which is what
 * `CachedMutationDao.getAll()` returns.
 */
internal fun supersededToggleIds(
    rows: List<CachedMutationEntity>,
    json: Json,
): Set<Long> {
    val latestByEntity = HashMap<String, Long>()
    val superseded = HashSet<Long>()
    rows
        .asSequence()
        .mapNotNull { row -> toggleKeyOf(row, json)?.let { key -> key to row.id } }
        .forEach { (key, id) ->
            // Ascending ids mean a prior entry for this key is always older.
            latestByEntity.put(key, id)?.let(superseded::add)
        }
    return superseded
}

/**
 * Collapse key for a toggle row, or null when the row isn't a toggle — or its
 * payload won't decode. Undecodable rows are deliberately left alone rather
 * than grouped under a shared "corrupt" key, so one bad row can't suppress a
 * good one behind it; the dispatcher DROPs it on its own.
 *
 * The kind is part of the key so two toggle kinds can never collide on the
 * same entity id.
 */
private fun toggleKeyOf(
    row: CachedMutationEntity,
    json: Json,
): String? =
    when (row.kind) {
        MutationKind.LIKE_TOGGLE ->
            runCatching {
                json.decodeFromString(LikeTogglePayload.serializer(), row.payload)
            }.getOrNull()?.let { "${row.kind}:${it.entityType}:${it.entityId}" }

        MutationKind.NOTIFICATION_SETTING_SET ->
            runCatching {
                json.decodeFromString(NotificationSettingPayload.serializer(), row.payload)
            }.getOrNull()?.let { "${row.kind}:${it.kind}:${it.channel}" }

        // A reorder is the list's whole new order, so only the last one counts.
        MutationKind.PLAYLIST_REORDER ->
            runCatching {
                json.decodeFromString(PlaylistReorderPayload.serializer(), row.payload)
            }.getOrNull()?.let { "${row.kind}:${it.playlistId}" }

        // One preference per user, so every normalization row shares one key.
        MutationKind.NORMALIZATION_SET ->
            runCatching {
                json.decodeFromString(NormalizationPrefs.serializer(), row.payload)
            }.getOrNull()?.let { row.kind }

        else -> null
    }

/**
 * The playlist a queued row changes, or null for a row that isn't a
 * playlist change (or won't decode, which its dispatcher then DROPs).
 */
internal fun playlistIdOf(
    row: CachedMutationEntity,
    json: Json,
): String? =
    runCatching {
        when (row.kind) {
            MutationKind.PLAYLIST_APPEND ->
                json.decodeFromString(PlaylistAppendPayload.serializer(), row.payload).playlistId
            MutationKind.PLAYLIST_CREATE ->
                json.decodeFromString(PlaylistCreatePayload.serializer(), row.payload).id
            MutationKind.PLAYLIST_UPDATE ->
                json.decodeFromString(PlaylistUpdatePayload.serializer(), row.payload).playlistId
            MutationKind.PLAYLIST_DELETE ->
                json.decodeFromString(PlaylistDeletePayload.serializer(), row.payload).playlistId
            MutationKind.PLAYLIST_REMOVE_TRACK ->
                json.decodeFromString(PlaylistRemoveTrackPayload.serializer(), row.payload).playlistId
            MutationKind.PLAYLIST_REORDER ->
                json.decodeFromString(PlaylistReorderPayload.serializer(), row.payload).playlistId
            else -> null
        }
    }.getOrNull()
