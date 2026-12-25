package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleV4SettingsTest {
    @Test
    fun defaultsMatchProductDesign() {
        val cfg = BubbleV4Settings()
        assertEquals("squircle", cfg.bubbleShape)
        assertEquals(62, cfg.bubbleSizeDp)
        assertEquals(12, cfg.bubbleGapDp)
        assertEquals(92, cfg.bubbleOpacity)
        assertEquals("glass", cfg.bubbleSurface)
        assertTrue(cfg.showBubbleBadge)
        assertEquals("capsule", cfg.dockHandleStyle)
        assertEquals(54, cfg.dockHandleHeightDp)
        assertEquals(22, cfg.dockHandleWidthDp)
        assertEquals(42, cfg.dockIconSizeDp)
        assertEquals(10, cfg.dockOverlapDp)
        assertEquals(90, cfg.dockOpacity)
        assertEquals("gray", cfg.dockColor)
        assertTrue(cfg.dockBadge)
        assertTrue(cfg.dockBreathe)
        assertEquals(246, cfg.dialogueWidthDp)
        assertEquals(68, cfg.fullHeightPercent)
        assertEquals("3", cfg.fullLines)
        assertTrue(cfg.scrimClose)
        assertEquals(6, cfg.autoDockSeconds)
        assertEquals("popup", cfg.dockNewBehavior)
        assertEquals(0, cfg.panelAutoCollapseSeconds)
        assertTrue(cfg.motion)
        assertTrue(cfg.haptic)
        assertEquals("right", cfg.dockSide)
        assertEquals(36, cfg.stackYPercent)
        assertEquals(40, cfg.dockAnchorPercent)
        assertFalse(cfg.dockOnLeft)
        assertTrue(cfg.badgeOnTop)
        assertEquals(3, cfg.fullBodyMaxLines)
    }

    @Test
    fun normalizedClampsNumbersAndFallsBackEnums() {
        val normalized =
            BubbleV4Settings(
                bubbleShape = "triangle",
                bubbleSizeDp = 999,
                bubbleNameLayout = "unknown",
                bubbleBadgePos = "somewhere",
                bubbleGapDp = 1,
                bubbleOpacity = 10,
                bubbleSurface = "chrome",
                dockHandleStyle = "weird",
                dockHandleHeightDp = 1,
                dockHandleWidthDp = 99,
                dockIconSizeDp = 1,
                dockOverlapDp = 99,
                dockOpacity = 1,
                dockColor = "neon",
                dialogueWidthDp = 999,
                fullHeightPercent = 1,
                fullLines = "9",
                autoDockSeconds = 99,
                dockNewBehavior = "unknown",
                panelAutoCollapseSeconds = 2,
                dockSide = "top",
                stackYPercent = 0,
                dockAnchorPercent = 100,
            ).normalized()

        assertEquals("squircle", normalized.bubbleShape)
        assertEquals(72, normalized.bubbleSizeDp)
        assertEquals("inside", normalized.bubbleNameLayout)
        assertEquals("top-right", normalized.bubbleBadgePos)
        assertEquals(8, normalized.bubbleGapDp)
        assertEquals(75, normalized.bubbleOpacity)
        assertEquals("glass", normalized.bubbleSurface)
        assertEquals("capsule", normalized.dockHandleStyle)
        assertEquals(40, normalized.dockHandleHeightDp)
        assertEquals(32, normalized.dockHandleWidthDp)
        assertEquals(36, normalized.dockIconSizeDp)
        assertEquals(18, normalized.dockOverlapDp)
        assertEquals(70, normalized.dockOpacity)
        assertEquals("gray", normalized.dockColor)
        assertEquals(280, normalized.dialogueWidthDp)
        assertEquals(45, normalized.fullHeightPercent)
        assertEquals("3", normalized.fullLines)
        assertEquals(15, normalized.autoDockSeconds)
        assertEquals("popup", normalized.dockNewBehavior)
        assertEquals(5, normalized.panelAutoCollapseSeconds)
        assertEquals("right", normalized.dockSide)
        assertEquals(12, normalized.stackYPercent)
        assertEquals(86, normalized.dockAnchorPercent)
    }

    @Test
    fun panelAutoCollapseOffStaysOffAndNonZeroClampsToFive() {
        assertEquals(0, BubbleV4Settings(panelAutoCollapseSeconds = 0).normalized().panelAutoCollapseSeconds)
        assertEquals(5, BubbleV4Settings(panelAutoCollapseSeconds = 1).normalized().panelAutoCollapseSeconds)
        assertEquals(30, BubbleV4Settings(panelAutoCollapseSeconds = 31).normalized().panelAutoCollapseSeconds)
    }

    @Test
    fun fullBodyLinesMapsPickerValues() {
        assertEquals(2, BubbleV4Settings(fullLines = BubbleV4Settings.LINES_2).fullBodyMaxLines)
        assertEquals(3, BubbleV4Settings(fullLines = BubbleV4Settings.LINES_3).fullBodyMaxLines)
        assertEquals(0, BubbleV4Settings(fullLines = BubbleV4Settings.LINES_FULL).fullBodyMaxLines)
    }

    @Test
    fun applySettingUpdatesOnlyTargetFieldAndNormalizes() {
        val base = ModuleSettingsSnapshot()
        val shaped = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.SHAPE, text = BubbleV4Settings.SHAPE_CIRCLE))
        assertEquals(BubbleV4Settings.SHAPE_CIRCLE, shaped.bubbleV4.bubbleShape)
        assertEquals(base.bubbleV4.bubbleOpacity, shaped.bubbleV4.bubbleOpacity)

        val clamped = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.SIZE, number = 999))
        assertEquals(BubbleV4Settings.MAX_BUBBLE_SIZE_DP, clamped.bubbleV4.bubbleSizeDp)

        val disabled = applyBubbleSetting(ModuleSettingsSnapshot(bubbleEnabled = true), BubbleSettingChange(BubbleSettingKey.ENABLED, flag = false))
        assertFalse(disabled.bubbleEnabled)
        assertTrue(base.bubbleEnabled.not() || disabled.bubbleEnabled.not())

        val width = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.DIALOGUE_WIDTH, number = 260))
        assertEquals(260, width.bubbleV4.dialogueWidthDp)

        val side = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.DOCK_SIDE, text = BubbleV4Settings.SIDE_LEFT))
        assertEquals(BubbleV4Settings.SIDE_LEFT, side.bubbleV4.dockSide)
        assertTrue(side.bubbleV4.dockOnLeft)

        val badge = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.SHOW_BADGE, flag = false))
        assertFalse(badge.bubbleV4.showBubbleBadge)

        val panelAuto = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.PANEL_AUTO_COLLAPSE, number = 15))
        assertEquals(15, panelAuto.bubbleV4.panelAutoCollapseSeconds)

        val motion = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.MOTION, flag = false))
        assertFalse(motion.bubbleV4.motion)
    }

    @Test
    fun roundTripPersistsEveryV4Field() {
        val preferences = InMemoryPreferences()
        val custom =
            BubbleV4Settings(
                bubbleShape = BubbleV4Settings.SHAPE_PILL,
                bubbleSizeDp = 70,
                bubbleNameLayout = BubbleV4Settings.NAME_TAG,
                bubbleBadgePos = BubbleV4Settings.BADGE_BOTTOM_RIGHT,
                bubbleGapDp = 16,
                bubbleOpacity = 80,
                bubbleSurface = BubbleV4Settings.SURFACE_TINT,
                showBubbleBadge = false,
                dockHandleStyle = BubbleV4Settings.DOCK_STYLE_ICON,
                dockHandleHeightDp = 66,
                dockHandleWidthDp = 30,
                dockIconSizeDp = 50,
                dockOverlapDp = 4,
                dockOpacity = 75,
                dockColor = BubbleV4Settings.DOCK_COLOR_APP,
                dockBadge = false,
                dockBreathe = false,
                dialogueWidthDp = 270,
                fullHeightPercent = 75,
                fullLines = BubbleV4Settings.LINES_FULL,
                scrimClose = false,
                autoDockSeconds = 12,
                dockNewBehavior = BubbleV4Settings.NEW_BEHAVIOR_BREATHE,
                panelAutoCollapseSeconds = 20,
                motion = false,
                haptic = false,
                dockSide = BubbleV4Settings.SIDE_LEFT,
                stackYPercent = 60,
                dockAnchorPercent = 70,
            )
        val editor = preferences.edit()
        custom.writeTo(editor)
        editor.apply()

        assertEquals(custom, BubbleV4Settings.readFrom(preferences))
    }
}