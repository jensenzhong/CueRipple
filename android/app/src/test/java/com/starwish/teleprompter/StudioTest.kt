package com.starwish.teleprompter

import com.starwish.teleprompter.camera.*
import com.starwish.teleprompter.speech.*
import com.starwish.teleprompter.ui.PromptMode
import org.junit.Assert.*
import org.junit.Test

class StudioTest {
    @Test fun volumeChangesOnlyFilledSamplesAndClampsLoudSpeech() {
        val data = java.nio.ByteBuffer.allocateDirect(6).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        data.putShort(30000).putShort(-30000).putShort(1000)
        applyVolume(data, 4, 150)
        assertEquals(32767, data.getShort(0).toInt())
        assertEquals(-32768, data.getShort(2).toInt())
        assertEquals(1000, data.getShort(4).toInt())
        assertEquals(6, data.position())
        applyVolume(data, 6, 50)
        assertEquals(500, data.getShort(4).toInt())
    }

    @Test fun originalVolumePreservesEveryByte() {
        val bytes = ByteArray(256) { it.toByte() }
        val expected = bytes.copyOf()
        applyVolume(java.nio.ByteBuffer.wrap(bytes), bytes.size, 100)
        assertArrayEquals(expected, bytes)
    }

    @Test fun recordingHidesToolsWithoutOverridingLyrics() {
        assertEquals(PromptMode.STANDARD, PromptMode.STANDARD.forCamera(false))
        assertEquals(PromptMode.IMMERSIVE, PromptMode.STANDARD.forCamera(true))
        assertEquals(PromptMode.LYRICS, PromptMode.LYRICS.forCamera(true))
        assertEquals(PromptMode.LYRICS, PromptMode.LYRICS.forCamera(false))
        assertEquals(PromptMode.STANDARD, PromptMode.IMMERSIVE.forCamera(false))
    }

    @Test fun segmentContinuationUsesThePublishedPosition() {
        val first = Segment()
        val second = first.afterSave(true, 87)
        assertEquals(Segment(2, 87), second)
        assertEquals(Segment(3, 223), second.afterSave(true, 223))
        assertEquals(first, second.afterSave(false, 223))
    }

    @Test fun focusAccountsForUnmirroredSelfieAndBounds() {
        assertEquals(80f, focusX(20f, 100, true), .01f)
        assertEquals(20f, focusX(20f, 100, false), .01f)
        assertEquals(0f, focusX(110f, 100, true), .01f)
    }

    @Test fun qualityFallsBackWhenLensDoesNotOffer4k() {
        assertEquals(1080, captureHeight(2160, listOf(720, 1080)))
        assertEquals(720, captureHeight(1080, listOf(720)))
        assertEquals(2160, captureHeight(2160, listOf(720, 1080, 2160)))
    }

    @Test fun pcmMeterHandlesNegativeSamplesAndIgnoresUnusedBytes() {
        val pcm = byteArrayOf(0, 0, 0, 64, 0, -128)
        assertEquals(0f, peakLevel(pcm, 2), 0f)
        assertEquals(.5f, peakLevel(pcm, 4), 0f)
        assertEquals(1f, peakLevel(pcm, 6), 0f)
    }

    @Test fun highRateAudioHasCorrectClockAndTrim() {
        val clock = AudioTiming()
        clock.sampleRate = 48000
        clock.audioStartNs = 1_000_000_000
        clock.observe(1_350_000_000, 100_000_000)
        assertEquals(24000L, clock.trimBytes(0))
        assertEquals(250000L, pcmTimeUs(clock.trimBytes(0), clock.sampleRate))
        assertEquals(3_600_000_000L, pcmTimeUs(345600000L, clock.sampleRate))
    }

    @Test fun silenceTimeoutIsIndependentOfCaptureRate() {
        for (rate in listOf(16000, 48000)) {
            val monitor = InputMonitor(rate)
            val frame = ByteArray(rate / 25)
            repeat(149) { assertFalse(monitor.blocked(frame, frame.size) { false }) }
            assertTrue(monitor.blocked(frame, frame.size) { false })
            frame[0] = 1
            assertFalse(monitor.blocked(frame, frame.size) { false })
        }
    }
}
