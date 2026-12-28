package com.starwish.teleprompter.speech

import android.content.res.AssetManager
import android.content.Context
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
        camera: Context? = null,
        onMeter: (Meter) -> Unit = {},
        onReady: (Long, Int) -> Unit,
        onText: (Int, String) -> Unit
    ) = coroutineScope {
        val frames = Channel<Frame>(64, BufferOverflow.DROP_OLDEST)
        val levels = Channel<Meter>(Channel.CONFLATED)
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
            launch(Dispatchers.Main.immediate) {
                for (level in levels) if (!stop.get()) onMeter(level)
            }
            launch(Dispatchers.IO) {
                try {
                    Microphone(camera, enhancedHost, monitorMic).record(
                        pcm, stop, frames, position, levels, onInput, onReady
                    )
                } finally {
                    levels.close()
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
                // Sherpa resamples to FeatureConfig.sampleRate without changing the saved PCM.
                stream.acceptWaveform(samples(frame.bytes), frame.rate)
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

    override fun close() = recognizer.release()
}
