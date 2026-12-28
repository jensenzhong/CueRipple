package com.starwish.teleprompter.overlay

import com.starwish.teleprompter.speech.MicInput

/** All transitions and transcript delivery happen on the main thread. */
internal class OverlayPlayback(val length: Int, voice: Boolean, offset: Int = 0) {
    enum class Mode { LOADING, LISTENING, VOICE_PAUSED, BLOCKED, SCROLLING, SCROLL_PAUSED }
    var mode = if (voice) Mode.LOADING else Mode.SCROLLING
        private set
    var position = offset.coerceIn(0, length)
        private set
    var generation = 0
        private set
    var input = MicInput.PROBING
        private set
    val voice get() = mode != Mode.SCROLLING && mode != Mode.SCROLL_PAUSED
    val running get() = mode == Mode.LOADING || mode == Mode.LISTENING || mode == Mode.SCROLLING

    fun pause() {
        generation++
        mode = if (voice) Mode.VOICE_PAUSED else Mode.SCROLL_PAUSED
    }

    fun begin(asVoice: Boolean, offset: Int = position): Int {
        input = MicInput.PROBING
        position = offset.coerceIn(0, length)
        mode = if (asVoice) Mode.LOADING else Mode.SCROLLING
        return ++generation
    }

    fun ready(token: Int) {
        if (token == generation && mode == Mode.LOADING) mode = Mode.LISTENING
    }

    fun blocked(token: Int) {
        if (token == generation && voice && running) mode = Mode.BLOCKED
    }

    fun accept(token: Int, offset: Int): Boolean {
        if (token != generation || mode != Mode.LISTENING || input.waiting) return false
        position = offset.coerceIn(0, length)
        return true
    }

    fun updateInput(token: Int, state: MicInput): Boolean {
        if (token != generation || !voice || !running || input == state) return false
        input = state
        return true
    }

    fun jump(offset: Int) {
        position = offset.coerceIn(0, length)
    }

    fun seek(offset: Int) {
        if (mode != Mode.LISTENING && mode != Mode.LOADING) jump(offset)
    }
}
