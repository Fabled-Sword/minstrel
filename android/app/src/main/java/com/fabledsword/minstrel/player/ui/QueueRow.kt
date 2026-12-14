package com.fabledsword.minstrel.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Music
import com.composables.icons.lucide.Volume2
import com.fabledsword.minstrel.models.TrackRef
import com.fabledsword.minstrel.shared.formatDuration
import com.fabledsword.minstrel.shared.widgets.LikeButton
import com.fabledsword.minstrel.shared.widgets.ReorderableRemovableRow
import com.fabledsword.minstrel.shared.widgets.ServerImage

/*
 * A single queue row. Its drag, swipe and screen-reader actions come from
 * ReorderableRemovableRow, shared with playlist rows. `internal` rather than
 * `private` only because QueueList (in QueueScreen.kt) is the caller.
 */

@Suppress("LongParameterList") // Compose row wiring — layout + queue callbacks, not logic.
@Composable
internal fun QueueRow(
    track: TrackRef,
    index: Int,
    queueSize: Int,
    isCurrent: Boolean,
    liked: Boolean,
    onClick: () -> Unit,
    onToggleLike: () -> Unit,
    onRemove: () -> Unit,
    onMove: (Int, Int) -> Unit,
) {
    val highlight =
        if (isCurrent) {
            MaterialTheme.colorScheme.primary.copy(alpha = HIGHLIGHT_ALPHA)
        } else {
            Color.Transparent
        }
    ReorderableRemovableRow(
        index = index,
        count = queueSize,
        removeLabel = "Remove from queue",
        onRemove = onRemove,
        onMove = onMove,
    ) { handles ->
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    // Opaque: this sits ON TOP of the red remove background, so a
                    // transparent row would show the fill through it at rest.
                    .background(MaterialTheme.colorScheme.surface)
                    .background(highlight)
                    .clickable(onClick = onClick)
                    .then(handles.actions)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // The album art IS the grab surface: a separate grip icon would
            // cost ~36dp of every row's width — icon plus its 12dp gap — on the
            // narrowest surface in the app, competing with the title for space.
            QueueRowThumbnail(track = track, dragModifier = handles.drag)
            if (isCurrent) {
                Icon(
                    Lucide.Volume2,
                    contentDescription = "Now playing",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            QueueRowText(track = track, isCurrent = isCurrent, modifier = Modifier.weight(1f))
            if (track.durationSec > 0) {
                Text(
                    text = formatDuration(track.durationSec),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LikeButton(liked = liked, onToggle = onToggleLike)
        }
    }
}

@Composable
private fun QueueRowThumbnail(
    track: TrackRef,
    dragModifier: Modifier = Modifier,
) {
    Box(
        modifier =
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .then(dragModifier),
        contentAlignment = Alignment.Center,
    ) {
        ServerImage(
            url = track.coverUrl,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                Lucide.Music,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun QueueRowText(
    track: TrackRef,
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = track.title,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = if (isCurrent) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val subtitle = queueSubtitle(track)
        if (subtitle.isNotEmpty()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** "Artist · Album" — collapses gracefully when either is missing. */
private fun queueSubtitle(track: TrackRef): String =
    listOf(track.artistName, track.albumTitle)
        .filter { it.isNotEmpty() }
        .joinToString(" · ")

private const val HIGHLIGHT_ALPHA = 0.12f
