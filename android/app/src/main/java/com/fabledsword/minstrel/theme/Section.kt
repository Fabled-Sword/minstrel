@file:Suppress("TooManyFunctions") // the settings vocabulary: a plate and its row kinds

package com.fabledsword.minstrel.theme

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide

/**
 * The plate every group of settings sits on. Every section gets the same
 * plate, so the screen reads as one thing; a section that matters earns its
 * weight with what is inside it, never with a louder box.
 *
 * The rhythm between lines lives here, not at the call sites.
 */
@Composable
fun Section(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (RowScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(FabledSwordFlatTokens.radiusLg),
        // `iron`, the raised surface, on the `obsidian` ground.
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(SectionInset),
            verticalArrangement = Arrangement.spacedBy(SectionRow),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (trailing != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
                }
            }
            Spacer(Modifier.height(TITLE_GAP - SectionRow))
            content()
        }
    }
}

/** The quiet line: a caption, a count, a consequence. */
@Composable
fun Muted(
    said: String,
    modifier: Modifier = Modifier,
    tone: Color = Color.Unspecified,
) {
    Text(
        said,
        style = MaterialTheme.typography.bodySmall,
        color = if (tone == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else tone,
        modifier = modifier,
    )
}

/**
 * One line of a settings section: what it is, one short line about it, and
 * its control at the end. A settings screen is a menu, so the summary is one
 * short line, never an explanation.
 *
 * With [onClick] the whole row is the tap target. [tone] colours the title of
 * a row reporting something wrong, so the control beside it still reads as a
 * control.
 */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    icon: ImageVector? = null,
    tone: Color = Color.Unspecified,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    val tappable =
        if (onClick != null) {
            Modifier
                .clip(RoundedCornerShape(FabledSwordFlatTokens.radiusMd))
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        } else {
            Modifier
        }
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = ROW_HEIGHT)
                .then(tappable)
                .alpha(if (enabled) 1f else DISABLED_ALPHA),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (tone == Color.Unspecified) MaterialTheme.colorScheme.onSurfaceVariant else tone,
                modifier = Modifier.padding(end = ICON_GAP).size(ICON),
            )
        }
        Column(Modifier.weight(1f).padding(vertical = ROW_PAD)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (tone == Color.Unspecified) MaterialTheme.colorScheme.onSurface else tone,
            )
            if (summary != null) Muted(summary)
        }
        if (trailing != null) {
            Row(
                modifier = Modifier.padding(start = ICON_GAP),
                verticalAlignment = Alignment.CenterVertically,
                content = trailing,
            )
        }
    }
}

/** A row whose control is a switch; the whole row toggles it. */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    SettingRow(
        title = title,
        summary = summary,
        enabled = enabled,
        modifier =
            modifier
                .clip(RoundedCornerShape(FabledSwordFlatTokens.radiusMd))
                .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
    ) {
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/**
 * A one-of-N setting: the row shows the current choice, and a tap opens the
 * choices under it.
 */
@Composable
fun <T> ChoiceRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    selectedLabel: String = options.firstOrNull { it.first == selected }?.second.orEmpty(),
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        SettingRow(title = title, summary = summary, onClick = { open = true }) {
            RowValue(selectedLabel)
            Icon(
                Lucide.ChevronDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp).size(SMALL_ICON),
            )
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (value, name) ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        open = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}

/** A row's value, set to the right: a count, a version, a size. */
@Composable
fun RowValue(said: String) {
    Text(
        said,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Work in progress, at the size a row's trailing slot expects. */
@Composable
fun RowSpinner() {
    CircularProgressIndicator(modifier = Modifier.size(SPINNER), strokeWidth = 2.dp)
}

/** "This opens something", for a row whose tap leads somewhere. */
@Composable
fun RowChevron() {
    Icon(Lucide.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The screen margin either side of a plate. */
val SectionEdge = 16.dp

/** Between one plate and the next. */
val SectionGap = 14.dp

/** Inside a plate. */
val SectionInset = 18.dp

/** Between one line of a plate and the next. */
val SectionRow = 6.dp

private val TITLE_GAP = 12.dp

/** Material's one-line list item height: the smallest a thumb reliably hits. */
private val ROW_HEIGHT = 48.dp
private val ROW_PAD = 6.dp
private val ICON = 22.dp
private val SMALL_ICON = 16.dp
private val ICON_GAP = 14.dp
private const val DISABLED_ALPHA = 0.5f
private val SPINNER = 16.dp
