package com.starwish.teleprompter

import com.starwish.teleprompter.ui.GlassLevels
import com.starwish.teleprompter.ui.IcePalette
import kotlin.math.pow
import org.junit.Assert.*
import org.junit.Test

class GlassTest {
    @Test fun iceThemeUsesDarkTextOnLightActions() {
        for (background in listOf(IcePalette.ICE, IcePalette.SNOW, IcePalette.MIST)) {
            for (foreground in listOf(IcePalette.NAVY, IcePalette.ACCENT, IcePalette.DEEP)) {
                val contrast = (luminance(background) + .05) / (luminance(foreground) + .05)
                assertTrue("foreground $foreground, background $background, contrast $contrast", contrast >= 4.5)
            }
        }
    }

    @Test fun nightPreviewKeepsBlueHighlightReadable() {
        for (level in listOf(56, 72, 88, 96)) {
            val wash = composite(GlassLevels.INK, GlassLevels.tintAlpha(level), 0)
            val background = composite(GlassLevels.SHADE, GlassLevels.textShade(level), wash)
            val contrast = (luminance(IcePalette.ICE) + .05) / (luminance(background) + .05)
            assertTrue("opacity $level, contrast $contrast", contrast >= 4.5)
        }
    }

    @Test fun everyExistingOpacityCanCycleBackToItself() {
        val choices = setOf(56, 72, 88, 96)
        for (start in choices) {
            val cycle = generateSequence(start, GlassLevels::next).take(5).toList()
            assertEquals(choices, cycle.take(4).toSet())
            assertEquals(start, cycle.last())
        }
    }

    @Test fun opacityIsBoundedAndOnlyClearestModeNeedsTextShade() {
        assertEquals(GlassLevels.tintAlpha(56), GlassLevels.tintAlpha(-5))
        assertEquals(GlassLevels.tintAlpha(96), GlassLevels.tintAlpha(120))
        assertEquals(0, GlassLevels.textShade(72))
        assertTrue(GlassLevels.textShade(56) > 0)
    }

    @Test fun centerTextContrastsAgainstWhiteCameraFrame() {
        for (level in listOf(56, 72, 88, 96)) {
            val wash = composite(GlassLevels.INK, GlassLevels.tintAlpha(level), 0xFFFFFF)
            val background = composite(GlassLevels.SHADE, GlassLevels.textShade(level), wash)
            for (text in listOf(GlassLevels.READ, 0xFFFFFF)) {
                val ratio = (luminance(text) + .05) / (luminance(background) + .05)
                assertTrue("opacity $level, contrast $ratio", ratio >= 4.5)
            }
        }
    }

    private fun composite(fg: Int, a: Int, bg: Int): Int =
        listOf(16, 8, 0).sumOf { shift ->
            val f = (fg shr shift) and 255
            val b = (bg shr shift) and 255
            ((a * f + (255 - a) * b + 127) / 255) shl shift
        }

    private fun luminance(rgb: Int): Double {
        fun channel(shift: Int): Double {
            val c = ((rgb shr shift) and 255) / 255.0
            return if (c <= .04045) c / 12.92 else ((c + .055) / 1.055).pow(2.4)
        }
        return .2126 * channel(16) + .7152 * channel(8) + .0722 * channel(0)
    }
}
