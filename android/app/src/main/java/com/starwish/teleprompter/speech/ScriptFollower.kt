package com.starwish.teleprompter.speech

import java.text.Normalizer

fun loadPinyin(source: String): Map<Char, String> =
    Regex("\"(.)\":\"([a-z]+)\"").findAll(source).associate { it.groupValues[1][0] to it.groupValues[2] }

/** Kotlin port of windows/frontend-src/03-align.js, using the standard sensitivity settings. */
class ScriptFollower(script: String, private val pinyin: Map<Char, String>, startOffset: Int = 0) {
    private val offsets = IntArray(script.length)
    private val units = buildString(script.length) {
        script.forEachIndexed { index, raw ->
            normalize(raw)?.let { offsets[length] = index + 1; append(it) }
        }
    }
    private var cursor = unitAt(startOffset)
    private fun unitAt(offset: Int) = offsets.binarySearch(offset, toIndex = units.length)
        .let { if (it >= 0) it + 1 else -it - 1 }
    // The local alignment window is at most 32 units back and 120 ahead.
    private val dp = FloatArray(53 * 153)
    private val counts = IntArray(dp.size)
    private var last = ""
    private var committed = ""
    val offset: Int get() = if (cursor == 0) 0 else offsets[cursor - 1]

    fun seek(offset: Int) {
        cursor = unitAt(offset)
        last = ""
        committed = ""
    }

    fun update(partial: String, endpoint: Boolean = false): Int {
        val combined = (committed + partial).takeLast(96)
        if (endpoint) committed = combined
        if (combined == last) return offset
        last = combined
        val query = combined.mapNotNull(::normalize).takeLast(52)
        if (query.size < 2 || units.isEmpty()) return offset
        val start = (cursor - 32).coerceAtLeast(0)
        val end = (cursor + 120).coerceAtMost(units.length)
        val width = end - start + 1
        val cells = (query.size + 1) * width
        dp.fill(0f, 0, cells)
        counts.fill(0, 0, cells)
        for (i in 1..query.size) {
            val q = query[i - 1]
            for (j in 1 until width) {
                val s = units[start + j - 1]
                val score = when {
                    q == s -> 3f
                    pinyin[q] != null && pinyin[q] == pinyin[s] -> 2.15f
                    else -> -2.4f
                }
                val k = i * width + j
                val diagonal = k - width - 1
                val value = dp[diagonal] + score
                if (value > 0) {
                    dp[k] = value
                    counts[k] = counts[diagonal] + if (score > 0) 1 else 0
                }
                if (dp[k - width] - 1f > dp[k]) {
                    dp[k] = dp[k - width] - 1f
                    counts[k] = counts[k - width]
                }
                if (dp[k - 1] - 0.8f > dp[k]) {
                    dp[k] = dp[k - 1] - 0.8f
                    counts[k] = counts[k - 1]
                }
            }
        }
        var best = 0f
        var next = cursor
        for (j in 1 until width) {
            val advance = start + j - cursor
            for (skip in 0..minOf(3, query.lastIndex)) {
                val k = (query.size - skip) * width + j
                val matches = counts[k]
                var score = dp[k] - skip * 0.9f
                if (matches < 2 || score < 5f) continue
                if (advance < 0 && (matches < 4 || score < 9f)) continue
                val required = when {
                    advance > 24 -> 5
                    advance > 12 -> 4
                    advance > 6 -> 3
                    else -> 2
                }
                if (matches < required) continue
                score -= if (advance >= 0) advance * 0.03f else -advance * 0.05f
                val jump = advance - 16 - matches * 3.2f
                if (jump > 0) score -= 8 + jump * 0.15f
                if (score > best) {
                    best = score
                    next = start + j
                }
            }
        }
        cursor = next
        return offset
    }

    private fun normalize(raw: Char): Char? {
        val c = if (raw in '\uFF01'..'\uFF5E') Normalizer.normalize(raw.toString(), Normalizer.Form.NFKC).first() else raw
        return when (c) {
            in '0'..'9' -> "零一二三四五六七八九"[c - '0']
            '两' -> '二'
            '〇' -> '零'
            '幺' -> '一'
            else -> c.lowercaseChar().takeIf { it.isLetterOrDigit() }
        }
    }
}
