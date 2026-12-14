package com.fabledsword.minstrel.playlists.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ListMusic
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.TriangleAlert
import com.fabledsword.minstrel.theme.FabledSwordFlatTokens

/**
 * Placeholder tile for a system playlist that hasn't generated yet.
 * Sized to match [PlaylistCard] so the Home Playlists row stays
 * visually consistent.
 *
 * [variant] is one of building / failed / pending / seed-needed,
 * derived by the caller from the system-playlists build status:
 * - building    → a run is in flight
 * - failed      → the last run errored
 * - seed-needed → songs-like slot with no seed artist liked yet
 * - pending     → never built / waiting for the next scheduled run
 */
@Composable
fun PlaylistPlaceholderCard(
    label: String,
    variant: String,
    modifier: Modifier = Modifier,
    shape: PlaceholderShape = PlaceholderShape.SQUARE,
) {
    if (shape == PlaceholderShape.WIDE) {
        WidePlaceholder(label = label, variant = variant, modifier = modifier)
        return
    }
    val round = shape == PlaceholderShape.ROUND
    val tall = shape == PlaceholderShape.TALL
    Column(
        modifier =
            if (tall) {
                modifier
            } else {
                modifier.width(if (round) 136.dp else 176.dp).padding(horizontal = 8.dp)
            },
        horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        Box(
            modifier =
                Modifier
                    .then(
                        if (tall) {
                            Modifier.fillMaxWidth().aspectRatio(1f)
                        } else {
                            Modifier.size(if (round) 120.dp else 144.dp)
                        },
                    ).clip(if (round) CircleShape else RoundedCornerShape(FabledSwordFlatTokens.radiusSm))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = iconFor(variant),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp),
            )
            StatusPill(
                variant = variant,
                modifier =
                    Modifier
                        .align(if (round) Alignment.BottomCenter else Alignment.BottomStart)
                        .padding(6.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        PlaceholderText(label = label, variant = variant, centered = round)
    }
}

/** The wide placeholder, the same size as Home's wide playlist card. */
@Composable
private fun WidePlaceholder(
    label: String,
    variant: String,
    modifier: Modifier,
) {
    Row(
        modifier =
            modifier
                .width(296.dp)
                .height(125.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Box(modifier = Modifier.size(125.dp), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = iconFor(variant),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp),
            )
            StatusPill(variant = variant, modifier = Modifier.align(Alignment.BottomStart).padding(6.dp))
        }
        Column(modifier = Modifier.padding(12.dp)) {
            PlaceholderText(label = label, variant = variant, centered = false)
        }
    }
}

@Composable
private fun StatusPill(
    variant: String,
    modifier: Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(FabledSwordFlatTokens.radiusSm),
        color = MaterialTheme.colorScheme.surface.copy(alpha = STATUS_BG_ALPHA),
    ) {
        Text(
            text = statusLabelFor(variant),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun PlaceholderText(
    label: String,
    variant: String,
    centered: Boolean,
) {
    val align = if (centered) TextAlign.Center else TextAlign.Start
    Text(
        text = label,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
    )
    Text(
        text = subtitleFor(variant),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = align,
    )
}

private const val STATUS_BG_ALPHA = 0.85f

private fun iconFor(variant: String) =
    when (variant) {
        "failed" -> Lucide.TriangleAlert
        "building" -> Lucide.RefreshCw
        else -> Lucide.ListMusic
    }

private fun statusLabelFor(variant: String): String =
    when (variant) {
        "building" -> "Building"
        "failed" -> "Failed"
        "seed-needed" -> "Needs a seed"
        else -> "Pending"
    }

private fun subtitleFor(variant: String): String =
    when (variant) {
        "building" -> "Generating now…"
        "failed" -> "Last build failed"
        "seed-needed" -> "Like an artist to seed this"
        else -> "Coming soon"
    }
