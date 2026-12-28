package com.starwish.teleprompter.camera

internal fun captureHeight(preference: Int, heights: List<Int>): Int =
    if (preference in heights) preference else listOf(1080, 720, 480, 2160).firstOrNull { it in heights } ?: 1080

internal fun focusX(x: Float, width: Int, flip: Boolean) =
    (if (flip) width - x else x).coerceIn(0f, width.toFloat())

/** Advance the segment number only once the previous file is actually published. */
internal data class Segment(val number: Int = 1, val offset: Int = 0) {
    fun afterSave(continueLater: Boolean, lastOffset: Int) =
        if (continueLater) Segment(number + 1, lastOffset) else Segment()
}
