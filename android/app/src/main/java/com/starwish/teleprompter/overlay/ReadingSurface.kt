package com.starwish.teleprompter.overlay

import androidx.core.graphics.withTranslation
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Shader
import com.starwish.teleprompter.ui.IcePalette
import android.graphics.Typeface
import android.util.DisplayMetrics
import android.util.TypedValue
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Text and guide share the same coordinates. Draw only visible rows, even on a long script. */
internal class ReadingSurface(private val text: String, private val metrics: DisplayMetrics) {
    private val density = metrics.density
    private val progress = ReadingProgress(text)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setShadowLayer(2.4f * density, 0f, density, 0xA0000710.toInt())
    }
    private val rule = Paint(Paint.ANTI_ALIAS_FLAG)
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = IcePalette.ICE }
    private val left = 12f * density
    private var width = 0
    private var height = 0
    private var guide = 0f
    private var gap = 0f
    private var rows: ReadingRows? = null
    private val advances = FloatArray(text.length)
    private var auto = true
    private var lineHeight = 1f
    var marking = 0
    var cursor = 0
    var y = 0f
    val limit get() = (rows?.rows?.lastIndex ?: 0) * lineHeight
    fun fraction(offset: Int) = progress.fraction(offset)
    fun reveal(offset: Int, snap: Boolean): Float {
        cursor = progress.next(offset)
        val target = (rows?.index(cursor) ?: 0) * lineHeight
        if (snap) y = target
        return target
    }

    fun lineStart(manual: Boolean): Int {
        val track = rows ?: return 0
        val index = if (manual) (y / lineHeight).roundToInt() else floor(y / lineHeight + .42f).toInt()
        return track.rows[index.coerceIn(0, track.rows.lastIndex)].start
    }

    fun layout(w: Int, h: Int, font: Int, position: Int, automatic: Boolean = true, spacing: Float = 1.52f) {
        if (w <= 0 || h <= 0) return
        val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, font.toFloat(), metrics).coerceAtMost(h * .72f)
        if (w != width || paint.textSize != size || automatic != auto || rows == null) {
            if (paint.textSize != size || rows == null) {
                paint.textSize = size
                if (text.isNotEmpty()) paint.getTextWidths(text, advances)
            }
            rows = ReadingRows(text, advances, w - 2 * left, automatic)
        }
        if (width != w) {
            rule.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, IcePalette.ICE,
                (0x78 shl 24) or (IcePalette.ICE and 0xFFFFFF), Shader.TileMode.CLAMP)
        }
        width = w
        height = h
        auto = automatic
        lineHeight = size * spacing
        gap = paint.descent() + 2 * density
        guide = (h * position / 100f).coerceAtLeast(gap - paint.ascent()).coerceAtMost(h - 2f * density)
    }

    fun hit(x: Float, touchY: Float): Int? {
        val baseline = guide - gap
        val row = ((touchY + y - baseline - (paint.ascent() + paint.descent()) / 2) / lineHeight).roundToInt()
        return rows?.hit(row, x - left)
    }

    fun draw(canvas: Canvas) {
        val list = rows?.rows ?: return
        val first = floor((y - guide) / lineHeight).toInt().coerceAtLeast(0)
        val last = ceil((y + height - guide) / lineHeight).toInt().coerceAtMost(list.lastIndex)
        val baseline = guide - gap
        for (i in first..last) {
            val row = list[i]
            val lineY = baseline + (i * lineHeight - y)
            val edge = if (marking == 2) row.start else cursor.coerceIn(row.start, row.end)
            val visible = ((height - lineY - paint.ascent()) / paint.textSize)
                .coerceAtMost((lineY + paint.descent()) / paint.textSize).coerceIn(0f, 1f)
            if (visible <= 0f) continue
            var x = left
            if (edge > row.start) {
                paint.color = if (marking == 1) IcePalette.ICE else 0x86E4F2FF.toInt()
                paint.alpha = (paint.alpha * visible).roundToInt()
                canvas.drawText(text, row.start, edge, x, lineY, paint)
                if (edge < row.end) x += paint.measureText(text, row.start, edge)
            }
            if (edge < row.end) {
                paint.color = Color.WHITE
                paint.alpha = (255 * visible).roundToInt()
                canvas.drawText(text, edge, row.end, x, lineY, paint)
            }
        }
        rule.strokeWidth = density
        canvas.drawLine(0f, guide, width.toFloat(), guide, rule)
        val unit = density
        canvas.withTranslation(5 * unit, guide) {
            rotate(45f)
            val r = 3 * unit
            drawRoundRect(-r, -r, r, r, unit, unit, marker)
        }
    }
}
