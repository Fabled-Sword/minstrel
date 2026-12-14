package com.fabledsword.minstrel.player.gain

import com.fabledsword.minstrel.settings.data.NormalizationBoost
import com.fabledsword.minstrel.settings.data.NormalizationMode
import com.fabledsword.minstrel.settings.data.NormalizationPrefs
import org.junit.jupiter.api.Test
import kotlin.math.log10
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Mirrors web/src/lib/player/gain.test.ts: both players must level alike. */
class GainMathTest {
    private fun prefs(
        mode: NormalizationMode = NormalizationMode.AUTO,
        target: Int = -18,
        boost: NormalizationBoost = NormalizationBoost.HEADROOM,
    ) = NormalizationPrefs(mode = mode, targetLufs = target, boost = boost)

    private val g = ReplayGain(trackGain = -6f, trackPeak = 1f, albumGain = -4f, albumPeak = 1f)

    @Test
    fun `off and unmeasured tracks play as mastered`() {
        assertEquals(0f, GainMath.gainDb(prefs(mode = NormalizationMode.OFF), g, false))
        assertEquals(0f, GainMath.gainDb(prefs(), null, false))
        assertEquals(0f, GainMath.gainDb(prefs(), ReplayGain.NONE, false))
    }

    @Test
    fun `mode picks the gain and auto follows album play`() {
        assertEquals(-6f, GainMath.gainDb(prefs(mode = NormalizationMode.TRACK), g, true))
        assertEquals(-4f, GainMath.gainDb(prefs(mode = NormalizationMode.ALBUM), g, false))
        assertEquals(-4f, GainMath.gainDb(prefs(), g, true))
        assertEquals(-6f, GainMath.gainDb(prefs(), g, false))
    }

    @Test
    fun `album gain falls back to track gain until the album is measured`() {
        val partial = ReplayGain(trackGain = -6f, trackPeak = 1f, albumGain = null, albumPeak = null)
        assertEquals(-6f, GainMath.gainDb(prefs(mode = NormalizationMode.ALBUM), partial, true))
    }

    @Test
    fun `a louder target raises every gain by the difference`() {
        assertEquals(-2f, GainMath.gainDb(prefs(mode = NormalizationMode.TRACK, target = -14), g, false))
    }

    @Test
    fun `headroom stops a boost 1 dB under the true peak and the limiter lets it through`() {
        val quiet = ReplayGain(trackGain = 8f, trackPeak = 0.5f, albumGain = null, albumPeak = null)
        val headroom = GainMath.gainDb(prefs(mode = NormalizationMode.TRACK), quiet, false)
        assertEquals(-1f - 20f * log10(0.5f), headroom, 1e-4f)
        val limited =
            GainMath.gainDb(
                prefs(mode = NormalizationMode.TRACK, boost = NormalizationBoost.LIMITER),
                quiet,
                false,
            )
        assertEquals(8f, limited)
    }

    @Test
    fun `no boost passes the cap`() {
        val silent = ReplayGain(trackGain = 30f, trackPeak = 0.001f, albumGain = null, albumPeak = null)
        val db =
            GainMath.gainDb(
                prefs(mode = NormalizationMode.TRACK, boost = NormalizationBoost.LIMITER),
                silent,
                false,
            )
        assertEquals(GainMath.MAX_BOOST_DB, db)
    }

    @Test
    fun `cuts are never limited by the peak`() {
        val hot = ReplayGain(trackGain = -9f, trackPeak = 1.4f, albumGain = null, albumPeak = null)
        assertEquals(-9f, GainMath.gainDb(prefs(mode = NormalizationMode.TRACK), hot, false))
    }

    private fun pos(
        album: String,
        track: Int?,
        disc: Int? = 1,
    ) = AlbumPosition(album, disc, track)

    @Test
    fun `in-order neighbours from the same album are album play`() {
        assertTrue(GainMath.playingAsAlbum(null, pos("x", 1), pos("x", 2)))
        assertTrue(GainMath.playingAsAlbum(pos("x", 1), pos("x", 2), pos("x", 3)))
        assertTrue(GainMath.playingAsAlbum(pos("x", 2), pos("x", 3), null))
    }

    @Test
    fun `a shuffled album, a mix and a lone track are not album play`() {
        assertFalse(GainMath.playingAsAlbum(null, pos("x", 3), pos("x", 1)))
        assertFalse(GainMath.playingAsAlbum(null, pos("x", 1), pos("y", 2)))
        assertFalse(GainMath.playingAsAlbum(null, pos("x", 1), null))
    }

    @Test
    fun `disc order counts`() {
        assertTrue(GainMath.playingAsAlbum(pos("x", 12, disc = 1), pos("x", 1, disc = 2), null))
    }

    @Test
    fun `a neighbour without a track number is not evidence of order`() {
        assertFalse(GainMath.playingAsAlbum(pos("x", null), pos("x", 3), null))
        assertFalse(GainMath.playingAsAlbum(null, pos("x", null), pos("x", null)))
    }

    @Test
    fun `dbToLinear`() {
        assertEquals(1f, GainMath.dbToLinear(0f))
        assertEquals(0.1f, GainMath.dbToLinear(-20f), 1e-6f)
    }
}
