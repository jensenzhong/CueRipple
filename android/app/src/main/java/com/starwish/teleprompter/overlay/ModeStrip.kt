package com.starwish.teleprompter.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.widget.LinearLayout
import androidx.core.graphics.withTranslation
import com.starwish.teleprompter.ui.GlassCapsule

/** Two real touch targets stay fixed. Only the lens slides between their laid-out positions. */
internal class ModeStrip(context: Context) : LinearLayout(context) {
    private val lens = GlassCapsule(resources.displayMetrics.density, GlassCapsule.Tint.SELECTED)
    private var destination = 0f
    private var progress = 0f
    private var slide: ValueAnimator? = null

    fun select(voice: Boolean) {
        val target = if (voice) 0f else 1f
        if (target == destination) return
        destination = target
        slide?.cancel()
        if (!isLaidOut || !isShown || !ValueAnimator.areAnimatorsEnabled()) {
            progress = target
            invalidate()
            return
        }
        slide = ValueAnimator.ofFloat(progress, target).apply {
            duration = 230
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        val first = getChildAt(0)
        val second = getChildAt(1)
        if (first != null && second != null && first.width > 0) {
            lens.setBounds(0, 0, first.width, first.height)
            canvas.withTranslation(first.left + (second.left - first.left) * progress, first.top.toFloat()) {
                lens.draw(this)
            }
        }
        super.dispatchDraw(canvas)
    }

    override fun onDetachedFromWindow() {
        slide?.cancel()
        progress = destination
        super.onDetachedFromWindow()
    }
}
