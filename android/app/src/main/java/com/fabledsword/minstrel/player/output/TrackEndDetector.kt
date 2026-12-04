package com.fabledsword.minstrel.player.output

import com.fabledsword.minstrel.player.output.upnp.TransportState

/**
 * Tells a renderer that finished its track from one that stopped partway.
 *
 * A renderer with no queue of its own reports the same STOPPED either way.
 * Finishing means the app should start the next track; stopping partway is
 * the stall watchdog's business (the stream died, or someone pressed stop on
 * the device), and starting the next track then would skip music.
 *
 * The test is where the renderer was last seen playing: within [END_SLACK_MS]
 * of the end counts as finished. The slack covers the 1 s poll cadence plus a
 * renderer that stops a little short of the duration it reported. A track is
 * only judged once it has been seen playing, so the brief STOPPED a renderer
 * passes through while it loads a new URI never reads as an ending.
 *
 * Pure state, no SOAP: [SingleTrackLoader] feeds it each poll.
 */
internal class TrackEndDetector {

    private var sawPlaying = false
    private var lastPlayingPositionMs = 0L
    private var durationMs = 0L

    /**
     * Feed one poll, learn whether the current track has ended.
     * [reportedDurationMs] is the renderer's TrackDuration, which some
     * renderers leave at zero; [knownDurationMs] is the library's duration
     * for the same track, used when the renderer says nothing.
     */
    fun onPoll(
        state: TransportState,
        positionMs: Long,
        reportedDurationMs: Long,
        knownDurationMs: Long,
    ): Boolean {
        val duration = reportedDurationMs.takeIf { it > 0L } ?: knownDurationMs
        if (duration > 0L) durationMs = duration
        if (state == TransportState.PLAYING) {
            sawPlaying = true
            lastPlayingPositionMs = positionMs
            return false
        }
        val stopped = state == TransportState.STOPPED || state == TransportState.NO_MEDIA
        return stopped &&
            sawPlaying &&
            durationMs > 0L &&
            lastPlayingPositionMs >= durationMs - END_SLACK_MS
    }

    /** A new track was handed to the renderer: judge it from scratch. */
    fun reset() {
        sawPlaying = false
        lastPlayingPositionMs = 0L
        durationMs = 0L
    }

    private companion object {
        const val END_SLACK_MS = 5_000L
    }
}
