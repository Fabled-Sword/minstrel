package com.fabledsword.minstrel.playlists

import com.fabledsword.minstrel.models.PlaylistRef
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.time.Instant
import java.time.ZoneOffset
import kotlin.math.pow
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ShelfTest {
    private val utc = ZoneOffset.UTC
    private val now = Instant.parse("2026-11-23T15:00:00Z")

    private fun mix(
        covers: List<String> = emptyList(),
        tracks: Int = 100,
        refreshedAt: String = "2026-11-23T08:00:00Z",
        variant: String? = "for_you",
        name: String = "Mix",
    ) = PlaylistRef(
        id = name,
        userId = "u",
        name = name,
        systemVariant = variant,
        trackCount = tracks,
        coverAlbumIds = covers,
        refreshedAt = refreshedAt,
    )

    @Test
    fun `each tile takes the first album no earlier tile shows`() {
        val got =
            assignShelfCovers(
                listOf(mix(listOf("a", "b", "c")), mix(listOf("a", "d")), mix(listOf("a", "d", "e"))),
                perTile = 1,
            )
        assertEquals(listOf(listOf("a"), listOf("d"), listOf("e")), got)
    }

    @Test
    fun `a band takes three unused albums`() {
        val got =
            assignShelfCovers(
                listOf(mix(listOf("a", "b", "c", "d")), mix(listOf("b", "c", "e", "f", "g"))),
                perTile = 3,
            )
        assertEquals(listOf(listOf("a", "b", "c"), listOf("e", "f", "g")), got)
    }

    @Test
    fun `a tile whose albums are all taken reuses its own rather than showing nothing`() {
        val got = assignShelfCovers(listOf(mix(listOf("a")), mix(listOf("a"))), perTile = 1)
        assertEquals(listOf(listOf("a"), listOf("a")), got)
    }

    @Test
    fun `equal sizes and the same refresh read as one line`() {
        assertEquals("25 songs each · refreshed today", shelfMeta(listOf(mix(tracks = 25), mix(tracks = 25)), now, utc))
    }

    @Test
    fun `sizes within a tenth of each other read as about`() {
        val mixes = listOf(95, 97, 99, 100).map { mix(tracks = it) }
        assertEquals("About 100 songs each · refreshed today", shelfMeta(mixes, now, utc))
    }

    @Test
    fun `sizes that differ widely are left to the tiles`() {
        assertEquals("Refreshed today", shelfMeta(listOf(mix(tracks = 20), mix(tracks = 100)), now, utc))
    }

    @Test
    fun `user playlists do not count, and a shelf of only them says nothing`() {
        val mine = mix(tracks = 3, variant = null, refreshedAt = "2025-01-01T00:00:00Z")
        assertEquals("", shelfMeta(listOf(mine), now, utc))
        assertEquals("50 songs each · refreshed today", shelfMeta(listOf(mix(tracks = 50), mine), now, utc))
    }

    @Test
    fun `different refresh days are not summarised`() {
        val mixes = listOf(mix(), mix(refreshedAt = "2026-11-20T08:00:00Z"))
        assertEquals("100 songs each", shelfMeta(mixes, now, utc))
    }

    @Test
    fun `refreshed label counts calendar days`() {
        val noon = Instant.parse("2026-11-23T12:00:00Z")
        assertEquals("Refreshed yesterday", refreshedLabel("2026-11-22T12:00:00Z", noon, utc))
        assertEquals("Refreshed 3 days ago", refreshedLabel("2026-11-20T12:00:00Z", noon, utc))
        assertEquals("", refreshedLabel("not a date", noon, utc))
    }

    @Test
    fun `songs like tiles drop the shelf-wide prefix`() {
        assertEquals("Low Tide Choir", songsLikeArtist(mix(name = "Songs like Low Tide Choir")))
        assertEquals("Something else", songsLikeArtist(mix(name = "Something else")))
    }

    @Test
    fun `a dark cover keeps its own colour`() {
        assertEquals(Rgb(30, 60, 90), washTone(Rgb(30, 60, 90)))
    }

    // A tile's gradient is the tone mixed 62% toward #0e1013 at its lightest
    // end. Its text is parchment at 90% or more; this checks 80%, a margin
    // the web client's tiles also hold to.
    @ParameterizedTest(name = "{0} cover")
    @MethodSource("lightCovers")
    fun `a light or loud cover still leaves the faintest text at 4_5 to 1`(
        name: String,
        cover: Rgb,
    ) {
        val ground = blend(washTone(cover).toD(), 0.62, Triple(14.0, 16.0, 19.0))
        val text = blend(Triple(232.0, 228.0, 216.0), 0.8, ground)
        val ratio = (lum(text) + 0.05) / (lum(ground) + 0.05)
        assertTrue(ratio >= 4.5, "$name: $ratio")
    }

    private fun Rgb.toD() = Triple(r.toDouble(), g.toDouble(), b.toDouble())

    private fun blend(
        a: Triple<Double, Double, Double>,
        t: Double,
        b: Triple<Double, Double, Double>,
    ) = Triple(
        a.first * t + b.first * (1 - t),
        a.second * t + b.second * (1 - t),
        a.third * t + b.third * (1 - t),
    )

    private fun lum(c: Triple<Double, Double, Double>): Double {
        fun ch(v: Double): Double {
            val s = v / 255
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(c.first) + 0.7152 * ch(c.second) + 0.0722 * ch(c.third)
    }

    companion object {
        @JvmStatic
        fun lightCovers() =
            listOf(
                arrayOf("beige", Rgb(200, 190, 160)),
                arrayOf("near white", Rgb(245, 245, 245)),
                arrayOf("acid yellow", Rgb(240, 240, 20)),
                arrayOf("light grey", Rgb(170, 175, 180)),
            )
    }
}
