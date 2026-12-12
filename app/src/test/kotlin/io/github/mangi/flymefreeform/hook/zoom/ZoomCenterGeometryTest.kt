package io.github.mangi.flymefreeform.hook.zoom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 来源：上游 Free `b61afc2` 的 `ZoomCenterGeometryTest`，按本机屏幕尺寸补了一条。 */
class ZoomCenterGeometryTest {
    @Test
    fun `按可见宽度算出的左沿与系统居中分支一致`() {
        // 本机 1240x2772：可见宽 1020 -> 左 110
        assertEquals(110, ZoomCenterGeometry.centeredLeft(620, 1020))
        // 1272 宽机型：可见宽 1020 -> 左右各 126
        assertEquals(126, ZoomCenterGeometry.centeredLeft(636, 1020))
        // 奇数差：与系统整数除法一致，向下取整
        assertEquals(112, ZoomCenterGeometry.centeredLeft(608, 993))
    }

    @Test
    fun `右沿按缩放前宽度保留`() {
        val left = ZoomCenterGeometry.centeredLeft(608, 991)
        assertEquals(113 + 1216, ZoomCenterGeometry.centeredRight(left, 1216))
    }

    @Test
    fun `明确要求靠边的 flag 不参与居中`() {
        for (flag in listOf(13, 14, 22, 31)) {
            assertTrue(ZoomCenterGeometry.isSideFlag(flag))
        }
        for (flag in listOf(-1, 0, 10, 12)) {
            assertFalse(ZoomCenterGeometry.isSideFlag(flag))
        }
    }
}
