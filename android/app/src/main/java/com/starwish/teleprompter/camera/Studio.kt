package com.starwish.teleprompter.camera

import android.app.Application
import android.net.Uri
import androidx.camera.video.*
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import com.starwish.teleprompter.data.ScriptDatabase
import com.starwish.teleprompter.speech.*
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

internal enum class Phase { LOADING, IDLE, COUNTDOWN, STARTING, PRACTICE, RECORDING, SAVING, FAILED }

/** The main thread owns transitions. Shutdown waits for any in-flight recording to be published. */
internal class Studio(private val app: Application, id: String) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var engine: VoiceEngine? = null
    var script by mutableStateOf("")
        private set
    private var stopFlag = AtomicBoolean()
    private var recording: Recording? = null
    private var pending: Take? = null
    private var shutdown = false
    private var job: Job? = null
    var phase by mutableStateOf(Phase.LOADING)
        private set
    var offset by mutableIntStateOf(0)
        private set
    var heard by mutableStateOf("")
        private set
    var notice by mutableStateOf("正在加载离线语音模型…")
    var segment by mutableStateOf(Segment())
        private set
    var remaining by mutableIntStateOf(0)
        private set
    private var keepPlace = false
    private var interrupted = false
    var meter by mutableStateOf<Meter?>(null)
        private set
    var seconds by mutableLongStateOf(0)
        private set
    var savedUri by mutableStateOf<Uri?>(null)
        private set
    var canRetry by mutableStateOf(false)
        private set

    init {
        job = scope.launch {
            try {
                script = ScriptDatabase.get(app).scripts().find(id)?.text.orEmpty()
                check(script.isNotBlank()) { "请先填写稿件" }
                engine = withContext(Dispatchers.Default) { VoiceEngine(app.assets) }
                notice = "可以先试读，试读不会保存音视频"
                phase = Phase.IDLE
            } catch (e: Throwable) {
                notice = "加载失败，返回后请重试 · ${e.message.orEmpty().take(75)}"
                phase = Phase.FAILED
            }
        }
    }

    fun start(video: VideoCapture<Recorder>?, countdown: Int = 0) {
        if (phase != Phase.IDLE || canRetry || shutdown) return
        val voice = engine ?: return
        val stop = AtomicBoolean(false)
        stopFlag = stop
        keepPlace = false
        interrupted = false
        remaining = if (video == null) 0 else countdown
        phase = if (remaining > 0) Phase.COUNTDOWN else Phase.STARTING
        meter = null
        seconds = 0
        offset = segment.offset
        heard = ""
        notice = ""
        job = scope.launch {
            while (remaining > 0) {
                delay(1000)
                remaining--
            }
            phase = Phase.STARTING
            notice = "正在打开麦克风…"
            if (video != null) savedUri = null
            val startPosition = SpeechPosition(offset)
            val clock = AudioTiming()
            var fallback = 0L
            val finished = CompletableDeferred<VideoRecordEvent.Finalize>()
            var startupTimeout: Job? = null
            var timedOut = false
            val base = "take-${java.util.UUID.randomUUID()}"
            val clip = File(app.cacheDir, "$base.mp4")
            val audio = if (video == null) null else File(app.cacheDir, "$base.pcm")
            try {
                withContext(Dispatchers.Default) {
                    voice.listen(script, audio, stop, position = startPosition, camera = app,
                        onMeter = {
                            meter = it
                            if (it.input.waiting) interrupted = true
                        }, onReady = { firstAudioNs, rate ->
                        clock.sampleRate = rate
                        clock.audioStartNs = firstAudioNs
                        if (video == null) {
                            phase = Phase.PRACTICE
                            notice = "正在试读 · 仅在本机识别"
                        } else {
                            val output = FileOutputOptions.Builder(clip).build()
                            fallback = System.nanoTime()
                            // Intentionally no withAudioEnabled(): only AudioRecord opens the mic.
                            recording = video.output.prepareRecording(app, output)
                                .start(ContextCompat.getMainExecutor(app)) { event ->
                                    val duration = event.recordingStats.recordedDurationNanos
                                    when (event) {
                                        is VideoRecordEvent.Start -> if (!stop.get()) {
                                            fallback = System.nanoTime()
                                            phase = Phase.RECORDING
                                            notice = "录制中 · 语音跟随"
                                        }
                                        is VideoRecordEvent.Status -> {
                                            clock.observe(System.nanoTime(), duration)
                                            if (!stop.get()) seconds = duration / 1_000_000_000L
                                        }
                                        is VideoRecordEvent.Finalize -> {
                                            stop.set(true)
                                            finished.complete(event)
                                        }
                                    }
                                }
                            startupTimeout = scope.launch {
                                delay(10_000)
                                if (!stop.get() && phase == Phase.STARTING) {
                                    timedOut = true
                                    stop()
                                }
                            }
                        }
                    }, onText = { position, partial ->
                        if (!stop.get()) {
                            offset = position
                            heard = partial
                        }
                    })
                }
                if (recording == null) {
                    notice = if (video == null) "试读结束" else "已取消录制"
                } else {
                    phase = Phase.SAVING
                    notice = "正在合成声音和画面…"
                    recording?.stop()
                    val result = withTimeout(15000) { finished.await() }
                    check(!timedOut) { "相机启动超时，请换个镜头再试" }
                    check(!result.hasError() || result.error == VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE ||
                        result.error == VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE) {
                        if (result.error == VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE) "存储空间不足" else "录像中断（${result.error}）"
                    }
                    check(clip.length() > 0 && audio != null && audio.length() > 0) { "录制过短" }
                    pending = Take(clip, audio, clock.trimBytes(fallback), clock.sampleRate, segment.number)
                    if (result.error == VideoRecordEvent.Finalize.ERROR_INSUFFICIENT_STORAGE) interrupted = true
                    publish()
                }
            } catch (e: Exception) {
                notice = "操作未完成 · ${e.message ?: "请检查相机和麦克风权限"}"
            } finally {
                startupTimeout?.cancel()
                stop.set(true)
                recording?.close()
                recording = null
                if (pending == null) {
                    clip.delete()
                    audio?.delete()
                }
                phase = Phase.IDLE
            }
        }
    }

    private suspend fun publish() {
        val take = pending ?: return
        canRetry = false
        try {
            savedUri = withContext(Dispatchers.IO) { saveToGallery(app.contentResolver, take) }
            val next = segment.afterSave(keepPlace, offset)
            notice = when {
                interrupted -> "第${take.part}段已保存，录制曾中断或静音，请回放检查"
                keepPlace -> "第${take.part}段已保存 · 可从当前句继续"
                else -> "第${take.part}段已保存到系统相册"
            }
            segment = next
            take.discard()
            pending = null
        } catch (e: Exception) {
            canRetry = true
            notice = "保存失败，可在退出前重试 · ${e.message.orEmpty().take(50)}"
        }
    }

    fun retry() {
        if (phase != Phase.IDLE || !canRetry) return
        phase = Phase.SAVING
        notice = "正在重新保存…"
        job = scope.launch {
            publish()
            phase = Phase.IDLE
        }
    }

    fun pauseSegment() {
        if (phase != Phase.RECORDING) return
        keepPlace = true
        stop()
    }

    fun finishSeries() {
        if (phase != Phase.IDLE || canRetry) return
        segment = Segment()
        offset = 0
        heard = ""
        notice = "已结束分段 · 新录制将从头开始"
    }

    fun stop() {
        if (phase == Phase.COUNTDOWN) {
            job?.cancel()
            remaining = 0
            phase = Phase.IDLE
            notice = "已取消倒计时"
            return
        }
        if (phase == Phase.STARTING || phase == Phase.PRACTICE || phase == Phase.RECORDING) {
            stopFlag.set(true)
            recording?.stop()
            phase = Phase.SAVING
            notice = if (recording != null) "正在结束录像…" else "正在停止…"
        }
    }

    fun close() {
        shutdown = true
        stop()
        scope.launch {
            job?.join()
            withContext(Dispatchers.IO) {
                engine?.close()
                pending?.discard()
            }
            scope.cancel()
        }
    }
}
