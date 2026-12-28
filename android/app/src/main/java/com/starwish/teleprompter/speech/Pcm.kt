package com.starwish.teleprompter.speech

internal fun samples(bytes: ByteArray) = FloatArray(bytes.size / 2) { i ->
    val low = bytes[i * 2].toInt() and 255
    val high = bytes[i * 2 + 1].toInt() shl 8
    (low or high) / 32768f
}

enum class MicInput {
    PROBING, SIGNAL, SILENCED, NO_SIGNAL;
    val waiting get() = this == SILENCED || this == NO_SIGNAL
}

/** Poll the OS every 200 ms. A quiet room normally has nonzero PCM, unlike a muted input. */
internal class InputMonitor(private val sampleRate: Int = SAMPLE_RATE) {
    var state = MicInput.PROBING
        private set
    private var sinceCheck = 0
    private var silentChecks = 0
    private var zeroBytes = 0

    fun blocked(bytes: ByteArray, count: Int, isSilenced: () -> Boolean): Boolean {
        zeroBytes = if ((0 until count).any { bytes[it] != 0.toByte() }) 0 else zeroBytes + count
        sinceCheck += count
        if (sinceCheck >= sampleRate * 2 / 5) {
            sinceCheck = 0
            silentChecks = if (isSilenced()) silentChecks + 1 else 0
        }
        state = when {
            silentChecks >= 3 -> MicInput.SILENCED
            zeroBytes >= 6 * sampleRate -> MicInput.NO_SIGNAL
            zeroBytes == 0 && silentChecks == 0 -> MicInput.SIGNAL
            else -> state
        }
        return state.waiting
    }
}

/** Normalized peak over little-endian signed 16-bit microphone samples. */
internal fun peakLevel(bytes: ByteArray, count: Int): Float {
    var peak = 0
    for (i in 1 until count step 2) {
        val value = (bytes[i].toInt() shl 8) or (bytes[i - 1].toInt() and 255)
        peak = maxOf(peak, kotlin.math.abs(value))
    }
    return peak / 32768f
}
