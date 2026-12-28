package com.starwish.teleprompter.overlay

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.lang.ref.WeakReference

/** System-bound window host only. No event subscriptions or automatic microphone startup. */
class VoiceOverlayAccessibilityService : AccessibilityService() {
    internal var stopOverlay: (() -> Unit)? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (current !== this) current?.disconnect()
        reference = WeakReference(this)
        connected = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() { stopOverlay?.invoke() }

    private fun disconnect() {
        if (current === this) {
            reference.clear()
            connected = false
        }
        stopOverlay?.invoke()
        stopOverlay = null
    }

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    companion object {
        private var reference = WeakReference<VoiceOverlayAccessibilityService>(null)
        internal val current get() = reference.get()
        internal var connected by mutableStateOf(false)
            private set
    }
}
