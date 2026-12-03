package io.github.mangi.flymefreeform.hook.keyguard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 锁屏滑动输入的命中几何：中心圈、长按抖动、反射圆心的可信性。
 *
 * 这三条错一条，真机表现都是「滑动输入时灵时不灵」，很难靠肉眼分辨 —— 所以钉在单测里。
 */
internal class DialHitTestTest {

    private val keySize = 238

    @Test
    fun `键中心一定在命中区`() {
        assertTrue(DialHitTest.inCenterZone(keySize, keySize, keySize / 2f, keySize / 2f))
    }

    @Test
    fun `键边缘不算命中`() {
        // 左边缘、纵向居中：离圆心 119px，半径只有 238×2/3/2 ≈ 79px
        assertFalse(DialHitTest.inCenterZone(keySize, keySize, 0f, keySize / 2f))
        assertFalse(DialHitTest.inCenterZone(keySize, keySize, keySize / 2f, keySize.toFloat()))
    }

    @Test
    fun `中心三分之一处仍在命中区`() {
        // 直径 2/3 圈内：横向偏移 39px（半径 79px）
        assertTrue(DialHitTest.inCenterZone(keySize, keySize, keySize / 2f + 39f, keySize / 2f))
    }

    @Test
    fun `拿不到尺寸时退回命中即换格`() {
        assertTrue(DialHitTest.inCenterZone(0, 0, 999f, 999f))
        assertTrue(DialHitTest.inCenterZone(keySize, 0, 999f, 999f))
    }

    @Test
    fun `长按的细微抖动不算滑动`() {
        assertTrue(DialHitTest.isJitter(500f, 500f, 510f, 508f, 48f))
        assertFalse(DialHitTest.isJitter(500f, 500f, 560f, 500f, 48f))
    }

    @Test
    fun `反射圆心离命中点超过一格就认为几何不可信`() {
        assertTrue(DialHitTest.isGeometrySane(10f, -20f, keySize))
        assertFalse(DialHitTest.isGeometrySane(keySize * 2f, 0f, keySize))
        assertFalse(DialHitTest.isGeometrySane(0f, 0f, 0))
    }
}
