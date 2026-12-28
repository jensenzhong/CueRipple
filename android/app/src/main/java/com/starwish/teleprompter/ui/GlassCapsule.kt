package com.starwish.teleprompter.ui

import android.graphics.*
import android.graphics.drawable.Drawable

/** Cached lighting for the overlay controls. The gradients are local to the button bounds. */
internal class GlassCapsule(private val density: Float, private val tint: Tint) : Drawable() {
    enum class Tint { CLEAR, SELECTED, PLAY }

    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (.95f * density).coerceAtLeast(1f)
    }
    private val rect = RectF()
    private val outline = RectF()

    override fun onBoundsChange(bounds: Rect) {
        rect.set(bounds)
        if (rect.isEmpty) return
        outline.set(rect)
        outline.inset(rim.strokeWidth / 2, rim.strokeWidth / 2)
        val colors = when (tint) {
            Tint.CLEAR -> intArrayOf(0x60EFF7FF, 0x25D8EEFF, 0x65102841, 0x50162F49, 0x3BC8E5FF)
            Tint.SELECTED -> intArrayOf(0xC08DB8E4.toInt(), 0xD63A6793.toInt(), 0xEB1C4167.toInt(),
                0xE0183453.toInt(), 0xC34A79A4.toInt())
            Tint.PLAY -> intArrayOf(0xFFFFFFFF.toInt(), IcePalette.SNOW, IcePalette.ICE,
                0xFF9ECEF2.toInt(), 0xFFDBF1FF.toInt())
        }
        body.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, colors,
            floatArrayOf(0f, .11f, .48f, .87f, 1f), Shader.TileMode.CLAMP)
        rim.shader = LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(0xF2FFFFFF.toInt(), 0x65ECF6FF, 0x12E2EEFF, 0x45DAEAFF, 0xE3CDE7FF.toInt()),
            floatArrayOf(0f, .22f, .51f, .78f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        if (rect.isEmpty) return
        val radius = rect.height() / 2
        canvas.drawRoundRect(rect, radius, radius, body)
        canvas.drawRoundRect(outline, outline.height() / 2, outline.height() / 2, rim)
    }

    override fun setAlpha(alpha: Int) { body.alpha = alpha; rim.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { body.colorFilter = filter; rim.colorFilter = filter; invalidateSelf() }
    @Deprecated("Drawable opacity is no longer used")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
