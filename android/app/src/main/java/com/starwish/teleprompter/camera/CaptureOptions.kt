package com.starwish.teleprompter.camera

import android.content.SharedPreferences
import androidx.camera.core.Camera
import androidx.camera.core.ZoomState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.Observer
import com.starwish.teleprompter.ui.IcePalette
import com.starwish.teleprompter.ui.readingGlass
import java.util.Locale

internal class CaptureOptions(private val prefs: SharedPreferences) {
    var mirror by mutableStateOf(prefs.getBoolean("mirror", true))
        private set
    var beauty by mutableIntStateOf(prefs.getInt("beauty", 0).coerceIn(0, 2))
        private set
    var classic by mutableStateOf(prefs.getBoolean("classic", false))
        private set
    var heights by mutableStateOf(emptyList<Int>())
    var rates by mutableStateOf(emptyList<Int>())
    var height by mutableIntStateOf(prefs.getInt("height", if (prefs.getBoolean("hd", false)) 720 else 1080))
        private set
    var fps by mutableIntStateOf(prefs.getInt("fps", 0))
        private set
    var countdown by mutableIntStateOf(prefs.getInt("countdown", 0))
        private set
    var volume by mutableIntStateOf(prefs.getInt("volume", 100).coerceIn(50, 150))
        private set
    var reset by mutableIntStateOf(0)
        private set
    var zoom by mutableFloatStateOf(1f)
    var message by mutableStateOf("")

    fun toggleMirror() { mirror = !mirror; prefs.edit { putBoolean("mirror", mirror) } }
    fun setBeautyLevel(level: Int) { beauty = level; prefs.edit { putInt("beauty", level) } }
    fun setClassicFrame(value: Boolean) { classic = value; prefs.edit { putBoolean("classic", value) } }
    fun chooseHeight(value: Int) { height = value; prefs.edit { putInt("height", value) } }
    fun chooseRate(value: Int) { fps = value; prefs.edit { putInt("fps", value) } }
    fun chooseDelay(value: Int) { countdown = value; prefs.edit { putInt("countdown", value) } }
    fun chooseVolume(value: Int) { volume = value; prefs.edit { putInt("volume", value) } }
    fun resetPrompt() {
        prefs.edit {
            for (key in listOf("wide", "tall", "wideLyrics", "tallLyrics")) for (axis in "XYWH") remove(key + axis)
        }
        reset++
    }
}

@Composable
internal fun CameraControls(
    options: CaptureOptions, camera: Camera?, owner: LifecycleOwner, front: Boolean,
    active: Boolean, enabled: Boolean, resolution: String, portrait: Boolean
) {
    var zoomOpen by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var zoomState by remember(camera) { mutableStateOf(camera?.cameraInfo?.zoomState?.value) }
    DisposableEffect(camera) {
        val source = camera?.cameraInfo?.zoomState
        val observer = Observer<ZoomState> { zoomState = it }
        source?.observe(owner, observer)
        onDispose { source?.removeObserver(observer) }
    }
    val range = zoomState
    val canZoom = range != null && range.maxZoomRatio > range.minZoomRatio
    val colors = SliderDefaults.colors(thumbColor = Color(IcePalette.ICE), activeTrackColor = Color(IcePalette.ICE))
    Column(Modifier.widthIn(max = 440.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (zoomOpen && range != null && canZoom) {
            Slider(value = options.zoom.coerceIn(range.minZoomRatio, range.maxZoomRatio),
                onValueChange = { options.zoom = it }, valueRange = range.minZoomRatio..range.maxZoomRatio,
                colors = colors, modifier = Modifier.readingGlass(20).padding(horizontal = 16.dp))
        }
        Row(Modifier.width(if (enabled) 440.dp else 76.dp).readingGlass(22).height(42.dp),
            verticalAlignment = Alignment.CenterVertically) {
            @Composable fun RowScope.control(label: String, available: Boolean, action: () -> Unit) {
                TextButton(onClick = action, enabled = available, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(0.dp)) {
                    Text(label, fontSize = 13.sp, maxLines = 1)
                }
            }
            if (enabled && front) control(if (options.mirror) "镜像 开" else "镜像 关", enabled) {
                options.message = ""
                options.toggleMirror()
            }
            if (enabled) control(listOf("美颜 关", "美颜 轻", "美颜 柔")[options.beauty], enabled) {
                options.message = ""
                options.setBeautyLevel((options.beauty + 1) % 3)
            }
            control(String.format(Locale.ROOT, "%.1f×", options.zoom), canZoom && (enabled || active)) {
                zoomOpen = !zoomOpen
            }
            if (enabled) Box(Modifier.weight(1f)) {
                TextButton(enabled = enabled, onClick = { menu = true }, modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(0.dp)) { Text("画面 ▾", fontSize = 13.sp) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    Text(resolution.ifBlank { "拍摄设置" }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = Color(IcePalette.ICE), fontSize = 13.sp)
                    for (classic in listOf(false, true)) {
                        val ratio = if (classic) (if (portrait) "3:4" else "4:3") else (if (portrait) "9:16" else "16:9")
                        DropdownMenuItem(text = { Text(if (classic == options.classic) "✓  $ratio" else ratio) },
                            onClick = { menu = false; options.message = ""; options.setClassicFrame(classic) })
                    }
                    fun done() { menu = false; options.message = "" }
                    ChoiceRow("画质", options.heights.sorted(), captureHeight(options.height, options.heights),
                        { if (it == 2160) "4K" else "${it}p" }) { done(); options.chooseHeight(it) }
                    ChoiceRow("帧率", listOf(0) + options.rates, options.fps,
                        { if (it == 0) "自动" else it.toString() }) { done(); options.chooseRate(it) }
                    ChoiceRow("倒计时", listOf(0, 3, 5, 10), options.countdown,
                        { if (it == 0) "关" else "${it}秒" }) { done(); options.chooseDelay(it) }
                    VolumeRow(options)
                    DropdownMenuItem(text = { Text("恢复 1× 和提词框位置大小") }, onClick = {
                        menu = false
                        zoomOpen = false
                        options.zoom = 1f
                        options.resetPrompt()
                    })
                }
            }
        }
    }
}

@Composable
internal fun VolumeRow(options: CaptureOptions) {
    ChoiceRow("音量", listOf(50, 75, 100, 125, 150), options.volume,
        { if (it == 100) "原音" else "$it%" }, options::chooseVolume)
}

@Composable
private fun ChoiceRow(title: String, values: List<Int>, selected: Int, label: (Int) -> String, select: (Int) -> Unit) {
    if (values.isEmpty()) return
    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.width(48.dp), fontSize = 13.sp)
        for (value in values) TextButton(onClick = { select(value) },
            modifier = Modifier.width(if (values.size > 4) 44.dp else 52.dp), contentPadding = PaddingValues(0.dp),
            colors = ButtonDefaults.textButtonColors(
                containerColor = if (value == selected) Color(IcePalette.ICE) else Color.Transparent,
                contentColor = if (value == selected) Color(IcePalette.NAVY) else Color.White)) {
            Text(label(value), fontSize = 13.sp)
        }
    }
}
