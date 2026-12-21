package io.github.mangi.flymefreeform.hook.notify.contacts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

internal class ContactBarGeometryTest {

    @Test
    fun `默认小窗尺寸按屏宽与统一宽高比推导`() {
        // C17 1440×3168：1164×2069
        val c17 = ContactBarGeometry.defaultWindowSize(1440, 3168)
        assertEquals(1164f, c17.width, 1f)
        assertEquals(2068f, c17.height, 2f)
        // C16 1240×2772：实际可见 995×1768，推导误差应小于 1%
        val c16 = ContactBarGeometry.defaultWindowSize(1240, 2772)
        assertEquals(1002f, c16.width, 1f)
        assertEquals(1781f, c16.height, 2f)
        assertTrue(kotlin.math.abs(c16.width - 995f) / 995f < 0.01f)
        assertTrue(kotlin.math.abs(c16.height - 1768f) / 1768f < 0.01f)
    }
}