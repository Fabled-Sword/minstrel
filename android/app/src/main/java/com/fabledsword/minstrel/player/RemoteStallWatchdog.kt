package com.fabledsword.minstrel.player

import com.fabledsword.minstrel.player.output.upnp.TransportState

/**
 * Notices when a UPnP renderer has stopped playing without being asked, and
 * decides whether to try getting it going again.
 *
 * A renderer streams autonomously, so a failed stream is invisible without
 * something watching for it: a Sonos can stop by itself mid-track while the
 * phone is in Doze, the poll loop is frozen, and on wake the app reports
 * "not playing" with nothing treating that as a problem.
 *
 * Deliberately conservative about what counts as a stall:
 *
 *  - Only STOPPED (or a transport reporting an error) triggers recovery.
 *    PAUSED is left alone: the likely cause is a person pausing from the
 *    Sonos app or a wall controller, and fighting them for the transport is
 *    obnoxious. A stream that dies stops, it does not pause.
 *  - Only when the user's last intent was to play. A stop we asked for
 *    is not a stall.
 *  - Only after [STALL_CONFIRM_POLLS] consecutive polls agree, so a single
 *    reading during a track change (Sonos passes through STOPPED and
 *    TRANSITIONING between queue items) never trips it.
 *  - At most [MAX_RESUME_ATTEMPTS] per track, spaced by
 *    [RETRY_SPACING_MS]. A genuinely unplayable file must not become an
 *    infinite retry loop against the renderer.
 *
 * A stop is not always a fault, and not always the same fault. Three
 * different things arrive here looking identical — the transport says
 * STOPPED and we wanted to be playing:
 *
 *  1. The stream died mid-track. Re-play and seek back. ([Decision.Resume])
 *  2. The renderer reached the end of a queue *shorter than ours*, because
 *     part of the load never landed. Nothing is broken; it is playing
 *     exactly what it was given. Repairing the queue is the fix, and
 *     re-playing the finished track is not. ([Decision.RepairQueue])
 *  3. The renderer reached the end of the queue and so did we. Playback is
 *     simply over. ([Decision.None])
 *
 * Case 3 matters as much as the others: without [QueueState] every cast
 * session would end with the watchdog retrying the last track three times
 * and then reporting a `stalled` error for a listening session that
 * finished perfectly normally.
 *
 * Pure decision state, no coroutines and no SOAP: the caller owns the poll
 * loop and performs the transport calls, this only says what should happen.
 * That keeps the awkward part — counting, keying and giving up — testable
 * without a renderer.
 */
class RemoteStallWatchdog {
    /**
     * What the renderer's queue looks like relative to ours, as of this poll.
     * The caller derives it from GetMediaInfo's NrTracks against the local
     * queue; it only needs to be accurate when the transport is not playing.
     */
    enum class QueueState {
        /**
         * The renderer didn't report a usable count, or it is playing and the
         * question is moot. Treated as "assume a real stall" — the old
         * behaviour, which is right when we know nothing.
         */
        UNKNOWN,

        /** The renderer still has tracks after the current one. */
        HAS_MORE,

        /**
         * The renderer is on its last track but our queue has tracks it never
         * received — the load was truncated.
         */
        TRUNCATED,

        /** Renderer is on its last track and so are we: playback is over. */
        COMPLETE,
    }

    /**
     * One poll's worth of observation. Grouped into a type rather than passed
     * as a long parameter list so adding a fact doesn't reshuffle call sites.
     */
    data class Poll(
        val trackUri: String,
        val state: TransportState,
        val statusOk: Boolean,
        val playIntent: Boolean,
        val positionMs: Long,
        val nowMs: Long,
        val queue: QueueState = QueueState.UNKNOWN,
    )

    sealed interface Decision {
        /** Nothing to do. */
        data object None : Decision

        /**
         * Ask the renderer to play again. [resumeAtMs] is the last position
         * observed while it was actually playing, so the caller can seek back
         * to roughly where the listener was rather than restarting the track.
         */
        data class Resume(
            val attempt: Int,
            val resumeAtMs: Long,
        ) : Decision

        /**
         * The renderer ran off the end of a queue we failed to fully load.
         * The caller should append the tail it never got and resume at the
         * next track — re-playing the current one would just replay a track
         * the listener already heard.
         */
        data class RepairQueue(
            val attempt: Int,
        ) : Decision

        /** Attempts are exhausted. Report it and stop trying for this track. */
        data object GiveUp : Decision
    }

    private var trackKey: String = ""
    private var lastPlayingPositionMs: Long = 0L
    private var stoppedStreak: Int = 0
    private var attempts: Int = 0
    private var lastAttemptAtMs: Long = 0L
    private var gaveUp: Boolean = false

    /**
     * Feed one poll result in, get the action out. See [Poll] for the inputs;
     * `nowMs` is a monotonic clock (SystemClock.elapsedRealtime), passed in so
     * tests can drive time.
     */
    @Suppress("ReturnCount") // early returns per state are clearer than nesting
    fun onPoll(poll: Poll): Decision {
        if (poll.trackUri != trackKey) {
            // New track: a fresh attempt budget, and no inherited stall state.
            trackKey = poll.trackUri
            resetStall()
            attempts = 0
            gaveUp = false
            lastPlayingPositionMs = 0L
        }

        if (!poll.playIntent) {
            // Stopped because we asked. Not a stall, and the next genuine one
            // should start from a clean budget.
            resetStall()
            attempts = 0
            gaveUp = false
            return Decision.None
        }

        if (poll.state == TransportState.PLAYING && poll.statusOk) {
            lastPlayingPositionMs = poll.positionMs
            resetStall()
            // A track that recovered and is playing again has earned back its
            // budget; a later, unrelated stall on the same track should get
            // the full set of attempts rather than the remainder.
            attempts = 0
            return Decision.None
        }

        val stalled = poll.state == TransportState.STOPPED || !poll.statusOk
        if (!stalled) {
            // PAUSED (someone else's doing) or TRANSITIONING/UNKNOWN (in
            // flight). Neither is a stall; drop the streak so a mid-track
            // transition doesn't accumulate toward one.
            resetStall()
            return Decision.None
        }

        // The queue simply ended. Not a fault, so it must not consume the
        // attempt budget or raise an error — the listener heard everything
        // they queued.
        if (poll.queue == QueueState.COMPLETE) {
            resetStall()
            return Decision.None
        }

        stoppedStreak += 1
        if (stoppedStreak < STALL_CONFIRM_POLLS) return Decision.None
        if (gaveUp) return Decision.None

        if (attempts >= MAX_RESUME_ATTEMPTS) {
            gaveUp = true
            return Decision.GiveUp
        }
        if (attempts > 0 && poll.nowMs - lastAttemptAtMs < RETRY_SPACING_MS) return Decision.None

        attempts += 1
        lastAttemptAtMs = poll.nowMs
        return if (poll.queue == QueueState.TRUNCATED) {
            Decision.RepairQueue(attempt = attempts)
        } else {
            Decision.Resume(attempt = attempts, resumeAtMs = lastPlayingPositionMs)
        }
    }

    /** Forget everything — call when the route changes or playback is torn down. */
    fun reset() {
        trackKey = ""
        lastPlayingPositionMs = 0L
        resetStall()
        attempts = 0
        lastAttemptAtMs = 0L
        gaveUp = false
    }

    private fun resetStall() {
        stoppedStreak = 0
    }

    private companion object {
        // At the 1s poll cadence this is ~3s of agreement. Sonos passes
        // through STOPPED between queue items, so one or two readings mean
        // nothing on their own.
        const val STALL_CONFIRM_POLLS = 3

        // Three tries at ~5s spacing covers a server blip or a dropped
        // connection without hammering a renderer whose file is simply bad.
        const val MAX_RESUME_ATTEMPTS = 3
        const val RETRY_SPACING_MS = 5_000L
    }
}
