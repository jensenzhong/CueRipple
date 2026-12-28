package com.starwish.teleprompter

import com.starwish.teleprompter.ui.PromptBounds
import org.junit.Assert.assertEquals
import org.junit.Test

class PromptBoundsTest {
    @Test fun moveStopsAtScreenEdges() {
        assertEquals(PromptBounds(0, 150, 240, 150),
            PromptBounds(-30, 300, 240, 150).fit(400, 300, 200, 100))
    }

    @Test fun rotatingToAShorterScreenKeepsGripInReach() {
        assertEquals(PromptBounds(180, 0, 320, 92),
            PromptBounds(220, 80, 320, 240).fit(500, 92, 254, 102))
    }

    @Test fun cornerResizePreservesOriginAndScalesBothDimensions() {
        val frame = PromptBounds(20, 40, 280, 150)
        assertEquals(PromptBounds(20, 40, 315, 130), frame.resize(35f, -20f, 400, 330, 254, 102))
        assertEquals(PromptBounds(20, 40, 380, 290), frame.resize(500f, 800f, 400, 330, 254, 102))
    }

    @Test fun shrinkingKeepsControlsReachable() {
        val frame = PromptBounds(12, 20, 300, 200)
        assertEquals(PromptBounds(12, 20, 254, 102), frame.resize(-400f, -300f, 360, 640, 254, 102))
    }
}
