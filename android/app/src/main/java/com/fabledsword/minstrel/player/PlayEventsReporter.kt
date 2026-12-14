package com.fabledsword.minstrel.player

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.fabledsword.minstrel.api.endpoints.EventsApi
import com.fabledsword.minstrel.auth.AuthStore
import com.fabledsword.minstrel.cache.mutations.MutationQueue
import com.fabledsword.minstrel.cache.mutations.PlayEndedPayload
import com.fabledsword.minstrel.cache.mutations.PlayOfflinePayload
import com.fabledsword.minstrel.di.ApplicationScope
import com.fabledsword.minstrel.models.wire.PlayEndedRequest
import com.fabledsword.minstrel.models.wire.PlayStartedRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import retrofit2.Retrofit
import retrofit2.create
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Mobile play-event lifecycle reporter. Without it, Android listening
 * would never reach the server: History would stay empty for mobile
 * plays, recommendation scoring would skew toward web, ListenBrainz
 * scrobbles would not fire, and system-playlist rotation would not
 * advance.
 *
 * State machine over (current listen, playing) observed against
 * [PlayerController.uiState]. The client always calls `playEnded`
 * with the actual position played to; the server applies its
 * configurable skip rule (`skip_max_completion_ratio` AND
 * `skip_max_duration_played_ms`, default 50% AND 30s) to decide
 * was_skipped. Classifying on the client (say, "within 3s of
 * duration") would leave the server's threshold dead and count every
 * "next" tap as a skip.
 *
 * The `playSkipped` endpoint stays on the wire for a future explicit-
 * dislike affordance; normal track changes do not call it.
 *
 * Live calls go through [EventsApi]; failures fall through to the
 * offline [MutationQueue] so a flaky connection never loses a play.
 * App-background / detached states close the current play durably
 * via the offline queue (a fire-and-forget POST during teardown is
 * unreliable; the queue survives a process kill).
 */
@Singleton
class PlayEventsReporter
    @Inject
    constructor(
        private val playerController: PlayerController,
        private val authStore: AuthStore,
        private val mutationQueue: MutationQueue,
        @ApplicationScope private val scope: CoroutineScope,
        retrofit: Retrofit,
    ) : DefaultLifecycleObserver {
        private val api: EventsApi = retrofit.create()

        private var curTrackId: String? = null
        private var curStartedAt: Instant? = null
        private var curSource: String? = null
        private var curLastPositionMs: Long = 0
        private var curDurationMs: Long = 0

        // Whether the currently-tracked play is actively playing (vs paused).
        // onStop reads this: a backgrounded play that's still playing is left
        // to the live path (the foreground service keeps us alive), while a
        // paused one is durably closed so a kill can't orphan its open row.
        private var curPlaying: Boolean = false

        // Server play_event_id when the live play_started succeeded;
        // null if start failed/offline — then the close is captured into
        // the offline mutation queue instead of a live ended/skipped.
        private var openPlayEventId: String? = null

        // True from beginTrack until startLive's play_started resolves. When a
        // close races an in-flight start (id still null), the server row is
        // being created but we've lost its id — we must NOT also enqueue an
        // offline play (that would duplicate); the server auto-closes the
        // orphan on the next play_started instead.
        private var startInFlight: Boolean = false

        // The listen the tracked play belongs to (PlayerUiState.listenSeq), and
        // the one last seen. A repeat keeps the track id but moves the listen,
        // so a song on repeat is a play per time through.
        private var curListenSeq: Long = -1
        private var prevTrackId: String? = null
        private var prevListenSeq: Long = -1

        // Identifies the tracked play to its own play_started call. A reply that
        // lands after the play it was for has closed must neither adopt its id
        // nor clear the in-flight flag the NEXT play's start has set: clearing it
        // would make a quick skip of that next play record it offline as well as
        // live.
        private var curPlayToken: Long = 0

        init {
            ProcessLifecycleOwner.get().lifecycle.addObserver(this)
            scope.launch {
                playerController.uiState.collect { state -> evaluate(state) }
            }
        }

        private fun evaluate(state: PlayerUiState) {
            val trackId = state.currentTrack?.id
            val listenSeq = state.listenSeq
            val playing = state.isPlaying
            val durationMs = state.durationMs
            val listenChanged = trackId != prevTrackId || listenSeq != prevListenSeq
            // Listen change (a new track, or the same one again) → close the
            // prior tracked play.
            if (listenChanged && curTrackId != null) {
                closeCurrent()
            }

            // Entered playing for a new listen → begin tracking it.
            val tracked = curTrackId == trackId && curListenSeq == listenSeq
            if (trackId != null && playing && !tracked) {
                beginTrack(
                    trackId = trackId,
                    listenSeq = listenSeq,
                    source = state.currentSource,
                    durationMs = durationMs,
                )
            }

            // Advance the tracked play's progress. The gate on the tracked
            // listen keeps a finishing track's last-known position intact
            // across the moment the listener fires for a track change or a
            // repeat (where the position has already gone back to 0).
            if (curTrackId != null && trackId == curTrackId && listenSeq == curListenSeq) {
                curLastPositionMs = state.positionMs
                if (durationMs > 0) curDurationMs = durationMs
                curPlaying = playing
            }

            prevTrackId = trackId
            prevListenSeq = listenSeq
        }

        private fun beginTrack(
            trackId: String,
            listenSeq: Long,
            source: String?,
            durationMs: Long,
        ) {
            curTrackId = trackId
            curListenSeq = listenSeq
            curStartedAt = Clock.System.now()
            curSource = source
            curLastPositionMs = 0
            curDurationMs = durationMs
            curPlaying = true
            openPlayEventId = null
            startInFlight = true
            curPlayToken++
            startLive(trackId = trackId, source = source, token = curPlayToken)
        }

        private fun startLive(
            trackId: String,
            source: String?,
            token: Long,
        ) {
            val cid = resolveClientId()
            if (cid == null) {
                startInFlight = false
                return
            }
            scope.launch {
                try {
                    val response =
                        api.playStarted(
                            PlayStartedRequest(
                                trackId = trackId,
                                clientId = cid,
                                source = source.takeIf { !it.isNullOrEmpty() },
                                deviceClass = DEVICE_CLASS,
                            ),
                        )
                    if (curPlayToken == token) {
                        openPlayEventId = response.playEventId
                    }
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Throwable,
                ) {
                    // Offline / flaky — openPlayEventId stays null; close
                    // path will enqueue the completed play for replay.
                } finally {
                    if (curPlayToken == token) startInFlight = false
                }
            }
        }

        /**
         * Closes the tracked play. Routes by whether the server already has an
         * open row, NOT by caller context — this is what keeps background /
         * track-change / failure paths from each minting a second row:
         *  - open server row (id) → close it by id; on failure enqueue a durable
         *    close-by-id (never an offline play).
         *  - start in flight (no id yet) → leave it; the server auto-closes the
         *    orphan on the next play_started. Enqueuing offline here would
         *    duplicate the in-flight row.
         *  - no server row at all → record the whole play offline.
         *
         * Always uses the actual position played; the server's skip rule
         * (50%/30s defaults) classifies was_skipped from it.
         */
        private fun closeCurrent() {
            val trackId = curTrackId
            val startedAt = curStartedAt
            if (trackId == null || startedAt == null) {
                resetCurrent()
                return
            }
            val durationMs = curLastPositionMs
            val source = curSource
            val id = openPlayEventId
            val inFlight = startInFlight
            when {
                id != null -> closeById(id, durationMs)
                inFlight -> Unit
                else -> enqueueOffline(trackId, startedAt, source, durationMs)
            }
            resetCurrent()
        }

        private fun closeById(
            id: String,
            durationMs: Long,
        ) {
            scope.launch {
                try {
                    api.playEnded(
                        PlayEndedRequest(playEventId = id, durationPlayedMs = durationMs),
                    )
                } catch (
                    @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Throwable,
                ) {
                    // Durable close-by-id (idempotent server-side) — survives a
                    // process kill without orphaning the open row or duplicating.
                    mutationQueue.enqueuePlayEnded(
                        PlayEndedPayload(playEventId = id, durationPlayedMs = durationMs),
                    )
                }
            }
        }

        private fun resetCurrent() {
            curTrackId = null
            curListenSeq = -1
            curStartedAt = null
            curSource = null
            curLastPositionMs = 0
            curDurationMs = 0
            curPlaying = false
            openPlayEventId = null
            startInFlight = false
        }

        private fun enqueueOffline(
            trackId: String,
            startedAt: Instant,
            source: String?,
            durationPlayedMs: Long,
        ) {
            val cid = resolveClientId() ?: return
            scope.launch {
                mutationQueue.enqueuePlayOffline(
                    PlayOfflinePayload(
                        trackId = trackId,
                        clientId = cid,
                        atIso = startedAt.toString(),
                        durationPlayedMs = durationPlayedMs,
                        source = source.takeIf { !it.isNullOrEmpty() },
                        deviceClass = DEVICE_CLASS,
                    ),
                )
            }
        }

        /**
         * Returns the persisted client id, generating + persisting one on
         * first read. The setter is fire-and-forget on the app scope so
         * this stays synchronous; the in-memory StateFlow update is
         * immediate so the next caller observes the new value.
         */
        private fun resolveClientId(): String? {
            authStore.clientId.value?.let { return it }
            val fresh = UUID.randomUUID().toString()
            authStore.setClientId(fresh)
            return fresh
        }

        // ── Lifecycle: durable-close on app background / detach ────────

        companion object {
            // Android is a mobile client. Refine to tablet/tv via device
            // configuration later if the metrics trend view shows it matters.
            private const val DEVICE_CLASS = "mobile"
        }

        override fun onStop(owner: LifecycleOwner) {
            // App backgrounded. If the tracked play is still PLAYING, leave it
            // alone: the foreground media service keeps the process — and this
            // app-scope uiState collector — alive, so the live state machine
            // closes the play accurately on the next real track change. Closing
            // here would race the collector's re-begin and mint a duplicate,
            // skip-misclassified row on every screen-lock. Only durably close a
            // PAUSED play, where no further progress will happen and a process
            // kill would otherwise orphan the open server row.
            if (curTrackId != null && !curPlaying) {
                closeCurrent()
            }
        }
    }
