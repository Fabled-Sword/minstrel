package com.fabledsword.minstrel.cache.mutations

import com.fabledsword.minstrel.api.endpoints.NotificationSettingChangeWire
import com.fabledsword.minstrel.cache.db.dao.CachedMutationDao
import com.fabledsword.minstrel.cache.db.entities.CachedMutationEntity
import com.fabledsword.minstrel.settings.data.NormalizationPrefs
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private const val QUEUED_MESSAGE = "Saved — will sync when online"

/**
 * Stable mutation kinds the queue knows how to replay. Strings are
 * persisted in `cached_mutations.kind` so renaming a variant breaks
 * the on-disk queue — never rename one. A kind can be removed: the
 * replayer drops rows of a kind it doesn't know.
 */
object MutationKind {
    const val LIKE_TOGGLE: String = "like_toggle"
    const val QUARANTINE_UNFLAG: String = "quarantine_unflag"
    const val PLAYLIST_APPEND: String = "playlist_append"
    const val QUARANTINE_FLAG: String = "quarantine_flag"
    const val PLAY_OFFLINE: String = "play_offline"
    const val PLAYBACK_ERROR_REPORT: String = "playback_error_report"

    // Durable close-by-id for a play whose server row is already open
    // (play_started succeeded). Distinct from PLAY_OFFLINE, which records
    // a *whole* play when no server row exists. Recording a whole play on
    // background would duplicate the open row and leave it orphaned.
    const val PLAY_ENDED: String = "play_ended"

    // Loudness-normalization preference. The payload is the whole
    // preference, a target state like the toggles above, so queued changes
    // collapse to the last one and an older one can never be replayed last.
    const val NORMALIZATION_SET: String = "normalization_set"

    // Notifications inbox. A read is a one-way action (read never goes
    // back to unread), so neither read kind needs collapsing. Read-all
    // carries the moment the user asked, so a late replay leaves newer
    // notices unread.
    const val NOTIFICATION_READ: String = "notification_read"
    const val NOTIFICATIONS_READ_ALL: String = "notifications_read_all"

    // Per-kind notification channel. One row per (kind, channel) target
    // state, collapsed on that pair, so the newest choice is the one sent.
    const val NOTIFICATION_SETTING_SET: String = "notification_setting_set"

    // A listener's own playlists. Each is safe to send twice: a create
    // carries the app's own id for the list, a removal names the song it
    // expects at that place, and a reorder is the whole new order (a
    // target state, so queued reorders of one list collapse to the last).
    const val PLAYLIST_CREATE: String = "playlist_create"
    const val PLAYLIST_UPDATE: String = "playlist_update"
    const val PLAYLIST_DELETE: String = "playlist_delete"
    const val PLAYLIST_REMOVE_TRACK: String = "playlist_remove_track"
    const val PLAYLIST_REORDER: String = "playlist_reorder"
}

/**
 * Persisted payload for `MutationKind.LIKE_TOGGLE`. `entityType` is
 * one of "artist" | "album" | "track" matching the server's like-path
 * segment; `desiredState` is the *target* (true = liked, false = not
 * liked) so a single replay slot can collapse repeated toggles.
 */
@Serializable
data class LikeTogglePayload(
    val entityType: String,
    val entityId: String,
    val desiredState: Boolean,
)

/**
 * Write side of the offline mutation queue; [MutationReplayer] drains it.
 *
 * Callers (LikesRepository et al.) follow the optimistic-write
 * pattern: mutate Room first so the UI reflects the change
 * immediately, fire the REST call as a best-effort attempt, and on
 * failure enqueue here so the replayer eventually pushes it through.
 * Writes never go fire-and-forget.
 */
@Suppress("TooManyFunctions") // one enqueue per mutation kind, like the replayer's dispatchers
@Singleton
class MutationQueue
    @Inject
    constructor(
        private val dao: CachedMutationDao,
        private val json: Json,
    ) {
        // capacity=1 DROP_OLDEST so a burst of user enqueues (e.g. liking N
        // tracks while offline) surfaces as one snackbar rather than queueing
        // N. replay=0 because a hint observed at enqueue time isn't useful
        // to a screen that mounts later.
        private val _userEnqueueHints =
            MutableSharedFlow<String>(
                replay = 0,
                extraBufferCapacity = 1,
                onBufferOverflow = BufferOverflow.DROP_OLDEST,
            )

        /**
         * Hint stream consumed by [com.fabledsword.minstrel.shared.widgets.ShellScaffold]
         * to surface "Saved — will sync when online" as a snackbar whenever a
         * user-driven write hits the offline-fallback path. Background-only
         * enqueues (play-events, playback-error reports) do not emit — those
         * fire from non-foreground paths where a snackbar would be either
         * dropped (no shell mounted) or jarring (lock-screen toggle).
         */
        val userEnqueueHints: SharedFlow<String> = _userEnqueueHints.asSharedFlow()

        suspend fun enqueueLikeToggle(
            entityType: String,
            entityId: String,
            desiredState: Boolean,
        ): Long =
            insertUserDriven(
                MutationKind.LIKE_TOGGLE,
                json.encodeToString(
                    LikeTogglePayload.serializer(),
                    LikeTogglePayload(entityType, entityId, desiredState),
                ),
            )

        suspend fun enqueueQuarantineUnflag(trackId: String): Long =
            insertUserDriven(
                MutationKind.QUARANTINE_UNFLAG,
                json.encodeToString(
                    QuarantineUnflagPayload.serializer(),
                    QuarantineUnflagPayload(trackId),
                ),
            )

        suspend fun enqueuePlaylistAppend(payload: PlaylistAppendPayload): Long =
            insertUserDriven(
                MutationKind.PLAYLIST_APPEND,
                json.encodeToString(PlaylistAppendPayload.serializer(), payload),
            )

        suspend fun enqueuePlaylistCreate(payload: PlaylistCreatePayload): Long =
            insertUserDriven(
                MutationKind.PLAYLIST_CREATE,
                json.encodeToString(PlaylistCreatePayload.serializer(), payload),
            )

        suspend fun enqueuePlaylistUpdate(payload: PlaylistUpdatePayload): Long =
            insertUserDriven(
                MutationKind.PLAYLIST_UPDATE,
                json.encodeToString(PlaylistUpdatePayload.serializer(), payload),
            )

        suspend fun enqueuePlaylistDelete(playlistId: String): Long =
            insertUserDriven(
                MutationKind.PLAYLIST_DELETE,
                json.encodeToString(PlaylistDeletePayload.serializer(), PlaylistDeletePayload(playlistId)),
            )

        suspend fun enqueuePlaylistRemoveTrack(payload: PlaylistRemoveTrackPayload): Long =
            insertUserDriven(
                MutationKind.PLAYLIST_REMOVE_TRACK,
                json.encodeToString(PlaylistRemoveTrackPayload.serializer(), payload),
            )

        suspend fun enqueuePlaylistReorder(payload: PlaylistReorderPayload): Long =
            insertUserDriven(
                MutationKind.PLAYLIST_REORDER,
                json.encodeToString(PlaylistReorderPayload.serializer(), payload),
            )

        /**
         * Ids of playlists made on this device that the server hasn't been
         * sent yet. A list refresh keeps them, so a playlist made offline
         * doesn't vanish before its create goes out.
         */
        suspend fun pendingPlaylistCreateIds(): Set<String> =
            dao
                .getAll()
                .asSequence()
                .filter { it.kind == MutationKind.PLAYLIST_CREATE }
                .mapNotNull { row ->
                    runCatching { json.decodeFromString(PlaylistCreatePayload.serializer(), row.payload) }
                        .getOrNull()
                        ?.id
                }.toSet()

        /**
         * The like state each still-queued like toggle sets, by
         * [likeToggleKey], the newest toggle winning. A toggle for an entity
         * found here must queue behind it rather than go live, or the older
         * one replays after it and undoes it; and a refresh keeps these states
         * over the server's, which hasn't seen them yet.
         */
        suspend fun pendingLikeStates(): Map<String, Boolean> =
            buildMap {
                dao.getAll().filter { it.kind == MutationKind.LIKE_TOGGLE }.forEach { row ->
                    runCatching { json.decodeFromString(LikeTogglePayload.serializer(), row.payload) }
                        .getOrNull()
                        ?.let { put(likeToggleKey(it.entityType, it.entityId), it.desiredState) }
                }
            }

        /**
         * Whether each track with a quarantine flag or unflag still queued ends
         * up flagged (true) or not, the newest winning. Read for the same two
         * reasons as [pendingLikeStates].
         */
        suspend fun pendingQuarantineStates(): Map<String, Boolean> =
            buildMap {
                dao.getAll().forEach { row ->
                    when (row.kind) {
                        MutationKind.QUARANTINE_FLAG ->
                            runCatching {
                                json.decodeFromString(QuarantineFlagPayload.serializer(), row.payload)
                            }.getOrNull()?.let { put(it.trackId, true) }
                        MutationKind.QUARANTINE_UNFLAG ->
                            runCatching {
                                json.decodeFromString(QuarantineUnflagPayload.serializer(), row.payload)
                            }.getOrNull()?.let { put(it.trackId, false) }
                    }
                }
            }

        suspend fun enqueueQuarantineFlag(
            trackId: String,
            reason: String,
            notes: String,
        ): Long =
            insertUserDriven(
                MutationKind.QUARANTINE_FLAG,
                json.encodeToString(
                    QuarantineFlagPayload.serializer(),
                    QuarantineFlagPayload(trackId, reason, notes),
                ),
            )

        /** Queues the user's whole normalization preference for replay. */
        suspend fun enqueueNormalizationSet(prefs: NormalizationPrefs): Long =
            insertUserDriven(
                MutationKind.NORMALIZATION_SET,
                json.encodeToString(NormalizationPrefs.serializer(), prefs),
            )

        suspend fun enqueueNotificationRead(id: String): Long =
            insertUserDriven(
                MutationKind.NOTIFICATION_READ,
                json.encodeToString(NotificationReadPayload.serializer(), NotificationReadPayload(id)),
            )

        suspend fun enqueueNotificationsReadAll(upToIso: String?): Long =
            insertUserDriven(
                MutationKind.NOTIFICATIONS_READ_ALL,
                json.encodeToString(
                    NotificationsReadAllPayload.serializer(),
                    NotificationsReadAllPayload(upToIso),
                ),
            )

        suspend fun enqueueNotificationSettingSet(payload: NotificationSettingPayload): Long =
            insertUserDriven(
                MutationKind.NOTIFICATION_SETTING_SET,
                json.encodeToString(NotificationSettingPayload.serializer(), payload),
            )

        suspend fun enqueuePlayOffline(payload: PlayOfflinePayload): Long =
            dao.insert(
                CachedMutationEntity(
                    kind = MutationKind.PLAY_OFFLINE,
                    payload = json.encodeToString(PlayOfflinePayload.serializer(), payload),
                ),
            )

        suspend fun enqueuePlaybackErrorReport(payload: PlaybackErrorReportPayload): Long =
            dao.insert(
                CachedMutationEntity(
                    kind = MutationKind.PLAYBACK_ERROR_REPORT,
                    payload = json.encodeToString(PlaybackErrorReportPayload.serializer(), payload),
                ),
            )

        /**
         * Durable close-by-id for an already-open server play row. Background
         * path only (no user hint) — same as [enqueuePlayOffline].
         */
        suspend fun enqueuePlayEnded(payload: PlayEndedPayload): Long =
            dao.insert(
                CachedMutationEntity(
                    kind = MutationKind.PLAY_ENDED,
                    payload = json.encodeToString(PlayEndedPayload.serializer(), payload),
                ),
            )

        private suspend fun insertUserDriven(
            kind: String,
            payload: String,
        ): Long {
            val id = dao.insert(CachedMutationEntity(kind = kind, payload = payload))
            _userEnqueueHints.tryEmit(QUEUED_MESSAGE)
            return id
        }
    }

/**
 * Persisted payload for `MutationKind.QUARANTINE_UNFLAG` — the
 * `DELETE /api/quarantine/{trackId}` call lost during a connectivity
 * hiccup. The replayer just re-fires the DELETE; idempotent server-side.
 */
@Serializable
data class QuarantineUnflagPayload(
    val trackId: String,
)

/** The key [MutationQueue.pendingLikeStates] files a like toggle under. */
fun likeToggleKey(
    entityType: String,
    entityId: String,
): String = "$entityType:$entityId"

/**
 * Persisted payload for `MutationKind.PLAYLIST_APPEND`: the track IDs to
 * append to one playlist. [requestId] is the id the live send carried, so
 * the server can tell a replay of an append it already applied (its reply
 * was lost) from a new one. Rows queued before it existed have none and
 * append on every send, as they always did.
 */
@Serializable
data class PlaylistAppendPayload(
    val playlistId: String,
    val trackIds: List<String>,
    val requestId: String? = null,
)

/** Persisted payload for `MutationKind.PLAYLIST_CREATE`; [id] is the one the app chose. */
@Serializable
data class PlaylistCreatePayload(
    val id: String,
    val name: String,
    val isPublic: Boolean = false,
)

/** Persisted payload for `MutationKind.PLAYLIST_UPDATE`; a null field is left as it is. */
@Serializable
data class PlaylistUpdatePayload(
    val playlistId: String,
    val name: String? = null,
    val isPublic: Boolean? = null,
)

/** Persisted payload for `MutationKind.PLAYLIST_DELETE`. */
@Serializable
data class PlaylistDeletePayload(
    val playlistId: String,
)

/**
 * Persisted payload for `MutationKind.PLAYLIST_REMOVE_TRACK`. [trackId] is
 * the song at [position] when the listener removed it; null for an entry
 * whose song has left the library.
 */
@Serializable
data class PlaylistRemoveTrackPayload(
    val playlistId: String,
    val position: Int,
    val trackId: String? = null,
)

/** Persisted payload for `MutationKind.PLAYLIST_REORDER`: the songs in their new order. */
@Serializable
data class PlaylistReorderPayload(
    val playlistId: String,
    val trackIds: List<String>,
)

/**
 * Persisted payload for `MutationKind.QUARANTINE_FLAG`. The replayer
 * re-fires `POST /api/quarantine` with this body when the original
 * call failed; server-side, re-flagging an already-flagged (user,
 * track) pair is idempotent.
 */
@Serializable
data class QuarantineFlagPayload(
    val trackId: String,
    val reason: String,
    val notes: String,
)

/**
 * Persisted payload for `MutationKind.PLAY_OFFLINE`. The replayer
 * re-fires `POST /api/events` with type=play_offline; the server
 * records start+end from `atIso` (the original play-start time)
 * + `durationPlayedMs`, applies the canonical skip rule, and
 * advances rotation when source is a system playlist.
 */
@Serializable
data class PlayOfflinePayload(
    val trackId: String,
    val clientId: String,
    val atIso: String,
    val durationPlayedMs: Long,
    val source: String? = null,
    // Device class for context conditioning; null on payloads queued
    // before this field existed (decodes to null → server stores NULL).
    val deviceClass: String? = null,
)

/**
 * Persisted payload for `MutationKind.PLAY_ENDED`. The replayer re-fires
 * `POST /api/events` with type=play_ended, closing the already-open server
 * row [playEventId] at [durationPlayedMs]. Server-side close-by-id is
 * idempotent (re-ending updates the same row and skips a duplicate
 * skip_events insert), so a lost-response retry can't duplicate history.
 */
@Serializable
data class PlayEndedPayload(
    val playEventId: String,
    val durationPlayedMs: Long,
)

/**
 * Persisted payload for `MutationKind.PLAYBACK_ERROR_REPORT` — the
 * `POST /api/playback-errors` call lost during a connectivity hiccup.
 * The replayer re-fires the POST with this body. Server is naturally
 * idempotent enough — multiple reports of the same (track, user,
 * kind) become multiple rows in the admin inbox, which is acceptable
 * (the admin can resolve them all with one action). `clientId` is
 * the existing playback client identifier from AuthStore.
 */
@Serializable
data class PlaybackErrorReportPayload(
    val trackId: String,
    val kind: String,
    val detail: String? = null,
    val clientId: String,
)

/** Persisted payload for `MutationKind.NOTIFICATION_READ`. */
@Serializable
data class NotificationReadPayload(
    val id: String,
)

/**
 * Persisted payload for `MutationKind.NOTIFICATIONS_READ_ALL`.
 * `upToIso` is the newest notice the user could see when they asked; null
 * when the inbox was empty on the device, which marks everything.
 */
@Serializable
data class NotificationsReadAllPayload(
    val upToIso: String?,
)

/**
 * Persisted payload for `MutationKind.NOTIFICATION_SETTING_SET`: one
 * kind's one channel, as a target state. `channel` is "inbox" | "phone" |
 * "email". No defaults, so every field is always written.
 */
@Serializable
data class NotificationSettingPayload(
    val kind: String,
    val channel: String,
    val value: Boolean,
)

/** The wire change for one queued channel setting, or null for an unknown channel. */
internal fun notificationSettingChange(p: NotificationSettingPayload): NotificationSettingChangeWire? =
    when (p.channel) {
        "inbox" -> NotificationSettingChangeWire(kind = p.kind, inbox = p.value)
        "phone" -> NotificationSettingChangeWire(kind = p.kind, phone = p.value)
        "email" -> NotificationSettingChangeWire(kind = p.kind, email = p.value)
        else -> null
    }
