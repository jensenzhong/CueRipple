package com.starwish.teleprompter.overlay

import android.Manifest
import com.starwish.teleprompter.R
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import kotlinx.coroutines.launch

/** Always promote the microphone service from a visible, user-initiated activity. */
@android.annotation.SuppressLint("CustomSplashScreen") // Permission bridge for the microphone foreground service.
class OverlayLaunchActivity : ComponentActivity() {
    private val voice get() = intent.getBooleanExtra(VOICE, false)
    private val enhanced get() = voice && VoiceOverlayAccessibilityService.current != null
    private val overlayPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        afterResume {
            if (enhanced || Settings.canDrawOverlays(this)) chooseMode()
            else fail("请允许「${getString(R.string.app_name)}」显示在其他应用上层")
        }
    }
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        afterResume {
            if (granted) start(true)
            else AlertDialog.Builder(this)
                .setTitle("语音跟随需要麦克风")
                .setMessage("可在应用权限中允许麦克风，或使用不录音的匀速提词。")
                .setPositiveButton("匀速提词") { _, _ -> start(false) }
                .setNeutralButton("应用权限") { _, _ ->
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
                    finish()
                }
                .setNegativeButton("取消") { _, _ -> finish() }
                .setOnCancelListener { finish() }.show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            finish()
            return
        }
        afterResume {
            if (enhanced || Settings.canDrawOverlays(this)) chooseMode()
            else runCatching {
                overlayPermission.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
            }.onFailure { fail("请在系统设置中打开${getString(R.string.app_name)}的悬浮窗权限") }
        }
    }

    private fun afterResume(action: () -> Unit) {
        lifecycleScope.launch { lifecycle.withResumed { if (!isFinishing) action() } }
    }

    private fun chooseMode() {
        if (voice && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            microphone.launch(Manifest.permission.RECORD_AUDIO)
        else start(voice)
    }

    private fun start(withVoice: Boolean) {
        if (!withVoice && !Settings.canDrawOverlays(this)) {
            intent.putExtra(VOICE, false)
            runCatching {
                overlayPermission.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
            }.onFailure { fail("请先允许普通悬浮窗权限") }
            return
        }
        window.decorView.postDelayed({ if (!isDestroyed && !isFinishing) finish() }, 6000)
        val callback = object : ResultReceiver(Handler(Looper.getMainLooper())) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (!isDestroyed) finish()
            }
        }
        val command = Intent(this, PromptOverlayService::class.java)
            .putExtra(ID, intent.getStringExtra(ID))
            .putExtra(VOICE, withVoice)
            .putExtra(ENHANCED, withVoice && enhanced)
            .putExtra(RESUME, intent.getIntExtra(RESUME, 0))
            .putExtra(ACK, callback)
        runCatching { ContextCompat.startForegroundService(this, command) }
            .onFailure { fail("悬浮窗启动失败，请检查系统后台运行权限") }
    }

    private fun fail(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        finish()
    }

    companion object {
        const val ID = "script_id"
        const val VOICE = "voice"
        const val ENHANCED = "enhanced"
        const val RESUME = "offset"
        const val ACK = "ack"
        fun intent(context: Context, id: String, voice: Boolean, offset: Int = 0) =
            Intent(context, OverlayLaunchActivity::class.java)
                .putExtra(ID, id).putExtra(VOICE, voice).putExtra(RESUME, offset)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
    }
}
