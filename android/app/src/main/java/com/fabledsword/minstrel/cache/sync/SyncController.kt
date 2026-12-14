package com.fabledsword.minstrel.cache.sync

import com.fabledsword.minstrel.api.ErrorCopy
import com.fabledsword.minstrel.api.endpoints.SyncApi
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.cache.db.dao.CachedAlbumDao
import com.fabledsword.minstrel.cache.db.dao.CachedArtistDao
import com.fabledsword.minstrel.cache.db.dao.CachedTrackDao
import com.fabledsword.minstrel.cache.db.dao.SyncMetadataDao
import com.fabledsword.minstrel.cache.db.entities.CachedAlbumEntity
import com.fabledsword.minstrel.cache.db.entities.CachedArtistEntity
import com.fabledsword.minstrel.cache.db.entities.CachedTrackEntity
import com.fabledsword.minstrel.cache.db.entities.SyncMetadataEntity
import com.fabledsword.minstrel.connectivity.NetworkStatusController
import com.fabledsword.minstrel.connectivity.ServerHealth
import com.fabledsword.minstrel.di.ApplicationScope
import com.fabledsword.minstrel.models.wire.SyncAlbumWire
import com.fabledsword.minstrel.models.wire.SyncArtistWire
import com.fabledsword.minstrel.models.wire.SyncTrackWire
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.datetime.Clock
import retrofit2.Retrofit
import retrofit2.create
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Drives the delta sync against `/api/library/sync`, scoped to the
 * entity types the app caches (artist/album/track). Likes and
 * playlists get their own dedicated refresh paths so the sync
 * controller doesn't need to track them.
 *
 * Self-starting: on construction, observes
 * AuthStore.sessionCookie and runs a sync any time the cookie
 * transitions from null to a value (fresh sign-in OR cold start
 * with a persisted cookie). Re-running on every cookie change is
 * what makes the Library tabs populate within seconds of sign-in.
 *
 * Restart-on-410: when the stored cursor is past anything the server has
 * handed out (a server restored from an older backup), the response is
 * 410 Gone. The controller resets the cursor to 0 and pulls the full
 * entity set again (see [resetCursor]). It does that once a pass: a second
 * 410 means the server is refusing a cursor it handed out during that same
 * re-read, and restarting again would loop without end. The pass stops, and
 * the next trigger tries again.
 */
@Singleton
class SyncController
    @Inject
    constructor(
        private val syncMetadataDao: SyncMetadataDao,
        private val artistDao: CachedArtistDao,
        private val albumDao: CachedAlbumDao,
        private val trackDao: CachedTrackDao,
        private val authStore: AuthStore,
        @ApplicationScope private val scope: CoroutineScope,
        networkStatus: NetworkStatusController,
        retrofit: Retrofit,
    ) {
        private val api: SyncApi = retrofit.create()

        // Single in-flight guard: the cookie + health-recovery triggers (and a
        // pull-to-refresh) can fire concurrently; coalesce them into one pass.
        private val mutex = Mutex()

        private val lastSyncErrorInternal = MutableStateFlow<String?>(null)

        /**
         * Human copy for the most recent sync failure; null after any clean
         * pass. Lets the Library screen distinguish "empty because the first
         * sync failed" (show error + retry) from "genuinely empty library"
         * (show welcome copy) — a failed sync over a populated cache stays
         * silent, since the cached content is still the better surface.
         */
        val lastSyncError: StateFlow<String?> = lastSyncErrorInternal.asStateFlow()

        init {
            scope.launch {
                authStore.sessionCookie
                    .filterNotNull()
                    .distinctUntilChanged()
                    .collect { syncSafe() }
            }
            // Re-sync when the server becomes reachable again mid-session, so a
            // delta missed while offline lands without waiting for a cold start.
            scope.launch {
                networkStatus.state
                    .map { it == ServerHealth.Healthy }
                    .distinctUntilChanged()
                    .filter { it }
                    .collect { syncSafe() }
            }
        }

        /** Public entry-point for "Sync now" affordances. Swallows errors into [lastSyncError]. */
        suspend fun syncSafe() {
            if (!mutex.tryLock()) return
            try {
                runCatching { sync() }
                    .onSuccess { lastSyncErrorInternal.value = null }
                    .onFailure { lastSyncErrorInternal.value = ErrorCopy.fromThrowable(it) }
            } finally {
                mutex.unlock()
            }
        }

        /**
         * Pulls pages until the server has nothing newer. The server returns
         * at most 1000 changes a call, and a full library re-read adds tens
         * of thousands, so one page per trigger would leave the cache behind:
         * merge deletes would never arrive and the freshness sweep would keep
         * asking for tracks that are gone. The cursor is stored after each
         * page, so an interrupted pass resumes where it stopped.
         */
        private suspend fun sync() {
            var restarted = false
            repeat(MAX_PAGES_PER_PASS) {
                when (syncPage(mayRestart = !restarted)) {
                    Page.MORE -> Unit
                    Page.RESTARTED -> restarted = true
                    Page.DONE -> return
                }
            }
        }

        /**
         * One page of the change log. A 410 resets the cursor to 0 when
         * [mayRestart], and otherwise ends the pass with the cursor left as
         * it is.
         */
        private suspend fun syncPage(mayRestart: Boolean): Page {
            val meta = syncMetadataDao.get()
            val cursor = meta?.cursor ?: 0L
            val response = api.sync(cursor)
            return when (response.code()) {
                HTTP_NO_CONTENT -> {
                    touchLastSyncAt(cursor)
                    Page.DONE
                }
                HTTP_GONE -> {
                    if (mayRestart) {
                        resetCursor()
                        Page.RESTARTED
                    } else {
                        Page.DONE
                    }
                }
                HTTP_OK -> {
                    val body = response.body() ?: return Page.DONE
                    applyDeltas(body.upserts.artist, body.upserts.album, body.upserts.track)
                    applyDeletes(body.deletes.artist, body.deletes.album, body.deletes.track)
                    syncMetadataDao.upsert(
                        SyncMetadataEntity(
                            id = 0,
                            cursor = body.cursor,
                            lastSyncAt = Clock.System.now(),
                        ),
                    )
                    // A cursor that did not advance would ask for the same page
                    // again; stop rather than spin.
                    if (body.cursor > cursor) Page.MORE else Page.DONE
                }
                else -> {
                    // Unhandled status — treat as a no-op; the next
                    // app start retries from the same cursor.
                    Page.DONE
                }
            }
        }

        private suspend fun applyDeltas(
            artists: List<SyncArtistWire>,
            albums: List<SyncAlbumWire>,
            tracks: List<SyncTrackWire>,
        ) {
            if (artists.isNotEmpty()) artistDao.upsertAll(artists.map { it.toEntity() })
            if (albums.isNotEmpty()) albumDao.upsertAll(albums.map { it.toEntity() })
            if (tracks.isNotEmpty()) trackDao.upsertAll(tracks.map { it.toEntity() })
        }

        private suspend fun applyDeletes(
            artistIds: List<String>,
            albumIds: List<String>,
            trackIds: List<String>,
        ) {
            if (artistIds.isNotEmpty()) artistDao.deleteByIds(artistIds)
            if (albumIds.isNotEmpty()) albumDao.deleteByIds(albumIds)
            if (trackIds.isNotEmpty()) trackDao.deleteByIds(trackIds)
        }

        private suspend fun touchLastSyncAt(cursor: Long) {
            syncMetadataDao.upsert(
                SyncMetadataEntity(id = 0, cursor = cursor, lastSyncAt = Clock.System.now()),
            )
        }

        private suspend fun resetCursor() {
            // The Library DAOs only expose deleteByIds; for the rare 410
            // path the next page is requested with cursor=0 after
            // resetting our cursor. The following pages carry the full
            // entity set, which upsertAll overwrites the existing rows
            // with — old rows for entities the server no longer knows
            // about linger until MetadataProvider's refresh meets their
            // 404 and drops them.
            syncMetadataDao.upsert(
                SyncMetadataEntity(id = 0, cursor = 0, lastSyncAt = null),
            )
        }

        /** What one page leaves the pass to do next. */
        private enum class Page {
            /** The server may hold more after this page. */
            MORE,

            /** A 410 reset the cursor to 0; the pass reads the whole log again. */
            RESTARTED,

            /** Nothing more this pass. */
            DONE,
        }

        private companion object {
            const val HTTP_OK = 200
            const val HTTP_NO_CONTENT = 204
            const val HTTP_GONE = 410

            // A guard, not a budget: 1000 pages is a million changes, far past
            // anything a library writes between two app starts.
            const val MAX_PAGES_PER_PASS = 1000
        }
    }

// ── Mappers (file-internal — sync wire types stay out of UI) ──

private fun SyncArtistWire.toEntity(): CachedArtistEntity =
    CachedArtistEntity(
        id = id,
        name = name,
        sortName = sortName,
        mbid = mbid,
        artistThumbPath = artistThumbPath,
        artistFanartPath = artistFanartPath,
    )

private fun SyncAlbumWire.toEntity(): CachedAlbumEntity =
    CachedAlbumEntity(
        id = id,
        artistId = artistId,
        title = title,
        sortTitle = sortTitle,
        releaseDate = releaseDate,
        coverPath = coverArtPath,
        mbid = mbid,
        albumGain = albumGain,
        albumPeak = albumPeak,
    )

private fun SyncTrackWire.toEntity(): CachedTrackEntity =
    CachedTrackEntity(
        id = id,
        albumId = albumId,
        artistId = artistId,
        title = title,
        durationMs = durationMs,
        trackNumber = trackNumber,
        discNumber = discNumber,
        filePath = filePath,
        fileFormat = fileFormat,
        genre = genre,
        missing = missing,
        trackGain = trackGain,
        trackPeak = trackPeak,
    )
