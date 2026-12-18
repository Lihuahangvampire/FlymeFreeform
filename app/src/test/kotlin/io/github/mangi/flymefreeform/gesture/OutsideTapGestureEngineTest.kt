package io.github.mangi.flymefreeform.gesture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 手势位模型（2026-12-19）下的分类器单测。
 *
 * 与旧版的差别：`finish` 返回 [TapKind] 而不是布尔；双击位配了动作时单击会被挂起，
 * 由 `consumePendingSingle` 在双击超时后取走。
 */
class OutsideTapGestureEngineTest {
    private val task = Any()

    @Test
    fun singleTapFiresImmediatelyWhenDoubleSlotIsIdle() {
        val engine = engine(deferred = false)
        engine.begin(task, 1, 100f, 200f, 10L, captured = true)

        assertEquals(
            TapKind.Single,
            engine.finish(task, 1, 102f, 202f, 100L, 500L, 8f, 300L, 40f),
        )
        assertFalse(engine.hasPendingSingle())
    }

    @Test
    fun failedCaptureDoesNotFire() {
        val engine = engine(deferred = false)
        engine.begin(task, 1, 100f, 200f, 10L, captured = false)

        assertEquals(TapKind.None, engine.finish(task, 1, 100f, 200f, 100L, 500L, 8f, 300L, 40f))
    }

    @Test
    fun deferredSingleIsHeldUntilTimeout() {
        val engine = engine(deferred = true)
        engine.begin(task, 1, 0f, 0f, 0L, captured = true)

        assertEquals(TapKind.None, engine.finish(task, 1, 0f, 0f, 50L, 500L, 8f, 300L, 40f))
        assertTrue(engine.hasPendingSingle())
        assertEquals(task, engine.consumePendingSingle())
        assertFalse(engine.hasPendingSingle())
        assertNull(engine.consumePendingSingle())
    }

    @Test
    fun secondTapBecomesDoubleAndCancelsDeferredSingle() {
        val engine = engine(deferred = true)
        engine.begin(task, 1, 100f, 200f, 10L, captured = true)
        assertEquals(TapKind.None, engine.finish(task, 1, 100f, 200f, 50L, 500L, 8f, 300L, 40f))

        engine.begin(task, 1, 110f, 205f, 100L, captured = true)
        assertEquals(
            TapKind.Double,
            engine.finish(task, 1, 110f, 205f, 130L, 500L, 8f, 300L, 40f),
        )
        assertFalse(engine.hasPendingSingle())
        assertNull(engine.consumePendingSingle())
    }

    @Test
    fun doubleTapTimeoutStartsANewPair() {
        val engine = engine(deferred = true)
        engine.begin(task, 1, 0f, 0f, 0L, captured = true)
        assertEquals(TapKind.None, engine.finish(task, 1, 0f, 0f, 10L, 500L, 8f, 100L, 40f))
        // 第一击的挂起由定时器取走
        assertEquals(task, engine.consumePendingSingle())

        engine.begin(task, 1, 0f, 0f, 200L, captured = true)
        assertEquals(TapKind.None, engine.finish(task, 1, 0f, 0f, 210L, 500L, 8f, 100L, 40f))
        assertTrue(engine.hasPendingSingle())
    }

    @Test
    fun distantSecondTapIsNotADoubleTap() {
        val engine = engine(deferred = true)
        engine.begin(task, 1, 0f, 0f, 0L, captured = true)
        assertEquals(TapKind.None, engine.finish(task, 1, 0f, 0f, 10L, 500L, 8f, 300L, 40f))
        engine.consumePendingSingle()

        engine.begin(task, 1, 100f, 100f, 20L, captured = true)
        assertEquals(TapKind.None, engine.finish(task, 1, 100f, 100f, 30L, 500L, 8f, 300L, 40f))
        assertTrue(engine.hasPendingSingle())
    }

    @Test
    fun interruptDropsPendingSingle() {
        val engine = engine(deferred = true)
        engine.begin(task, 1, 0f, 0f, 0L, captured = true)
        assertEquals(TapKind.None, engine.finish(task, 1, 0f, 0f, 10L, 500L, 8f, 300L, 40f))

        engine.interrupt()
        assertFalse(engine.hasPendingSingle())
        assertNull(engine.consumePendingSingle())
    }

    @Test
    fun movementMultiTouchAndLongPressCancel() {
        val moving = engine(deferred = false)
        moving.begin(task, 1, 0f, 0f, 0L, captured = true)
        moving.move(task, 1, 1, 20f, 0f, 8f)
        assertEquals(TapKind.None, moving.finish(task, 1, 20f, 0f, 50L, 500L, 8f, 300L, 40f))

        val multiTouch = engine(deferred = false)
        multiTouch.begin(task, 1, 0f, 0f, 0L, captured = true)
        multiTouch.move(task, 1, 2, 0f, 0f, 8f)
        assertEquals(TapKind.None, multiTouch.finish(task, 1, 0f, 0f, 50L, 500L, 8f, 300L, 40f))

        val longPress = engine(deferred = false)
        longPress.begin(task, 1, 0f, 0f, 0L, captured = true)
        assertEquals(TapKind.None, longPress.finish(task, 1, 0f, 0f, 501L, 500L, 8f, 300L, 40f))
    }

    @Test
    fun taskChangeClearsPendingDoubleTap() {
        val engine = engine(deferred = true)
        engine.begin(task, 1, 0f, 0f, 0L, captured = true)
        assertEquals(TapKind.None, engine.finish(task, 1, 0f, 0f, 10L, 500L, 8f, 300L, 40f))

        val otherTask = Any()
        engine.begin(otherTask, 1, 0f, 0f, 20L, captured = true)
        assertEquals(TapKind.None, engine.finish(otherTask, 1, 0f, 0f, 30L, 500L, 8f, 300L, 40f))
        // 换窗之后第二击不再算双击，只剩新的挂起单击
        assertTrue(engine.hasPendingSingle())
        assertEquals(otherTask, engine.consumePendingSingle())
    }

    @Test
    fun disablingRegionStopsFiring() {
        val engine = engine(deferred = false)
        engine.updateMode(false, false)
        engine.begin(task, 1, 0f, 0f, 0L, captured = true)

        assertEquals(TapKind.None, engine.finish(task, 1, 0f, 0f, 10L, 500L, 8f, 300L, 40f))
        assertFalse(engine.hasPendingSingle())
    }

    private fun engine(deferred: Boolean) =
        OutsideTapGestureEngine().also { it.updateMode(true, deferred) }
}
