package io.github.mangi.flymefreeform.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 小白条点击识别（2026-12-19）。
 *
 * 这里的每一条都对应一个真机上踩过的判据：上滑不能被当成点击、按住不能、
 * 连点两下要合判成双击、双击成立之后挂起的单击不能再补发。
 */
class NavHandleGestureEngineTest {
    private val engine = NavHandleGestureEngine(slopPx = 24f, longPressMs = 450L, doubleTapMs = 300L)

    @Test
    fun stillShortPressIsSingleTap() {
        engine.begin(100f, 2700f, 1_000L)
        assertEquals(TapKind.Single, engine.finish(103f, 2701f, 1_080L))
    }

    @Test
    fun swipeBeyondSlopIsNotATap() {
        engine.begin(100f, 2700f, 1_000L)
        assertNull("上滑回桌面不能被判成点了小白条", engine.finish(100f, 2400f, 1_120L))
    }

    /** @author bomo 2026-12-19：按住超过长按阈值不再丢弃，交成 [TapKind.Long] 给「浮窗底部长按」。 */
    @Test
    fun heldLongerThanLongPressIsLongTap() {
        engine.begin(100f, 2700f, 1_000L)
        assertEquals(TapKind.Long, engine.finish(100f, 2700f, 1_460L))
    }

    @Test
    fun longTapDoesNotLeaveNothingPending() {
        engine.begin(100f, 2700f, 1_000L)
        engine.finish(100f, 2700f, 1_460L)
        assertFalse("长按不该挂起一次单击", engine.hasPendingSingle())
    }

    @Test
    fun twoQuickTapsBecomeDoubleTap() {
        engine.begin(100f, 2700f, 1_000L)
        assertEquals(TapKind.Single, engine.finish(100f, 2700f, 1_060L))
        engine.begin(100f, 2700f, 1_200L)
        assertEquals(TapKind.Double, engine.finish(100f, 2700f, 1_260L))
    }

    @Test
    fun tapsFurtherApartThanDoubleTapWindowStayTwoSingles() {
        engine.begin(100f, 2700f, 1_000L)
        assertEquals(TapKind.Single, engine.finish(100f, 2700f, 1_060L))
        engine.begin(100f, 2700f, 1_400L)
        assertEquals(TapKind.Single, engine.finish(100f, 2700f, 1_460L))
    }

    @Test
    fun pendingSingleIsConsumedOnlyAfterTheDoubleTapWindow() {
        engine.begin(100f, 2700f, 1_000L)
        engine.finish(100f, 2700f, 1_060L)

        assertFalse("窗口内还在等第二下", engine.consumePendingSingle(1_100L))
        assertTrue(engine.consumePendingSingle(1_400L))
        assertFalse("交出去之后不许再交一次", engine.consumePendingSingle(1_500L))
    }

    @Test
    fun doubleTapEatsThePendingSingle() {
        engine.begin(100f, 2700f, 1_000L)
        engine.finish(100f, 2700f, 1_060L)
        engine.begin(100f, 2700f, 1_150L)
        assertEquals(TapKind.Double, engine.finish(100f, 2700f, 1_200L))

        assertFalse("双击成立后单击任务不能再补发", engine.consumePendingSingle(1_600L))
        assertFalse(engine.hasPendingSingle())
    }

    @Test
    fun cancelDropsTheCurrentTouchButKeepsThePendingSingle() {
        engine.begin(100f, 2700f, 1_000L)
        engine.finish(100f, 2700f, 1_060L)
        engine.begin(100f, 2700f, 1_120L)
        engine.interrupt()

        assertNull(engine.finish(100f, 2700f, 1_150L))
        assertTrue("被打断的这一下不该抹掉先前那一击", engine.hasPendingSingle())
    }

    @Test
    fun resetClearsEverything() {
        engine.begin(100f, 2700f, 1_000L)
        engine.finish(100f, 2700f, 1_060L)
        engine.reset()

        assertFalse(engine.hasPendingSingle())
        assertNull(engine.finish(100f, 2700f, 1_070L))
    }
}
