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
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.Camera
import androidx.camera.core.CameraEffect
import androidx.camera.core.MirrorMode
import androidx.camera.core.AspectRatio
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.media3.effect.Media3Effect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.view.WindowCompat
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import kotlinx.coroutines.launch

class CameraActivity : ComponentActivity() {
    companion object { const val SCRIPT_ID = "script_id" }

    private lateinit var studio: Studio
    private var cameraAllowed by mutableStateOf(false)
    private var cameraError by mutableStateOf("")
    private var capture by mutableStateOf<VideoCapture<Recorder>?>(null)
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
        var bound by remember { mutableStateOf<Camera?>(null) }
        var resolution by remember { mutableStateOf("") }
        var ratio by remember { mutableFloatStateOf(16f / 9f) }
        var effectFailed by remember { mutableStateOf(false) }
        val mirror = front && settings.mirror
        val beauty = settings.beauty
        val classic = settings.classic
        val hd = settings.preferHD
        LaunchedEffect(effectFailed, studio.phase) {
            if (effectFailed && studio.phase !in listOf(Phase.STARTING, Phase.RECORDING, Phase.SAVING)) {
                settings.setBeautyLevel(0)
                effectFailed = false
            }
        }
        LaunchedEffect(bound, settings.zoom, mirror, classic, hd, beauty) {
            val current = bound ?: return@LaunchedEffect
            val info = current.cameraInfo.zoomState.value ?: return@LaunchedEffect
            val value = settings.zoom.coerceIn(info.minZoomRatio, info.maxZoomRatio)
            settings.zoom = value
            val result = current.cameraControl.setZoomRatio(value)
            result.addListener({
                if (bound === current && settings.zoom == value && runCatching { result.get() }.isFailure) {
                    settings.zoom = current.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                }
            }, ContextCompat.getMainExecutor(this@CameraActivity))
        }
        val view = remember { PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
        val requestCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            cameraAllowed = it
            if (!it) cameraError = "未授权相机，仍可语音试读"
        }
        LaunchedEffect(Unit) { if (!cameraAllowed) requestCamera.launch(CAMERA) }
        DisposableEffect(front, cameraAllowed, mirror, classic, beauty, hd) {
            bound = null
            resolution = ""
            var effect: Media3Effect? = null
            capture = null
            var active = true
            var provider: ProcessCameraProvider? = null
            if (cameraAllowed) {
                val future = ProcessCameraProvider.getInstance(this@CameraActivity)
                future.addListener({
                    if (!active) return@addListener
                    try {
                        val cameras = future.get()
                        provider = cameras
                        val lens = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                        check(cameras.hasCamera(lens)) { "当前镜头不可用，请切换镜头" }
                        val aspect = if (classic) AspectRatio.RATIO_4_3 else AspectRatio.RATIO_16_9
                        val order = if (hd) listOf(Quality.HD, Quality.FHD, Quality.SD)
                            else listOf(Quality.FHD, Quality.HD, Quality.SD)
                        val quality = QualitySelector.fromOrderedList(order, FallbackStrategy.lowerQualityOrHigherThan(Quality.HD))
                        if (beauty != 0) {
                            effect = Media3Effect(applicationContext,
                                CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE,
                                ContextCompat.getMainExecutor(this@CameraActivity)) {
                                if (active) {
                                    settings.message = "当前镜头美颜不可用，已切回原画"
                                    effectFailed = true
                                    if (studio.phase == Phase.RECORDING || studio.phase == Phase.STARTING) studio.stop()
                                }
                            }.also { it.setEffects(listOf(SoftSkin(if (beauty == 1) .45f else .82f))) }
                        }
                        fun bind(useRatio: Boolean) {
                            val preview = Preview.Builder().apply {
                                if (useRatio) {
                                    val strategy = if (classic) AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                                        else AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                                    setResolutionSelector(ResolutionSelector.Builder()
                                        .setAspectRatioStrategy(strategy).build())
                                }
                            }.build().apply { surfaceProvider = view.surfaceProvider }
                            val recorder = Recorder.Builder().setQualitySelector(quality).apply {
                                if (useRatio) setAspectRatio(aspect)
                            }.build()
                            val video = VideoCapture.Builder(recorder).setMirrorMode(
                                if (mirror) MirrorMode.MIRROR_MODE_ON_FRONT_ONLY else MirrorMode.MIRROR_MODE_OFF
                            ).build()
                            val group = UseCaseGroup.Builder().addUseCase(preview).addUseCase(video)
                            effect?.let { group.addEffect(it) }
                            bound = cameras.bindToLifecycle(this@CameraActivity, lens, group.build())
                            val size = video.resolutionInfo?.resolution
                            if (size != null) {
                                val long = maxOf(size.width, size.height)
                                val short = minOf(size.width, size.height)
                                ratio = long.toFloat() / short
                                resolution = "当前画面  $long × $short"
                            } else ratio = if (classic) 4f / 3f else 16f / 9f
                            capture = video
                        }
                        try {
                            bind(true)
                        } catch (invalid: IllegalArgumentException) {
                            cameras.unbindAll()
                            if (classic) {
                                settings.setClassicFrame(false)
                                settings.message = "当前组合不支持 4:3，已恢复宽屏"
                                return@addListener
                            }
                            bind(false)
                            settings.message = "已使用镜头支持的画面尺寸"
                        }
                        cameraError = ""
                    } catch (e: Exception) {
                        if (beauty != 0) {
                            settings.message = "当前镜头不支持美颜，已切回原画"
                            settings.setBeautyLevel(0)
                        } else cameraError = "相机不可用，请切换镜头或检查权限"
                    }
                }, ContextCompat.getMainExecutor(this@CameraActivity))
            }
            onDispose {
                active = false
                provider?.unbindAll()
                effect?.close()
            }
        }

        var wantsVideo by remember { mutableStateOf(false) }
        var denied by remember { mutableStateOf(false) }
        var confirmExit by remember { mutableStateOf(false) }
        fun begin() {
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
            if (wantsVideo) {
                val video = capture ?: return
                video.targetRotation = view.display?.rotation ?: android.view.Surface.ROTATION_0
                studio.start(video)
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
        val active = phase in listOf(Phase.STARTING, Phase.RECORDING, Phase.PRACTICE)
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
        val presentation = promptStyle.forCamera(wantsVideo && active)
        val replay = studio.savedUri
        Box(Modifier.fillMaxSize().background(Color(IcePalette.NAVY))) {
            // CameraX mirrors the front preview by default. Only flip that layer back for non-mirrored takes.
            AndroidView(factory = { view }, modifier = Modifier.align(Alignment.Center)
                .aspectRatio(if (portrait) 1f / ratio else ratio)
                .graphicsLayer { scaleX = if (front && !mirror) -1f else 1f })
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
                                Phase.RECORDING -> "录制中  %02d:%02d".format(studio.seconds / 60, studio.seconds % 60)
                                Phase.PRACTICE -> "语音试读"
                                Phase.SAVING -> "处理中"
                                Phase.LOADING -> "准备中"
                                else -> if (front) "前置镜头" else "后置镜头"
                            }, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(enabled = idle && cameraAllowed, modifier = Modifier.readingGlass(24), onClick = { settings.zoom = 1f; settings.message = ""; front = !front }) {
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
                        if (note.isNotBlank() && (!short || !active && (studio.canRetry || denied || capture == null ||
                                settings.message.isNotBlank() || replay != null || phase == Phase.FAILED || note.startsWith("操作未完成"))))
                            Text(note, color = Color.White, fontSize = 13.sp,
                            modifier = Modifier.readingGlass(18).padding(horizontal = 14.dp, vertical = if (short) 3.dp else 7.dp),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (!active && (denied || (!cameraAllowed && cameraError.isNotEmpty()))) {
                            TextButton(onClick = { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())) }) {
                                Text("查看应用权限")
                            }
                        }
                        if (idle || phase == Phase.RECORDING || phase == Phase.STARTING && wantsVideo) {
                            CameraControls(settings, bound, this@CameraActivity, front, active, idle, resolution, portrait)
                        }
                        Spacer(Modifier.height(if (short) 4.dp else 10.dp))
                        when {
                            phase == Phase.SAVING || phase == Phase.LOADING ->
                                LinearProgressIndicator(Modifier.fillMaxWidth(0.6f).padding(vertical = 18.dp))
                            studio.canRetry -> Button(onClick = studio::retry) { Text("重试保存") }
                            active -> FilledTonalButton(onClick = studio::stop, colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color(IcePalette.ICE), contentColor = Color(IcePalette.NAVY)),
                                modifier = Modifier.height(54.dp)) {
                                Icon(Icons.Outlined.Stop, null, tint = Color(IcePalette.DEEP))
                                Text(when (phase) {
                                    Phase.STARTING -> " 取消"
                                    Phase.PRACTICE -> " 结束试读"
                                    else -> " 停止并保存"
                                }, fontWeight = FontWeight.SemiBold)
                            }
                            else -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(enabled = idle, onClick = { request(false) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) {
                                    Row(Modifier.readingGlass(24).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.MicNone, null, Modifier.size(20.dp))
                                        Text(" 试读", maxLines = 1)
                                    }
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    IconButton(enabled = idle && capture != null, onClick = { request(true) },
                                        modifier = Modifier.semantics { contentDescription = "开始录制" }
                                            .size(if (short) 52.dp else 72.dp).border(3.dp, Color.White, CircleShape)) {
                                        Box(Modifier.fillMaxSize().padding(7.dp).background(
                                            if (idle && capture != null) Color(IcePalette.ICE) else Color(0xFF75869A), CircleShape))
                                    }
                                    if (!short) Text("开始录制", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
                                }
                                TextButton(enabled = idle && replay != null, modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp), onClick = {
                                    runCatching { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(replay, "video/mp4")
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
                                        .onFailure { studio.notice = "请到系统相册查看视频" }
                                }) {
                                    Row(Modifier.readingGlass(24).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.PlayCircleOutline, null, Modifier.size(20.dp))
                                        Text(" 回看", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
