package com.fabledsword.minstrel.quarantine.data

import com.fabledsword.minstrel.api.endpoints.FlagRequest
import com.fabledsword.minstrel.api.endpoints.QuarantineApi
import com.fabledsword.minstrel.cache.db.dao.CachedQuarantineDao
import com.fabledsword.minstrel.cache.db.entities.CachedQuarantineEntity
import com.fabledsword.minstrel.cache.mutations.MutationQueue
import com.fabledsword.minstrel.cache.mutations.WriteOutcome
import com.fabledsword.minstrel.cache.mutations.sendOrQueue
import com.fabledsword.minstrel.models.QuarantineRef
import com.fabledsword.minstrel.models.TrackRef
import com.fabledsword.minstrel.models.wire.QuarantineMineWire
import com.fabledsword.minstrel.shared.secondsToMillis
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Clock
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.create
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Outcome of an `unflag` call — mirrors LikesRepository.toggleLike's
 * RequestOutcome flavor. ACCEPTED = server confirmed; QUEUED = the
 * call landed in the MutationQueue for later replay.
 */
enum class UnflagOutcome { ACCEPTED, QUEUED }

/**
 * Outcome of a `flag` call. Same semantics as [UnflagOutcome] —
 * ACCEPTED = server confirmed; QUEUED = the call landed in the
 * MutationQueue for later replay.
 */
enum class FlagOutcome { ACCEPTED, QUEUED }

/**
 * Cache-first accessor for the caller's quarantine list + offline-
 * first flag / unflag writes, in the Room + Flow idiom:
 *
 *   - [observeMine] emits the cached rows, so the Hidden tab paints
 *     from disk instantly and survives connectivity loss.
 *   - [refresh] full-replaces the table from the server snapshot in a
 *     single transaction (no delete-then-insert flicker).
 *   - [flag] / [unflag] mutate the cache optimistically (the Flow
 *     re-emits immediately), call the server, and enqueue on failure
 *     so the intent persists offline. The optimistic row is NOT rolled
 *     back on failure.
 */
@Singleton
class QuarantineRepository
    @Inject
    constructor(
        private val dao: CachedQuarantineDao,
        private val mutationQueue: MutationQueue,
        retrofit: Retrofit,
    ) {
        private val api: QuarantineApi = retrofit.create()

        /** Cache-first stream of the caller's hidden tracks (newest first). */
        fun observeMine(): Flow<List<QuarantineRef>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

        /** Pull the server snapshot and atomically replace the cached table. */
        suspend fun refresh() {
            val fresh = api.listMine().map { it.toEntity() }
            // A flag or unflag still queued wins over the server's list, which
            // hasn't seen it yet; a queued flag keeps the row made when it was
            // flagged here.
            val pending = mutationQueue.pendingQuarantineStates()
            if (pending.isEmpty()) {
                dao.replaceAll(fresh)
                return
            }
            val kept = fresh.filter { pending[it.trackId] != false }
            val listed = kept.mapTo(HashSet()) { it.trackId }
            val flaggedHere =
                dao
                    .observeAll()
                    .first()
                    .filter { pending[it.trackId] == true && it.trackId !in listed }
            dao.replaceAll(kept + flaggedHere)
        }

        /** Server snapshot without touching the cache — used by the TrackActions hidden check. */
        suspend fun listMine(): List<QuarantineRef> = api.listMine().map { it.toDomain() }

        /**
         * Flag [track] for quarantine with [reason] (bad_rip / wrong_file /
         * wrong_tags / duplicate / other) and optional admin-visible
         * [notes]. Optimistically inserts the cache row (the Hidden tab +
         * isHidden checks update instantly), then calls the server;
         * transport failure enqueues for replay (server re-flag is
         * idempotent).
         */
        suspend fun flag(
            track: TrackRef,
            reason: String,
            notes: String,
        ): FlagOutcome {
            dao.upsert(track.toQuarantineEntity(reason, notes))
            // An unflag for this track still queued would replay after a live
            // flag and undo it: queue behind it instead.
            if (mutationQueue.pendingQuarantineStates().containsKey(track.id)) {
                mutationQueue.enqueueQuarantineFlag(track.id, reason, notes)
                return FlagOutcome.QUEUED
            }
            val outcome =
                sendOrQueue(
                    send = { api.flag(FlagRequest(trackId = track.id, reason = reason, notes = notes)) },
                    queue = { mutationQueue.enqueueQuarantineFlag(track.id, reason, notes) },
                    onRefused = { e -> refused("flag", track.id, e) },
                )
            return if (outcome == WriteOutcome.Queued) FlagOutcome.QUEUED else FlagOutcome.ACCEPTED
        }

        suspend fun unflag(trackId: String): UnflagOutcome {
            dao.deleteByTrackId(trackId)
            if (mutationQueue.pendingQuarantineStates().containsKey(trackId)) {
                mutationQueue.enqueueQuarantineUnflag(trackId)
                return UnflagOutcome.QUEUED
            }
            val outcome =
                sendOrQueue(
                    send = { api.unflag(trackId) },
                    queue = { mutationQueue.enqueueQuarantineUnflag(trackId) },
                    onRefused = { e -> refused("unflag", trackId, e) },
                )
            return if (outcome == WriteOutcome.Queued) UnflagOutcome.QUEUED else UnflagOutcome.ACCEPTED
        }

        /**
         * The server said no (say, the track is gone). Nothing is queued, since a
         * replay would be refused too; the next refresh shows the server's list.
         */
        private fun refused(
            what: String,
            trackId: String,
            e: HttpException,
        ): WriteOutcome {
            Timber.i(e, "quarantine: %s %s refused (%d)", what, trackId, e.code())
            return WriteOutcome.Refused
        }
    }

// ── Mappers (internal — wire/entity stay out of UI) ──

private fun QuarantineMineWire.toEntity(): CachedQuarantineEntity =
    CachedQuarantineEntity(
        trackId = trackId,
        reason = reason,
        notes = notes,
        createdAt = createdAt,
        trackTitle = trackTitle,
        trackDurationMs = trackDurationMs,
        albumId = albumId,
        albumTitle = albumTitle,
        albumCoverArtPath = albumCoverArtPath,
        artistId = artistId,
        artistName = artistName,
    )

private fun CachedQuarantineEntity.toDomain(): QuarantineRef =
    QuarantineRef(
        trackId = trackId,
        reason = reason,
        notes = notes,
        createdAt = createdAt,
        trackTitle = trackTitle,
        trackDurationMs = trackDurationMs,
        albumId = albumId,
        albumTitle = albumTitle,
        albumCoverArtPath = albumCoverArtPath,
        artistId = artistId,
        artistName = artistName,
    )

private fun QuarantineMineWire.toDomain(): QuarantineRef = toEntity().toDomain()

private fun TrackRef.toQuarantineEntity(
    reason: String,
    notes: String,
): CachedQuarantineEntity =
    CachedQuarantineEntity(
        trackId = id,
        reason = reason,
        notes = notes.ifEmpty { null },
        createdAt = Clock.System.now().toString(),
        trackTitle = title,
        trackDurationMs = durationSec.secondsToMillis(),
        albumId = albumId,
        albumTitle = albumTitle,
        albumCoverArtPath = null,
        artistId = artistId,
        artistName = artistName,
    )
