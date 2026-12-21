package io.github.mangi.flymefreeform.config

import io.github.mangi.flymefreeform.config.CascadePlacement.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 小窗叠放错开的全部判定：步长、横向重叠过滤、逐级下挪、越界放弃、生效条件。
 *
 * 这些用例守的是「宁可叠着，也不要挪到状态栏里或屏幕外」——所以「算不出来」必须返回 null，
 * 而不是返回一个看起来差不多的坐标。
 */
internal class CascadePlacementTest {

    private val screenTop = 0
    private val screenBottom = 3000

    private fun span(top: Int, left: Int = 100, width: Int = 1000, height: Int = 900) =
        Span(left = left, top = top, right = left + width, bottom = top + height)

    @Test
    fun `步长按高度 12% 计算并夹在 60 到 240 之间`() {
        assertEquals(CascadePlacement.STEP_MIN_PX, CascadePlacement.step(100))
        assertEquals(120, CascadePlacement.step(1000))
        assertEquals(CascadePlacement.STEP_MAX_PX, CascadePlacement.step(4000))
    }

    @Test
    fun `步长上下限按当前 density 折算而不是固定像素`() {
        // 640dpi(4x)：15dp/60dp => 60/240px；C16 560dpi(3.5x)：52.5≈53 / 210px。
        assertEquals(60, CascadePlacement.step(100, density = 4f))
        assertEquals(240, CascadePlacement.step(4000, density = 4f))
        assertEquals(53, CascadePlacement.step(100, density = 3.5f))
        assertEquals(210, CascadePlacement.step(4000, density = 3.5f))
        assertEquals(210, CascadePlacement.step(1768, density = 3.5f))
    }

    @Test
    fun `头顶正上方有窗就往下挪一个步长`() {
        val top =
            CascadePlacement.cascadedTop(
                top = 500,
                visibleHeight = 900,
                visibleWidth = 1000,
                left = 100,
                others = listOf(span(500)),
                topMin = screenTop,
                topMax = screenBottom - 900,
            )
        assertEquals(500 + CascadePlacement.step(900), top)
    }

    @Test
    fun `连续多个同高的窗会一级一级往下排`() {
        var top = 500
        val others = listOf(span(500), span(500 + CascadePlacement.step(900)))
        top =
            CascadePlacement.cascadedTop(
                top = top,
                visibleHeight = 900,
                visibleWidth = 1000,
                left = 100,
                others = others,
                topMin = screenTop,
                topMax = screenBottom - 900,
            ) ?: 0
        assertEquals(500 + CascadePlacement.step(900) * 2, top)
    }

    @Test
    fun `横向不重叠的窗不影响纵向位置`() {
        val far = span(top = 500, left = 2000)
        assertNull(
            CascadePlacement.cascadedTop(
                top = 500,
                visibleHeight = 900,
                visibleWidth = 1000,
                left = 100,
                others = listOf(far),
                topMin = screenTop,
                topMax = screenBottom - 900,
            ),
        )
    }

    @Test
    fun `没有任何窗时不介入`() {
        assertNull(
            CascadePlacement.cascadedTop(
                top = 500,
                visibleHeight = 900,
                visibleWidth = 1000,
                left = 100,
                others = emptyList(),
                topMin = screenTop,
                topMax = screenBottom - 900,
            ),
        )
    }

    @Test
    fun `往下放不下就改成往上错开`() {
        // 屏幕下半已经占满：往下第二级就越界，此时往上退一个步长同样能躲开。
        val step = CascadePlacement.step(900)
        assertEquals(
            500 - step,
            CascadePlacement.cascadedTop(
                top = 500,
                visibleHeight = 900,
                visibleWidth = 1000,
                left = 100,
                others = listOf(span(500), span(500 + step)),
                topMin = screenTop,
                topMax = 500 + step,
            ),
        )
    }

    @Test
    fun `余量不足一个步长时按余量错开`() {
        // 高窗（步长 240）但下面只剩 100 px：仍然错开 100，而不是干脆不动。
        assertEquals(
            600,
            CascadePlacement.cascadedTop(
                top = 500,
                visibleHeight = 2000,
                visibleWidth = 1000,
                left = 100,
                others = listOf(span(500)),
                topMin = 0,
                topMax = 600,
            ),
        )
    }

    @Test
    fun `上下都没空间时保持原样`() {
        // 上面顶到可用区、下面也顶到头：两个方向都躲不开，只能叠着。
        val step = CascadePlacement.step(900)
        assertNull(
            CascadePlacement.cascadedTop(
                top = 500,
                visibleHeight = 900,
                visibleWidth = 1000,
                left = 100,
                others = listOf(span(500), span(500 + step)),
                topMin = 500,
                topMax = 500 + step,
            ),
        )
    }

    @Test
    fun `上下限倒挂时不介入`() {
        assertNull(
            CascadePlacement.cascadedTop(
                top = 500,
                visibleHeight = 2000,
                visibleWidth = 1000,
                left = 100,
                others = listOf(span(500)),
                topMin = 800,
                topMax = 600,
            ),
        )
    }

    @Test
    fun `尺寸取不到时不介入`() {
        assertNull(
            CascadePlacement.cascadedTop(
                top = 500,
                visibleHeight = 0,
                visibleWidth = 1000,
                left = 100,
                others = listOf(span(500)),
                topMin = screenTop,
                topMax = screenBottom,
            ),
        )
    }

    @Test
    fun `间距不足一整档就继续往下补齐`() {
        // 已有窗只比原点低半档（原厂就爱给 96px 这种间距）：仍算没分开，
        // 一路挪到与它至少差一整档的位置（p4.13 四扇只差 96px 的修正）。
        val step = CascadePlacement.step(900)
        val almost = span(500 + step / 2 - 1)
        val top =
            CascadePlacement.cascadedTop(
                top = 500,
                visibleHeight = 900,
                visibleWidth = 1000,
                left = 100,
                others = listOf(almost),
                topMin = screenTop,
                topMax = screenBottom - 900,
            )
        assertEquals(500 + step / 2 - 1 + step, top)
    }

    @Test
    fun `锚在邻居上而不是系统给的 top 上`() {
        // p4.14 真机：系统把新窗放在「邻居 + 96」，若从这个 top 再加一整档，每扇多偏 96，
        // 链式累积后第四扇越界、往回找空位，直接叠到第二扇身上。必须从邻居算。
        val step = CascadePlacement.step(900)
        val top =
            CascadePlacement.cascadedTop(
                top = 596,
                visibleHeight = 900,
                visibleWidth = 1000,
                left = 100,
                others = listOf(span(500)),
                topMin = screenTop,
                topMax = screenBottom - 900,
            )
        assertEquals(500 + step, top)
        assertNotEquals(596 + step, top)
    }

    @Test
    fun `只有上限大于等于二且大类开着才生效`() {
        assertTrue(CascadePlacement.isActive(categoryEnabled = true, maxWindows = 2))
        assertTrue(CascadePlacement.isActive(categoryEnabled = true, maxWindows = 4))
        // 上限 1 等于「一次一个小窗」，错开没有意义；0 是跟随系统，也不猜。
        assertFalse(CascadePlacement.isActive(categoryEnabled = true, maxWindows = 1))
        assertFalse(CascadePlacement.isActive(categoryEnabled = true, maxWindows = 0))
        assertFalse(CascadePlacement.isActive(categoryEnabled = false, maxWindows = 4))
    }
}
