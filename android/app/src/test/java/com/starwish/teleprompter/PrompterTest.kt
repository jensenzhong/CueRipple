package com.starwish.teleprompter

import com.starwish.teleprompter.camera.*
import com.starwish.teleprompter.data.*
import com.starwish.teleprompter.overlay.ReadingRows
import com.starwish.teleprompter.speech.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class PrompterTest {
    @Test fun importingTwiceNeverReusesId() {
        val saved = newScript("同名稿", "原稿", 1)
        val imported = newScript("同名稿", "新稿", 1)
        assertNotEquals(saved.id, imported.id)
        assertEquals("原稿", saved.text)
        assertEquals(imported.id, imported.copy(title = "改名").id)
    }

    @Test(expected = IllegalArgumentException::class)
    fun oversizedImportRejected() {
        newScript(text = "稿".repeat(MAX_SCRIPT_CHARS + 1))
    }

    @Test fun fullWidthNumbersAndPunctuation() {
        val follower = ScriptFollower("大家好！\nＡ２0幺年", emptyMap())
        assertEquals(3, follower.update("大家好", true))
        assertEquals(10, follower.update("a两零一年"))
    }

    @Test fun weakNoiseDoesNotJump() {
        val follower = ScriptFollower("我正在朗读一段关于小动物的故事。明天再见", emptyMap())
        assertEquals(0, follower.update("明天"))
        assertEquals(0, follower.update("我"))
        assertEquals(5, follower.update("我正在朗读"))
        assertEquals(5, follower.update("我正在朗读"))
        assertEquals(5, follower.update("嗯"))
    }

    @Test fun acceptsSkippedWordsAndFillers() {
        val follower = ScriptFollower("欢迎各位来到美丽的杭州", emptyMap())
        assertEquals(11, follower.update("欢迎嗯各位来到杭州"))
    }

    @Test fun recordedChineseRecognitionTraceReachesEnd() {
        val script = File("../../windows/tests/audio/demo.txt").readText().trim()
        val table = loadPinyin(File("../../windows/web/static/pinyin-map.js").readText())
        assertTrue(table.size > 10000)
        assertEquals("yuan", table['愿'])
        assertEquals(4, ScriptFollower("星愿提词", table).update("星苑题词"))
        val follower = ScriptFollower(script, table)
        // 53 partial transcripts from the bundled streaming model, synthesized from demo.txt.
        val trace = checkNotNull(javaClass.getResourceAsStream("/zipformer-demo.txt")).bufferedReader().readLines()
        assertEquals(53, trace.size)
        var moves = 0
        for (text in trace) {
            val before = follower.offset
            val after = follower.update(text)
            assertTrue("regression at $text", after >= before)
            if (after > before) moves++
        }
        assertTrue(moves >= 45)
        assertEquals(script.indexOfLast { it.isLetter() } + 1, follower.offset)
    }

    @Test fun readingOffsetsSurviveBlankLinesAndEmoji() {
        val text = "第一句。\n\n这是很长的一句话包含多个汉字😀继续阅读，欢迎各位。"
        val lines = ReadingRows(text, FloatArray(text.length) { 1f }, 16f, true).rows
        assertTrue(lines.size >= 3)
        assertEquals(text.indexOf('这'), lines[1].start)
        assertEquals(text.replace("\n", ""), lines.joinToString("") { text.substring(it.start, it.end) })
        for (line in lines) {
            assertFalse(text[line.start].isLowSurrogate())
            assertFalse(text[line.end - 1].isHighSurrogate())
        }
    }

    @Test fun signedPcmConvertedToFloat() {
        assertArrayEquals(floatArrayOf(-1f, 0f, 32767f/32768), samples(byteArrayOf(0,-128,0,0,-1,127)), 0.00001f)
    }

    @Test fun alignVideoUsingLeastDelayedStatus() {
        val timing = AudioTiming()
        timing.audioStartNs = 1_000_000_000L
        timing.observe(1_400_000_000, 100_000_000)
        timing.observe(1_550_000_000, 300_000_000)
        timing.observe(1_900_000_000, 500_000_000)
        assertEquals(8000L, timing.trimBytes(0L))
        assertEquals(250000L, pcmTimeUs(timing.trimBytes(0L)))
    }

    @Test fun shortClipWithoutStatusUsesStartEvent() {
        val timing = AudioTiming()
        timing.audioStartNs = 2_000_000_000L
        assertEquals(3200L, timing.trimBytes(2_100_000_000L))
        assertEquals(0L, timing.trimBytes(1_990_000_000L))
        assertEquals(3_600_000_000L, pcmTimeUs(115_200_000L))
    }
}
