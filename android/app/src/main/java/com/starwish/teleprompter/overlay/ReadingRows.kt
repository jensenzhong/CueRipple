package com.starwish.teleprompter.overlay

import kotlin.math.abs
import kotlin.math.exp

/** Rows keep source offsets, so changes to font, wrapping or width never rewrite a script. */
internal class ReadingRows(val text: String, private val widths: FloatArray, room: Float, auto: Boolean) {
    data class Row(val start: Int, val end: Int)
    val rows = buildList {
        var i = 0
        while (i < text.length) {
            if (text[i].isWhitespace()) { i++; continue }
            val start = i
            var used = 0f
            var preferred = start
            while (i < text.length && text[i] != '\n' && text[i] != '\r') {
                val ch = text[i]
                if (i > start && used + widths[i] > room && !ch.isLowSurrogate()) {
                    if (preferred > start) i = preferred
                    else if (auto && i - start >= 6 && ch.isLetterOrDigit() && endsSoon(text, i)) {
                        // Avoid stranding the last character and its punctuation on a row.
                        i -= 2
                        if (text[i].isLowSurrogate()) i--
                    } else if (ch in CLOSERS && i - start > 1) {
                        i--
                        if (text[i].isLowSurrogate() && i > start) i--
                        if (i == start) i += 2
                    }
                    break
                }
                used += widths[i++]
                if (ch.isWhitespace() || (auto && ch in BREAKS && i - start >= 3)) preferred = i
                if (auto && ch in STOPS && used >= room * .50f && text.getOrNull(i)?.let { it in CLOSERS } != true) break
            }
            var end = i
            while (end > start && text[end - 1].isWhitespace()) end--
            add(Row(start, end))
        }
        if (isEmpty()) add(Row(0, 0))
    }

    fun index(offset: Int): Int {
        val result = rows.binarySearchBy(offset) { it.start }
        return if (result >= 0) result else (-result - 2).coerceAtLeast(0)
    }

    fun hit(row: Int, x: Float): Int? {
        val item = rows.getOrNull(row) ?: return null
        if (x < 0) return null
        var edge = 0f
        for (i in item.start until item.end) {
            edge += widths[i]
            if (edge > x) return i
        }
        return null
    }

    private companion object {
        fun endsSoon(text: String, i: Int): Boolean {
            val following = text.getOrNull(i + 1) ?: return true
            return following in CLOSERS || following == '\n' || following == '\r'
        }

        const val STOPS = "。！？!?…；;"
        const val BREAKS = "，,、：:" + STOPS
        const val CLOSERS = BREAKS + ".）】》」』”’)]"
    }
}

internal class ReadingProgress(private val text: String) {
    // The camera only needs next(), so avoid building a second index there.
    private val spoken by lazy(LazyThreadSafetyMode.NONE) {
        IntArray(text.length + 1).apply {
            for (i in text.indices) this[i + 1] = this[i] + if (text[i].isLetterOrDigit()) 1 else 0
        }
    }
    private val last = text.indexOfLast { it.isLetterOrDigit() } + 1

    fun next(offset: Int): Int {
        var i = offset.coerceIn(0, text.length)
        while (i < last && !text[i].isLetterOrDigit()) i++
        return i
    }

    fun fraction(offset: Int): Float {
        val i = offset.coerceIn(0, text.length)
        return if (last == 0) i.toFloat() / text.length.coerceAtLeast(1)
        else spoken[i].toFloat() / spoken.last()
    }
}

internal fun nextGuide(position: Int) = when (position) { 30, 40 -> position + 10; 50 -> 20; else -> 30 }

/** Same exponential approach as stageLoop in windows/frontend-src/05-stage.js. Units are physical pixels. */
internal fun followStep(current: Float, target: Float, seconds: Float): Float {
    val delta = target - current
    if (abs(delta) <= .15f) return target
    return current + delta * (1f - exp(-6.5f * seconds.coerceIn(.001f, .06f)))
}
