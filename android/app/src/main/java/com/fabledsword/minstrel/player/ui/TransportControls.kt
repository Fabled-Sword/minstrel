package com.fabledsword.minstrel.player.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Pause
import com.composables.icons.lucide.Play

/** Material's alpha for disabled content. */
private const val DISABLED_ALPHA = 0.38f

/**
 * A Previous or Next button, shared by the mini player and Now Playing.
 * It greys out when [enabled] is false: at the ends of the queue (repeat
 * off or repeat one) there is nowhere to go, and a button that does
 * nothing should look it.
 */
@Suppress("LongParameterList") // Compose button wiring — look + state + click, not logic.
@Composable
internal fun SkipButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    tint: Color,
    iconSize: Dp,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) tint else tint.copy(alpha = DISABLED_ALPHA),
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * The play/pause button, shared by the mini player and Now Playing. While
 * a speaker (Sonos or another UPnP renderer) is still taking the queue, a
 * spinner stands in for the icon and the button is disabled, since a tap
 * then would reach a player that isn't ready.
 */
@Suppress("LongParameterList") // Compose button wiring — look + state + click, not logic.
@Composable
internal fun PlayPauseButton(
    isPlaying: Boolean,
    isUpnpLoading: Boolean,
    tint: Color,
    iconSize: Dp,
    spinnerStroke: Dp,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = !isUpnpLoading) {
        if (isUpnpLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(iconSize),
                strokeWidth = spinnerStroke,
            )
        } else {
            Icon(
                imageVector = if (isPlaying) Lucide.Pause else Lucide.Play,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = tint,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}
