package com.fabledsword.minstrel.player.gain

import com.fabledsword.minstrel.settings.data.NormalizationBoost
import com.fabledsword.minstrel.settings.data.NormalizationMode
import com.fabledsword.minstrel.settings.data.NormalizationPrefs
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow

/**
 * One track's ReplayGain 2.0 values from the server: dB to the
 * -18 LUFS reference, and linear true peaks. A null field has not been
 * measured yet.
 */
data class ReplayGain(
    val trackGain: Float?,
    val trackPeak: Float?,
    val albumGain: Float?,
    val albumPeak: Float?,
) {
    companion object {
        val NONE = ReplayGain(null, null, null, null)
    }
}

/** Where a queue item sits in its album, for the auto-mode album rule. */
data class AlbumPosition(
    val albumId: String?,
    val discNumber: Int?,
    val trackNumber: Int?,
)

/**
 * Loudness-normalization math. The same rules as the web
 * player's `web/src/lib/player/gain.ts`, so a track levels the same on
 * every device.
 */
object GainMath {
    private const val REFERENCE_LUFS = -18

    /** Headroom mode raises a quiet track only until its true peak reaches this. */
    const val PEAK_CEILING_DBTP = -1f

    /**
     * No track is raised more than this, whatever its measurement says: a
     * near-silent track would otherwise come out as amplified noise.
     */
    const val MAX_BOOST_DB = 12f

    private const val DISC_STRIDE = 1000

    // Amplitude decibels: 20 dB per factor of ten.
    private const val DB_PER_DECADE = 20f

    /**
     * The gain to apply, in dB. 0 when leveling is off or the track has not
     * been measured: an unmeasured track plays as mastered.
     */
    fun gainDb(
        prefs: NormalizationPrefs,
        g: ReplayGain?,
        asAlbum: Boolean,
    ): Float {
        if (prefs.mode == NormalizationMode.OFF || g == null) return 0f
        val wantAlbum =
            prefs.mode == NormalizationMode.ALBUM ||
                (prefs.mode == NormalizationMode.AUTO && asAlbum)
        // Album gain falls back to track gain while the album is still being
        // measured; track gain never falls back to album gain.
        val useAlbum = wantAlbum && g.albumGain != null
        val gain = if (useAlbum) g.albumGain else g.trackGain
        val peak = if (useAlbum) g.albumPeak else g.trackPeak
        return gain?.let { leveled(prefs, it, peak) } ?: 0f
    }

    private fun leveled(
        prefs: NormalizationPrefs,
        gain: Float,
        peak: Float?,
    ): Float {
        var db = gain + (prefs.targetLufs - REFERENCE_LUFS)
        if (prefs.boost == NormalizationBoost.HEADROOM && peak != null && peak > 0f) {
            db = min(db, PEAK_CEILING_DBTP - DB_PER_DECADE * log10(peak))
        }
        return min(db, MAX_BOOST_DB)
    }

    /**
     * Whether the current item is being played as part of its album, in
     * order: a neighbour in play order is from the same album and sits on
     * the right side of it. That is when album gain keeps the album's own
     * dynamics (a quiet intro stays quiet); anywhere else track gain levels
     * the mix.
     */
    fun playingAsAlbum(
        prev: AlbumPosition?,
        cur: AlbumPosition,
        next: AlbumPosition?,
    ): Boolean {
        val curOrder = order(cur)
        if (cur.albumId == null || curOrder == null) return false
        val prevOrder = prev?.takeIf { it.albumId == cur.albumId }?.let { order(it) }
        val nextOrder = next?.takeIf { it.albumId == cur.albumId }?.let { order(it) }
        return (prevOrder != null && prevOrder < curOrder) || (nextOrder != null && nextOrder > curOrder)
    }

    // Disc-major track order. A track with no number has no place in the
    // order and is never evidence of album play.
    private fun order(p: AlbumPosition): Int? = p.trackNumber?.let { (p.discNumber ?: 1) * DISC_STRIDE + it }

    fun dbToLinear(db: Float): Float = 10f.pow(db / DB_PER_DECADE)
}
