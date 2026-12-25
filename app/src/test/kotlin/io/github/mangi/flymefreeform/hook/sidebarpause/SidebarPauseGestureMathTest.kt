package io.github.mangi.flymefreeform.hook.sidebarpause

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SidebarPauseGestureMathTest {
    @Test
    fun `兜底返回门槛按屏幕宽度自适应`() {
        assertEquals(189f, SidebarPauseGestureMath.fallbackBackDistancePx(1240, 3.5f), 0.01f)
        assertEquals(162f, SidebarPauseGestureMath.fallbackBackDistancePx(1080, 3.0f), 0.01f)
        assertEquals(216f, SidebarPauseGestureMath.fallbackBackDistancePx(1440, 4.0f), 0.01f)
        assertEquals(140f, SidebarPauseGestureMath.fallbackBackDistancePx(3200, 2.0f), 0.01f)
    }

    @Test
    fun `四宫格长滑距离为返回门槛加原生65dp余量`() {
        assertEquals(416.5f, SidebarPauseGestureMath.longSwipeDistancePx(1240, 3.5f), 0.01f)
        assertEquals(357f, SidebarPauseGestureMath.longSwipeDistancePx(1080, 3.0f), 0.01f)
        assertEquals(476f, SidebarPauseGestureMath.longSwipeDistancePx(1440, 4.0f), 0.01f)
    }

    @Test
    fun `四宫格图标按边长等比缩放且不越界`() {
        val cells = SidebarPauseGestureMath.gridCells(54f)
        assertEquals(7.56f, cells.inset, 0.01f)
        val second = cells.inset + cells.cell + cells.gap
        assertTrue(second > cells.inset)
        assertEquals(54f - cells.inset, second + cells.cell, 0.01f)
        assertEquals(cells.cell * 0.30f, cells.radius, 0.01f)
    }
}