package com.fabledsword.minstrel.player

import com.fabledsword.minstrel.models.TrackRef

/**
 * Cycle on the repeat button: off → all → one → off. Maps directly to
 * the three Media3 `Player.REPEAT_MODE_*` int constants.
 */
enum class RepeatMode { OFF, ALL, ONE }

/**
 * Snapshot of what the player is doing, for the UI to read via
 * [PlayerController.uiState]. Replaces the audio_service-style
 * `PlaybackState + MediaItem` split — Media3 has those internally;
 * this is the projection we hand to ViewModels.
 */
data class PlayerUiState(
    val currentTrack: TrackRef? = null,
    val queue: List<TrackRef> = emptyList(),
    val queueIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedPositionMs: Long = 0,
    val playbackError: String? = null,
    val currentSource: String? = null,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    /** True while the UPnP initial-batch load is in progress (target set, active not yet wired). */
    val isUpnpLoading: Boolean = false,
    /**
     * Counts listens begun: moves on every media-item transition, a repeat
     * included. The play reporter keys a play on (track, listen), so a song
     * on repeat-one, or the same song twice in a row, is a play per listen.
     */
    val listenSeq: Long = 0,
    /**
     * Whether Previous and Next lead anywhere, as Media3 reckons it from the
     * queue, shuffle and repeat. At the ends of a queue with repeat off or
     * repeat one they don't, and the buttons grey out rather than do nothing.
     */
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
) {
    /** Whether Previous starts this song over rather than going back one. */
    val previousRestarts: Boolean get() = previousRestarts(positionMs, hasPrevious)

    /**
     * Previous always has something to do except in the opening seconds of a
     * queue's first song: past [RESTART_THRESHOLD_MS] it starts the song
     * over, as the web player's does.
     */
    val canSkipPrevious: Boolean get() = currentTrack != null && (hasPrevious || positionMs >= RESTART_THRESHOLD_MS)
}

/**
 * How far into a song Previous starts it over instead of going back a song:
 * 3 seconds, the web player's RESTART_THRESHOLD_SEC and Media3's default.
 */
const val RESTART_THRESHOLD_MS = 3_000L

/** Previous restarts the song once it is [RESTART_THRESHOLD_MS] in, or when nothing comes before it. */
fun previousRestarts(
    positionMs: Long,
    hasPrevious: Boolean,
): Boolean = positionMs >= RESTART_THRESHOLD_MS || !hasPrevious
