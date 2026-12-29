package com.starwish.teleprompter

import androidx.core.content.edit
import androidx.core.view.WindowCompat
import android.content.Intent
import android.os.Bundle
import com.starwish.teleprompter.overlay.OverlayLaunchActivity
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.unit.IntOffset
import com.kyant.backdrop.Backdrop
import com.starwish.teleprompter.ui.IcePalette
import com.starwish.teleprompter.ui.StudioCanvas
import com.starwish.teleprompter.ui.pressFeedback
import com.starwish.teleprompter.ui.studioLens
import kotlin.math.roundToInt
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.starwish.teleprompter.camera.CameraActivity
import com.starwish.teleprompter.data.*
import com.starwish.teleprompter.importer.ScriptImporter
import com.starwish.teleprompter.overlay.PromptOverlayService
import com.starwish.teleprompter.overlay.VoiceOverlayAccessibilityService
import android.provider.Settings
import kotlinx.coroutines.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightNavigationBars = true
        setContent {
            StudioTheme { PrompterHome(this@MainActivity) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PrompterHome(activity: ComponentActivity) {
    val dao = remember { ScriptDatabase.get(activity).scripts() }
    val scope = rememberCoroutineScope()
    val prefs = remember { activity.getSharedPreferences("editor", Context.MODE_PRIVATE) }
    var voice by remember { mutableStateOf(prefs.getBoolean("voice", true)) }
    var font by remember { mutableIntStateOf(prefs.getInt("font", 18)) }
    val name = stringResource(R.string.app_name)
    var draft by remember { mutableStateOf(newScript("我的第一段口播", "大家好，欢迎使用$name。\n\n试着读出这段话，看看文字怎样跟着你的声音往前走。\n\n现在，停两秒，慢慢吸一口气。\n\n准备好了吗？我们继续。说快一点，或者放慢速度，都可以按照自己的节奏来。")) }
    var dirty by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var library by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("试读稿 · 仅本机保存") }

    suspend fun save() {
        val saved = draft.copy(title = draft.title.trim().ifEmpty { "未命名文稿" }, updatedAt = System.currentTimeMillis())
        dao.save(saved)
        draft = saved
        dirty = false
        notice = "已保存到本机"
    }
    fun runAction(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice = e.message ?: "操作失败，请重试"
            } finally {
                busy = false
            }
        }
    }
    LaunchedEffect(dao) {
        try {
            dao.latest()?.let { draft = it; notice = "已恢复最近的稿件" }
        } catch (_: Exception) {
            notice = "读取稿件失败，请检查存储空间"
        } finally {
            busy = false
        }
    }
    LaunchedEffect(draft, dirty, busy) {
        if (!dirty || busy) return@LaunchedEffect
        delay(900)
        val snapshot = draft
        try {
            dao.save(snapshot.copy(title = snapshot.title.trim().ifEmpty { "未命名文稿" }, updatedAt = System.currentTimeMillis()))
            if (snapshot == draft) {
                dirty = false
                notice = "已自动保存"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            notice = "保存失败，请检查剩余空间"
        }
    }
    BackHandler(enabled = dirty || busy) {
        if (!busy) runAction { save(); activity.finish() }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runAction {
            val imported = withContext(Dispatchers.IO) { ScriptImporter.read(activity, uri) }
            val separate = newScript(imported.title, imported.text)
            if (dirty) save()
            draft = separate
            dirty = true
            save()
            notice = "已作为新稿导入，原稿保留"
        }
    }

    if (library) {
        val scripts by remember(dao) { dao.observeAll() }.collectAsState(initial = emptyList())
        var keyword by remember { mutableStateOf("") }
        val matches = scripts.filter { it.title.contains(keyword.trim(), ignoreCase = true) }
        ModalBottomSheet(onDismissRequest = { library = false }, containerColor = Color.White) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp).imePadding()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("稿件库", fontWeight = FontWeight.Bold, fontSize = 24.sp, modifier = Modifier.weight(1f))
                    Text("${scripts.size} 篇", color = Muted, fontSize = 14.sp)
                }
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(keyword, { keyword = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("搜索标题") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    shape = RoundedCornerShape(18.dp))
                if (matches.isEmpty()) Text(if (scripts.isEmpty()) "还没有保存的稿件" else "没有匹配的稿件",
                    Modifier.padding(vertical = 30.dp), color = Muted)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 430.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                    items(matches, key = { it.id }) { item ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(if (draft.id == item.id) Color(IcePalette.MIST) else Color.Transparent).clickable {
                            library = false
                            runAction {
                                draft = dao.find(item.id) ?: error("未找到稿件")
                                dirty = false
                                notice = "已打开本机稿件"
                            }
                        }.padding(horizontal = 12.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.AutoMirrored.Outlined.Article, null, tint = Accent)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(item.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${item.size} 字", color = Muted, fontSize = 13.sp)
                            }
                            if (draft.id == item.id) Icon(Icons.Outlined.CheckCircle, "当前稿件", tint = Accent)
                        }
                    }
                }
            }
        }
    }
    Editor(draft, busy, notice, voice, font,
        edit = { updated ->
            if (updated.text.length > MAX_SCRIPT_CHARS) notice = "超过 10 万字，请分篇编辑"
            else {
                draft = updated
                dirty = true
                notice = "编辑中…"
            }
        },
        setVoice = { voice = it; prefs.edit { putBoolean("voice", it) } },
        setFont = { font = it; prefs.edit { putInt("font", it) } },
        action = { command ->
            runAction {
                if (dirty || command in listOf(Action.SAVE, Action.FLOAT, Action.CAMERA)) save()
                when (command) {
                    Action.LIBRARY -> library = true
                    Action.NEW -> { draft = newScript(); notice = "新稿件" }
                    Action.IMPORT -> picker.launch(arrayOf("*/*"))
                    Action.ACCESS -> {
                        val host = VoiceOverlayAccessibilityService.current
                        if (host != null) {
                            host.stopOverlay?.invoke()
                            host.disableSelf()
                        } else {
                            voice = true
                            prefs.edit { putBoolean("voice", true) }
                            activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                    }
                    Action.FLOAT -> activity.startActivity(OverlayLaunchActivity.intent(activity, draft.id, voice))
                    Action.CAMERA -> {
                        activity.stopService(Intent(activity, PromptOverlayService::class.java))
                        activity.startActivity(Intent(activity, CameraActivity::class.java).putExtra(CameraActivity.SCRIPT_ID, draft.id))
                    }
                    Action.SAVE -> Unit
                }
            }
        })
}

private val Accent = Color(IcePalette.ACCENT)
private val Ink = Color(IcePalette.NAVY)
private val Muted = Color(0xFF49647D)
private val Paper = Color(IcePalette.SNOW)
private enum class Action { LIBRARY, NEW, IMPORT, SAVE, FLOAT, CAMERA, ACCESS }

@Composable
private fun StudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(
        primary = Accent, background = Paper, onBackground = Ink, surface = Color.White,
        onSurface = Ink, primaryContainer = Color(IcePalette.ICE), onPrimaryContainer = Ink,
        secondaryContainer = Color(IcePalette.MIST), onSecondaryContainer = Ink,
        surfaceVariant = Paper, onSurfaceVariant = Muted, outline = Color(0xFF92ADC5),
        error = Color(IcePalette.DEEP)
    ), content = content)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Editor(
    draft: ScriptEntity, busy: Boolean, notice: String, voice: Boolean, font: Int,
    edit: (ScriptEntity) -> Unit, setVoice: (Boolean) -> Unit, setFont: (Int) -> Unit, action: (Action) -> Unit
) {
    val keyboard = WindowInsets.isImeVisible
    val focus = LocalFocusManager.current
    val ready = !busy && draft.text.isNotBlank()
    val count = remember(draft.text) { draft.text.count { !it.isWhitespace() } }
    val duration = (count * 60 + 239) / 240
    val estimate = if (duration < 60) "约 $duration 秒" else "约 ${duration / 60} 分 ${duration % 60} 秒"
    fun doAction(command: Action) { focus.clearFocus(); action(command) }
    val connected = VoiceOverlayAccessibilityService.connected
    var showAccess by remember { mutableStateOf(false) }
    if (showAccess) {
        AlertDialog(onDismissRequest = { showAccess = false },
            title = { Text(if (connected) "已连接无障碍语音悬浮" else "无障碍语音悬浮 · 实验功能") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.access_voice_description))
                    Spacer(Modifier.height(12.dp))
                    Text(if (connected) "选择「语音跟随」再点「开启悬浮」。关闭服务会结束当前增强悬浮，下次使用普通模式。"
                        else "在系统设置中找到「${stringResource(R.string.access_voice_name)}」并手动开启。返回后点「开启悬浮」。")
                    Spacer(Modifier.height(12.dp))
                    Text("有些相机仍会独占麦克风。正式拍摄前，请先试录并回放，确认视频有人声。", color = Muted)
                }
            },
            confirmButton = {
                TextButton(onClick = { showAccess = false; doAction(Action.ACCESS) }) {
                    Text(if (connected) "关闭服务" else "同意并前往设置")
                }
            },
            dismissButton = { TextButton(onClick = { showAccess = false }) { Text(if (connected) "知道了" else "取消") } })
    }
    StudioCanvas(Paper) { source ->
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
            contentAlignment = Alignment.TopCenter) {
            val compact = maxHeight < 510.dp
            val wide = compact && maxWidth >= 630.dp
            val narrow = maxWidth < 360.dp
            Column(Modifier.widthIn(max = 860.dp).fillMaxSize().padding(horizontal = if (narrow) 12.dp else 16.dp)) {
                Row(Modifier.fillMaxWidth().height(if (compact) 48.dp else 68.dp), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.ic_starwish), null, Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)))
                    Text(stringResource(R.string.app_name), Modifier.padding(start = 10.dp).weight(1f), fontSize = if (narrow) 18.sp else 21.sp,
                        fontWeight = FontWeight.Bold, color = Ink, maxLines = 1)
                    if (keyboard) {
                        TextButton(enabled = !busy, onClick = { doAction(Action.SAVE) }) { Text("完成") }
                    } else {
                        if (compact) TextButton(enabled = !busy, onClick = { showAccess = true },
                            contentPadding = PaddingValues(horizontal = 5.dp)) { Text(if (connected) "增强已连" else "增强收音") }
                        TextButton(enabled = !busy, onClick = { doAction(Action.LIBRARY) }) {
                            Icon(Icons.Outlined.FolderOpen, if (narrow) "稿件库" else null, Modifier.size(21.dp))
                            if (!narrow) Text("  稿件库", fontWeight = FontWeight.SemiBold)
                        }
                        IconButton(enabled = !busy, onClick = { doAction(Action.NEW) }) {
                            Icon(Icons.Outlined.Add, "新建稿件", Modifier.size(36.dp).background(Accent, RoundedCornerShape(50)).padding(7.dp), tint = Color.White)
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                val sheet = RoundedCornerShape(if (compact) 18.dp else 26.dp)
                Column(Modifier.weight(1f).fillMaxWidth().shadow(9.dp, sheet, ambientColor = Color(0x30234D78),
                    spotColor = Color(0x30234D78)).background(Color(0xF7FFFFFF), sheet).border(1.dp, Color.White, sheet)
                    .padding(horizontal = 18.dp, vertical = if (compact) 2.dp else 7.dp)) {
                    if (!compact || !keyboard) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            val warning = notice.contains("失败") || notice.startsWith("超过") || notice.contains("不支持")
                            if (!narrow) {
                                Icon(when {
                                    warning -> Icons.Outlined.ErrorOutline
                                    notice == "编辑中…" -> Icons.Outlined.Edit
                                    notice.contains("保存") && !notice.startsWith("试读稿") -> Icons.Outlined.CheckCircle
                                    else -> Icons.Outlined.Description
                                }, null, Modifier.size(15.dp), tint = if (warning) Color(IcePalette.DEEP) else Accent)
                                Spacer(Modifier.width(5.dp))
                            }
                            Text(notice, Modifier.weight(1f), color = if (warning) Color(IcePalette.DEEP) else Muted,
                                fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { doAction(Action.IMPORT) }, enabled = !busy, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Icon(Icons.Outlined.FileDownload, null, Modifier.size(17.dp))
                                Text(" 导入")
                            }
                            TextButton(onClick = { doAction(Action.SAVE) }, enabled = !busy, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                Icon(Icons.Outlined.Save, null, Modifier.size(17.dp))
                                Text(" 保存")
                            }
                        }
                    }
                    key(draft.id) {
                        BasicTextField(draft.title, { edit(draft.copy(title = it.take(60))) },
                            Modifier.fillMaxWidth().semantics { contentDescription = "稿件标题" }
                                .padding(vertical = if (compact) 3.dp else 7.dp),
                            enabled = !busy, singleLine = true, cursorBrush = SolidColor(Accent),
                            textStyle = TextStyle(color = Ink, fontWeight = FontWeight.Bold, fontSize = if (compact) 20.sp else 26.sp),
                            decorationBox = { input ->
                                Box { if (draft.title.isEmpty()) Text("输入稿件标题", color = Muted, fontSize = 20.sp); input() }
                            })
                        if (!compact) Spacer(Modifier.height(10.dp))
                        BasicTextField(draft.text, { edit(draft.copy(text = it)) }, Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = "稿件正文" },
                            enabled = !busy, cursorBrush = SolidColor(Accent),
                            textStyle = TextStyle(color = Color(0xFF203B55), fontSize = font.sp, lineHeight = (font * 1.68).sp),
                            decorationBox = { input ->
                                Box(Modifier.fillMaxSize()) {
                                    if (draft.text.isEmpty()) Text("在这里写下或粘贴正文…", color = Muted, fontSize = font.sp)
                                    input()
                                }
                            })
                    }
                    if (!compact) {
                        HorizontalDivider(color = Color(0xFFE1EDF8))
                        Row(Modifier.fillMaxWidth().height(46.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (!narrow) {
                                Icon(Icons.Outlined.Schedule, null, Modifier.size(16.dp), tint = Muted)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text("$count 字  ·  $estimate", Modifier.weight(1f), color = Muted, fontSize = 12.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { setFont(font - 1) }, enabled = font > 14) { Icon(Icons.Outlined.TextDecrease, "减小正文字号") }
                            Text(font.toString(), fontSize = 13.sp, color = Muted)
                            IconButton(onClick = { setFont(font + 1) }, enabled = font < 28) { Icon(Icons.Outlined.TextIncrease, "增大正文字号") }
                        }
                    }
                }
                if (!keyboard) {
                    val open = { doAction(Action.FLOAT) }
                    val record = { doAction(Action.CAMERA) }
                    if (wide) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Modes(source, voice, setVoice, Modifier.weight(.88f))
                            LaunchActions(source, ready, true, open, record, Modifier.weight(1.2f))
                        }
                    } else {
                        Spacer(Modifier.height(if (compact) 4.dp else 14.dp))
                        Modes(source, voice, setVoice, Modifier.fillMaxWidth())
                        if (!compact) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (!voice) "匀速滚动，无需麦克风" else if (connected) "已连接 · 同时收音需试录" else "与相机同时收音？",
                                color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 6.dp).weight(1f))
                            TextButton(enabled = !busy, onClick = { showAccess = true }) {
                                Icon(if (connected) Icons.Outlined.CheckCircle else Icons.Outlined.GraphicEq, null, Modifier.size(16.dp))
                                Text(" 无障碍语音悬浮", fontSize = 13.sp)
                            }
                        }
                        else Spacer(Modifier.height(5.dp))
                        LaunchActions(source, ready, compact, open, record, Modifier.fillMaxWidth())
                        Spacer(Modifier.height(if (compact) 4.dp else 14.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Modes(source: Backdrop?, voice: Boolean, setVoice: (Boolean) -> Unit, modifier: Modifier) {
    val capsule = RoundedCornerShape(50)
    val slide by animateFloatAsState(if (voice) 0f else 1f,
        spring(dampingRatio = .84f, stiffness = 420f), label = "悬浮模式")
    BoxWithConstraints(modifier.selectableGroup().background(Color(0x14103658), capsule)
        .border(1.dp, Color(0xA8FFFFFF), capsule).padding(4.dp)) {
        val travel = constraints.maxWidth / 2f
        Box(Modifier.fillMaxWidth(.5f).height(44.dp)
            .offset { IntOffset((slide.coerceIn(0f, 1f) * travel).roundToInt(), 0) }
            .studioLens(source))
        Row(Modifier.fillMaxWidth()) {
            listOf(true, false).forEach { mode ->
                val selected = mode == voice
                val tint = if (selected) Accent else Color(0xFF354F69)
                Row(Modifier.weight(1f).height(44.dp).clip(capsule)
                    .selectable(selected, role = Role.RadioButton, onClick = { setVoice(mode) }),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Icon(if (mode) Icons.Outlined.GraphicEq else Icons.Outlined.Speed, null, Modifier.size(19.dp), tint = tint)
                    Spacer(Modifier.width(6.dp))
                    Text(if (mode) "语音跟随" else "匀速滚动", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        color = tint, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun LaunchActions(source: Backdrop?, ready: Boolean, compact: Boolean, open: () -> Unit, record: () -> Unit, modifier: Modifier) {
    val capsule = RoundedCornerShape(50)
    val height = if (compact) 48.dp else 56.dp
    val floatTouch = remember { MutableInteractionSource() }
    val cameraTouch = remember { MutableInteractionSource() }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = open, enabled = ready, shape = capsule, interactionSource = floatTouch,
            modifier = Modifier.weight(1.14f).height(height).pressFeedback(floatTouch)
                .then(if (ready) Modifier.studioLens(source, primary = true) else Modifier),
            colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Ink),
            contentPadding = PaddingValues(4.dp)) {
            Icon(Icons.Outlined.PictureInPictureAlt, null, Modifier.size(21.dp))
            Text("  开启悬浮", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        FilledTonalButton(onClick = record, enabled = ready, shape = capsule, interactionSource = cameraTouch,
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color.Transparent, contentColor = Ink),
            modifier = Modifier.weight(1f).height(height).pressFeedback(cameraTouch)
                .then(if (ready) Modifier.studioLens(source) else Modifier),
            contentPadding = PaddingValues(4.dp)) {
            Icon(Icons.Outlined.Videocam, null, Modifier.size(21.dp))
            Text(" 语音拍摄", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Preview(widthDp = 380, heightDp = 810, showBackground = true)
@Preview(widthDp = 720, heightDp = 350, showBackground = true)
@Composable
private fun EditorPreview() {
    StudioTheme {
        Editor(newScript("第一条口播", "大家好，欢迎使用${stringResource(R.string.app_name)}。\n\n停下来，喝一口水，再接着读。准备好了吗？现在就开始吧。"),
            false, "已自动保存", true, 18, {}, {}, {}, {})
    }
}
