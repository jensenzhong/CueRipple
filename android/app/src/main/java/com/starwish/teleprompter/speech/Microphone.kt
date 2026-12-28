package com.starwish.teleprompter.speech

import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import android.os.Build
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.SendChannel
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

internal class Frame(val bytes: ByteArray, val rate: Int, val anchor: SpeechPosition.Anchor)
data class Meter(val peak: Float, val input: MicInput, val rate: Int, val builtIn: Boolean)

/** One hardware input for the entire take. The recognizer receives its own bounded queue. */
internal class Microphone(
    private val camera: Context?,
    private val enhanced: Context?,
    private val monitorMic: Boolean
) {
    @SuppressLint("MissingPermission")
    private fun open(rate: Int): AudioRecord? {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val format = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(rate, channel, format)
        if (minimum <= 0) return null
        val mic = try {
            AudioRecord.Builder()
                .setAudioSource(if (enhanced == null) MediaRecorder.AudioSource.MIC else MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate)
                    .setChannelMask(channel).setEncoding(format).build())
                .setBufferSizeInBytes(maxOf(minimum * 2, rate))
                .apply {
                    if (enhanced != null) {
                        if (Build.VERSION.SDK_INT >= 31) setContext(enhanced)
                        if (Build.VERSION.SDK_INT >= 30) setPrivacySensitive(false)
                    }
                }.build()
        } catch (_: UnsupportedOperationException) { return null }
        catch (_: IllegalArgumentException) { return null }
        if (mic.state == AudioRecord.STATE_INITIALIZED) return mic
        mic.release()
        return null
    }

    private fun preferPhoneMic(mic: AudioRecord) {
        val manager = camera?.getSystemService(AudioManager::class.java) ?: return
        val phone = manager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        if (phone != null) mic.setPreferredDevice(phone)
    }

    suspend fun record(
        file: File?, stop: AtomicBoolean, frames: SendChannel<Frame>, position: SpeechPosition,
        levels: SendChannel<Meter>, onInput: (MicInput) -> Unit, ready: (Long, Int) -> Unit
    ) {
        val mic = (if (camera != null) open(48000) else null) ?: open(SAMPLE_RATE)
            ?: error("设备无法打开麦克风")
        try {
            if (stop.get()) return
            // A device may reject explicit routing. In that case keep the system input.
            runCatching { preferPhoneMic(mic) }
            mic.startRecording()
            check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "麦克风被占用" }
            val rate = mic.sampleRate
            val monitor = if (monitorMic || camera != null) InputMonitor(rate) else null
            file?.outputStream()?.buffered().use { output ->
                var first = true
                var peak = 0f
                var elapsed = 0
                while (currentCoroutineContext().isActive && !stop.get()) {
                    val anchor = position.anchor
                    val bytes = ByteArray(rate / 25) // 20 ms, PCM16 mono
                    val count = mic.read(bytes, 0, bytes.size, AudioRecord.READ_BLOCKING)
                    check(count > 0) { "录音中断，请检查麦克风权限" }
                    if (monitor != null) {
                        val previous = monitor.state
                        val waiting = monitor.blocked(bytes, count) {
                            Build.VERSION.SDK_INT >= 29 && mic.activeRecordingConfiguration?.isClientSilenced == true
                        }
                        if (camera != null) {
                            // Always write camera audio, including silence, to preserve A/V timing.
                            peak = maxOf(peak, peakLevel(bytes, count))
                            elapsed += count
                            if (elapsed >= rate / 5 || previous != monitor.state) {
                                levels.trySend(Meter(peak, monitor.state, rate,
                                    mic.routedDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_MIC))
                                peak = 0f
                                elapsed = 0
                            }
                        } else {
                            if (enhanced == null && waiting) throw MicrophoneUnavailable()
                            if (enhanced != null && previous != monitor.state) {
                                withContext(Dispatchers.Main.immediate) { onInput(monitor.state) }
                            }
                            if (waiting) continue
                        }
                    }
                    if (first) {
                        first = false
                        val start = startTime(mic, rate, count)
                        withContext(Dispatchers.Main.immediate) { if (!stop.get()) ready(start, rate) }
                    }
                    output?.write(bytes, 0, count)
                    frames.trySend(Frame(if (count == bytes.size) bytes else bytes.copyOf(count), rate, anchor))
                }
            }
        } finally {
            if (mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) runCatching { mic.stop() }
            mic.release()
        }
    }

    private fun startTime(mic: AudioRecord, rate: Int, count: Int): Long {
        val stamp = AudioTimestamp()
        val fallback = System.nanoTime() - count * 500_000_000L / rate
        if (mic.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) != AudioRecord.SUCCESS) return fallback
        val origin = stamp.nanoTime - stamp.framePosition * 1_000_000_000L / rate
        return origin.takeIf { kotlin.math.abs(it - fallback) < 500_000_000L } ?: fallback
    }
}

class MicrophoneUnavailable : IllegalStateException("无麦克风输入，请检查占用或系统静音")
