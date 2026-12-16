package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 迷你浮窗停靠：从右上角起、从右往左、排满换行。
 *
 * 基准取本机真机（1240×2772，density 3.5，原厂 `getLeftRightLimitInMini`/`getTopBottomLimitInMini`
 * 量级 60/140），场景是「4 扇小窗一次收成迷你浮窗」——用户现场反馈全部叠在屏幕中间。
 */
internal class MiniDockLayoutTest {

    private val metrics =
        MiniDockLayout.Metrics(
            screenWidth = 1240,
            screenHeight = 2772,
            sideLimit = 60,
            topLimit = 140,
            gapPx = 16,
        )

    /** 一扇满宽小窗（launch 宽 1240、可见比例 0.28）→ 可见 347×617。 */
    private val anchor = MiniDockLayout.Box(0, 0, 1240, 2204)
    private val visibleWidth = 347
    private val visibleHeight = 617

    private fun dock(occupied: List<MiniDockLayout.Box>) =
        MiniDockLayout.dock(anchor, visibleWidth, visibleHeight, occupied, metrics)

    @Test
    fun `第一扇落在右上角`() {
        val box = dock(emptyList())
        assertEquals(1240 - 60 - 347, box.left)
        assertEquals(140, box.top)
        assertEquals(
            "尺寸保持 launch 尺寸，只挪左上角",
            1240,
            box.width,
        )
    }

    @Test
    fun `第二扇在第一扇左边`() {
        val first = dock(emptyList())
        val second = dock(listOf(visibleOf(first)))
        assertEquals(first.left - (visibleWidth + metrics.gapPx), second.left)
        assertEquals(first.top, second.top)
    }

    @Test
    fun `第三扇继续往左`() {
        val first = dock(emptyList())
        val second = dock(listOf(visibleOf(first)))
        val third = dock(listOf(visibleOf(first), visibleOf(second)))
        assertEquals(second.left - (visibleWidth + metrics.gapPx), third.left)
        assertEquals(first.top, third.top)
    }

    @Test
    fun `一行排满后换到下一行仍然从右开始`() {
        val first = dock(emptyList())
        val second = dock(listOf(visibleOf(first)))
        val third = dock(listOf(visibleOf(first), visibleOf(second)))
        val fourth = dock(listOf(visibleOf(first), visibleOf(second), visibleOf(third)))
        assertEquals("换行后回到最右", first.left, fourth.left)
        assertEquals("换行后才往下", first.top + visibleHeight + metrics.gapPx, fourth.top)
    }

    @Test
    fun `已停靠的窗不会被覆盖`() {
        val first = dock(emptyList())
        val second = dock(listOf(visibleOf(first)))
        assertTrue(
            "第二扇与第一扇必须留出间距",
            !visibleOf(second).intersectsGap(visibleOf(first), 0),
        )
    }

    @Test
    fun `横向空间不足时往下换行而不是出屏`() {
        val tiny =
            MiniDockLayout.Metrics(
                screenWidth = 600,
                screenHeight = 1200,
                sideLimit = 20,
                topLimit = 60,
                gapPx = 10,
            )
        val first = MiniDockLayout.dock(anchor, 300, 400, emptyList(), tiny)
        val second = MiniDockLayout.dock(anchor, 300, 400, listOf(visibleOf(first, 300, 400)), tiny)
        assertEquals("放不下第二列就直接换行", first.top + 400 + tiny.gapPx, second.top)
        assertEquals(first.left, second.left)
    }

    @Test
    fun `一位难求时叠回右上角`() {
        val full = MiniDockLayout.Metrics(
            screenWidth = 800,
            screenHeight = 900,
            sideLimit = 20,
            topLimit = 60,
            gapPx = 10,
        )
        // 可见 400×400，一屏只放得下一扇；再塞第二扇必然到处都是占位。
        val occupied =
            listOf(
                MiniDockLayout.Box(380, 60, 780, 460),
                MiniDockLayout.Box(380, 470, 780, 870),
                MiniDockLayout.Box(-20, 60, 380, 460),
            )
        val box = MiniDockLayout.dock(anchor, 400, 400, occupied, full)
        assertEquals("兜底仍回右上角", 800 - 20 - 400, box.left)
        assertEquals(60, box.top)
    }

    @Test
    fun `相邻两扇的可见间隙正好等于 gapPx`() {
        // 用户 2026-12-17：间隙太近，「感觉不是系统的安排」。原厂 `getDefaultMiniRect` 的间隙
        // 就是 `getLeftRightLimitInMini()`，这里断言 gap 原样体现在两扇之间。
        val sys = metrics.copy(gapPx = metrics.sideLimit)
        val first = MiniDockLayout.dock(anchor, visibleWidth, visibleHeight, emptyList(), sys)
        val second =
            MiniDockLayout.dock(anchor, visibleWidth, visibleHeight, listOf(visibleOf(first)), sys)
        assertEquals(sys.gapPx, first.left - (second.left + visibleWidth))
        assertEquals(first.top, second.top)
    }

    @Test
    fun `已停靠的浮窗判据认原厂迷你宽`() {
        // 用户 2026-12-17：「下一次收起会把之前的整体下移」，期望填空。
        // 判据命中时 hook 会原地返回，这扇窗不再参与找空位。
        assertTrue("可见宽等于原厂迷你宽 → 已在迷你态", MiniDockLayout.isAlreadyDocked(298, 298))
        assertTrue("±5% 内的抖动仍算同一扇", MiniDockLayout.isAlreadyDocked(305, 298))
        assertTrue("全屏小窗的可见宽（1240）→ 不是迷你态", !MiniDockLayout.isAlreadyDocked(1240, 298))
        assertTrue("拿不到迷你宽时不能误判", !MiniDockLayout.isAlreadyDocked(298, 0))
    }

    private fun visibleOf(box: MiniDockLayout.Box, width: Int = visibleWidth, height: Int = visibleHeight) =
        MiniDockLayout.Box(box.left, box.top, box.left + width, box.top + height)
}
