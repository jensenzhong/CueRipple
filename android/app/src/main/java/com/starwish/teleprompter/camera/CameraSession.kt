package com.starwish.teleprompter.camera

import android.util.Range
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.media3.effect.Media3Effect
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat

private val qualityChoices = mapOf(720 to Quality.HD, 1080 to Quality.FHD, 2160 to Quality.UHD, 480 to Quality.SD)

internal data class CameraSession(
    val camera: Camera?, val capture: VideoCapture<Recorder>?, val preview: PreviewView,
    val ratio: Float, val resolution: String, val error: String
)

/** Bind a lens only when capture settings change. Text, timer and meter updates never rebind. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun rememberCameraSession(
    activity: CameraActivity, studio: Studio, settings: CaptureOptions, front: Boolean, cameraAllowed: Boolean
): CameraSession {
    var bound by remember { mutableStateOf<Camera?>(null) }
    var resolution by remember { mutableStateOf("") }
    var ratio by remember { mutableFloatStateOf(16f / 9f) }
    var effectFailed by remember { mutableStateOf(false) }
    val mirror = front && settings.mirror
    val beauty = settings.beauty
    val classic = settings.classic
    val requestedHeight = settings.height
    val fps = settings.fps
    var capture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var cameraError by remember { mutableStateOf("") }
    LaunchedEffect(effectFailed, studio.phase) {
        if (effectFailed && studio.phase !in listOf(Phase.STARTING, Phase.RECORDING, Phase.SAVING)) {
            settings.setBeautyLevel(0)
            effectFailed = false
        }
    }
    LaunchedEffect(bound, settings.zoom, mirror, classic, requestedHeight, fps, beauty) {
        val current = bound ?: return@LaunchedEffect
        val info = current.cameraInfo.zoomState.value ?: return@LaunchedEffect
        val value = settings.zoom.coerceIn(info.minZoomRatio, info.maxZoomRatio)
        settings.zoom = value
        val result = current.cameraControl.setZoomRatio(value)
        result.addListener({
            if (bound === current && settings.zoom == value && runCatching { result.get() }.isFailure) {
                settings.zoom = current.cameraInfo.zoomState.value?.zoomRatio ?: 1f
            }
        }, ContextCompat.getMainExecutor(activity))
    }
    val view = remember { PreviewView(activity).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    DisposableEffect(front, cameraAllowed, mirror, classic, beauty, requestedHeight, fps) {
        bound = null
        resolution = ""
        cameraError = ""
        var effect: Media3Effect? = null
        capture = null
        var active = true
        var provider: ProcessCameraProvider? = null
        if (cameraAllowed) {
            val future = ProcessCameraProvider.getInstance(activity)
            future.addListener({
                if (!active) return@addListener
                try {
                    val cameras = future.get()
                    provider = cameras
                    val lens = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                    check(cameras.hasCamera(lens)) { "当前镜头不可用，请切换镜头" }
                    val aspect = if (classic) AspectRatio.RATIO_4_3 else AspectRatio.RATIO_16_9
                    val info = cameras.getCameraInfo(lens)
                    val supported = Recorder.getVideoCapabilities(info).getSupportedQualities(DynamicRange.SDR)
                    val heights = qualityChoices.filterValues { it in supported }
                    val ranges = info.supportedFrameRateRanges
                    settings.heights = heights.keys.toList()
                    settings.rates = listOf(24, 30, 60).filter { rate -> ranges.any { it.contains(rate) } }
                    val selected = captureHeight(requestedHeight, settings.heights)
                    val order = listOfNotNull(qualityChoices[selected], Quality.FHD, Quality.HD, Quality.SD).distinct()
                    val quality = QualitySelector.fromOrderedList(order, FallbackStrategy.lowerQualityOrHigherThan(Quality.HD))
                    if (fps > 0 && fps !in settings.rates) {
                        settings.chooseRate(0)
                        settings.message = "此镜头不支持所选帧率，已切换自动"
                        return@addListener
                    }
                    if (beauty != 0) {
                        effect = Media3Effect(activity.applicationContext,
                            CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE,
                            ContextCompat.getMainExecutor(activity)) {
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
                        val video = VideoCapture.Builder(recorder).apply {
                                if (fps > 0) setTargetFrameRate(Range(fps, fps))
                            }.setMirrorMode(
                            if (mirror) MirrorMode.MIRROR_MODE_ON_FRONT_ONLY else MirrorMode.MIRROR_MODE_OFF
                        ).build()
                        val group = UseCaseGroup.Builder().addUseCase(preview).addUseCase(video)
                        effect?.let { group.addEffect(it) }
                        bound = cameras.bindToLifecycle(activity, lens, group.build())
                        val size = video.resolutionInfo?.resolution
                        if (size != null) {
                            val long = maxOf(size.width, size.height)
                            val short = minOf(size.width, size.height)
                            ratio = long.toFloat() / short
                            resolution = "当前画面  $long × $short"
                            if (requestedHeight != 0 && selected != requestedHeight) {
                                settings.message = "该镜头暂用 $long × $short"
                            }
                        } else ratio = if (classic) 4f / 3f else 16f / 9f
                        capture = video
                    }
                    try {
                        bind(true)
                    } catch (invalid: IllegalArgumentException) {
                        cameras.unbindAll()
                        if (fps > 0) {
                            settings.chooseRate(0)
                            settings.message = "当前画面组合不支持所选帧率，已恢复自动"
                            return@addListener
                        }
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
            }, ContextCompat.getMainExecutor(activity))
        }
        onDispose {
            active = false
            provider?.unbindAll()
            effect?.close()
        }
    }


    return CameraSession(bound, capture, view, ratio, resolution, cameraError)
}
