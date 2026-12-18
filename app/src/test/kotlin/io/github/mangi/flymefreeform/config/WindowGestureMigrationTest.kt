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
    fun miniBubbleIsPreservedAndNowReachable() {
        val (single, _) =
            migrateLegacyOutsideTap(OutsideTapCloseMode.Disabled, OutsideTapAction.MiniBubble)
        assertEquals(WindowGestureAction.MiniBubble, single)
        // 2026-12-19 通道接通（notifyFlexibleTaskEvent(2002)）：迁移值原样保留，且可以直接生效。
        assertEquals(true, single.isReachable)
    }

    @Test
    fun passThroughMapsToBothNone() {
        val (single, double) =
            migrateLegacyOutsideTap(OutsideTapCloseMode.Disabled, OutsideTapAction.PassThrough)
        assertEquals(WindowGestureAction.None, single)
        assertEquals(WindowGestureAction.None, double)
    }

    @Test
    fun reachableGestureStaysEffective() {
        val snapshot =
            ModuleSettingsSnapshot(
                windowGestureOutsideSingle = WindowGestureAction.MiniBubble,
                windowGestureOutsideDouble = WindowGestureAction.None,
            )
        // 五档都已接线，没有「选了却按无动作处理」的档位。
        assertEquals(WindowGestureAction.MiniBubble, snapshot.effectiveWindowGestureOutsideSingle)
        assertEquals(true, snapshot.windowGestureNeedsOutsideRegion)
    }

    @Test
    fun homeOnlyOnHandleStillKeepsOutsideRegionOff() {
        val snapshot =
            ModuleSettingsSnapshot(
                windowGestureOutsideSingle = WindowGestureAction.None,
                windowGestureOutsideDouble = WindowGestureAction.None,
                windowGestureHandleSingle = WindowGestureAction.Home,
            )
        assertEquals(true, snapshot.effectiveWindowGestureHandleSingle.isReachable)
        assertEquals(WindowGestureAction.Home, snapshot.effectiveWindowGestureHandleSingle)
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
