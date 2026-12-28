package com.starwish.teleprompter.overlay

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.*
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.starwish.teleprompter.MainActivity
import com.starwish.teleprompter.R
import com.starwish.teleprompter.data.ScriptDatabase
import com.starwish.teleprompter.speech.VoiceEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class PromptOverlayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val voiceLock = Mutex()
    private var engine: VoiceEngine? = null
    private var pending: Job? = null
    private var listener: Job? = null
    private var panel: OverlayPanel? = null
    private var host: VoiceOverlayAccessibilityService? = null
    private var microphoneType = false
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { stopSelf() }
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "悬浮提词", NotificationManager.IMPORTANCE_LOW))
        ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private fun promote(voice: Boolean) {
        val special = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        val mic = if (voice && Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
        ServiceCompat.startForeground(this, NOTIFICATION, notification(voice), special or mic)
        microphoneType = voice
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ack = intent?.let { IntentCompat.getParcelableExtra(it, OverlayLaunchActivity.ACK, ResultReceiver::class.java) }
        val id = intent?.getStringExtra(OverlayLaunchActivity.ID)
        val enhanced = intent?.getBooleanExtra(OverlayLaunchActivity.ENHANCED, false) == true
        val access = if (enhanced) VoiceOverlayAccessibilityService.current else null
        if (id == null || (if (enhanced) access == null else !Settings.canDrawOverlays(this))) {
            ack?.send(0, null)
            Toast.makeText(this, if (enhanced) "无障碍服务已断开，请重新开启" else "请允许显示悬浮窗", Toast.LENGTH_LONG).show()
            stopSelf()
            return START_NOT_STICKY
        }
        val requested = intent.getBooleanExtra(OverlayLaunchActivity.VOICE, false)
        val offset = intent.getIntExtra(OverlayLaunchActivity.RESUME, 0)
        disposePanel()
        host = access
        access?.stopOverlay = {
            disposePanel()
            stopSelf(startId)
        }
        var voice = requested && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        try {
            try {
                promote(voice)
            } catch (denied: SecurityException) {
                if (!voice) throw denied
                voice = false
                promote(false)
            }
        } catch (_: RuntimeException) {
            Toast.makeText(this, "系统限制了悬浮服务，请在应用内重试", Toast.LENGTH_LONG).show()
            stopSelf()
            return START_NOT_STICKY
        } finally {
            ack?.send(1, null)
        }
        pending = scope.launch {
            try {
                val script = ScriptDatabase.get(this@PromptOverlayService).scripts().find(id) ?: error("找不到稿件")
                val view = OverlayPanel(this@PromptOverlayService, script, voice, offset, access)
                panel = view
                view.show()
                if (requested && !voice) {
                    view.pause("未获得麦克风权限，可用匀速")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(this@PromptOverlayService, "打开失败，请检查稿件和悬浮窗权限", Toast.LENGTH_LONG).show()
                stopSelf(startId)
            }
        }
        return START_NOT_STICKY
    }

    internal fun switchToVoice(view: OverlayPanel) {
        stopListening()
        if (microphoneType && host === VoiceOverlayAccessibilityService.current &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            view.play(true)
        } else {
            view.pause("请允许麦克风后继续")
            runCatching {
                startActivity(OverlayLaunchActivity.intent(this, view.script.id, true, view.playback.position))
            }.onFailure { view.pause("请回到${getString(R.string.app_name)}开启语音悬浮") }
        }
    }

    internal fun stopListening(manual: Boolean = false) {
        listener?.cancel()
        listener = null
        if (manual && microphoneType) runCatching { promote(false) }
    }

    internal fun listen(view: OverlayPanel, token: Int) {
        val position = view.speechPosition
        val access = host
        listener?.cancel()
        listener = scope.launch {
            try {
                withContext(Dispatchers.Default) {
                    voiceLock.withLock {
                        ensureActive()
                        val current = engine ?: VoiceEngine(assets).also { engine = it }
                        ensureActive()
                        current.listen(view.script.text, null, java.util.concurrent.atomic.AtomicBoolean(false),
                            position = position, monitorMic = true, enhancedHost = access,
                            onInput = { view.inputChanged(token, it) },
                            onReady = { _, _ -> view.ready(token) },
                            onText = { pos, transcript -> view.advance(token, pos, transcript) })
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (panel === view && token == view.playback.generation) {
                    val reason = when (e) {
                        is SecurityException -> "麦克风未授权，点语音重试"
                        is IllegalStateException -> "麦克风无输入或被占用，可切匀速"
                        else -> "识别启动失败，可重试或切匀速"
                    }
                    view.blocked(token, reason)
                }
            }
        }
    }

    private fun notification(mic: Boolean): Notification {
        val returnIntent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val stop = PendingIntent.getService(this, 1, Intent(this, PromptOverlayService::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(if (mic) android.R.drawable.ic_btn_speak_now else android.R.drawable.ic_menu_view)
            .setContentTitle(getString(R.string.app_name) + if (mic) " · 离线语音跟随" else " · 悬浮提词")
            .setContentText(when {
                !mic -> "点按返回稿件"
                host != null -> "增强收音 · 静音后会自动恢复，暂停或关闭可停止"
                else -> "跟读时使用麦克风，暂停或关闭即可停止"
            })
            .setContentIntent(PendingIntent.getActivity(this, 0, returnIntent, PendingIntent.FLAG_IMMUTABLE))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "关闭提词", stop)
            .setOnlyAlertOnce(true).setOngoing(true).build()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        panel?.resize()
    }

    private fun disposePanel() {
        host?.stopOverlay = null
        host = null
        pending?.cancel()
        listener?.cancel()
        panel?.close()
        panel = null
    }

    override fun onDestroy() {
        disposePanel()
        unregisterReceiver(screenOff)
        // Never release native buffers until the last decode and microphone read have stopped.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable + Dispatchers.Default) {
                voiceLock.withLock {
                    engine?.close()
                    engine = null
                }
            }
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val CHANNEL = "prompt_overlay"
        const val NOTIFICATION = 401
    }
}
