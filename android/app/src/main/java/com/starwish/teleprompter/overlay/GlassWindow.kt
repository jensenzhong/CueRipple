package com.starwish.teleprompter.overlay

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.annotation.RequiresApi
import com.starwish.teleprompter.R
import kotlin.math.roundToInt

/** Only the rounded window background may blur. Never dim the rest of the camera. */
internal class GlassWindow(private val context: Context, private val panel: View) {
    private val manager = context.getSystemService(WindowManager::class.java)
    private var dialog: Dialog? = null

    fun show(params: WindowManager.LayoutParams) {
        // Accessibility overlays require the token on the bound service's own window manager.
        if (Build.VERSION.SDK_INT >= 31 && params.type != WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) {
            try {
                showLens(params)
                return
            } catch (_: RuntimeException) {
                // Some vendor window managers reject a service-hosted dialog.
                close()
                (panel.parent as? ViewGroup)?.removeView(panel)
            }
        }
        manager.addView(panel, params)
    }

    @RequiresApi(31)
    private fun showLens(params: WindowManager.LayoutParams) {
        val display = requireNotNull(context.getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY))
        val host = context.createWindowContext(display, params.type, null)
        val density = host.resources.displayMetrics.density
        val lens = Dialog(host, R.style.Theme_Starwish_Glass)
        dialog = lens
        lens.setCancelable(false)
        val window = requireNotNull(lens.window)
        window.setType(params.type)
        // Installing decor reads the theme's blur radius. Apply ours afterwards.
        lens.setContentView(panel, ViewGroup.LayoutParams(-1, -2))
        window.decorView.setPadding(0, 0, 0, 0)
        window.addFlags(params.flags or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setFormat(params.format)
        window.setBackgroundDrawable(GradientDrawable().apply {
            setColor(Color.argb(1, 0, 0, 0))
            cornerRadius = 28 * density
        })
        window.setBackgroundBlurRadius((24 * density).roundToInt().coerceAtMost(100))
        update(params)
        lens.show()
    }

    fun update(params: WindowManager.LayoutParams) {
        val window = dialog?.window
        if (window == null) {
            manager.updateViewLayout(panel, params)
        } else {
            window.attributes = window.attributes.apply {
                gravity = params.gravity
                x = params.x
                y = params.y
                width = params.width
                height = params.height
            }
        }
    }

    fun close() {
        val current = dialog
        dialog = null
        if (current != null) runCatching { current.dismiss() }
        else if (panel.isAttachedToWindow) runCatching { manager.removeViewImmediate(panel) }
    }
}
