package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertEquals
import org.junit.Test

/** 旧「关闭手势 + 快捷回收」双档 → 新手势位矩阵的迁移（2026-12-19）。 */
class WindowGestureMigrationTest {
    @Test
    fun singleTapCloseMapsToOutsideSingle() {
        val (single, double) =
            migrateLegacyOutsideTap(OutsideTapCloseMode.SingleTap, OutsideTapAction.Default)
        assertEquals(WindowGestureAction.Close, single)
        assertEquals(WindowGestureAction.None, double)
    }

    @Test
    fun doubleTapCloseMapsToOutsideDouble() {
        val (single, double) =
            migrateLegacyOutsideTap(OutsideTapCloseMode.DoubleTap, OutsideTapAction.Default)
        assertEquals(WindowGestureAction.None, single)
        assertEquals(WindowGestureAction.Close, double)
    }

    @Test
    fun miniFloatMapsToOutsideSingle() {
        val (single, double) =
            migrateLegacyOutsideTap(OutsideTapCloseMode.Disabled, OutsideTapAction.MiniFloat)
        assertEquals(WindowGestureAction.MiniFloat, single)
        assertEquals(WindowGestureAction.None, double)
    }

    @Test
    fun miniBubbleIsPreservedButUnreachable() {
        val (single, _) =
            migrateLegacyOutsideTap(OutsideTapCloseMode.Disabled, OutsideTapAction.MiniBubble)
        assertEquals(WindowGestureAction.MiniBubble, single)
        // 通道未接：迁移后保留存储值，但生效判定按 None 处理，UI 也不暴露。
        assertEquals(false, single.isReachable)
    }

    @Test
    fun passThroughMapsToBothNone() {
        val (single, double) =
            migrateLegacyOutsideTap(OutsideTapCloseMode.Disabled, OutsideTapAction.PassThrough)
        assertEquals(WindowGestureAction.None, single)
        assertEquals(WindowGestureAction.None, double)
    }

    @Test
    fun unreachableGestureFallsBackToNoneWhenEffective() {
        val snapshot =
            ModuleSettingsSnapshot(
                windowGestureOutsideSingle = WindowGestureAction.MiniBubble,
                windowGestureOutsideDouble = WindowGestureAction.None,
            )
        assertEquals(WindowGestureAction.None, snapshot.effectiveWindowGestureOutsideSingle)
        assertEquals(false, snapshot.windowGestureNeedsOutsideRegion)
    }

    @Test
    fun systemGateOffDisablesBothSlots() {
        val snapshot =
            ModuleSettingsSnapshot(
                categorySystemEnabled = false,
                windowGestureOutsideSingle = WindowGestureAction.Close,
                windowGestureOutsideDouble = WindowGestureAction.MiniFloat,
            )
        assertEquals(WindowGestureAction.None, snapshot.effectiveWindowGestureOutsideSingle)
        assertEquals(WindowGestureAction.None, snapshot.effectiveWindowGestureOutsideDouble)
        assertEquals(false, snapshot.windowGestureNeedsOutsideRegion)
    }
}
