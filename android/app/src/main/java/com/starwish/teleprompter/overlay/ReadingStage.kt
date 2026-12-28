package com.starwish.teleprompter.overlay

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

// Service-created only. There is no XML layout or inflater for this window.
@android.annotation.SuppressLint("ViewConstructor")
internal class ReadingStage(
    context: Context,
    private val playback: OverlayPlayback,
    text: String,
    private val onPause: () -> Unit,
    private val onJump: (Int) -> Unit,
    private val onProgress: (Float) -> Unit,
    private val onFinish: () -> Unit
) : View(context) {
    private val density = resources.displayMetrics.density
    private val page = ReadingSurface(text, resources.displayMetrics)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var font = 25
    private var guide = 30
    private var auto = true
    private var spacing = 1.52f
    private var speed = 3
    private var target = 0f
    private var lastFrame = 0L
    private var dragging = false
    private var down = 0f
    private var origin = 0f
    private var downX = 0f
    private var blockedTap = false
    private var tap: Int? = null
    private var scheduled = false
    // In lyric mode the text takes over the hidden title's drag and click actions.
    var lyricHandle: View? = null

    init {
        isClickable = true
        contentDescription = "提词正文，点字定位，上下滑动暂停并选行"
    }

    fun configure(size: Int, position: Int, automatic: Boolean, lineSpacing: Float, mark: Int, rate: Int) {
        val reflow = size != font || position != guide || automatic != auto || spacing != lineSpacing
        font = size
        guide = position
        auto = automatic
        spacing = lineSpacing
        page.marking = mark
        speed = rate
        if (reflow) layoutPage()
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layoutPage()

    private fun layoutPage() {
        page.layout(width, height, font, guide, auto, spacing)
        reveal(playback.position, true)
    }

    fun reveal(offset: Int, immediate: Boolean) {
        target = page.reveal(offset, immediate)
        if (page.y != target) {
            if (!scheduled) lastFrame = SystemClock.uptimeMillis()
            requestFrame()
        }
        onProgress(page.fraction(offset))
        invalidate()
    }

    private val frame = object : Runnable {
        override fun run() {
            scheduled = false
            if (!isAttachedToWindow || !playback.running || dragging) return
            val now = SystemClock.uptimeMillis()
            val dt = (now - lastFrame).coerceIn(1L, 60L) / 1000f
            lastFrame = now
            if (playback.voice) {
                page.y = followStep(page.y, target, dt)
                if (page.y != target) requestFrame()
            } else {
                val pixelsPerSecond = (4 + 5 * speed) * density * font / 25f
                page.y = (page.y + dt * pixelsPerSecond).coerceAtMost(page.limit)
                if (page.y >= page.limit) {
                    setPosition(playback.length)
                    onFinish()
                } else {
                    val offset = page.lineStart(false)
                    if (offset != playback.position) setPosition(offset)
                    requestFrame()
                }
            }
            invalidate()
        }
    }

    private fun setPosition(offset: Int) {
        playback.seek(offset)
        page.cursor = offset
        onProgress(page.fraction(offset))
    }

    private fun requestFrame() {
        if (scheduled) return
        scheduled = true
        postOnAnimation(frame)
    }

    fun start() {
        lastFrame = SystemClock.uptimeMillis()
        if (playback.voice) reveal(playback.position, false) else requestFrame()
    }

    fun stop() {
        removeCallbacks(frame)
        scheduled = false
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) = page.draw(canvas)

    override fun performClick(): Boolean {
        lyricHandle?.let { return it.performClick() }
        super.performClick()
        tap?.let(onJump)
        tap = null
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        lyricHandle?.let { return it.onTouchEvent(event) }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down = event.y
                downX = event.x
                dragging = false
                blockedTap = false
                tap = page.hit(event.x, event.y)
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > slop) blockedTap = true
                if (!dragging && abs(event.y - down) > slop) {
                    dragging = true
                    origin = page.y
                    onPause()
                }
                if (dragging) {
                    page.y = (origin + down - event.y).coerceIn(0f, page.limit)
                    setPosition(page.lineStart(true))
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) reveal(playback.position, true)
                else if (!blockedTap && event.actionMasked == MotionEvent.ACTION_UP && tap != null) performClick()
                tap = null
                dragging = false
            }
        }
        return true
    }
}
