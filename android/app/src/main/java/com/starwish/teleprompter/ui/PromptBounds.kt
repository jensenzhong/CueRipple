package com.starwish.teleprompter.ui

import kotlin.math.roundToInt

/** All coordinates are local to the usable area, in pixels. Preserve the opposite corner on resize. */
internal data class PromptBounds(val x: Int, val y: Int, val width: Int, val height: Int) {
    fun fit(roomW: Int, roomH: Int, minW: Int, minH: Int): PromptBounds {
        val w = width.coerceIn(minOf(roomW, minW), roomW)
        val h = height.coerceIn(minOf(roomH, minH), roomH)
        return PromptBounds(x.coerceIn(0, roomW - w), y.coerceIn(0, roomH - h), w, h)
    }

    fun resize(dx: Float, dy: Float, roomW: Int, roomH: Int, minW: Int, minH: Int): PromptBounds {
        val right = roomW - x
        val bottom = roomH - y
        return copy(
            width = (width + dx).roundToInt().coerceIn(minOf(right, minW), right),
            height = (height + dy).roundToInt().coerceIn(minOf(bottom, minH), bottom)
        )
    }
}
