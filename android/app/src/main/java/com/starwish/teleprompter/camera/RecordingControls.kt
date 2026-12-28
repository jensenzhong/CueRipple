package com.starwish.teleprompter.camera

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starwish.teleprompter.speech.MicInput
import com.starwish.teleprompter.ui.IcePalette
import com.starwish.teleprompter.ui.readingGlass
import kotlin.math.sqrt

@Composable
internal fun InputStrip(studio: Studio, options: CaptureOptions) {
    val level = studio.meter
    val peak = (level?.peak ?: 0f) * options.volume / 100f
    val label = when (level?.input) {
        MicInput.SILENCED -> "系统静音 · 请检查"
        MicInput.NO_SIGNAL -> "没有声音 · 请检查"
        MicInput.SIGNAL -> when {
            peak > 1f -> "声音过大 · 建议调低音量"
            level.builtIn -> "手机麦克风 · ${level.rate / 1000} kHz"
            else -> "系统输入 · ${level.rate / 1000} kHz"
        }
        else -> "检测收音中"
    }
    Row(Modifier.readingGlass(16).padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.MicNone, null, Modifier.size(16.dp), tint = Color(IcePalette.ICE))
        Text(label, Modifier.padding(horizontal = 6.dp), fontSize = 12.sp, color = Color.White)
        LinearProgressIndicator(progress = { sqrt(peak.coerceAtMost(1f)) }, modifier = Modifier.width(76.dp),
            color = Color(IcePalette.ICE), trackColor = Color.White.copy(alpha = .22f))
    }
    if (studio.phase == Phase.PRACTICE) Box(Modifier.readingGlass(18)) { VolumeRow(options) }
}

@Composable
internal fun RecordingControls(
    studio: Studio, idle: Boolean, videoReady: Boolean, short: Boolean, delay: Int,
    request: (Boolean) -> Unit, replay: () -> Unit
) {
    when (studio.phase) {
        Phase.LOADING, Phase.SAVING ->
            LinearProgressIndicator(Modifier.fillMaxWidth(.6f).padding(vertical = 18.dp))
        Phase.COUNTDOWN, Phase.STARTING -> OutlinedButton(onClick = studio::stop) { Text("取消") }
        Phase.PRACTICE -> FilledTonalButton(onClick = studio::stop) { Text("结束试读") }
        Phase.RECORDING -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            OutlinedButton(onClick = studio::pauseSegment) {
                Icon(Icons.Outlined.Pause, null)
                Text(" 分段保存")
            }
            Button(onClick = studio::stop) {
                Icon(Icons.Outlined.Stop, null)
                Text(" 结束录制")
            }
        }
        Phase.FAILED -> Unit
        Phase.IDLE -> if (studio.canRetry) {
            Button(onClick = studio::retry) { Text("重试保存") }
        } else {
            val next = studio.segment.number
            val resume = next > 1
            val label = if (resume) "续录第${next}段" else if (delay > 0) "${delay} 秒后开拍" else "开始录制"
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = idle, onClick = {
                    if (resume) studio.finishSeries() else request(false)
                }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) {
                    Icon(if (resume) Icons.Outlined.RestartAlt else Icons.Outlined.MicNone, null)
                    Text(if (resume) " 从头开始" else " 试读", maxLines = 1)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val color = if (idle && videoReady) Color(IcePalette.ICE) else Color(0xFF75869A)
                    IconButton(enabled = idle && videoReady, onClick = { request(true) },
                        modifier = Modifier.semantics { contentDescription = label }
                            .size(if (short) 52.dp else 68.dp).border(3.dp, Color.White, CircleShape)) {
                        Box(Modifier.fillMaxSize().padding(7.dp).background(color, CircleShape),
                            contentAlignment = Alignment.Center) {
                            if (resume) Icon(Icons.Outlined.PlayArrow, null, tint = Color(IcePalette.NAVY))
                            else if (delay > 0) Text("${delay}s", color = Color(IcePalette.NAVY), fontSize = 13.sp)
                        }
                    }
                    if (!short) Text(label, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
                TextButton(enabled = idle && studio.savedUri != null, modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(0.dp), onClick = replay) {
                    Icon(Icons.Outlined.PlayCircleOutline, null)
                    Text(" 回看")
                }
            }
        }
    }
}
