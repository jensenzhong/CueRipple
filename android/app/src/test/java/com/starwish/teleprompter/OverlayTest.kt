package com.starwish.teleprompter

import com.starwish.teleprompter.overlay.OverlayPlayback
import com.starwish.teleprompter.overlay.OverlayPlayback.Mode
import com.starwish.teleprompter.speech.InputMonitor
import com.starwish.teleprompter.speech.MicInput
import com.starwish.teleprompter.speech.ScriptFollower
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class OverlayTest {
    @Test fun enhancedSessionRecoversOnlyAfterUnmuteAndRealInput() {
        val monitor = InputMonitor()
        val signal = ByteArray(640) { 1 }
        val zeros = ByteArray(640)
        repeat(30) { monitor.blocked(signal, signal.size) { true } }
        assertEquals(MicInput.SILENCED, monitor.state)
        repeat(10) { assertTrue(monitor.blocked(zeros, zeros.size) { false }) }
        repeat(150) { assertTrue(monitor.blocked(zeros, zeros.size) { false }) }
        assertEquals(MicInput.NO_SIGNAL, monitor.state)
        assertFalse(monitor.blocked(signal, signal.size) { false })
        assertEquals(MicInput.SIGNAL, monitor.state)
    }

    @Test fun mutePreservesPositionAndIgnoresStaleSpeechUntilRecovery() {
        val player = OverlayPlayback(500, true)
        val token = player.begin(true, 40)
        player.ready(token)
        assertTrue(player.updateInput(token, MicInput.SILENCED))
        assertTrue(player.running)
        assertFalse(player.accept(token, 90))
        assertEquals(40, player.position)
        player.jump(62)
        assertTrue(player.updateInput(token, MicInput.SIGNAL))
        assertEquals(62, player.position)
        assertTrue(player.accept(token, 70))
    }

    @Test fun delayedMicEventsCannotRestartAfterPauseOrModeSwitch() {
        val player = OverlayPlayback(500, true)
        val token = player.begin(true, 30)
        player.ready(token)
        player.updateInput(token, MicInput.NO_SIGNAL)
        player.pause()
        assertFalse(player.updateInput(token, MicInput.SIGNAL))
        assertFalse(player.running)
        val manual = player.begin(false)
        assertFalse(player.updateInput(manual, MicInput.SILENCED))
        assertEquals(Mode.SCROLLING, player.mode)
        val resumed = player.begin(true)
        assertFalse(player.updateInput(token, MicInput.SILENCED))
        assertTrue(player.updateInput(resumed, MicInput.SIGNAL))
        player.blocked(resumed)
        assertFalse(player.updateInput(resumed, MicInput.NO_SIGNAL))
    }

    @Test fun pauseAndResumeRejectsOldCallbacks() {
        val player = OverlayPlayback(300, true)
        val first = player.begin(true)
        player.ready(first)
        assertTrue(player.accept(first, 18))
        player.pause()
        assertFalse(player.accept(first, 30))
        val second = player.begin(true)
        player.ready(first)
        player.blocked(first)
        assertEquals(Mode.LOADING, player.mode)
        player.ready(second)
        assertEquals(18, player.position)
        assertTrue(player.accept(second, 28))
        assertEquals(28, player.position)
    }

    @Test fun stopDuringLoadingNeverListens() {
        val player = OverlayPlayback(99, true)
        val before = player.begin(true)
        player.pause()
        player.ready(before)
        assertFalse(player.accept(before, 10))
        assertEquals(Mode.VOICE_PAUSED, player.mode)
        assertFalse(player.running)
    }

    @Test fun blockedMicHoldsTextUntilManualOrRetry() {
        val player = OverlayPlayback(100, true)
        val token = player.begin(true, 19)
        player.ready(token)
        player.blocked(token)
        assertFalse(player.running)
        assertFalse(player.accept(token, 30))
        assertEquals(19, player.position)
        player.begin(false)
        player.blocked(token)
        assertEquals(Mode.SCROLLING, player.mode)
        assertFalse(player.voice)
    }

    @Test fun fastModeChangesDoNotMixPositions() {
        val player = OverlayPlayback(400, false)
        repeat(50) { i ->
            val token = player.begin(true)
            player.ready(token)
            assertTrue(player.accept(token, i + 1))
            player.begin(false)
            assertFalse(player.accept(token, 0))
            assertEquals(i + 1, player.position)
        }
    }

    @Test fun resumeNearEndOfLongScript() {
        val intro = "前文已读。".repeat(120)
        val follower = ScriptFollower(intro + "现在继续介绍手机", emptyMap(), intro.length)
        assertEquals(intro.length + 6, follower.update("现在继续介绍"))
        val player = OverlayPlayback(600, false)
        player.seek(999)
        assertEquals(600, player.position)
        player.seek(-4)
        assertEquals(0, player.position)
    }

    @Test fun digitalSilenceHasThreeSecondGracePeriod() {
        val monitor = InputMonitor()
        val frame = ByteArray(640)
        repeat(149) { assertFalse(monitor.blocked(frame, frame.size) { false }) }
        assertTrue(monitor.blocked(frame, frame.size) { false })
    }

    @Test fun quietNonZeroAudioIsNotTreatedAsBlocked() {
        val monitor = InputMonitor()
        val frame = ByteArray(640).apply { this[9] = 1 }
        repeat(450) { assertFalse(monitor.blocked(frame, frame.size) { false }) }
    }

    @Test fun transientSystemMuteIsTolerated() {
        val monitor = InputMonitor()
        val frame = ByteArray(640) { 1 }
        repeat(29) { assertFalse(monitor.blocked(frame, frame.size) { true }) }
        assertFalse(monitor.blocked(frame, frame.size) { false })
        repeat(29) { assertFalse(monitor.blocked(frame, frame.size) { true }) }
        assertTrue(monitor.blocked(frame, frame.size) { true })
    }

    @Test fun realRecognitionUpdatesAdvanceTheOverlayAfterPausing() {
        val text = File("../../windows/tests/audio/demo.txt").readText().trim()
        val table = com.starwish.teleprompter.speech.loadPinyin(File("../../windows/web/static/pinyin-map.js").readText())
        val transcript = checkNotNull(javaClass.getResourceAsStream("/zipformer-demo.txt")).bufferedReader().readLines()
        val player = OverlayPlayback(text.length, true)
        val first = player.begin(true)
        val beforePause = ScriptFollower(text, table)
        player.ready(first)
        transcript.take(20).forEach { player.accept(first, beforePause.update(it)) }
        assertTrue(player.position > 10)
        player.pause()
        val resume = player.begin(true)
        player.ready(resume)
        val afterPause = ScriptFollower(text, table, player.position)
        transcript.drop(20).forEach { player.accept(resume, afterPause.update(it.drop(transcript[19].length))) }
        assertEquals(text.indexOfLast { it.isLetter() } + 1, player.position)
    }
}
