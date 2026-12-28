package com.starwish.teleprompter.overlay

import androidx.core.content.edit
import android.content.Context
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.StateListAnimator
import android.animation.ValueAnimator
import com.starwish.teleprompter.ui.GlassCapsule
import com.starwish.teleprompter.ui.GlassCapsule.Tint
import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.text.Spannable
import android.text.SpannableString
import android.text.style.ImageSpan
import android.graphics.Color
import com.starwish.teleprompter.speech.SpeechPosition
import com.starwish.teleprompter.speech.MicInput
import com.starwish.teleprompter.ui.GlassLevels
import com.starwish.teleprompter.ui.IcePalette
import com.starwish.teleprompter.ui.PromptBounds
import com.starwish.teleprompter.ui.PromptMode
import com.starwish.teleprompter.ui.ReadingGlass
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.*
import android.widget.*
import com.starwish.teleprompter.data.ScriptEntity
import com.starwish.teleprompter.R
import com.starwish.teleprompter.overlay.OverlayPlayback.Mode
import kotlin.math.abs
import kotlin.math.roundToInt

internal class OverlayPanel(
    private val service: PromptOverlayService,
    val script: ScriptEntity,
    voice: Boolean,
    offset: Int,
    access: VoiceOverlayAccessibilityService?
) {
    private val enhanced = access != null
    val playback = OverlayPlayback(script.text.length, voice, offset)
    private val prefs = service.getSharedPreferences("overlay", Context.MODE_PRIVATE)
    private val screen get() = service.resources.displayMetrics
    private val ice = IcePalette.ICE
    private val ink = IcePalette.NAVY
    private val quiet = IcePalette.SNOW
    private var font = prefs.getInt("font", 25)
    private var speed = prefs.getInt("speed", 3)
    private var opacity = prefs.getInt("opacity", 72)
    private var widthDp = prefs.getInt("width", 0)
    private var heightDp = prefs.getInt("height", 216)
    private var guide = prefs.getInt("guide", 30)
    private var mark = prefs.getInt("mark", 0)
    private var automatic = prefs.getBoolean("automatic", true)
    private var spacing = prefs.getInt("spacing", 152)
    private var mode = PromptMode.STANDARD
    private val compact get() = mode != PromptMode.STANDARD
    private val lyrics get() = mode == PromptMode.LYRICS
    private var opened = true
    var speechPosition = SpeechPosition(offset)
        private set
    private var tuning = false
    private var notice = ""
    private var heard = ""
    private var complete = false
    private var lastPercent = -1
    private val lens = ReadingGlass(screen.density)
    private var lightOffset = 0f
    private var settle: ValueAnimator? = null
    private val panel = LinearLayout(service).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10), dp(4), dp(10), dp(9))
        background = lens
        clipToOutline = true
    }
    private val window = GlassWindow(access ?: service, panel)
    private val header = row()
    private val footer = row()
    private val stage = ReadingStage(service, playback, script.text,
        onPause = { pause("已暂停，选好位置后继续") },
        onJump = ::jump,
        onProgress = ::progress,
        onFinish = ::finishReading)
    private val track = FrameLayout(service)
    private val fill = View(service)
    private val title = object : TextView(service) {
        private var x0 = 0f
        private var y0 = 0f
        private var dx = 0
        private var dy = 0
        private var moved = false
        override fun performClick(): Boolean {
            super.performClick()
            toggleFocus()
            return true
        }
        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    settle?.cancel()
                    x0 = event.rawX; y0 = event.rawY; dx = params.x; dy = params.y; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && abs(event.rawX - x0) + abs(event.rawY - y0) < ViewConfiguration.get(context).scaledTouchSlop) return true
                    moved = true
                    params.x = dx + (event.rawX - x0).roundToInt()
                    params.y = dy + (event.rawY - y0).roundToInt()
                    clampPosition()
                    lightOffset = ((event.rawX - x0 + (event.rawY - y0) * .45f) / dp(110)).coerceIn(-1f, 1f)
                    lens.moveLight(lightOffset)
                    updateWindow()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moved) saveFrame()
                    if (!moved && event.actionMasked == MotionEvent.ACTION_UP) performClick()
                    if (lightOffset != 0f) settle = ValueAnimator.ofFloat(lightOffset, 0f).apply {
                        duration = 320
                        addUpdateListener {
                            lightOffset = it.animatedValue as Float
                            lens.moveLight(lightOffset)
                        }
                        start()
                    }
                }
            }
            return true
        }
    }.apply {
        textSize = 13f
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(3), 0, dp(2), 0)
        setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_grip, 0, 0, 0)
        compoundDrawablePadding = dp(5)
        compoundDrawableTintList = ColorStateList.valueOf(0xA9FFFFFF.toInt())
        setShadowLayer(dp(2).toFloat(), 0f, 1f, Color.BLACK)
        setTextColor(quiet)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        isClickable = true
        contentDescription = "拖动移动，点按切换标准或沉浸模式"
    }
    // Forward only pointer motion to the existing title drag logic. A tap restores controls.
    private val lyricTouch = View.OnTouchListener { _, event -> title.onTouchEvent(event) }

    private val params = WindowManager.LayoutParams(
        width(), WindowManager.LayoutParams.WRAP_CONTENT,
        if (enhanced) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = prefs.getInt("frameX", (screen.widthPixels - width) / 2)
        y = prefs.getInt("frameY", dp(68))
    }

    private fun saveFrame() = prefs.edit {
        putInt("width", widthDp)
        putInt("height", heightDp)
        putInt("frameX", params.x)
        putInt("frameY", params.y)
    }

    private val grip = object : ImageView(service) {
        private var downX = 0f
        private var downY = 0f
        private var moved = false
        private lateinit var origin: PromptBounds
        private val slop = ViewConfiguration.get(service).scaledTouchSlop

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    origin = PromptBounds(params.x, params.y, params.width, this@OverlayPanel.height())
                    downX = event.rawX
                    downY = event.rawY
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaX = event.rawX - downX
                    val deltaY = event.rawY - downY
                    if (!moved && abs(deltaX) + abs(deltaY) <= slop) return true
                    moved = true
                    val next = origin.resize(deltaX, deltaY, screen.widthPixels,
                        (screen.heightPixels - chrome() - dp(52)).coerceAtLeast(dp(46)), dp(272), dp(74))
                    widthDp = (next.width / screen.density).roundToInt().coerceAtLeast(272)
                    heightDp = (next.height / screen.density).roundToInt().coerceAtLeast(46)
                    if (params.width != this@OverlayPanel.width() || stage.layoutParams.height != this@OverlayPanel.height()) {
                        params.width = this@OverlayPanel.width()
                        stage.layoutParams = stage.layoutParams.apply { height = this@OverlayPanel.height() }
                        clampPosition()
                        updateWindow()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moved) {
                        saveFrame()
                        resize()
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                }
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            widthDp = 0
            heightDp = 216
            params.x = (screen.widthPixels - this@OverlayPanel.width()) / 2
            params.y = dp(68)
            resize()
            saveFrame()
            return true
        }
    }.apply {
        setImageResource(R.drawable.ic_resize)
        isClickable = true
        contentDescription = "拖动调整提词框宽高，点按恢复初始大小和位置"
    }
    private val percent = label("0%")
    private val focusButton = action("沉浸") { toggleFocus() }
    private val ticker = label("听到").apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(11), 0, dp(11), 0)
        setTextColor(quiet)
        ellipsize = TextUtils.TruncateAt.START
        textSize = 12f
    }
    private val controls = row()
    private val modes = ModeStrip(service)
    private val tools = row()
    private val layoutTools = row()
    private val guideButton = action("读线") {
        guide = nextGuide(guide)
        prefs.edit { putInt("guide", guide) }
        render()
    }
    private val markButton = action("淡化") {
        mark = (mark + 1) % 3
        prefs.edit { putInt("mark", mark) }
        render()
    }
    private val wrapButton = action("断句") {
        automatic = !automatic
        prefs.edit { putBoolean("automatic", automatic) }
        render()
    }
    private val spacingButton = action("行距") {
        spacing = when (spacing) { 152 -> 175; 175 -> 135; else -> 152 }
        prefs.edit { putInt("spacing", spacing) }
        render()
    }
    private val voiceButton = action("语音", null) {
        if (!playback.voice || !playback.running) { if (complete) jump(0); service.switchToVoice(this) }
    }
    private val autoButton = action("匀速", null) { if (playback.voice) { if (complete) jump(0); play(false) } }
    private val playButton = action("暂停", Tint.PLAY) {
        when {
            complete -> { jump(0); if (playback.voice) service.switchToVoice(this) else play(false) }
            playback.running -> pause()
            playback.voice -> service.switchToVoice(this)
            else -> play(false)
        }
    }
    private val options = action("调节") { tuning = !tuning; resize() }
    private val opacityButton = action("底色") {
        opacity = GlassLevels.next(opacity)
        prefs.edit { putInt("opacity", opacity) }
        render()
    }
    private val speedButton = action("速度") {
        speed = speed % 6 + 1
        prefs.edit { putInt("speed", speed) }
        render()
    }
    private val delayedFinish = Runnable {
        if (opened && playback.mode == Mode.LISTENING && atEnd()) finishReading()
    }

    fun show() {
        header.addView(title, weighted())
        header.addView(action("歌词") { selectMode(PromptMode.LYRICS) }, LinearLayout.LayoutParams(dp(46), dp(40)))
        header.addView(focusButton, LinearLayout.LayoutParams(dp(48), dp(40)).apply { marginEnd = dp(4) })
        header.addView(action("") { service.stopSelf() }.apply {
            caption("", R.drawable.ic_close, Color.WHITE)
            contentDescription = "关闭悬浮窗"
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        panel.addView(header)
        panel.addView(stage, LinearLayout.LayoutParams(-1, height()))
        panel.addView(ticker, LinearLayout.LayoutParams(-1, dp(25)))
        track.background = surface(0x36FFFFFF, 3)
        fill.background = surface(ice, 3)
        fill.pivotX = 0f
        fill.scaleX = 0f
        track.addView(fill, FrameLayout.LayoutParams(-1, -1))
        modes.apply {
            background = surface(0x85091C34.toInt(), 26)
            addView(voiceButton, weighted())
            addView(autoButton, weighted())
        }
        controls.addView(modes, LinearLayout.LayoutParams(0, -2, 2f).apply { marginEnd = dp(4) })
        controls.addView(playButton, weighted())
        controls.addView(options, weighted())
        tools.setPadding(0, dp(4), 0, 0)
        panel.addView(controls)
        tools.addView(action("A−") { changeFont(-2) }, weighted())
        tools.addView(action("A+") { changeFont(2) }, weighted())
        tools.addView(opacityButton, weighted())
        tools.addView(action("高度") {
            heightDp = when (heightDp) { 216 -> 260; 260, 240 -> 116; 116 -> 172; else -> 216 }
            prefs.edit { putInt("height", heightDp) }
            resize()
        }, weighted())
        tools.addView(speedButton, weighted())
        panel.addView(tools)
        listOf(guideButton, markButton, wrapButton, spacingButton, action("重来") { jump(0) })
            .forEach { layoutTools.addView(it, weighted()) }
        panel.addView(layoutTools)
        panel.addView(footer.apply {
            addView(track, LinearLayout.LayoutParams(0, dp(3), 1f).apply { marginStart = dp(8); marginEnd = dp(6) })
            addView(percent, LinearLayout.LayoutParams(dp(46), dp(36)))
            addView(grip, LinearLayout.LayoutParams(dp(44), dp(36)))
        })
        render()
        clampPosition()
        window.show(params)
        panel.post {
            if (opened) {
                stage.reveal(playback.position, true)
                if (playback.running) play(playback.voice)
            }
        }
    }

    fun play(voice: Boolean) {
        if (!opened) return
        stage.stop()
        panel.removeCallbacks(delayedFinish)
        complete = false
        val token = playback.begin(voice)
        notice = ""
        heard = ""
        if (voice) {
            speechPosition = SpeechPosition(playback.position)
            service.listen(this, token)
        } else {
            service.stopListening(manual = true)
        }
        resize()
        stage.start()
    }

    fun pause(message: String = "") {
        complete = false
        playback.pause()
        stage.stop()
        panel.removeCallbacks(delayedFinish)
        service.stopListening()
        notice = message
        render()
    }

    fun ready(token: Int) {
        if (token != playback.generation || !opened) return
        playback.ready(token)
        render()
    }

    fun inputChanged(token: Int, state: MicInput) {
        if (!opened || !playback.updateInput(token, state)) return
        if (state.waiting) {
            if (lyrics) selectMode(PromptMode.IMMERSIVE)
            // Discard queued speech from before the interruption, including pending UI updates.
            speechPosition.seek(playback.position)
            heard = ""
            panel.removeCallbacks(delayedFinish)
            stage.stop()
            stage.reveal(playback.position, true)
        } else if (atEnd()) {
            panel.postDelayed(delayedFinish, 760)
        }
        render()
    }

    fun blocked(token: Int, message: String) {
        if (!opened || token != playback.generation) return
        panel.removeCallbacks(delayedFinish)
        stage.stop()
        playback.blocked(token)
        notice = message
        mode = PromptMode.STANDARD
        tuning = false
        resize()
    }

    fun advance(token: Int, offset: Int, transcript: String) {
        val previous = playback.position
        if (!opened || !playback.accept(token, offset)) return
        val snippet = transcript.takeLast(18)
        if (snippet != heard) {
            heard = snippet
            showHeard()
        }
        if (previous == offset) return
        stage.reveal(offset, false)
        panel.removeCallbacks(delayedFinish)
        if (atEnd()) panel.postDelayed(delayedFinish, 760)
    }

    private val lastSpoken = script.text.indexOfLast { it.isLetterOrDigit() } + 1
    private fun atEnd() = lastSpoken > 0 && playback.position >= lastSpoken

    private fun showHeard() {
        ticker.text = when {
            playback.mode == Mode.BLOCKED -> notice
            playback.running && playback.input.waiting -> "恢复收音后自动继续，也可切换匀速"
            heard.isNotEmpty() -> "听到  ·  $heard"
            playback.mode == Mode.LOADING -> "正在准备离线识别…"
            !playback.running -> "点字定位，继续后从这里跟读"
            else -> "听到  ·  等待语音"
        }
    }

    private fun finishReading() {
        pause("已读完")
        complete = true
        progress(1f)
        mode = PromptMode.STANDARD
        resize()
    }

    private fun progress(value: Float) {
        fill.scaleX = value
        val rounded = if (value >= 1f) 100 else (100 * value).roundToInt().coerceAtMost(99)
        if (rounded == lastPercent) return
        lastPercent = rounded
        percent.text = service.getString(R.string.overlay_percent, rounded)
    }

    private fun jump(offset: Int) {
        panel.removeCallbacks(delayedFinish)
        complete = false
        playback.jump(offset)
        if (playback.voice) speechPosition.seek(playback.position)
        heard = ""
        if (playback.mode != Mode.BLOCKED) notice = ""
        stage.reveal(playback.position, true)
        render()
    }

    private fun toggleFocus() {
        selectMode(if (compact) PromptMode.STANDARD else PromptMode.IMMERSIVE)
    }

    private fun selectMode(value: PromptMode) {
        mode = value
        tuning = false
        resize()
    }

    private fun changeFont(delta: Int) {
        font = (font + delta).coerceIn(17, 49)
        prefs.edit { putInt("font", font) }
        render()
    }

    private fun render() {
        lens.tintLevel = opacity
        stage.configure(if (lyrics) font.coerceIn(17, 22) else font, if (lyrics) 40 else guide,
            automatic, if (lyrics) 1.4f else spacing / 100f, mark, speed)
        header.visibility = if (lyrics) View.GONE else View.VISIBLE
        footer.visibility = if (compact) View.GONE else View.VISIBLE
        stage.setOnTouchListener(if (lyrics) lyricTouch else null)
        stage.contentDescription = if (lyrics) "歌词提词，拖动移位，点按恢复标准模式" else "提词正文，点字定位，上下滑动暂停并选行"
        stage.background = surface((GlassLevels.textShade(opacity) shl 24) or GlassLevels.SHADE, 16)
        val icons = width() / screen.density >= 338 && service.resources.configuration.fontScale <= 1.15f
        tools.visibility = if (tuning) View.VISIBLE else View.GONE
        controls.visibility = if (compact) View.GONE else View.VISIBLE
        focusButton.text = if (compact) "标准" else "沉浸"
        layoutTools.visibility = tools.visibility
        ticker.visibility = if (showTicker()) View.VISIBLE else View.GONE
        showHeard()
        guideButton.text = service.getString(R.string.overlay_guide, guide)
        guideButton.contentDescription = "阅读线位置 $guide%"
        markButton.text = listOf("淡化", "高亮", "无标记")[mark]
        wrapButton.text = if (automatic) "断句" else "原稿"
        spacingButton.text = when (spacing) { 135 -> "紧凑"; 175 -> "宽松"; else -> "行距" }
        val state = playback.mode
        title.text = notice.ifBlank {
            when (state) {
                Mode.LOADING -> "正在加载离线识别…"
                Mode.LISTENING -> if (!enhanced) "正在听  ·  ${script.title}" else when (playback.input) {
                    MicInput.PROBING -> "增强 · 检测收音…"
                    MicInput.SIGNAL -> "增强收音  ·  ${script.title}"
                    MicInput.SILENCED -> "系统静音 · 等待恢复"
                    MicInput.NO_SIGNAL -> "无输入 · 等待恢复"
                }
                Mode.SCROLLING -> "匀速 $speed   ·   ${script.title}"
                else -> "已暂停   ·   ${script.title}"
            }
        }
        title.setTextColor(when (state) {
            Mode.LISTENING -> ice
            Mode.BLOCKED -> Color.WHITE
            else -> quiet
        })
        val playLabel = when {
            complete -> "重读"
            state == Mode.BLOCKED -> "重试"
            playback.running -> "暂停"
            else -> "继续"
        }
        val playIcon = if (playback.running) R.drawable.ic_pause else R.drawable.ic_play
        playButton.caption(playLabel, if (icons && state != Mode.BLOCKED) playIcon else 0, ink)
        modes.select(playback.voice)
        fun toggle(button: TextView, label: String, icon: Int, selected: Boolean) {
            if (button === options && button.isSelected != selected) {
                button.background = capsule(if (selected) Tint.SELECTED else Tint.CLEAR)
            }
            button.isSelected = selected
            button.caption(label, if (icons) icon else 0, if (selected) ice else Color.WHITE)
        }
        toggle(voiceButton, "语音", R.drawable.ic_voice, playback.voice)
        toggle(autoButton, "匀速", R.drawable.ic_speed, !playback.voice)
        toggle(options, "调节", R.drawable.ic_tune, tuning)
        opacityButton.text = service.getString(R.string.overlay_percent, opacity)
        opacityButton.contentDescription = "底色不透明度 $opacity%"
        speedButton.text = service.getString(R.string.overlay_speed, speed)
        speedButton.visibility = if (playback.voice) View.GONE else View.VISIBLE
    }

    fun resize() {
        params.width = width()
        render()
        stage.layoutParams = stage.layoutParams.apply { height = height() }
        clampPosition()
        updateWindow()

    }

    private fun width() = if (widthDp <= 0) minOf((screen.widthPixels * 0.94f).roundToInt(), dp(540))
        else dp(widthDp).coerceIn(minOf(dp(272), screen.widthPixels), screen.widthPixels)
    private fun showTicker() = playback.voice && !compact && !(tuning && screen.heightPixels < dp(400))
    private fun chrome() = dp(when (mode) {
        PromptMode.LYRICS -> 13
        PromptMode.IMMERSIVE -> 57
        PromptMode.STANDARD -> 145 + (if (tuning) 100 else 0) + (if (showTicker()) 25 else 0)
    })
    private fun height() = (screen.heightPixels - chrome() - dp(52)).coerceIn(dp(46), dp(if (lyrics) 82 else heightDp.coerceAtLeast(46)))
    private fun clampPosition() {
        params.x = params.x.coerceIn(0, (screen.widthPixels - params.width).coerceAtLeast(0))
        params.y = params.y.coerceIn(0, (screen.heightPixels - height() - chrome() - dp(48)).coerceAtLeast(0))
    }

    private fun updateWindow() {
        if (opened && panel.isAttachedToWindow) runCatching { window.update(params) }.onFailure { service.stopSelf() }
    }
    private fun dp(n: Int) = (n * screen.density).roundToInt()
    private fun row() = LinearLayout(service).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun weighted() = LinearLayout.LayoutParams(0, dp(44), 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }
    private fun label(value: String) = TextView(service).apply {
        text = value
        textSize = 13f
        gravity = Gravity.CENTER
        setTextColor(quiet)
        setShadowLayer(dp(2).toFloat(), 0f, 1f, 0xB0000913.toInt())
        isSingleLine = true
    }
    private fun action(value: String, tint: Tint? = Tint.CLEAR, command: () -> Unit) = label(value).apply {
        textSize = 14f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.WHITE)
        background = capsule(tint)
        stateListAnimator = pressFeedback()
        setOnClickListener { command() }
        setAutoSizeTextTypeUniformWithConfiguration(11, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
    }
    private fun TextView.caption(label: String, icon: Int, tint: Int) {
        setTextColor(tint)
        if (tint == ink) setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        contentDescription = label
        text = if (icon == 0) label else {
            val glyph = requireNotNull(service.getDrawable(icon)).mutate()
            glyph.setTint(tint)
            glyph.setBounds(0, 0, dp(17), dp(17))
            SpannableString(if (label.isEmpty()) " " else "  $label").apply {
                setSpan(ImageSpan(glyph, ImageSpan.ALIGN_BOTTOM), 0, 1, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }
    private fun View.pressFeedback(): StateListAnimator {
        fun scale(factor: Float, millis: Long) = ObjectAnimator.ofPropertyValuesHolder(
            this, PropertyValuesHolder.ofFloat(View.SCALE_X, factor),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, factor)
        ).apply { duration = millis }
        return StateListAnimator().apply {
            addState(intArrayOf(android.R.attr.state_pressed), scale(.945f, 85))
            addState(intArrayOf(), scale(1f, 160))
        }
    }
    private fun capsule(tint: Tint?): RippleDrawable {
        val glass = tint?.let { GlassCapsule(screen.density, it) }
        return RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), glass, surface(Color.WHITE, 26))
    }
    private fun surface(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }
    fun close() {
        opened = false
        playback.pause()
        stage.stop()
        panel.removeCallbacks(delayedFinish)
        settle?.cancel()
        window.close()
    }
}
