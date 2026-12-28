package io.github.mangi.flymefreeform.config

import io.github.mangi.flymefreeform.hook.notify.bubble.BubbleV41Math
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class BubbleV41MathTest {
    @Test
    fun dialoguePanelHeightMatchesPrototype() {
        assertEquals(38f + 44f + 8f, BubbleV41Math.dialoguePanelHeightDp(1), 0.01f)
        assertEquals(38f + 88f + 4f + 8f, BubbleV41Math.dialoguePanelHeightDp(2), 0.01f)
    }

    @Test
    fun dialogueScrollStopsAtLastWindowAndWrapsToTop() {
        assertEquals(0, BubbleV41Math.nextDialogueScrollIndex(0, 2, 2))
        assertEquals(1, BubbleV41Math.nextDialogueScrollIndex(0, 3, 2))
        assertEquals(2, BubbleV41Math.nextDialogueScrollIndex(1, 4, 2))
        assertEquals(0, BubbleV41Math.nextDialogueScrollIndex(2, 4, 2))
        assertEquals(0, BubbleV41Math.nextDialogueScrollIndex(9, 4, 2))
        assertEquals(2, BubbleV41Math.clampDialogueScrollIndex(9, 4, 2))
    }

    @Test
    fun dialogueSubtitleShowsRangeOnlyWhenOverflowing() {
        assertEquals("对话 · 2 条", BubbleV41Math.dialogueSubtitle(0, 2, 2))
        assertEquals("对话 · 1-2/3 条", BubbleV41Math.dialogueSubtitle(0, 3, 2))
        assertEquals("对话 · 2-3/3 条", BubbleV41Math.dialogueSubtitle(1, 3, 2))
        assertEquals("对话 · 4-4/4 条", BubbleV41Math.dialogueSubtitle(3, 4, 1))
    }

    @Test
    fun rectInterpolationMovesAllEdges() {
        val out = FloatArray(4)
        BubbleV41Math.lerpRect(10f, 20f, 110f, 120f, 100f, 200f, 500f, 700f, 0.5f, out)
        assertArrayEquals(floatArrayOf(55f, 110f, 305f, 410f), out, 0.01f)
        BubbleV41Math.lerpRect(10f, 20f, 110f, 120f, 100f, 200f, 500f, 700f, 2f, out)
        assertArrayEquals(floatArrayOf(100f, 200f, 500f, 700f), out, 0.01f)
    }

    @Test
    fun dockGroupUsesSpacingInsteadOfOverlap() {
        assertEquals(56f, BubbleV41Math.dockCellStepPx(48f, 8f), 0.01f)
        assertEquals(0f, BubbleV41Math.dockGroupHeightPx(48f, 8f, 0, 16f), 0.01f)
        assertEquals(16f + 3f * 48f + 2f * 8f, BubbleV41Math.dockGroupHeightPx(48f, 8f, 3, 16f), 0.01f)
    }
}