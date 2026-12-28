package com.starwish.teleprompter.camera

import com.starwish.teleprompter.speech.SAMPLE_RATE
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Scale only the encoder's PCM16 input. The recognition stream and retry file stay untouched. */
internal fun applyVolume(buffer: ByteBuffer, count: Int, percent: Int) {
    if (percent == 100) return
    buffer.order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until count - 1 step 2) {
        val sample = buffer.getShort(i).toInt() * percent / 100
        buffer.putShort(i, sample.coerceIn(-32768, 32767).toShort())
    }
}

/** CameraX reports elapsed video time. Keep the least delayed callback as the clock anchor. */
internal class AudioTiming {
    var sampleRate = SAMPLE_RATE
    var audioStartNs = 0L
    private var videoStartNs = Long.MAX_VALUE
    fun observe(nowNs: Long, recordedNs: Long) {
        if (recordedNs > 0) videoStartNs = minOf(videoStartNs, nowNs - recordedNs)
    }
    fun trimBytes(fallbackStartNs: Long): Long {
        val start = if (videoStartNs == Long.MAX_VALUE) fallbackStartNs else videoStartNs
        val delta = (start - audioStartNs).coerceAtLeast(0)
        return delta / 1000L * sampleRate / 1_000_000L * 2L
    }
}

internal fun pcmTimeUs(bytes: Long, sampleRate: Int = SAMPLE_RATE) = bytes * 500_000L / sampleRate
