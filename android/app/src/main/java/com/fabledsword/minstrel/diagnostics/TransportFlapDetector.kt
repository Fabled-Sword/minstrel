package com.fabledsword.minstrel.diagnostics

import com.fabledsword.minstrel.player.TransportObservation

/**
 * Decides when a run of renderer transport changes is a *flap* — the renderer
 * repeatedly failing to settle — rather than an ordinary track transition.
 *
 * The symptom: a Sonos rapidly play-pause-play-pausing, about every half
 * second, usually as a track starts. No other diagnostic event records it;
 * this is the rule that decides when an episode is worth writing down.
 *
 * Pure decision state, like [com.fabledsword.minstrel.player.RemoteStallWatchdog]:
 * the caller owns the flow and the recording, this only answers "is this an
 * episode, and which readings make it up". Keeps the windowing and the
 * one-episode-one-summary rule testable without a renderer or a clock.
 */
class TransportFlapDetector(
    private val windowMs: Long = FLAP_WINDOW_MS,
    private val minChanges: Int = FLAP_MIN_CHANGES,
    private val summaryCooldownMs: Long = FLAP_SUMMARY_COOLDOWN_MS,
) {
    private val recent = ArrayDeque<TransportObservation>()
    private var lastSummaryAtMs: Long? = null

    /**
     * Feed one transport change. Returns the readings making up an episode
     * worth recording, or null when there is nothing to say.
     *
     * The returned list is a copy: the caller may hold it while more readings
     * arrive.
     */
    fun onChange(observation: TransportObservation): List<TransportObservation>? {
        recent.addLast(observation)
        dropReadingsOlderThan(observation.atElapsedMs)
        if (!isEpisode(observation.atElapsedMs)) return null
        lastSummaryAtMs = observation.atElapsedMs
        return recent.toList()
    }

    private fun dropReadingsOlderThan(nowMs: Long) {
        while (recent.isNotEmpty() && nowMs - recent.first().atElapsedMs > windowMs) {
            recent.removeFirst()
        }
    }

    /**
     * Enough changes packed together, and far enough from the last thing we
     * wrote down. The cooldown is what keeps one episode to one summary: a
     * sustained fault produces a change every poll, and a summary per reading
     * would bury the per-change events underneath them.
     */
    private fun isEpisode(nowMs: Long): Boolean {
        val since = lastSummaryAtMs
        val cooled = since == null || nowMs - since >= summaryCooldownMs
        return recent.size >= minChanges && cooled
    }

    /** Forget everything — call when the route changes or casting ends. */
    fun reset() {
        recent.clear()
        lastSummaryAtMs = null
    }

    companion object {
        // Readings arrive at the 1 Hz poll cadence, and a normal track
        // transition is 2-3 changes (PLAYING -> TRANSITIONING -> PLAYING).
        // Four inside six seconds is not a track change, and it is not a
        // person at the Sonos app either; it is the renderer not settling.
        const val FLAP_WINDOW_MS = 6_000L
        const val FLAP_MIN_CHANGES = 4
        const val FLAP_SUMMARY_COOLDOWN_MS = 60_000L
    }
}
