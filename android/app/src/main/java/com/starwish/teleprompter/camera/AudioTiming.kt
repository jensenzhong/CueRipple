package com.starwish.teleprompter.camera

import com.starwish.teleprompter.speech.SAMPLE_RATE

/** CameraX reports elapsed video time. Keep the least delayed callback as the clock anchor. */
internal class AudioTiming {
    var audioStartNs = 0L
    private var videoStartNs = Long.MAX_VALUE
    fun observe(nowNs: Long, recordedNs: Long) {
        if (recordedNs > 0) videoStartNs = minOf(videoStartNs, nowNs - recordedNs)
    }
    fun trimBytes(fallbackStartNs: Long): Long {
        val start = if (videoStartNs == Long.MAX_VALUE) fallbackStartNs else videoStartNs
        val delta = (start - audioStartNs).coerceAtLeast(0)
        return delta / 1000L * SAMPLE_RATE / 1_000_000L * 2L
    }
}

internal fun pcmTimeUs(bytes: Long) = bytes * 500_000L / SAMPLE_RATE
