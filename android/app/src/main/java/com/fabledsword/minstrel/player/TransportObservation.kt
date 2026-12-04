package com.fabledsword.minstrel.player

/**
 * One reading of what a UPnP renderer says it is doing, taken by the poll
 * loop and emitted only when it differs from the previous reading.
 *
 * Exists for diagnostics, for a Sonos rapidly play-pause-play-pausing at the
 * start of a track: `player_state` records source / loading / error but not
 * whether we are playing, `track_change` needs the queue index to move, and
 * the heartbeat samples once every 45 seconds, so a symptom that lasts a few
 * seconds and changes no index falls through all three.
 *
 * This is the closest observation point we have to the renderer's own truth
 * — the raw GetTransportInfo reading, before the two-poll confirmation and
 * the UI's smoothing have had a chance to hide the wobble.
 *
 * **It samples at the poll cadence (1 Hz).** If the real oscillation is
 * faster than that, what lands here is an aliased jagged sequence rather
 * than the true waveform. That still answers the question that matters —
 * whether the renderer is steadily PLAYING or repeatedly leaving that state
 * — but it cannot measure the true period. If a captured episode comes back
 * looking clean, the next instrument is burst sampling, not this one.
 */
data class TransportObservation(
    /** [com.fabledsword.minstrel.player.output.upnp.TransportState] name. */
    val state: String,
    /** CurrentTransportStatus: false means the renderer reports an error. */
    val statusOk: Boolean,
    /** The renderer's 1-based queue position at this reading. */
    val trackNumber: Int,
    /** The renderer's reported position within the track. */
    val positionMs: Long,
    /** Whether the user's last intent was to be playing. */
    val playIntent: Boolean,
    /** Monotonic stamp, so a consumer can measure gaps between readings. */
    val atElapsedMs: Long,
)
