@file:Suppress("MatchingDeclarationName") // The file is named for its row; ReorderHandles is the row's parameter type.

package com.fabledsword.minstrel.shared.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import com.fabledsword.minstrel.theme.LocalActionColors

/**
 * What a reorderable row's content applies: [drag] goes on the grab surface
 * (the album art), [actions] on the row's clickable container, where a
 * screen reader finds it.
 */
class ReorderHandles(
    val drag: Modifier,
    val actions: Modifier,
)

/**
 * A list row that can be dragged to a new place and swiped away: the queue's
 * rows and the rows of a listener's own playlist.
 *
 * - **Long-press the grab surface, then drag** to move the row. On release
 *   the offset becomes a row delta ([reorderDragTarget]) and [onMove] gets
 *   (from, to). A long press, not a plain drag, so a pan that starts on the
 *   artwork still scrolls the list, and a tap still falls through to the
 *   row's click.
 * - **Swipe left** to remove. Only end-to-start is live, so a mis-aimed swipe
 *   the other way removes nothing.
 * - **Under TalkBack**, where both gestures are unavailable, the row offers
 *   "Move up", "Move down" and [removeLabel] as custom actions.
 *
 * The caller must key its list items by the entry, not by position: the
 * swipe state is remembered per key, and a removed row's key taken by its
 * neighbour would show the neighbour as swiped away.
 */
@Suppress("LongParameterList") // Compose row wiring — position, labels and callbacks, not logic.
@Composable
fun ReorderableRemovableRow(
    index: Int,
    count: Int,
    removeLabel: String,
    onRemove: () -> Unit,
    onMove: (Int, Int) -> Unit,
    content: @Composable (ReorderHandles) -> Unit,
) {
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableIntStateOf(0) }
    val dismissState =
        rememberSwipeToDismissBoxState(
            confirmValueChange = { value ->
                if (value == SwipeToDismissBoxValue.EndToStart) {
                    onRemove()
                    true
                } else {
                    false
                }
            },
        )
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        backgroundContent = { RemoveSwipeBackground() },
        // The lift lives out here so a row being dragged vertically carries
        // its swipe container with it rather than sliding out of one.
        modifier =
            Modifier
                .onSizeChanged { rowHeightPx = it.height }
                .zIndex(if (dragOffsetY != 0f) 1f else 0f)
                .graphicsLayer { translationY = dragOffsetY },
    ) {
        content(
            ReorderHandles(
                drag = Modifier.reorderDrag(index, count, rowHeightPx, { dragOffsetY = it }, onMove),
                actions = Modifier.reorderActions(index, count, removeLabel, onMove, onRemove),
            ),
        )
    }
}

/**
 * What the row slides off to reveal: the destructive colour with a trash glyph,
 * pinned to the trailing edge because that is the edge the swipe uncovers.
 *
 * Oxblood (LocalActionColors.destructive), NOT colorScheme.error. The design
 * system keeps those apart deliberately — an error is a failure that already
 * happened, a destructive action is one about to happen — and using the error
 * colour here would dress an intentional gesture as a fault report.
 */
@Composable
private fun RemoveSwipeBackground() {
    val actions = LocalActionColors.current
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(actions.destructive)
                .padding(horizontal = 24.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Lucide.Trash2, contentDescription = null, tint = actions.onAction)
            Text(
                text = "Remove",
                style = MaterialTheme.typography.labelLarge,
                color = actions.onAction,
            )
        }
    }
}

/**
 * Screen-reader moving and removal. Both gestures are touch-only, so without
 * these a TalkBack user could neither reorder nor remove. They are the
 * Android counterpart to the web row's ArrowUp/ArrowDown keys and X button.
 */
private fun Modifier.reorderActions(
    index: Int,
    count: Int,
    removeLabel: String,
    onMove: (Int, Int) -> Unit,
    onRemove: () -> Unit,
): Modifier =
    semantics {
        customActions =
            listOf(
                CustomAccessibilityAction("Move up") {
                    if (index > 0) {
                        onMove(index, index - 1)
                        true
                    } else {
                        false
                    }
                },
                CustomAccessibilityAction("Move down") {
                    if (index < count - 1) {
                        onMove(index, index + 1)
                        true
                    } else {
                        false
                    }
                },
                CustomAccessibilityAction(removeLabel) {
                    onRemove()
                    true
                },
            )
    }

/**
 * The long-press drag. The row follows the finger during the drag, as on
 * the web, and on release the accumulated offset becomes the move.
 */
private fun Modifier.reorderDrag(
    index: Int,
    count: Int,
    rowHeightPx: Int,
    onOffsetChange: (Float) -> Unit,
    onMove: (Int, Int) -> Unit,
): Modifier =
    composed {
        var offset by remember { mutableFloatStateOf(0f) }
        pointerInput(index, count, rowHeightPx) {
            detectDragGesturesAfterLongPress(
                onDrag = { change, dragAmount ->
                    change.consume()
                    offset += dragAmount.y
                    onOffsetChange(offset)
                },
                onDragEnd = {
                    val target = reorderDragTarget(index, offset, rowHeightPx, count)
                    if (target != index) onMove(index, target)
                    offset = 0f
                    onOffsetChange(0f)
                },
                onDragCancel = {
                    offset = 0f
                    onOffsetChange(0f)
                },
            )
        }
    }
