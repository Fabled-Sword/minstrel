package com.fabledsword.minstrel.playlists.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fabledsword.minstrel.models.PlaylistRef
import com.fabledsword.minstrel.shared.widgets.PlayCircleButton

/**
 * The phone-portrait form of [WidePlaylistCard], for screens where a wide
 * card would leave only one playlist in view: the lead cover on top, and
 * under it a panel washed in the cover's colour holding the name, what the
 * mix is built from, and the play button, which sits on the panel and never
 * over the art. [width] is chosen by the shelf so two cards show whole.
 */
@Composable
fun TallPlaylistCard(
    playlist: PlaylistRef,
    covers: List<String>,
    width: Dp,
    onClick: () -> Unit,
    onPlay: suspend () -> Unit,
    playEnabled: Boolean,
    greyed: Boolean,
) {
    val lead = leadCoverUrl(playlist, covers)
    Column(
        modifier =
            Modifier
                .width(width)
                .alpha(if (greyed) GREYED_ALPHA else 1f)
                .clip(RoundedCornerShape(CARD_RADIUS))
                .background(washBrush(rememberWash(lead), vertical = true))
                .stashingClick(playlist, onClick),
    ) {
        LeadArt(url = lead, modifier = Modifier.fillMaxWidth().aspectRatio(1f))
        Box(modifier = Modifier.fillMaxWidth().height(TALL_PANEL_HEIGHT)) {
            Column(modifier = Modifier.padding(start = 10.dp, top = 8.dp, end = 10.dp, bottom = 8.dp)) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = OnWash,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = sublineFor(playlist),
                    style = MaterialTheme.typography.bodySmall,
                    color = OnWash.copy(alpha = ON_WASH_2),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    // Leaves the play button's corner clear.
                    modifier = Modifier.padding(end = 40.dp),
                )
            }
            PlayCircleButton(
                onPlay = onPlay,
                enabled = playEnabled && !greyed,
                size = 36.dp,
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp),
            )
        }
    }
}

// Name, two lines of description, and room for the play button under them.
private val TALL_PANEL_HEIGHT = 96.dp
