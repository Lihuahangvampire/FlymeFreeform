package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BubbleV4SettingsTest {
    @Test
    fun defaultsMatchV41ProductDesign() {
        val cfg = BubbleV4Settings()
        assertEquals("squircle", cfg.bubbleShape)
        assertEquals(62, cfg.bubbleSizeDp)
        assertEquals(10, cfg.bubbleGapDp)
        assertEquals(92, cfg.bubbleOpacity)
        assertEquals("glass", cfg.bubbleSurface)
        assertTrue(cfg.showBubbleBadge)
        assertEquals("icon", cfg.dockHandleStyle)
        assertEquals(54, cfg.dockHandleHeightDp)
        assertEquals(22, cfg.dockHandleWidthDp)
        assertEquals(90, cfg.capsuleOpacity)
        assertEquals(56, cfg.iconHandleSizeDp)
        assertEquals(33, cfg.iconHandlePeekPercent)
        assertEquals(90, cfg.iconHandleOpacity)
        assertEquals(4, cfg.barWidthDp)
        assertEquals(48, cfg.barHeightDp)
        assertEquals(90, cfg.barOpacity)
        assertEquals("gray", cfg.barColor)
        assertEquals("gray", cfg.dockColor)
        assertEquals(52, cfg.dockIconSizeDp)
        assertEquals(8, cfg.dockIconSpacingDp)
        assertEquals(4, cfg.hintDurationSeconds)
        assertEquals(50, cfg.dockIconSpacingPercent)
        assertTrue(cfg.showDockHandle)
        assertTrue(cfg.dockBadge)
        assertTrue(cfg.dockBreathe)
        assertEquals(236, cfg.dialogueWidthDp)
        assertEquals(2, cfg.dialogueVisibleRows)
        assertTrue(cfg.dialogueAutoScroll)
        assertEquals(3000, cfg.dialogueScrollIntervalMs)
        assertEquals(62, cfg.fullHeightPercent)
        assertEquals("3", cfg.fullLines)
        assertTrue(cfg.scrimClose)
        assertEquals(6, cfg.autoDockSeconds)
        assertEquals("popup", cfg.dockNewBehavior)
        assertEquals(0, cfg.panelAutoCollapseSeconds)
        assertTrue(cfg.motion)
        assertTrue(cfg.haptic)
        assertEquals("right", cfg.dockSide)
        assertEquals(36, cfg.stackYPercent)
        assertEquals(78, cfg.dockAnchorPercent)
        assertFalse(cfg.dockOnLeft)
        assertTrue(cfg.badgeOnTop)
        assertEquals(3, cfg.fullBodyMaxLines)
        assertEquals(90, cfg.handleOpacity())
    }

    @Test
    fun handleOpacityIsStyleSpecific() {
        val cfg = BubbleV4Settings(capsuleOpacity = 51, iconHandleOpacity = 62, barOpacity = 73)
        assertEquals(51, cfg.copy(dockHandleStyle = BubbleV4Settings.DOCK_STYLE_CAPSULE).handleOpacity())
        assertEquals(62, cfg.copy(dockHandleStyle = BubbleV4Settings.DOCK_STYLE_ICON).handleOpacity())
        assertEquals(73, cfg.copy(dockHandleStyle = BubbleV4Settings.DOCK_STYLE_BAR).handleOpacity())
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
                capsuleOpacity = 1,
                iconHandleSizeDp = 999,
                iconHandlePeekPercent = 40,
                iconHandleOpacity = 2,
                barWidthDp = 99,
                barHeightDp = 1,
                barOpacity = 0,
                barColor = "pink",
                dockIconSizeDp = 1,
                dockIconSpacingDp = 99,
                dockColor = "neon",
                dialogueWidthDp = 999,
                dialogueVisibleRows = 9,
                dialogueScrollIntervalMs = 1,
                fullHeightPercent = 1,
                fullLines = "9",
                autoDockSeconds = 99,
                dockNewBehavior = "unknown",
                panelAutoCollapseSeconds = 2,
                dockSide = "top",
                stackYPercent = 0,
                dockAnchorPercent = 100,
                hintDurationSeconds = 99,
                dockIconSpacingPercent = -99,
                showDockHandle = false,
            ).normalized()

        assertEquals("squircle", normalized.bubbleShape)
        assertEquals(72, normalized.bubbleSizeDp)
        assertEquals("inside", normalized.bubbleNameLayout)
        assertEquals("top-right", normalized.bubbleBadgePos)
        assertEquals(8, normalized.bubbleGapDp)
        assertEquals(75, normalized.bubbleOpacity)
        assertEquals("glass", normalized.bubbleSurface)
        assertEquals("icon", normalized.dockHandleStyle)
        assertEquals(40, normalized.dockHandleHeightDp)
        assertEquals(32, normalized.dockHandleWidthDp)
        assertEquals(40, normalized.capsuleOpacity)
        assertEquals(68, normalized.iconHandleSizeDp)
        assertEquals(33, normalized.iconHandlePeekPercent)
        assertEquals(40, normalized.iconHandleOpacity)
        assertEquals(8, normalized.barWidthDp)
        assertEquals(32, normalized.barHeightDp)
        assertEquals(40, normalized.barOpacity)
        assertEquals("gray", normalized.barColor)
        assertEquals(40, normalized.dockIconSizeDp)
        assertEquals(16, normalized.dockIconSpacingDp)
        assertEquals("gray", normalized.dockColor)
        assertEquals(280, normalized.dialogueWidthDp)
        assertEquals(2, normalized.dialogueVisibleRows)
        assertEquals(2000, normalized.dialogueScrollIntervalMs)
        assertEquals(45, normalized.fullHeightPercent)
        assertEquals("3", normalized.fullLines)
        assertEquals(15, normalized.autoDockSeconds)
        assertEquals("popup", normalized.dockNewBehavior)
        assertEquals(5, normalized.panelAutoCollapseSeconds)
        assertEquals("right", normalized.dockSide)
        assertEquals(12, normalized.stackYPercent)
        assertEquals(86, normalized.dockAnchorPercent)
        assertEquals(10, normalized.hintDurationSeconds)
        assertEquals(-50, normalized.dockIconSpacingPercent)
        assertFalse(normalized.showDockHandle)
        assertEquals(52, BubbleV4Settings(dockAnchorPercent = 0).normalized().dockAnchorPercent)
        assertEquals(100, BubbleV4Settings(dockIconSpacingPercent = 999).normalized().dockIconSpacingPercent)
    }

    @Test
    fun peekPercentSnapsToAllowedOptions() {
        assertEquals(25, BubbleV4Settings(iconHandlePeekPercent = 20).normalized().iconHandlePeekPercent)
        assertEquals(33, BubbleV4Settings(iconHandlePeekPercent = 40).normalized().iconHandlePeekPercent)
        assertEquals(50, BubbleV4Settings(iconHandlePeekPercent = 80).normalized().iconHandlePeekPercent)
    }

    @Test
    fun scrollIntervalSnapsToOfferedOptions() {
        assertEquals(2000, BubbleV4Settings(dialogueScrollIntervalMs = 2200).normalized().dialogueScrollIntervalMs)
        assertEquals(3000, BubbleV4Settings(dialogueScrollIntervalMs = 3100).normalized().dialogueScrollIntervalMs)
        assertEquals(4000, BubbleV4Settings(dialogueScrollIntervalMs = 3900).normalized().dialogueScrollIntervalMs)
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
    fun resetPositionRestoresDefaults() {
        val base =
            ModuleSettingsSnapshot(
                bubbleV4 =
                    BubbleV4Settings(
                        dockSide = BubbleV4Settings.SIDE_LEFT,
                        stackYPercent = 70,
                        dockAnchorPercent = 80,
                    ),
            )
        val reset = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.RESET_POSITION))
        assertEquals("right", reset.bubbleV4.dockSide)
        assertEquals(36, reset.bubbleV4.stackYPercent)
        assertEquals(78, reset.bubbleV4.dockAnchorPercent)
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

        val spacing = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.DOCK_SPACING, number = 12))
        assertEquals(12, spacing.bubbleV4.dockIconSpacingDp)

        val visible = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.DIALOGUE_VISIBLE, number = 1))
        assertEquals(1, visible.bubbleV4.dialogueVisibleRows)

        val scroll = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.DIALOGUE_SCROLL_MS, number = 4000))
        assertEquals(4000, scroll.bubbleV4.dialogueScrollIntervalMs)

        val autoScroll = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.DIALOGUE_AUTO_SCROLL, flag = false))
        assertFalse(autoScroll.bubbleV4.dialogueAutoScroll)

        val bar = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.BAR_COLOR, text = BubbleV4Settings.BAR_COLOR_WHITE))
        assertEquals(BubbleV4Settings.BAR_COLOR_WHITE, bar.bubbleV4.barColor)

        val badge = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.SHOW_BADGE, flag = false))
        assertFalse(badge.bubbleV4.showBubbleBadge)

        val panelAuto = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.PANEL_AUTO_COLLAPSE, number = 15))
        assertEquals(15, panelAuto.bubbleV4.panelAutoCollapseSeconds)

        val motion = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.MOTION, flag = false))
        assertFalse(motion.bubbleV4.motion)

        val anchor = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.DOCK_ANCHOR, number = 60))
        assertEquals(60, anchor.bubbleV4.dockAnchorPercent)

        val hint = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.HINT_DURATION, number = 8))
        assertEquals(8, hint.bubbleV4.hintDurationSeconds)

        val spacingPercent =
            applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.ICON_SPACING_PERCENT, number = -20))
        assertEquals(-20, spacingPercent.bubbleV4.dockIconSpacingPercent)

        val hideHandle = applyBubbleSetting(base, BubbleSettingChange(BubbleSettingKey.SHOW_DOCK_HANDLE, flag = false))
        assertFalse(hideHandle.bubbleV4.showDockHandle)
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
                dockHandleStyle = BubbleV4Settings.DOCK_STYLE_BAR,
                dockHandleHeightDp = 66,
                dockHandleWidthDp = 30,
                capsuleOpacity = 77,
                iconHandleSizeDp = 64,
                iconHandlePeekPercent = 50,
                iconHandleOpacity = 66,
                barWidthDp = 6,
                barHeightDp = 60,
                barOpacity = 55,
                barColor = BubbleV4Settings.BAR_COLOR_WHITE,
                dockIconSizeDp = 50,
                dockIconSpacingDp = 12,
                dockColor = BubbleV4Settings.DOCK_COLOR_APP,
                dockBadge = false,
                dockBreathe = false,
                dialogueWidthDp = 270,
                dialogueVisibleRows = 1,
                dialogueAutoScroll = false,
                dialogueScrollIntervalMs = 4000,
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
                hintDurationSeconds = 7,
                dockIconSpacingPercent = -25,
                showDockHandle = false,
            )
        val editor = preferences.edit()
        custom.writeTo(editor)
        editor.apply()

        assertEquals(custom, BubbleV4Settings.readFrom(preferences))
    }

    @Test
    fun readFromIgnoresLegacyAnchorKeyAndFallsBackToDefaultForInvalidAnchor() {
        val legacy = InMemoryPreferences()
        legacy.edit().putInt("bubble_v4_dock_anchor_percent_v1", 40).apply()
        assertEquals(BubbleV4Settings.DEFAULT_DOCK_ANCHOR_PERCENT, BubbleV4Settings.readFrom(legacy).dockAnchorPercent)

        val invalid = InMemoryPreferences()
        invalid.edit().putInt(BubbleV4Settings.KEY_DOCK_ANCHOR, 100).apply()
        assertEquals(BubbleV4Settings.DEFAULT_DOCK_ANCHOR_PERCENT, BubbleV4Settings.readFrom(invalid).dockAnchorPercent)

        val valid = InMemoryPreferences()
        valid.edit().putInt(BubbleV4Settings.KEY_DOCK_ANCHOR, 56).apply()
        assertEquals(56, BubbleV4Settings.readFrom(valid).dockAnchorPercent)
    }

    @Test
    fun bubblePositionNormalizesSideAndRanges() {
        val pos = BubblePosition("left", 5, 120).normalized()
        assertEquals("left", pos.dockSide)
        assertEquals(12, pos.stackYPercent)
        assertEquals(86, pos.dockAnchorPercent)
        assertEquals("right", BubblePosition("top", 40, 40).normalized().dockSide)
    }

    @Test
    fun sharedBubblePositionCodecRoundTripsAndRejectsCorruptValues() {
        val position = BubblePosition("right", 36, 62)
        assertEquals("right,36,62", SharedSettings.encodeBubblePosition(position))
        assertEquals(position, SharedSettings.decodeBubblePosition("right,36,62"))
        assertEquals(BubblePosition("left", 50, 86), SharedSettings.decodeBubblePosition("left,50,86"))

        assertNull(SharedSettings.decodeBubblePosition(null))
        assertNull(SharedSettings.decodeBubblePosition(""))
        assertNull(SharedSettings.decodeBubblePosition("right,36"))
        assertNull(SharedSettings.decodeBubblePosition("top,36,62"))
        assertNull(SharedSettings.decodeBubblePosition("right,x,62"))
        assertNull(SharedSettings.decodeBubblePosition("right,5,62"))
        assertNull(SharedSettings.decodeBubblePosition("right,36,120"))
    }
}