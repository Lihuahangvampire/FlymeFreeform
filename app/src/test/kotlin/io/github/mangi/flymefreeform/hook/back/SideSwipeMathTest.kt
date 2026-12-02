package io.github.mangi.flymefreeform.hook.back

import io.github.mangi.flymefreeform.config.ModulePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 侧滑扩展的判定口径。
 *
 * 这些数字都是从一次真实斜划里量出来的（整段 29°、最近一段 17~19°），
 * 所以断言写的是「挡得住 / 挡不住」而不是精确角度值 —— 阈值微调不该让测试变红。
 */
class SideSwipeMathTest {

    private val threshold = 320f

    @Test
    fun `上滑在「切小窗」模式下切形态`() {
        assertEquals(
            SideSwipeAction.ToggleForm,
            SideSwipeMath.actionFor(
                ModulePreferences.SIDE_SWIPE_MODE_FORM_UP,
                -threshold * SideSwipeMath.UPWARD_FACTOR,
                threshold,
            ),
        )
    }

    @Test
    fun `上滑在「开面板」模式下开面板`() {
        assertEquals(
            SideSwipeAction.OpenPanel,
            SideSwipeMath.actionFor(ModulePreferences.SIDE_SWIPE_MODE_PANEL_UP, -200f, threshold),
        )
    }

    @Test
    fun `下拉与上滑互为反动作`() {
        assertEquals(
            SideSwipeAction.OpenPanel,
            SideSwipeMath.actionFor(ModulePreferences.SIDE_SWIPE_MODE_FORM_UP, threshold, threshold),
        )
        assertEquals(
            SideSwipeAction.ToggleForm,
            SideSwipeMath.actionFor(ModulePreferences.SIDE_SWIPE_MODE_PANEL_UP, threshold, threshold),
        )
    }

    @Test
    fun `没滑够不算动作`() {
        assertNull(SideSwipeMath.actionFor(ModulePreferences.SIDE_SWIPE_MODE_FORM_UP, -10f, threshold))
        assertNull(SideSwipeMath.actionFor(ModulePreferences.SIDE_SWIPE_MODE_FORM_UP, 10f, threshold))
        // 上滑按 0.4 折算，阈值附近要留出余量：100px 在 320px 门槛下还不算够。
        assertNull(SideSwipeMath.actionFor(ModulePreferences.SIDE_SWIPE_MODE_FORM_UP, -100f, threshold))
    }

    @Test
    fun `上滑门槛低于下拉门槛`() {
        val up = 320f * SideSwipeMath.UPWARD_FACTOR
        assertTrue(up < threshold)
        assertEquals(
            SideSwipeAction.ToggleForm,
            SideSwipeMath.actionFor(ModulePreferences.SIDE_SWIPE_MODE_FORM_UP, -up, threshold),
        )
    }

    @Test
    fun `整段 29 度斜划不算竖直`() {
        // tan(29°) ≈ 0.554：dy 1000、dx 554。
        assertFalse(SideSwipeMath.isVertical(554f, 1000f))
        assertTrue(SideSwipeMath.isVertical(200f, 1000f))
    }

    @Test
    fun `最近一段 18 度斜划被最近段闸拦住`() {
        // tan(18°) ≈ 0.325：整段闸（20°）放行，最近段闸（15°）拦住 —— 真机那次 17~19° 就靠这层挡住。
        assertTrue(SideSwipeMath.isVertical(325f, 1000f))
        assertFalse(SideSwipeMath.isRecentVertical(325f, 1000f))
        // tan(14°) ≈ 0.249：两道闸都过。
        assertTrue(SideSwipeMath.isRecentVertical(240f, 1000f))
    }

    @Test
    fun `纯横滑一律不算竖直`() {
        assertFalse(SideSwipeMath.isVertical(400f, 0f))
        assertFalse(SideSwipeMath.isRecentVertical(400f, 0f))
    }

    @Test
    fun `下拉同时过整段与最近段两道闸才放行`() {
        assertTrue(SideSwipeMath.allowDownward(120f, 900f, 40f, 220f))
        // 整段太斜。
        assertFalse(SideSwipeMath.allowDownward(600f, 900f, 40f, 220f))
        // 最近一段突然变斜（斜起手、后段更斜）。
        assertFalse(SideSwipeMath.allowDownward(120f, 900f, 200f, 220f))
    }

    @Test
    fun `还没有走向采样时下拉不放行`() {
        assertFalse(SideSwipeMath.allowDownward(0f, 900f, 0f, 0f))
    }

    @Test
    fun `角度换算取绝对值`() {
        assertEquals(0, SideSwipeMath.degreesFromVertical(0f, 0f))
        assertEquals(45, SideSwipeMath.degreesFromVertical(-1000f, 1000f))
        assertEquals(45, SideSwipeMath.degreesFromVertical(1000f, -1000f))
    }
}
