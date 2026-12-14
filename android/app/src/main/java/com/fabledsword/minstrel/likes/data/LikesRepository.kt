package com.fabledsword.minstrel.likes.data

import com.fabledsword.minstrel.api.endpoints.LikesApi
import com.fabledsword.minstrel.auth.AuthController
import com.fabledsword.minstrel.cache.db.dao.CachedAlbumDao
import com.fabledsword.minstrel.cache.db.dao.CachedArtistDao
import com.fabledsword.minstrel.cache.db.dao.CachedLikeDao
import com.fabledsword.minstrel.cache.db.dao.CachedTrackDao
import com.fabledsword.minstrel.cache.db.entities.CachedLikeEntity
import com.fabledsword.minstrel.cache.mutations.MutationQueue
import com.fabledsword.minstrel.cache.mutations.WriteOutcome
import com.fabledsword.minstrel.cache.mutations.likeToggleKey
import com.fabledsword.minstrel.cache.mutations.sendOrQueue
import com.fabledsword.minstrel.di.ApplicationScope
import com.fabledsword.minstrel.library.data.toDomain
import com.fabledsword.minstrel.models.AlbumRef
import com.fabledsword.minstrel.models.ArtistRef
import com.fabledsword.minstrel.models.TrackRef
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import retrofit2.Retrofit
import retrofit2.create
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.milliseconds

/**
 * Cache-first reads + offline-first writes for likes.
 *
 * The local `userId` discriminator is the server-side user UUID
 * (resolved via [AuthController.currentUser]); it falls back to
 * [ANONYMOUS_USER_ID] when no user is signed in, so rows in that bucket
 * stay queryable until the first authenticated [refreshIds] call
 * overwrites them. On user-switch (sign-out / sign-in as a different
 * user) the OUTGOING user's cached_likes rows are wiped so they don't
 * leak into the new session.
 *
 * Writes never go fire-and-forget:
 *   1. Optimistic Room mutation (UI flips instantly).
 *   2. Best-effort server call.
 *   3. On exception → enqueue in MutationQueue for the replayer to
 *      drain when connectivity returns.
 * Reads expose Flows of hydrated DomainRefs. Per-tile hydration goes
 * through the existing Library DAOs — IDs without cached entity rows
 * are silently dropped (the SyncController fills the gap async).
 */
@Singleton
class LikesRepository
    @Inject
    constructor(
        private val likeDao: CachedLikeDao,
        private val albumDao: CachedAlbumDao,
        private val artistDao: CachedArtistDao,
        private val trackDao: CachedTrackDao,
        private val mutationQueue: MutationQueue,
        private val authController: AuthController,
        @ApplicationScope private val scope: CoroutineScope,
        retrofit: Retrofit,
    ) {
        private val api: LikesApi = retrofit.create()

        init {
            // Clear the outgoing user's cached_likes rows when the signed-in
            // user changes. Discriminator-based queries already keep the wrong
            // user from SEEING them; without this the rows pile up forever as
            // different accounts sign in/out on the same device.
            scope.launch {
                var previousId: String? = null
                authController.currentUser.collect { user ->
                    val newId = user?.id
                    val prev = previousId
                    if (prev != null && prev != newId) {
                        likeDao.clearForUser(prev)
                    }
                    previousId = newId
                }
            }
        }

        /**
         * Server-user-uuid for the current session, or [ANONYMOUS_USER_ID]
         * fallback when there's no signed-in user. Used as the
         * `cached_likes.userId` discriminator so each account's likes are
         * stored under its own bucket.
         */
        private fun currentUserId(): String = authController.currentUser.value?.id ?: ANONYMOUS_USER_ID

        // ── Reads ─────────────────────────────────────────────────────────

        fun observeLikedArtists(): Flow<List<ArtistRef>> =
            likeDao.observeLikedIdsOfType(currentUserId(), ENTITY_ARTIST).map { ids ->
                ids.mapNotNull { artistDao.getById(it)?.toDomain() }
            }

        fun observeLikedAlbums(): Flow<List<AlbumRef>> =
            likeDao.observeLikedIdsOfType(currentUserId(), ENTITY_ALBUM).map { ids ->
                ids.mapNotNull { albumDao.getById(it)?.toDomain() }
            }

        fun observeLikedTracks(): Flow<List<TrackRef>> =
            likeDao.observeLikedIdsOfType(currentUserId(), ENTITY_TRACK).map { ids ->
                ids.mapNotNull { trackDao.getById(it)?.toDomain() }
            }

        fun observeIsLiked(
            entityType: String,
            entityId: String,
        ): Flow<Boolean> = likeDao.observeIsLiked(currentUserId(), entityType, entityId)

        /**
         * Reactive set of liked track ids. Use this when the caller only
         * needs "is X in liked set", NOT when it needs to render the liked
         * tracks themselves — [observeLikedTracks] does a `mapNotNull` join
         * against `trackDao` and drops any liked id whose track isn't in
         * local cache yet, so an "is liked" UI built on `observeLikedTracks`
         * misses cross-device likes whose track row hasn't cached.
         *
         * Used by playlist/album detail screens to color a row's like
         * button independent of whether the track is in the local library.
         */
        fun observeLikedTrackIds(): Flow<Set<String>> =
            likeDao.observeLikedIdsOfType(currentUserId(), ENTITY_TRACK).map {
                it.toSet()
            }

        /**
         * The liked track ids of whoever is signed in, most recently liked
         * first, following sign-in and account changes. Emits nothing while
         * signed out, so a long-lived collector never mistakes the anonymous
         * empty set for "no likes".
         */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun observeSignedInLikedTrackIdsNewestFirst(): Flow<List<String>> =
            authController.currentUser
                .map { it?.id }
                .distinctUntilChanged()
                .filterNotNull()
                .flatMapLatest { userId -> likeDao.observeLikedTrackIdsNewestFirst(userId) }

        /** [observeSignedInLikedTrackIdsNewestFirst] as a set. */
        fun observeSignedInLikedTrackIds(): Flow<Set<String>> =
            observeSignedInLikedTrackIdsNewestFirst().map { it.toSet() }

        /** One-shot snapshot of the liked track-id set — for the offline pool filter. */
        suspend fun likedTrackIds(): Set<String> =
            likeDao.observeLikedIdsOfType(currentUserId(), ENTITY_TRACK).first().toSet()

        // ── Writes (optimistic local → best-effort REST → enqueue on fail) ──

        /**
         * Toggle like state for [entityType]/[entityId]. UI doesn't need to
         * await this; the Flow re-emits immediately from the optimistic
         * Room write. Returns true if the call reached the server, false
         * if it got enqueued for later replay.
         */
        suspend fun toggleLike(
            entityType: String,
            entityId: String,
            desiredState: Boolean,
        ): Boolean {
            // 1. Optimistic Room mutation — scoped to the signed-in user
            //    (or the "local" bucket when nobody is signed in).
            val uid = currentUserId()
            if (desiredState) {
                likeDao.upsertAll(
                    listOf(CachedLikeEntity(uid, entityType, entityId)),
                )
            } else {
                likeDao.delete(uid, entityType, entityId)
            }
            // An older toggle for this entity is still queued: going live would
            // let it replay after this one and undo it. Queue behind it instead;
            // the replayer sends only the newest toggle per entity.
            if (mutationQueue.pendingLikeStates().containsKey(likeToggleKey(entityType, entityId))) {
                mutationQueue.enqueueLikeToggle(entityType, entityId, desiredState)
                return false
            }
            // 2. Best-effort REST call; 3. enqueue on failure.
            val kindPath = serverPathFor(entityType)
            // A refusal isn't surfaced: the heart buttons don't wait on this call,
            // and the next likes refresh puts the server's answer back on screen.
            return sendOrQueue(
                send = { if (desiredState) api.like(kindPath, entityId) else api.unlike(kindPath, entityId) },
                queue = { mutationQueue.enqueueLikeToggle(entityType, entityId, desiredState) },
                onRefused = { e ->
                    Timber.i(e, "likes: %s %s refused (%d)", entityType, entityId, e.code())
                    WriteOutcome.Refused
                },
            ) == WriteOutcome.Synced
        }

        /**
         * Pulls `GET /api/likes/ids` and atomically replaces the user's
         * cached_likes set with the server's canonical view. Called by the
         * LikedTab ViewModel on init and on a live likes event.
         *
         * A replace, not an upsert: upserts add rows for IDs the server has
         * but never remove the ones it dropped, so an unlike made on another
         * device would stay on the Liked tab forever. The replaceAllForUser
         * DAO method runs a transactional delete-then-insert so the local
         * set is exactly what the server reports.
         *
         * The server lists each kind most recently liked first but sends no
         * times, so the rows are stamped a millisecond apart in that order;
         * `likedAt` then sorts the way the server does.
         *
         * A like or unlike still queued here wins over the server's answer,
         * which hasn't seen it yet: taking the server's would undo it on
         * screen until the replay landed.
         */
        suspend fun refreshIds() {
            val uid = currentUserId()
            val wire = api.ids()
            val pending = mutationQueue.pendingLikeStates()
            val now = Clock.System.now()

            fun rowsOf(
                type: String,
                ids: List<String>,
            ) = ids
                .filter { pending[likeToggleKey(type, it)] != false }
                .mapIndexed { i, id -> CachedLikeEntity(uid, type, id, likedAt = now - i.milliseconds) }
            val rows = mutableListOf<CachedLikeEntity>()
            rows += rowsOf(ENTITY_ARTIST, wire.artistIds)
            rows += rowsOf(ENTITY_ALBUM, wire.albumIds)
            rows += rowsOf(ENTITY_TRACK, wire.trackIds)
            val listed = rows.mapTo(HashSet()) { likeToggleKey(it.entityType, it.entityId) }
            pending.filterValues { it }.keys.filter { it !in listed }.forEach { key ->
                val (type, id) = key.split(":", limit = 2)
                rows += CachedLikeEntity(uid, type, id, likedAt = now)
            }
            likeDao.replaceAllForUser(uid, rows)
        }

        companion object {
            // Fallback discriminator for when no user is signed in. Reads
            // query this bucket until the first authenticated refreshIds()
            // writes rows under the real user UUID; reads then switch over
            // via currentUserId().
            const val ANONYMOUS_USER_ID: String = "local"
            const val ENTITY_ARTIST: String = "artist"
            const val ENTITY_ALBUM: String = "album"
            const val ENTITY_TRACK: String = "track"

            private fun serverPathFor(entityType: String): String =
                when (entityType) {
                    ENTITY_ARTIST -> "artists"
                    ENTITY_ALBUM -> "albums"
                    ENTITY_TRACK -> "tracks"
                    else -> error("Unknown entity type: $entityType")
                }
        }
    }

/**
 * Flips a track's like, reading whether it is liked now from [likedIds], the
 * set the screen is already showing. The heart buttons on track lists (an
 * album, a playlist, the player) call this.
 */
suspend fun LikesRepository.toggleTrackLike(
    trackId: String,
    likedIds: Set<String>,
): Boolean = toggleLike(LikesRepository.ENTITY_TRACK, trackId, desiredState = trackId !in likedIds)
