package com.fabledsword.minstrel.playlists.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.composables.icons.lucide.ListMusic
import com.composables.icons.lucide.Lucide
import com.fabledsword.minstrel.models.PlaylistRef
import com.fabledsword.minstrel.models.albumCoverPath
import com.fabledsword.minstrel.nav.LocalDetailSeedCache
import com.fabledsword.minstrel.player.ui.rememberDominantColor
import com.fabledsword.minstrel.playlists.Rgb
import com.fabledsword.minstrel.playlists.songsLikeArtist
import com.fabledsword.minstrel.playlists.washTone
import com.fabledsword.minstrel.shared.plural
import com.fabledsword.minstrel.shared.widgets.CoverFallbackIcon
import com.fabledsword.minstrel.shared.widgets.CoverTile
import com.fabledsword.minstrel.shared.widgets.PlayCircleButton
import com.fabledsword.minstrel.shared.widgets.ServerImage
import com.fabledsword.minstrel.theme.FabledSwordDarkTokens
import kotlin.math.roundToInt

// Home's three playlist tile shapes, one per kind of shelf, so the shelves
// can be told apart at a glance (the web Home's PlaylistCard has the same
// three):
//   - WidePlaylistCard: a main mix or playlist. Its lead cover on the left,
//     the name and what it is built from on a wash of the cover's colour.
//   - SongsLikeCard: a circle, the shape artists have everywhere else.
//   - GenreBandCard: a colour field with a fan of three covers.
// `covers` are the album ids the shelf assigned this tile
// (assignShelfCovers), so neighbouring tiles show different pictures. The
// size and refresh time the tiles share are said once in the shelf heading
// (shelfMeta), so no tile repeats them.

/**
 * A main mix or user playlist on Home. [greyed] dims it (not playable
 * offline) while keeping it tappable, as [PlaylistCard] does.
 */
@Composable
fun WidePlaylistCard(
    playlist: PlaylistRef,
    covers: List<String>,
    onClick: () -> Unit,
    onPlay: suspend () -> Unit,
    playEnabled: Boolean,
    greyed: Boolean,
) {
    val lead = leadCoverUrl(playlist, covers)
    Box(
        modifier =
            Modifier
                .width(WIDE_WIDTH)
                .height(WIDE_HEIGHT)
                .alpha(if (greyed) GREYED_ALPHA else 1f)
                .clip(RoundedCornerShape(CARD_RADIUS))
                .background(washBrush(rememberWash(lead)))
                .stashingClick(playlist, onClick),
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            LeadArt(url = lead, modifier = Modifier.size(WIDE_HEIGHT))
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp, top = 12.dp, end = 52.dp, bottom = 12.dp),
            ) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = OnWash,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = sublineFor(playlist),
                    style = MaterialTheme.typography.bodySmall,
                    color = OnWash.copy(alpha = ON_WASH_2),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        PlayCircleButton(
            onPlay = onPlay,
            enabled = playEnabled && !greyed,
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp),
        )
    }
}

/** A "Songs like {artist}" mix: a circle labelled with the seed artist. */
@Composable
fun SongsLikeCard(
    playlist: PlaylistRef,
    covers: List<String>,
    onClick: () -> Unit,
    onPlay: suspend () -> Unit,
    playEnabled: Boolean,
    greyed: Boolean,
) {
    Column(
        modifier =
            Modifier
                .width(ROUND_WIDTH)
                .alpha(if (greyed) GREYED_ALPHA else 1f)
                .stashingClick(playlist, onClick)
                .padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CoverTile(
            url = leadCoverUrl(playlist, covers),
            contentDescription = playlist.name,
            size = ROUND_SIZE,
            shape = CircleShape,
            background = MaterialTheme.colorScheme.surfaceVariant,
            fallback = { CoverFallbackIcon(Lucide.ListMusic, size = NO_ART_ICON_SIZE) },
            overlay = {
                PlayCircleButton(
                    onPlay = onPlay,
                    enabled = playEnabled && !greyed,
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp),
                )
            },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "SONGS LIKE",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = MICRO_LABEL_TRACKING),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = songsLikeArtist(playlist),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * A genre mix: a field of its lead cover's colour, the genre in large type,
 * and a fan of up to three covers across most of its width. The leftmost
 * cover sits on top and each one to its right tucks under it.
 */
@Composable
fun GenreBandCard(
    playlist: PlaylistRef,
    covers: List<String>,
    onClick: () -> Unit,
    onPlay: suspend () -> Unit,
    playEnabled: Boolean,
    greyed: Boolean,
) {
    val fan = covers.map(::albumCoverPath).ifEmpty { listOfNotNull(playlist.coverUrl.ifEmpty { null }) }
    Box(
        modifier =
            Modifier
                .width(BAND_WIDTH)
                .height(BAND_HEIGHT)
                .alpha(if (greyed) GREYED_ALPHA else 1f)
                .clip(RoundedCornerShape(CARD_RADIUS))
                .background(washBrush(rememberWash(fan.firstOrNull())))
                .stashingClick(playlist, onClick),
    ) {
        CoverFan(urls = fan, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp))
        Text(
            text = playlist.name.replace(MIX_SUFFIX, ""),
            style =
                MaterialTheme.typography.headlineSmall.copy(
                    shadow = Shadow(color = Color.Black.copy(alpha = NAME_SHADOW_ALPHA), blurRadius = 4f),
                ),
            color = OnWash,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 8.dp, bottom = 10.dp)
                    .widthIn(max = BAND_WIDTH * NAME_MAX_FRACTION)
                    .zIndex(FAN_LAYERS)
                    .clip(RoundedCornerShape(6.dp))
                    .background(NameBacking)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
        )
        PlayCircleButton(
            onPlay = onPlay,
            enabled = playEnabled && !greyed,
            modifier =
                Modifier
                    .align(Alignment.BottomEnd)
                    .zIndex(FAN_LAYERS + 1)
                    .padding(8.dp),
        )
    }
}

/**
 * Up to three covers spanning [FAN_SPAN] of the band's width, as tall as the
 * band allows and overlapping to fit, tilted -8° / 0° / +8°.
 */
@Composable
private fun CoverFan(
    urls: List<String>,
    modifier: Modifier = Modifier,
) {
    val n = urls.size.coerceAtMost(FAN_MAX)
    if (n == 0) return
    val span = BAND_WIDTH * FAN_SPAN
    val step: Dp = if (n > 1) (span - FAN_COVER) / (n - 1) else 0.dp
    Box(modifier = modifier.width(if (n > 1) span else FAN_COVER).height(BAND_HEIGHT)) {
        urls.take(n).forEachIndexed { i, url ->
            val tilt = if (n > 1) FAN_TILT_DEG * (2f * i / (n - 1) - 1f) else 0f
            ServerImage(
                url = url,
                contentDescription = null,
                modifier =
                    Modifier
                        .align(Alignment.CenterStart)
                        .offset(x = step * i, y = if (tilt == 0f) (-4).dp else 4.dp)
                        .zIndex((n - i).toFloat())
                        .rotate(tilt)
                        .shadow(elevation = 6.dp, shape = RoundedCornerShape(6.dp))
                        .size(FAN_COVER)
                        .clip(RoundedCornerShape(6.dp)),
            )
        }
    }
}

@Composable
internal fun LeadArt(
    url: String?,
    modifier: Modifier,
) {
    Box(
        modifier =
            modifier
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        ServerImage(
            url = url,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            fallback = { CoverFallbackIcon(Lucide.ListMusic, size = NO_ART_ICON_SIZE) },
        )
    }
}

@Composable
internal fun Modifier.stashingClick(
    playlist: PlaylistRef,
    onClick: () -> Unit,
): Modifier {
    val seedCache = LocalDetailSeedCache.current
    return clickable {
        seedCache.stashPlaylist(playlist)
        onClick()
    }
}

/**
 * The wash colour for a tile whose lead cover is [url]: the cover's main
 * colour, toned by [washTone] so light text reads on it. A neutral slate
 * until the colour is known, or when there is no cover.
 */
@Composable
internal fun rememberWash(url: String?): Color {
    val dominant = rememberDominantColor(url)
    if (dominant == Color.Transparent) return NeutralWash
    val toned =
        washTone(
            Rgb(
                r = (dominant.red * CHANNEL_MAX).roundToInt(),
                g = (dominant.green * CHANNEL_MAX).roundToInt(),
                b = (dominant.blue * CHANNEL_MAX).roundToInt(),
            ),
        )
    return Color(red = toned.r, green = toned.g, blue = toned.b)
}

/**
 * The tile background: the wash darkened toward near-black, 62% wash at the
 * art end fading to 30% (left to right, or top to bottom when [vertical]).
 * With [washTone]'s caps this keeps [OnWash] text at 4.5:1 or better on any
 * cover (ShelfTest checks the numbers).
 */
internal fun washBrush(
    wash: Color,
    vertical: Boolean = false,
): Brush {
    val stops = listOf(lerp(WashBase, wash, WASH_NEAR), lerp(WashBase, wash, WASH_FAR))
    return if (vertical) Brush.verticalGradient(stops) else Brush.horizontalGradient(stops)
}

internal fun leadCoverUrl(
    playlist: PlaylistRef,
    covers: List<String>,
): String? = covers.firstOrNull()?.let(::albumCoverPath) ?: playlist.coverUrl.ifEmpty { null }

/** A system mix says what it is built from; anything else says its size and owner. */
internal fun sublineFor(p: PlaylistRef): String =
    if (p.isSystem && p.description.isNotEmpty()) {
        p.description
    } else {
        plural(p.trackCount, "track", "tracks") +
            if (p.ownerUsername.isNotEmpty()) " · by ${p.ownerUsername}" else ""
    }

// The wash is dark in both themes, so its text is the dark theme's light
// parchment in both themes too; the theme-switching tokens would turn it
// dark in light mode and lose the contrast.
internal val OnWash = FabledSwordDarkTokens.parchment
private val WashBase = Color(red = 14, green = 16, blue = 19)
private val NeutralWash = Color(red = 44, green = 49, blue = 58)

// 70% near-black behind a genre name keeps it above 4.5:1 even where the
// fan's covers run under it and one of them is white.
private val NameBacking = Color(red = 14, green = 16, blue = 19, alpha = 179)
private val MIX_SUFFIX = Regex("\\s+mix$", RegexOption.IGNORE_CASE)

// Wide card 64:27 and band 16:7, the web Home's proportions.
private val WIDE_WIDTH = 296.dp
private val WIDE_HEIGHT = 125.dp
private val BAND_WIDTH = 280.dp
private val BAND_HEIGHT = 122.dp
private val ROUND_WIDTH = 136.dp
private val ROUND_SIZE = 120.dp
internal val CARD_RADIUS = 12.dp
private val FAN_COVER = 95.dp
private val NO_ART_ICON_SIZE = 40.dp
private val MICRO_LABEL_TRACKING = 0.9.sp

private const val FAN_SPAN = 0.8f
private const val FAN_MAX = 3
private const val FAN_LAYERS = 4f
private const val FAN_TILT_DEG = 8f
private const val NAME_MAX_FRACTION = 0.85f
private const val NAME_SHADOW_ALPHA = 0.6f
private const val WASH_NEAR = 0.62f
private const val WASH_FAR = 0.30f
internal const val ON_WASH_2 = 0.9f
internal const val GREYED_ALPHA = 0.45f
private const val CHANNEL_MAX = 255f
