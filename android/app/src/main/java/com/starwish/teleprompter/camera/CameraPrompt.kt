package com.starwish.teleprompter.camera

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import com.starwish.teleprompter.R
import com.starwish.teleprompter.overlay.ReadingSurface
import com.starwish.teleprompter.overlay.followStep
import com.starwish.teleprompter.ui.IcePalette
import com.starwish.teleprompter.ui.PromptBounds
import com.starwish.teleprompter.ui.PromptMode
import com.starwish.teleprompter.ui.readingGlass

/** A read-only view on top of PreviewView. CameraX never receives the prompter surface. */
@android.annotation.SuppressLint("ViewConstructor")
private class CameraText(context: Context, script: String) : View(context) {
    private val page = ReadingSurface(script, resources.displayMetrics).apply { marking = 1 }
    private var offset = 0
    private var font = 0
    private var guide = 30
    private var target = 0f
    private var lastFrame = 0L

    fun update(position: Int, size: Int, line: Int) {
        if (position == offset && size == font && line == guide) return
        val snap = position < offset || font != size || guide != line
        offset = position
        font = size
        guide = line
        if (snap) reflow() else follow(false)
    }

    private fun reflow() {
        if (width <= 0 || height <= 0 || font == 0) return
        page.layout(width, height, font, guide)
        follow(true)
    }

    private fun follow(snap: Boolean) {
        target = page.reveal(offset, snap)
        if (snap) lastFrame = 0L
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = reflow()

    override fun onDraw(canvas: Canvas) {
        if (page.y != target) {
            val now = SystemClock.uptimeMillis()
            page.y = followStep(page.y, target, if (lastFrame == 0L) .016f else (now - lastFrame) / 1000f)
            lastFrame = now
            if (page.y != target) postInvalidateOnAnimation()
        }
        if (page.y == target) lastFrame = 0
        page.draw(canvas)
    }
}

@Composable
internal fun CameraPrompt(
    studio: Studio, mode: PromptMode, prefs: SharedPreferences, font: Int, guide: Int,
    onGuide: () -> Unit, onFont: (Int) -> Unit, reset: Int, landscape: Boolean, modifier: Modifier
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        if (w == 0 || h == 0) return@BoxWithConstraints
        val minW = with(density) { 254.dp.roundToPx() }
        val minH = with(density) { 102.dp.roundToPx() }
        val lyrics = mode == PromptMode.LYRICS
        val key = (if (landscape) "wide" else "tall") + if (lyrics) "Lyrics" else ""
        val defaultW = minOf((w * .92f).toInt().coerceAtLeast(minW), w, with(density) { 580.dp.roundToPx() })
        val defaultH = with(density) { (if (lyrics) 82 else 230).dp.roundToPx() }
        var frame by remember(w, h, key, reset) {
            val savedW = prefs.getInt(key + "W", defaultW)
            mutableStateOf(PromptBounds(
                prefs.getInt(key + "X", (w - savedW) / 2), prefs.getInt(key + "Y", 0),
                savedW, if (lyrics) defaultH else prefs.getInt(key + "H", defaultH)
            ).fit(w, h, minW, if (lyrics) defaultH else minH))
        }
        fun save() = prefs.edit {
            putInt(key + "W", frame.width); putInt(key + "H", frame.height)
            putInt(key + "X", frame.x); putInt(key + "Y", frame.y)
        }
        fun Modifier.drag(resize: Boolean) = pointerInput(w, h, key, reset, resize) {
            var origin = frame
            var dx = 0f
            var dy = 0f
            detectDragGestures(
                onDragStart = { origin = frame; dx = 0f; dy = 0f },
                onDragCancel = { frame = origin },
                onDragEnd = { save() }
            ) { change, delta ->
                change.consume()
                dx += delta.x
                dy += delta.y
                frame = if (resize) origin.resize(dx, dy, w, h, minW, minH)
                else origin.copy(x = origin.x + dx.toInt(), y = origin.y + dy.toInt()).fit(w, h, minW, if (lyrics) defaultH else minH)
            }
        }
        Column(Modifier.absoluteOffset { IntOffset(frame.x, frame.y) }
            .size(with(density) { frame.width.toDp() }, with(density) { frame.height.toDp() }).readingGlass(22)) {
            val script = studio.script
            key(script) {
                AndroidView(factory = { CameraText(it, script) },
                    update = { it.update(studio.offset, if (lyrics) font.coerceIn(17, 22) else font, if (lyrics) 40 else guide) },
                    modifier = Modifier.fillMaxWidth().weight(1f).drag(false))
            }
            if (mode == PromptMode.STANDARD) Row(Modifier.fillMaxWidth().height(42.dp).padding(start = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).fillMaxHeight().drag(false), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_grip), "拖动提词框", tint = Color(IcePalette.ICE))
                    Text(studio.heard.ifBlank { "拖动移位" }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontSize = 12.sp, color = Color(IcePalette.MIST))
                }
                TextButton(onClick = onGuide, contentPadding = PaddingValues(0.dp)) { Text("线 $guide%", fontSize = 12.sp) }
                TextButton(enabled = font > 16, onClick = { onFont(font - 2) }, modifier = Modifier.width(40.dp),
                    contentPadding = PaddingValues(0.dp)) { Text("A−") }
                TextButton(enabled = font < 38, onClick = { onFont(font + 2) }, modifier = Modifier.width(40.dp),
                    contentPadding = PaddingValues(0.dp)) { Text("A+") }
                Box(Modifier.size(44.dp).drag(true), contentAlignment = Alignment.Center) {
                    Icon(painterResource(R.drawable.ic_resize), "拖动调整提词框宽高", tint = Color(IcePalette.ICE))
                }
            }
        }
    }
}
