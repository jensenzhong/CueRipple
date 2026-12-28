package com.starwish.teleprompter.speech

import android.annotation.SuppressLint
import android.content.res.AssetManager
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.os.Build
import com.k2fsa.sherpa.onnx.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

const val SAMPLE_RATE = 16000

/** Identity also distinguishes repeated taps on the same character. */
class SpeechPosition(offset: Int) {
    class Anchor(val offset: Int)
    @Volatile var anchor = Anchor(offset)
        private set
    fun seek(offset: Int) { anchor = Anchor(offset) }
}

private class Frame(val bytes: ByteArray, val anchor: SpeechPosition.Anchor)
private class ResultUpdate(val offset: Int, val text: String, val anchor: SpeechPosition.Anchor)

/** Created on a worker thread. Only one stream may be active per engine. */
class VoiceEngine(assets: AssetManager) : AutoCloseable {
    private val pinyin = assets.open("pinyin-map.js").bufferedReader().use { loadPinyin(it.readText()) }
    private val recognizer = OnlineRecognizer(assets, OnlineRecognizerConfig().apply {
        featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80)
        modelConfig = OnlineModelConfig().apply {
            transducer = OnlineTransducerModelConfig(
                encoder = "models/streaming-zh/encoder.int8.onnx",
                decoder = "models/streaming-zh/decoder.onnx",
                joiner = "models/streaming-zh/joiner.int8.onnx"
            )
            tokens = "models/streaming-zh/tokens.txt"
            numThreads = 2
            provider = "cpu"
        }
        enableEndpoint = true
        endpointConfig.rule1.minTrailingSilence = 2.4f
        endpointConfig.rule2.minTrailingSilence = 0.9f
        endpointConfig.rule3.minUtteranceLength = 12f
        decodingMethod = "greedy_search"
    })

    // Raw PCM is written before recognition. A slow decoder must never block the recording.
    suspend fun listen(
        script: String,
        pcm: File?,
        stop: AtomicBoolean,
        position: SpeechPosition = SpeechPosition(0),
        monitorMic: Boolean = false,
        enhancedHost: Context? = null,
        onInput: (MicInput) -> Unit = {},
        onReady: (Long) -> Unit,
        onText: (Int, String) -> Unit
    ) = coroutineScope {
        val frames = Channel<Frame>(64, BufferOverflow.DROP_OLDEST)
        var active = position.anchor
        val follower = ScriptFollower(script, pinyin, active.offset)
        val updates = Channel<ResultUpdate>(Channel.CONFLATED)
        var previous = ""
        val stream = recognizer.createStream()
        try {
            // A busy UI may skip intermediate paints, never an alignment or a recorded frame.
            launch(Dispatchers.Main.immediate) {
                for (update in updates) {
                    if (update.anchor === position.anchor) onText(update.offset, update.text)
                }
            }
            launch(Dispatchers.IO) {
                try {
                    record(pcm, stop, frames, position, monitorMic, enhancedHost, onInput, onReady)
                } finally {
                    frames.close()
                }
            }
            for (frame in frames) {
                if (stop.get()) break
                ensureActive()
                if (frame.anchor !== position.anchor) continue
                if (frame.anchor !== active) {
                    active = frame.anchor
                    recognizer.reset(stream)
                    follower.seek(active.offset)
                    previous = ""
                }
                stream.acceptWaveform(samples(frame.bytes), SAMPLE_RATE)
                if (!recognizer.isReady(stream)) continue
                while (recognizer.isReady(stream)) recognizer.decode(stream)
                val text = recognizer.getResult(stream).text.trim()
                val endpoint = recognizer.isEndpoint(stream)
                if (text.isNotEmpty() && (text != previous || endpoint)) {
                    val offset = follower.update(text, endpoint)
                    if (text != previous) updates.trySend(ResultUpdate(offset, text.takeLast(24), active))
                    previous = text
                }
                if (endpoint) {
                    recognizer.reset(stream)
                    previous = ""
                }
            }
        } finally {
            updates.close()
            stream.release()
            stop.set(true)
        }
    }

    @SuppressLint("MissingPermission") // Both entry activities request RECORD_AUDIO before starting.
    private suspend fun record(file: File?, stop: AtomicBoolean, frames: Channel<Frame>, position: SpeechPosition,
        monitorMic: Boolean, enhancedHost: Context?, onInput: (MicInput) -> Unit, ready: (Long) -> Unit) {
        val channel = AudioFormat.CHANNEL_IN_MONO
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, channel, encoding)
        check(minimum > 0) { "设备不支持 16 kHz 录音" }
        val bufferSize = maxOf(minimum * 2, 16384)
        val mic = if (enhancedHost == null) {
            AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, channel, encoding, bufferSize)
        } else AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(SAMPLE_RATE)
                .setChannelMask(channel).setEncoding(encoding).build())
            .setBufferSizeInBytes(bufferSize)
            .apply {
                if (Build.VERSION.SDK_INT >= 31) setContext(enhancedHost)
                if (Build.VERSION.SDK_INT >= 30) setPrivacySensitive(false)
            }.build()
        try {
            check(mic.state == AudioRecord.STATE_INITIALIZED) { "麦克风初始化失败" }
            if (stop.get()) return
            mic.startRecording()
            check(mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "麦克风被占用" }
            file?.outputStream()?.buffered().use { output ->
                var first = true
                val monitor = if (monitorMic) InputMonitor() else null
                while (currentCoroutineContext().isActive && !stop.get()) {
                    val anchor = position.anchor
                    val bytes = ByteArray(640)
                    val count = mic.read(bytes, 0, bytes.size, AudioRecord.READ_BLOCKING)
                    check(count > 0) { "录音中断，请检查麦克风权限" }
                    if (monitor != null) {
                        val previousState = monitor.state
                        val waiting = monitor.blocked(bytes, count) {
                            Build.VERSION.SDK_INT >= 29 && mic.activeRecordingConfiguration?.isClientSilenced == true
                        }
                        if (enhancedHost == null && waiting) throw MicrophoneUnavailable()
                        if (enhancedHost != null && monitor.state != previousState) {
                            withContext(Dispatchers.Main.immediate) { onInput(monitor.state) }
                        }
                        // Keep the existing recorder alive. Never reopen it to compete with the camera.
                        if (waiting) continue
                    }
                    if (first) {
                        first = false
                        val stamp = AudioTimestamp()
                        val fallback = System.nanoTime() - count * 500_000_000L / SAMPLE_RATE
                        val start = if (mic.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS) {
                            val origin = stamp.nanoTime - stamp.framePosition * 1_000_000_000L / SAMPLE_RATE
                            origin.takeIf { kotlin.math.abs(it - fallback) < 500_000_000L } ?: fallback
                        } else fallback
                        withContext(Dispatchers.Main.immediate) { if (!stop.get()) ready(start) }
                    }
                    output?.write(bytes, 0, count)
                    frames.trySend(Frame(if (count == bytes.size) bytes else bytes.copyOf(count), anchor))
                }
            }
        } finally {
            if (mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) runCatching { mic.stop() }
            mic.release()
        }
    }

    override fun close() = recognizer.release()
}

class MicrophoneUnavailable : IllegalStateException("无麦克风输入，请检查占用或系统静音")
