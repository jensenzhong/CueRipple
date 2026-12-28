package com.starwish.teleprompter.camera

import androidx.core.content.edit
import android.Manifest.permission.*
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.layout.*
import com.starwish.teleprompter.ui.IcePalette
import com.starwish.teleprompter.ui.PromptMode
import com.starwish.teleprompter.overlay.nextGuide
import com.starwish.teleprompter.ui.readingGlass
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import kotlinx.coroutines.launch

class CameraActivity : ComponentActivity() {
    companion object { const val SCRIPT_ID = "script_id" }

    private lateinit var studio: Studio
    private var cameraAllowed by mutableStateOf(false)
    private var front by mutableStateOf(true)

    private fun allowed(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        studio = Studio(application, intent.getStringExtra(SCRIPT_ID).orEmpty())
        cameraAllowed = allowed(CAMERA)
        setContent { MaterialTheme(colorScheme = darkColorScheme(
            primary = Color(IcePalette.ICE), onPrimary = Color(IcePalette.NAVY),
            surface = Color(IcePalette.NAVY), onSurface = Color(IcePalette.SNOW),
            surfaceContainerHigh = Color(0xFF203C58), onSurfaceVariant = Color(IcePalette.MIST)
        )) { CameraScreen() } }
    }

    override fun onResume() {
        super.onResume()
        cameraAllowed = allowed(CAMERA)
    }

    override fun onPause() {
        studio.stop()
        super.onPause()
    }

    override fun onDestroy() {
        studio.close()
        super.onDestroy()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Composable
    private fun CameraScreen() {
        val prefs = remember { getSharedPreferences("camera_prompt", MODE_PRIVATE) }
        val settings = remember { CaptureOptions(prefs) }
        val portrait = LocalConfiguration.current.orientation != Configuration.ORIENTATION_LANDSCAPE
        val session = rememberCameraSession(this, studio, settings, front, cameraAllowed)
        val view = session.preview
        val capture by rememberUpdatedState(session.capture)
        val cameraError = if (cameraAllowed) session.error else "未授权相机，仍可语音试读"
        val requestCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            cameraAllowed = it
        }
        LaunchedEffect(Unit) { if (!cameraAllowed) requestCamera.launch(CAMERA) }
        var wantsVideo by remember { mutableStateOf(false) }
        var denied by remember { mutableStateOf(false) }
        var confirmExit by remember { mutableStateOf(false) }
        fun begin() {
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
            if (wantsVideo) {
                val video = capture ?: return
                video.targetRotation = view.display?.rotation ?: android.view.Surface.ROTATION_0
                studio.start(video, settings.countdown, settings.volume)
            } else studio.start(null)
        }
        val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            denied = grants.values.any { !it } || !allowed(RECORD_AUDIO) ||
                (wantsVideo && Build.VERSION.SDK_INT < 29 && !allowed(WRITE_EXTERNAL_STORAGE))
            if (!denied) {
                lifecycleScope.launch { lifecycle.withResumed { begin() } }
            } else studio.notice = "请在应用权限中允许麦克风，旧版系统录制还需要存储权限"
        }
        fun request(video: Boolean) {
            settings.message = ""
            wantsVideo = video
            val needed = buildList {
                if (!allowed(RECORD_AUDIO)) add(RECORD_AUDIO)
                if (video && Build.VERSION.SDK_INT < 29 && !allowed(WRITE_EXTERNAL_STORAGE)) add(WRITE_EXTERNAL_STORAGE)
            }
            if (needed.isEmpty()) { denied = false; begin() }
            else permissions.launch(needed.toTypedArray())
        }
        val phase = studio.phase
        val idle = phase == Phase.IDLE && !studio.canRetry
        val active = phase in listOf(Phase.COUNTDOWN, Phase.STARTING, Phase.RECORDING, Phase.PRACTICE)
        fun exit() {
            when {
                active -> studio.stop()
                phase == Phase.SAVING -> Unit
                studio.canRetry -> confirmExit = true
                else -> finish()
            }
        }
        BackHandler { exit() }
        if (confirmExit) AlertDialog(onDismissRequest = { confirmExit = false },
            title = { Text("这段视频还没有保存") }, text = { Text("退出将丢弃本段录像。可返回拍摄页重试保存。") },
            confirmButton = { TextButton(onClick = { finish() }) { Text("丢弃并退出") } },
            dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("返回") } })
        var guide by remember { mutableIntStateOf(prefs.getInt("guide", getSharedPreferences("overlay", MODE_PRIVATE).getInt("guide", 30))) }
        var fontSize by remember { mutableIntStateOf(prefs.getInt("size", 24)) }
        var promptStyle by remember { mutableStateOf(PromptMode.STANDARD) }
        val shooting = wantsVideo && active
        val presentation = promptStyle.forCamera(shooting)
        DisposableEffect(shooting) {
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            val previous = bars.systemBarsBehavior
            if (shooting) {
                bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                bars.hide(WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                if (shooting) {
                    bars.show(WindowInsetsCompat.Type.systemBars())
                    bars.systemBarsBehavior = previous
                }
            }
        }
        val replay = studio.savedUri
        Box(Modifier.fillMaxSize().background(Color(IcePalette.NAVY))) {
            FocusPreview(session, portrait, flip = front && !settings.mirror,
                modifier = Modifier.align(Alignment.Center))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                Color.Black.copy(alpha = 0.58f), Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 14.dp)) {
                val short = maxHeight < 480.dp
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (active || phase == Phase.SAVING) Spacer(Modifier.width(4.dp))
                        else IconButton(onClick = ::exit, modifier = Modifier.readingGlass(24)) {
                            Icon(Icons.Outlined.Close, "退出拍摄", tint = Color.White)
                        }
                        TextButton(onClick = {
                            promptStyle = if (presentation == PromptMode.LYRICS) PromptMode.STANDARD else PromptMode.LYRICS
                        }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text(when {
                                presentation != PromptMode.LYRICS -> "歌词"
                                active && wantsVideo -> "沉浸"
                                else -> "标准"
                            })
                        }
                        Spacer(Modifier.weight(1f))
                        Row(Modifier.readingGlass(24).padding(horizontal = 15.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val recording = phase == Phase.RECORDING
                            Box(Modifier.size(8.dp).background(if (recording) Color.White else Color(IcePalette.ICE), CircleShape))
                            Spacer(Modifier.width(8.dp))
                            Text(when (phase) {
                                Phase.COUNTDOWN -> "准备拍摄"
                                Phase.RECORDING -> "第${studio.segment.number}段  %02d:%02d".format(studio.seconds / 60, studio.seconds % 60)
                                Phase.PRACTICE -> "语音试读"
                                Phase.SAVING -> "处理中"
                                Phase.LOADING -> "准备中"
                                else -> if (front) "前置镜头" else "后置镜头"
                            }, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        if (!active) IconButton(enabled = idle && cameraAllowed, modifier = Modifier.readingGlass(24), onClick = { settings.zoom = 1f; settings.message = ""; front = !front }) {
                            Icon(Icons.Outlined.Cameraswitch, "切换镜头", tint = Color.White.copy(alpha = if (idle && cameraAllowed) 1f else 0.35f))
                        }
                    }
                    CameraPrompt(studio, presentation, prefs, fontSize, guide, onGuide = {
                        guide = nextGuide(guide)
                        prefs.edit { putInt("guide", guide) }
                    }, onFont = {
                        fontSize = it
                        prefs.edit { putInt("size", it) }
                    }, settings.reset, !portrait, Modifier.weight(1f).fillMaxWidth().padding(top = 4.dp))
                    Column(Modifier.fillMaxWidth().padding(bottom = if (short) 3.dp else 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        if (!active && cameraError.isNotEmpty() && phase == Phase.IDLE) {
                            Text(cameraError, color = Color(IcePalette.SNOW), style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.readingGlass(16).padding(horizontal = 14.dp, vertical = 6.dp))
                        }
                        val note = if (settings.message.isNotBlank() && idle) settings.message else studio.notice
                        if (!active && note.isNotBlank() && (!short || (studio.canRetry || denied || capture == null ||
                                settings.message.isNotBlank() || replay != null || phase == Phase.FAILED || note.startsWith("操作未完成"))))
                            Text(note, color = Color.White, fontSize = 13.sp,
                            modifier = Modifier.readingGlass(18).padding(horizontal = 14.dp, vertical = if (short) 3.dp else 7.dp),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (!active && (denied || (!cameraAllowed && cameraError.isNotEmpty()))) {
                            TextButton(onClick = { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())) }) {
                                Text("查看应用权限")
                            }
                        }
                        if (phase == Phase.PRACTICE || phase == Phase.RECORDING) InputStrip(studio, settings)
                        if (idle || phase == Phase.RECORDING) {
                            CameraControls(settings, session.camera, this@CameraActivity, front, active, idle, session.resolution, portrait)
                        }
                        Spacer(Modifier.height(if (short) 4.dp else 10.dp))
                        RecordingControls(studio, idle, capture != null, short, settings.countdown,
                            request = ::request, replay = {
                                runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(replay, "video/mp4")
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                                    .onFailure { studio.notice = "请到系统相册查看视频" }
                            })
                    }
                }
                if (phase == Phase.COUNTDOWN) Text(studio.remaining.toString(),
                    Modifier.align(Alignment.Center).readingGlass(52).padding(horizontal = 34.dp, vertical = 12.dp),
                    fontSize = 62.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
    }
}
