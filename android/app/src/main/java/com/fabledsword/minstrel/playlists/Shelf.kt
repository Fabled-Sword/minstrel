package com.fabledsword.minstrel.playlists

import com.fabledsword.minstrel.models.PlaylistRef
import com.fabledsword.minstrel.shared.plural
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// What a Home shelf of playlist tiles shows: which album covers each tile
// gets, the one line of facts the shelf's tiles share, and the colour a
// wide card or genre band is washed in. Mirrors the web client's
// lib/playlists/shelf.ts so both Homes read the same.

/**
 * Each tile takes the first of its playlist's cover albums that no tile
 * before it on the shelf already shows, so a shelf never repeats a cover
 * while a tile still has an unused one. A tile whose albums are all taken
 * reuses its own first albums rather than showing nothing. [perTile] is
 * how many covers a tile shows (one for a card, three for a genre band).
 */
fun assignShelfCovers(
    playlists: List<PlaylistRef>,
    perTile: Int,
): List<List<String>> {
    val used = mutableSetOf<String>()
    return playlists.map { p ->
        val fresh = p.coverAlbumIds.filter { it !in used }.take(perTile)
        val picked = fresh.ifEmpty { p.coverAlbumIds.take(perTile) }
        used += picked
        picked
    }
}

/**
 * When a system mix was last rebuilt (pass its [PlaylistRef.refreshedAt]),
 * worded for a person ("Refreshed today"), not as "3h ago". Empty when [iso]
 * does not parse.
 */
fun refreshedLabel(
    iso: String,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val t = runCatching { Instant.parse(iso) }.getOrNull() ?: return ""
    val days = ChronoUnit.DAYS.between(t.atZone(zone).toLocalDate(), now.atZone(zone).toLocalDate())
    return when {
        ChronoUnit.MINUTES.between(t, now) < JUST_NOW_MINUTES -> "Refreshed just now"
        days <= 0 -> "Refreshed today"
        days == 1L -> "Refreshed yesterday"
        days < WEEK_DAYS -> "Refreshed $days days ago"
        else -> "Refreshed " + t.atZone(zone).format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
    }
}

/**
 * The facts every system mix on a shelf has in common, said once beside the
 * shelf's title instead of under each tile: their size when it is about the
 * same, and when they were refreshed when that is the same. Empty when the
 * mixes share nothing worth saying. User playlists are left out: their sizes
 * and ages are their own.
 */
fun shelfMeta(
    playlists: List<PlaylistRef>,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val mixes = playlists.filter { it.isSystem }
    if (mixes.isEmpty()) return ""
    val parts = mutableListOf<String>()

    val counts = mixes.map { it.trackCount }.sorted()
    val lo = counts.first()
    val hi = counts.last()
    if (lo == hi) {
        parts += "${plural(lo, "song", "songs")} each"
    } else if (hi - lo <= hi * SAME_SIZE_TOLERANCE) {
        // Close enough to read as one size: round the middle to a friendly 5.
        val mid = counts[counts.size / 2]
        val rounded = max(ROUND_TO, (mid.toDouble() / ROUND_TO).roundToInt() * ROUND_TO)
        parts += "about ${plural(rounded, "song", "songs")} each"
    }

    val labels = mixes.map { refreshedLabel(it.refreshedAt, now, zone) }.toSet()
    val label = labels.singleOrNull()
    if (!label.isNullOrEmpty()) parts += label.lowercase(Locale.getDefault())

    return parts.joinToString(" · ").replaceFirstChar { it.uppercase() }
}

/**
 * Orders a shelf by the rank the server gave each mix (1 first; genre mixes
 * lead with the genres the listener plays most). Unranked playlists follow in
 * name order, as do ranked ones should two share a rank.
 */
val byShelfRank: Comparator<PlaylistRef> =
    compareBy<PlaylistRef> { if (it.shelfRank > 0) it.shelfRank else Int.MAX_VALUE }
        .thenBy { it.name.lowercase(Locale.getDefault()) }

/**
 * "Songs like Low Tide Choir" → "Low Tide Choir": a Songs like tile labels
 * the artist under its circle, so the prefix would only repeat the shelf.
 */
fun songsLikeArtist(p: PlaylistRef): String = p.name.replace(SONGS_LIKE_PREFIX, "")

/** An sRGB colour as 0–255 channels; kept free of Compose so it unit-tests. */
data class Rgb(
    val r: Int,
    val g: Int,
    val b: Int,
)

/**
 * The colour a wide card or genre band is washed in, from its lead cover's
 * main colour. A light or loud cover would wash the card too light for the
 * light text on it, so the tone keeps the cover's hue but caps its
 * lightness and saturation. The card's gradient then darkens it further,
 * and its text clears 4.5:1 on any cover (ShelfTest checks it).
 */
fun washTone(c: Rgb): Rgb {
    val (h, s, l) = toHsl(c.r / CHANNEL_MAX, c.g / CHANNEL_MAX, c.b / CHANNEL_MAX)
    return fromHsl(h, min(s, MAX_WASH_SATURATION), min(l, MAX_WASH_LIGHTNESS))
}

private fun toHsl(
    r: Double,
    g: Double,
    b: Double,
): Triple<Double, Double, Double> {
    val mx = maxOf(r, g, b)
    val mn = minOf(r, g, b)
    val l = (mx + mn) / 2
    if (mx == mn) return Triple(0.0, 0.0, l)
    val d = mx - mn
    val s = if (l > HALF) d / (2 - mx - mn) else d / (mx + mn)
    val h =
        when (mx) {
            r -> (g - b) / d + (if (g < b) HUE_SECTORS else 0.0)
            g -> (b - r) / d + 2
            else -> (r - g) / d + 4
        }
    return Triple(h / HUE_SECTORS, s, l)
}

private fun fromHsl(
    h: Double,
    s: Double,
    l: Double,
): Rgb {
    val q = if (l < HALF) l * (1 + s) else l + s - l * s
    val p = 2 * l - q

    fun channel(t0: Double): Double {
        var t = t0
        if (t < 0) t += 1
        if (t > 1) t -= 1
        return when {
            t < 1.0 / HUE_SECTORS -> p + (q - p) * HUE_SECTORS * t
            t < HALF -> q
            t < TWO_THIRDS -> p + (q - p) * (TWO_THIRDS - t) * HUE_SECTORS
            else -> p
        }
    }
    return Rgb(
        r = (channel(h + ONE_THIRD) * CHANNEL_MAX).roundToInt(),
        g = (channel(h) * CHANNEL_MAX).roundToInt(),
        b = (channel(h - ONE_THIRD) * CHANNEL_MAX).roundToInt(),
    )
}

private val SONGS_LIKE_PREFIX = Regex("^Songs like\\s+", RegexOption.IGNORE_CASE)
private const val JUST_NOW_MINUTES = 5
private const val WEEK_DAYS = 7
private const val SAME_SIZE_TOLERANCE = 0.1
private const val ROUND_TO = 5
private const val CHANNEL_MAX = 255.0
private const val HUE_SECTORS = 6.0
private const val HALF = 0.5
private const val ONE_THIRD = 1.0 / 3
private const val TWO_THIRDS = 2.0 / 3
private const val MAX_WASH_SATURATION = 0.6
private const val MAX_WASH_LIGHTNESS = 0.3
