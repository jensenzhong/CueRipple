package com.starwish.teleprompter.ui

import android.graphics.*
import android.graphics.drawable.Drawable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Keep the same lens in the Android overlay and the Compose viewfinder. */
internal class ReadingGlass(private val density: Float, radiusDp: Float = 28f) : Drawable() {
    private val radius = radiusDp * density
    private val frame = RectF()
    private val edge = RectF()
    private val wash = Paint(Paint.ANTI_ALIAS_FLAG)
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sides = Paint(Paint.ANTI_ALIAS_FLAG)
    private val reflection = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density * 2.2f
    }
    private val inner = RectF()
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density * 1.15f
    }
    private val bevel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density * 3f
    }
    private val matrix = Matrix()
    private val layers = listOf(wash, light, sides, bevel, rim, reflection)
    var tintLevel = 72
        set(value) {
            if (field == value) return
            field = value
            updateWash()
            invalidateSelf()
        }
    private var glint = 0f

    fun moveLight(fraction: Float) {
        glint = fraction.coerceIn(-1f, 1f)
        matrix.setTranslate(frame.width() * glint * .28f, 0f)
        light.shader?.setLocalMatrix(matrix)
        matrix.setTranslate(-frame.width() * glint * .32f, 0f)
        reflection.shader?.setLocalMatrix(matrix)
        matrix.setTranslate(frame.width() * glint * .14f, 0f)
        rim.shader?.setLocalMatrix(matrix)
        invalidateSelf()
    }

    private fun updateWash() {
        if (frame.isEmpty) return
        val tint = GlassLevels.tintAlpha(tintLevel)
        val center = (tint shl 24) or GlassLevels.INK
        wash.shader = LinearGradient(0f, frame.top, 0f, frame.bottom,
            intArrayOf(Color.argb(tint, 30, 59, 89), center, center, Color.argb(tint, 16, 36, 56),
                Color.argb(tint, 38, 65, 92)),
            floatArrayOf(0f, .10f, .70f, .93f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onBoundsChange(bounds: Rect) {
        frame.set(bounds)
        if (frame.isEmpty) return
        edge.set(frame)
        edge.inset(rim.strokeWidth / 2, rim.strokeWidth / 2)
        inner.set(frame)
        inner.inset(3f * density, 3f * density)
        updateWash()
        val flare = minOf(44 * density, frame.height() * .22f)
        light.shader = RadialGradient(frame.left + frame.width() * .24f, frame.top - flare * 2,
            3 * flare, 0xB4C4E6FF.toInt(), 0x00C4E6FF, Shader.TileMode.CLAMP)
        val side = minOf(.10f, 12 * density / frame.width())
        sides.shader = LinearGradient(frame.left, 0f, frame.right, 0f,
            intArrayOf(0x44D1E9FF, 0x11010A16, 0, 0, 0x14000919, 0x50CDE7FF),
            floatArrayOf(0f, .45f * side, side, 1f - side, 1f - .45f * side, 1f), Shader.TileMode.CLAMP)
        reflection.shader = LinearGradient(frame.left, frame.top, frame.right, frame.bottom,
            intArrayOf(0x00FFFFFF, 0x6DFFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x59BEE6FF, 0x00C3E8FF),
            floatArrayOf(0f, .09f, .24f, .73f, .92f, 1f), Shader.TileMode.CLAMP)
        bevel.shader = LinearGradient(0f, frame.top, 0f, frame.bottom,
            intArrayOf(0x58FFFFFF, 0x09FFFFFF, 0x07113245, 0x38B4DDFF),
            floatArrayOf(0f, .12f, .87f, 1f), Shader.TileMode.CLAMP)
        rim.shader = LinearGradient(frame.left, frame.top, frame.right, frame.bottom,
            intArrayOf(0xEFFFFFFF.toInt(), 0x4EC4E6FF, 0x22C4E6F7, 0x85FFFFFF.toInt(),
                0x30CAECFF, 0xC0BEE6FF.toInt()),
            floatArrayOf(0f, .23f, .44f, .65f, .78f, 1f), Shader.TileMode.CLAMP)
        moveLight(glint)
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRoundRect(frame, radius, radius, wash)
        canvas.drawRoundRect(frame, radius, radius, sides)
        canvas.drawRoundRect(frame, radius, radius, light)
        canvas.drawRoundRect(edge, radius, radius, bevel)
        canvas.drawRoundRect(edge, radius, radius, rim)
        val innerRadius = (radius - 3f * density).coerceAtLeast(0f)
        canvas.drawRoundRect(inner, innerRadius, innerRadius, reflection)
    }

    override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, radius)
    override fun setAlpha(alpha: Int) { layers.forEach { it.alpha = alpha }; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { layers.forEach { it.colorFilter = filter }; invalidateSelf() }
    @Deprecated("Drawable opacity is no longer used")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

internal fun Modifier.readingGlass(radius: Int = 28) =
    clip(RoundedCornerShape(radius.dp)).drawWithCache {
        val glass = ReadingGlass(density, radius.toFloat()).apply {
            setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
        }
        onDrawBehind { drawIntoCanvas { glass.draw(it.nativeCanvas) } }
    }
