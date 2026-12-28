package com.starwish.teleprompter.camera

import android.app.Application
import android.net.Uri
import androidx.camera.video.*
import androidx.compose.runtime.*
import com.starwish.teleprompter.data.ScriptDatabase
import com.starwish.teleprompter.speech.*
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicBoolean

internal enum class Phase { LOADING, IDLE, COUNTDOWN, STARTING, PRACTICE, RECORDING, SAVING, FAILED }

/** The main thread owns transitions. Shutdown waits for any in-flight recording to be published. */
internal class Studio(private val app: Application, id: String) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var engine: VoiceEngine? = null
    var script by mutableStateOf("")
        private set
    private var stopFlag = AtomicBoolean()
    private var recording: VideoSegment? = null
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

    fun start(video: VideoCapture<Recorder>?, countdown: Int = 0, volume: Int = 100) {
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
            val videoPart = video?.let { VideoSegment(app, it, stop, segment.number, volume) }
            recording = videoPart
            try {
                try {
                    withContext(Dispatchers.Default) {
                        voice.listen(script, videoPart?.audio, stop, position = startPosition, camera = app,
                            onMeter = {
                                meter = it
                                if (it.input.waiting) interrupted = true
                            }, onReady = { firstAudioNs, rate ->
                                if (videoPart == null) {
                                    phase = Phase.PRACTICE
                                    notice = "正在试读 · 仅在本机识别"
                                } else {
                                    videoPart.start(scope, firstAudioNs, rate, onStart = {
                                        phase = Phase.RECORDING
                                        notice = "录制中 · 语音跟随"
                                    }, onSeconds = { seconds = it })
                                }
                            }, onText = { position, partial ->
                                if (!stop.get()) {
                                    offset = position
                                    heard = partial
                                }
                            })
                    }
                } catch (e: Exception) {
                    // A microphone/decoder failure can leave a playable portion on disk.
                    if (e is CancellationException || videoPart?.started != true) throw e
                    interrupted = true
                }
                if (videoPart?.started != true) {
                    notice = if (video == null) "试读结束" else "已取消录制"
                } else {
                    phase = Phase.SAVING
                    notice = "正在合成声音和画面…"
                    pending = videoPart.finish()
                    interrupted = interrupted || videoPart.interrupted
                    publish()
                }
            } catch (e: Exception) {
                notice = "操作未完成 · ${e.message ?: "请检查相机和麦克风权限"}"
            } finally {
                stop.set(true)
                videoPart?.close()
                recording = null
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
