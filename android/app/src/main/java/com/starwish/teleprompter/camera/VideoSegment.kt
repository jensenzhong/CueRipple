package com.starwish.teleprompter.camera

import android.content.Context
import androidx.camera.video.*
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Owns a single camera recording until the temporary files pass to a publishable Take. */
internal class VideoSegment(
    private val app: Context,
    private val capture: VideoCapture<Recorder>,
    private val stopFlag: AtomicBoolean,
    private val part: Int,
    private val volume: Int
) : AutoCloseable {
    private val base = "take-${UUID.randomUUID()}"
    private val clip = File(app.cacheDir, "$base.mp4")
    val audio = File(app.cacheDir, "$base.pcm")
    private val clock = AudioTiming()
    private val finished = CompletableDeferred<VideoRecordEvent.Finalize>()
    private var recording: Recording? = null
    private var fallback = 0L
    private var timeout: Job? = null
    private var timedOut = false
    private var handedOff = false
    val started get() = recording != null
    var interrupted = false
        private set

    fun start(scope: CoroutineScope, audioStartNs: Long, rate: Int, onStart: () -> Unit, onSeconds: (Long) -> Unit) {
        clock.sampleRate = rate
        clock.audioStartNs = audioStartNs
        val output = FileOutputOptions.Builder(clip).build()
        fallback = System.nanoTime()
        // Only AudioRecord opens the microphone. CameraX supplies the video track.
        recording = capture.output.prepareRecording(app, output)
            .start(ContextCompat.getMainExecutor(app)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> if (!stopFlag.get()) {
                        timeout?.cancel()
                        fallback = System.nanoTime()
                        onStart()
                    }
                    is VideoRecordEvent.Status -> {
                        val duration = event.recordingStats.recordedDurationNanos
                        clock.observe(System.nanoTime(), duration)
                        if (!stopFlag.get()) onSeconds(duration / 1_000_000_000L)
                    }
                    is VideoRecordEvent.Finalize -> {
                        stopFlag.set(true)
                        finished.complete(event)
                    }
                }
            }
        timeout = scope.launch {
            delay(10_000)
            if (!stopFlag.get()) {
                timedOut = true
                stopFlag.set(true)
                stop()
            }
        }
    }

    fun stop() = recording?.stop()

    suspend fun finish(): Take {
        stop()
        val result = withTimeout(15000) { finished.await() }
        check(!timedOut) { "相机启动超时，请换个镜头再试" }
        interrupted = result.hasError()
        check(!interrupted || result.error == VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE ||
            result.error == VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE) { "录像中断（${result.error}）" }
        val skip = clock.trimBytes(fallback)
        check(clip.length() > 0 && audio.length() > skip) {
            if (result.error == VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE) "存储空间不足" else "录制过短"
        }
        handedOff = true
        return Take(clip, audio, skip, clock.sampleRate, part, volume)
    }

    override fun close() {
        timeout?.cancel()
        recording?.close()
        if (!handedOff) {
            clip.delete()
            audio.delete()
        }
    }
}
