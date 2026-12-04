package com.fabledsword.minstrel.shared.widgets

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

/**
 * The drag-to-reorder math shared by the queue and playlists. The delta cases mirror web's
 * queue-row-math.test.ts one for one, so a change to either client's
 * rounding shows up as a disagreement here rather than as a drop that lands
 * one row off on one platform only.
 */
class ReorderDragMathTest {

    @ParameterizedTest(name = "{0}px on {1}px rows -> {2}")
    @CsvSource(
        "0, 64, 0",
        "64, 64, 1",
        "31, 64, 0",
        "32, 64, 1",
        "56, 56, 1",
        "28, 56, 1",
        "192, 64, 3",
        "-64, 64, -1",
        "-32, 64, 0", // ties toward positive infinity, as in JS
        "-128, 64, -2",
        "100, 0, 0", // a row not yet measured moves nothing
        "100, -1, 0",
    )
    fun `a drag moves by the whole rows it crosses, half a row counting as one`(
        offset: Float,
        rowHeight: Int,
        want: Int,
    ) {
        assertEquals(want, reorderDragDelta(offset, rowHeight))
    }

    @Test
    fun `a drag past either end stops at the first or last row`() {
        assertEquals(0, reorderDragTarget(index = 1, offsetPx = -640f, rowHeightPx = 64, count = 5))
        assertEquals(4, reorderDragTarget(index = 3, offsetPx = 640f, rowHeightPx = 64, count = 5))
    }

    @Test
    fun `a sub-half-row drag lands where it started`() {
        assertEquals(2, reorderDragTarget(index = 2, offsetPx = 20f, rowHeightPx = 64, count = 5))
    }

    @Test
    fun `before the row is measured a drag lands where it started`() {
        assertEquals(2, reorderDragTarget(index = 2, offsetPx = 300f, rowHeightPx = 0, count = 5))
    }

    @Test
    fun `an empty queue does not throw`() {
        assertEquals(0, reorderDragTarget(index = 0, offsetPx = 64f, rowHeightPx = 64, count = 0))
    }
}
