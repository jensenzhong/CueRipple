package com.starwish.teleprompter

import com.starwish.teleprompter.overlay.*
import com.starwish.teleprompter.speech.ScriptFollower
import com.starwish.teleprompter.speech.SpeechPosition
import org.junit.Assert.*
import org.junit.Test

class ReadingStageTest {
    @Test fun cameraAndOverlayCycleThroughTheSameGuides() {
        assertEquals(listOf(30, 40, 50, 20, 30), generateSequence(30, ::nextGuide).take(5).toList())
    }

    @Test fun speechIndexIgnoresUnusedSpaceAfterFiltering() {
        val text = "。".repeat(99990) + "第一，二。"
        val follower = ScriptFollower(text, emptyMap(), text.length)
        assertEquals(text.length - 1, follower.offset)
        follower.seek(99993)
        assertEquals(99992, follower.offset)
        follower.seek(0)
        assertEquals(0, follower.offset)
        assertEquals(99994, follower.update("第一二"))
        assertEquals(0, ScriptFollower("，。！", emptyMap(), 3).offset)
    }

    private fun layout(text: String, width: Int, auto: Boolean = true) =
        ReadingRows(text, FloatArray(text.length) { if (text[it].isLowSurrogate()) 0f else 1f }, width.toFloat(), auto)

    @Test fun sentencesWrapAtPunctuationButOriginalModeKeepsThemTogether() {
        val text = "先停一秒。再读。"
        assertEquals(2, layout(text, 9).rows.size)
        assertEquals(1, layout(text, 9, false).rows.size)
        assertEquals(5, layout(text, 9).rows.last().start)
    }

    @Test fun tappingUsesSourceOffsetsAfterBlankLinesAndResizing() {
        val text = "第一段。\n\n   第二段，继续阅读。"
        for (width in 3..20) {
            val rows = layout(text, width)
            val target = text.indexOf('继')
            val row = rows.index(target)
            val x = target - rows.rows[row].start + .25f
            assertEquals(target, rows.hit(row, x))
            assertNull(rows.hit(row, 1000f))
            assertNull(rows.hit(-1, x))
        }
    }

    @Test fun shortIntroDoesNotLeaveACharacterAloneOnTheNextLine() {
        val text = "先停两秒，再慢慢吸一口气。"
        val rows = layout(text, 11)
        assertEquals(listOf("先停两秒，", "再慢慢吸一口气。"),
            rows.rows.map { text.substring(it.start, it.end) })
        assertEquals(4, layout("欢迎大家来杭州。", 6).rows.first().end)
    }

    @Test fun unicodeWrappingAlwaysMakesProgressWithoutSplittingSurrogates() {
        val text = "😀。啊啊😀，好！\n😀"
        for (width in 1..7) {
            val rows = layout(text, width)
            val parts = rows.rows.map { text.substring(it.start, it.end) }
            assertEquals(text.replace("\n",""), parts.joinToString(""))
            assertTrue(parts.all { !it.first().isLowSurrogate() && !it.last().isHighSurrogate() })
        }
    }

    @Test fun punctuationDoesNotHoldBackTheGuideOrCountTowardsProgress() {
        val p = ReadingProgress("读完，\n  下一句！")
        assertEquals(6, p.next(2))
        assertEquals(.4f, p.fraction(2), .001f)
        assertEquals(1f, p.fraction(9), .001f)
    }

    @Test fun smoothingHasSameTimingAtDifferentRefreshRates() {
        fun position(fps: Int): Float {
            var y = 0f
            repeat(fps / 4) { y = followStep(y, 200f, 1f / fps) }
            return y
        }
        assertEquals(position(60), position(120), .01f)
        assertTrue(position(60) in 160f..161f)
        assertTrue(followStep(0f, 200f, 3f) < 70f)
        assertTrue(followStep(200f, 0f, .016f) in 0f..199f)
    }

    @Test fun rapidChangesOfTargetNeverOvershoot() {
        var y = 0f
        for (target in listOf(20f, 90f, 55f, 11f, 0f, 1000f)) {
            repeat(5) {
                val next = followStep(y, target, .016f)
                assertTrue(next in minOf(y,target)..maxOf(y,target))
                y = next
            }
        }
        repeat(150) { y = followStep(y, 0f, .016f) }
        assertEquals(0f, y, 0f)
    }

    @Test fun clickWhileListeningResetsHistoryWithoutReopeningMic() {
        val text = "第一段文字。" + "前文很长。".repeat(40) + "欢迎来到杭州。"
        val follower = ScriptFollower(text, emptyMap())
        val anchor = SpeechPosition(0)
        val first = anchor.anchor
        val player = OverlayPlayback(text.length, true)
        val token = player.begin(true)
        player.ready(token)
        assertEquals(5, follower.update("第一段文字", true))
        val offset = text.indexOf("欢迎")
        player.jump(offset)
        anchor.seek(offset)
        follower.seek(anchor.anchor.offset)
        assertNotSame(first, anchor.anchor)
        assertTrue(player.accept(token, follower.update("欢迎来到")))
        assertEquals(offset + 4, player.position)
        val second = anchor.anchor
        anchor.seek(offset)
        assertNotSame(second, anchor.anchor)
        follower.seek(0)
        assertEquals(3, follower.update("第一段"))
    }

    @Test fun largeManuscriptKeepsTheLastLineReachable() {
        val text = "大家好。\n".repeat(20000)
        val rows = layout(text, 15)
        assertEquals(20000, rows.rows.size)
        assertEquals(19999, rows.index(text.length))
        assertEquals(99995, rows.hit(19999, 0f))
    }
}
