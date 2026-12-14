package com.fabledsword.minstrel.shared.widgets

import kotlin.math.roundToInt

/**
 * Drag offset to row delta, rounded to the nearest row boundary. The Android
 * half of web's `offsetToDelta` (web/src/lib/components/queue-row-math.ts):
 * the two clients are meant to agree, and ReorderDragMathTest mirrors web's
 * cases so both are held to it.
 *
 * Ties round toward positive infinity, as JS `Math.round` does: half a row
 * down moves one row, half a row up stays put. A row not yet measured
 * (height 0) moves nothing.
 */
internal fun reorderDragDelta(
    offsetPx: Float,
    rowHeightPx: Int,
): Int = if (rowHeightPx > 0) (offsetPx / rowHeightPx).roundToInt() else 0

/**
 * The index a row dragged from [index] lands on, in a list of [count] rows
 * (the queue, or a playlist). A drag past either end stops at the first or
 * last row.
 */
internal fun reorderDragTarget(
    index: Int,
    offsetPx: Float,
    rowHeightPx: Int,
    count: Int,
): Int {
    // coerceIn throws on an empty range; a row can't be dragged in an empty
    // list, but the composable's keys can briefly outlive the list.
    if (count <= 0) return index
    return (index + reorderDragDelta(offsetPx, rowHeightPx)).coerceIn(0, count - 1)
}
