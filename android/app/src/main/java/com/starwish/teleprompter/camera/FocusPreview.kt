package com.starwish.teleprompter.camera

import androidx.camera.core.FocusMeteringAction
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.starwish.teleprompter.ui.IcePalette
import com.starwish.teleprompter.ui.readingGlass
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

@Composable
internal fun FocusPreview(session: CameraSession, portrait: Boolean, flip: Boolean, modifier: Modifier) {
    val view = session.preview
    val camera = session.camera
    var point by remember(camera, flip, portrait) { mutableStateOf<Offset?>(null) }
    var feedback by remember(camera, flip, portrait) { mutableStateOf("") }
    LaunchedEffect(point) {
        if (point != null) {
            delay(1500)
            point = null
            feedback = ""
        }
    }
    Box(modifier.aspectRatio(if (portrait) 1f / session.ratio else session.ratio)) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize().graphicsLayer {
            scaleX = if (flip) -1f else 1f
        })
        // A separate hit layer avoids PreviewView consuming the taps. Prompt drags are above it.
        Canvas(Modifier.matchParentSize().pointerInput(camera, flip) {
            if (camera == null) return@pointerInput
            detectTapGestures { tap ->
                point = tap
                feedback = ""
                val x = focusX(tap.x, size.width, flip)
                val target = view.meteringPointFactory.createPoint(x, tap.y)
                val action = FocusMeteringAction.Builder(target, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                    .setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                if (!camera.cameraInfo.isFocusMeteringSupported(action)) {
                    feedback = "当前镜头不支持点按对焦"
                    return@detectTapGestures
                }
                runCatching {
                    val task = camera.cameraControl.startFocusAndMetering(action)
                    task.addListener({
                        if (point == tap) {
                            feedback = if (runCatching { task.get().isFocusSuccessful }.getOrDefault(false))
                                "已对焦" else "未锁定焦点"
                        }
                    }, androidx.core.content.ContextCompat.getMainExecutor(view.context))
                }.onFailure { feedback = "暂时无法对焦" }
            }
        }) {
            point?.let { drawCircle(Color(IcePalette.ICE), 28.dp.toPx(), it, style = Stroke(2.dp.toPx())) }
        }
        if (feedback.isNotBlank()) Text(feedback, Modifier.align(Alignment.Center)
            .readingGlass(14).padding(9.dp), color = Color.White)
    }
}
