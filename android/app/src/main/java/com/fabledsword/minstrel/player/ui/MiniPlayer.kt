package com.fabledsword.minstrel.player.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Music
import com.composables.icons.lucide.SkipBack
import com.composables.icons.lucide.SkipForward
import com.fabledsword.minstrel.models.TrackRef
import com.fabledsword.minstrel.shared.widgets.CoverFallbackIcon
import com.fabledsword.minstrel.shared.widgets.LikeButton
import com.fabledsword.minstrel.shared.widgets.ServerImage
import com.fabledsword.minstrel.shared.widgets.trackactions.TrackActionsViewModel
import com.fabledsword.minstrel.theme.FabledSwordFlatTokens

private const val MINI_BAR_HEIGHT_DP = 80
private const val MINI_BAR_TONAL_ELEVATION_DP = 4
private const val COVER_SIZE_DP = 48
private const val SCRUBBER_ROW_HEIGHT_DP = 4

// Upward flick speed (dp/s) that expands the bar into NowPlaying,
// expressed in dp and converted via density so the gesture feels the
// same across screens.
private const val SWIPE_UP_VELOCITY_DP = 200

@Composable
private fun MiniCover(
    coverUrl: String,
    contentDescription: String,
) {
    Box(
        modifier =
            nowPlayingCoverHero()
                .size(COVER_SIZE_DP.dp)
                .clip(RoundedCornerShape(FabledSwordFlatTokens.radiusSm))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        // Cross-fade the artwork when the track changes so the cover
        // dissolves into the next instead of hard-swapping.
        Crossfade(targetState = coverUrl, label = "mini-cover") { url ->
            ServerImage(
                url = url,
                contentDescription = contentDescription,
                modifier = Modifier.size(COVER_SIZE_DP.dp),
            ) { CoverFallbackIcon(Lucide.Music, size = 24.dp) }
        }
    }
}

/**
 * Collapsed player bar shown above the bottom nav. Returns nothing
 * when no track is loaded so it doesn't take screen space on a
 * fresh install. Tapping the body navigates to the full
 * NowPlayingScreen via [onExpandClick].
 *
 * Layout (Column):
 *   - Slim seek slider pinned at the top (4dp track)
 *   - Row: cover | title/artist column | like | prev | play/pause | next.
 *     Weighted so it fills the rest of the fixed-height bar and centres its
 *     own content; otherwise the row keeps its intrinsic 48dp and the
 *     leftover height collects at the bottom as dead surface.
 *
 * No kebab on the mini bar: the full kebab
 * surface lives on NowPlayingScreen, and dropping it from the mini
 * gives the title/artist column the horizontal room it needs to
 * actually display the artist name without truncation.
 */
@Composable
fun MiniPlayer(
    onExpandClick: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PlayerViewModel = hiltViewModel(),
    trackActionsViewModel: TrackActionsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val track = state.currentTrack ?: return
    val isLiked by trackActionsViewModel
        .isLikedFlow(track.id)
        .collectAsStateWithLifecycle(initialValue = false)

    // Swipe up anywhere on the bar to expand into the full player —
    // We only act on a clear upward flick
    // (negative velocity past the threshold) so a slow tap-with-jitter
    // doesn't accidentally open the screen. The horizontal seek slider
    // keeps its own gestures; a vertical draggable only claims
    // vertical-dominant drags.
    val flickThresholdPx = with(LocalDensity.current) { SWIPE_UP_VELOCITY_DP.dp.toPx() }
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .height(MINI_BAR_HEIGHT_DP.dp)
                .draggable(
                    orientation = Orientation.Vertical,
                    state = rememberDraggableState { },
                    onDragStopped = { velocity -> if (velocity < -flickThresholdPx) onExpandClick() },
                ),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = MINI_BAR_TONAL_ELEVATION_DP.dp,
    ) {
        Column {
            // Non-interactive fill bar — no scrubber thumb. Tapping
            // the bar still expands to NowPlaying where scrubbing
            // lives. The displayed fraction interpolates per-frame
            // between PlayerController position ticks so the fill
            // glides instead of stepping every 500ms.
            val smoothPositionMs by rememberSmoothPositionMs(
                positionMs = state.positionMs,
                durationMs = state.durationMs,
                isPlaying = state.isPlaying,
            )
            MiniProgressFill(
                positionMs = smoothPositionMs,
                durationMs = state.durationMs,
            )
            MiniRow(
                // Take whatever the progress fill leaves. Without this the
                // Column stacks 4dp + the row's intrinsic 48dp from the top
                // and the remaining 28dp of an 80dp bar sits empty
                // underneath — the content looked top-aligned rather than
                // centred, with a dead strip above the gesture bar.
                modifier = Modifier.weight(1f),
                track = track,
                isPlaying = state.isPlaying,
                isUpnpLoading = state.isUpnpLoading,
                isLiked = isLiked,
                hasPrevious = state.canSkipPrevious,
                hasNext = state.hasNext,
                onExpandClick = onExpandClick,
                onPlayPause = { if (state.isPlaying) viewModel.pause() else viewModel.play() },
                onPrev = viewModel::skipToPrevious,
                onNext = viewModel::skipToNext,
                onToggleLike = {
                    trackActionsViewModel.toggleLike(track.id, isLiked)
                },
            )
        }
    }
}

@Composable
private fun MiniProgressFill(
    positionMs: Long,
    durationMs: Long,
) {
    val fraction =
        if (durationMs > 0) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(SCRUBBER_ROW_HEIGHT_DP.dp)
                .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .background(MaterialTheme.colorScheme.primary),
        )
    }
}

// Cover + title. Tapping it expands to NowPlaying; the transport buttons
// beside it don't, because each IconButton handles its own clicks. So only
// this region carries the clickable modifier, not the whole row.
@Composable
private fun MiniTrackInfo(
    track: TrackRef,
    onExpandClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.clickable(onClick = onExpandClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniCover(coverUrl = track.coverUrl, contentDescription = track.title)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = track.artistName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun MiniRow(
    modifier: Modifier,
    track: TrackRef,
    isPlaying: Boolean,
    isUpnpLoading: Boolean,
    isLiked: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onExpandClick: () -> Unit,
    onPlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggleLike: () -> Unit,
) {
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiniTrackInfo(
            track = track,
            onExpandClick = onExpandClick,
            modifier = Modifier.weight(1f),
        )
        LikeButton(liked = isLiked, onToggle = onToggleLike)
        val tint = MaterialTheme.colorScheme.onSurface
        SkipButton(
            icon = Lucide.SkipBack,
            description = "Previous",
            enabled = hasPrevious,
            tint = tint,
            iconSize = MINI_TRANSPORT_ICON_DP.dp,
            onClick = onPrev,
        )
        PlayPauseButton(
            isPlaying = isPlaying,
            isUpnpLoading = isUpnpLoading,
            tint = tint,
            iconSize = MINI_TRANSPORT_ICON_DP.dp,
            spinnerStroke = 2.dp,
            onClick = onPlayPause,
        )
        SkipButton(
            icon = Lucide.SkipForward,
            description = "Next",
            enabled = hasNext,
            tint = tint,
            iconSize = MINI_TRANSPORT_ICON_DP.dp,
            onClick = onNext,
        )
    }
}

/** The mini player's transport icons, at Material's standard icon size. */
private const val MINI_TRANSPORT_ICON_DP = 24
