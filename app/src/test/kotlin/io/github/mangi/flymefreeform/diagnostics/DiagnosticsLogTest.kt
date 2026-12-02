package io.github.mangi.flymefreeform.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 日志中心的两条硬边界：什么时候轮转、一条最长多少。
 *
 * 这两件事决定了「8MB 上限」是否真的成立，所以独立成纯函数、直接测。
 */
class DiagnosticsLogTest {

    private val fourMb = 4L * 1024 * 1024

    @Test
    fun `写满 4MB 才轮转`() {
        assertFalse(DiagnosticsLog.shouldRotate(0))
        assertFalse(DiagnosticsLog.shouldRotate(fourMb - 1))
        assertTrue(DiagnosticsLog.shouldRotate(fourMb))
        // 单条超长写入可能直接越过阈值，同样要轮转。
        assertTrue(DiagnosticsLog.shouldRotate(fourMb * 2))
    }

    @Test
    fun `明细压成一行`() {
        assertEquals("a b", DiagnosticsLog.clampDetail("a\nb"))
        assertEquals("a b", DiagnosticsLog.clampDetail("a\r\nb"))
    }

    @Test
    fun `明细超长截断`() {
        val long = "x".repeat(5000)
        assertEquals(800, DiagnosticsLog.clampDetail(long).length)
    }

    @Test
    fun `堆栈只留前若干行`() {
        val deep = IllegalStateException("boom")
        deep.stackTrace = Array(80) { StackTraceElement("C$it", "m", "F.kt", it) }
        val lines = DiagnosticsLog.formatStack(deep).lines()
        assertTrue("首行应是异常本身", lines.first().startsWith("java.lang.IllegalStateException"))
        assertEquals(12, lines.size)
        assertFalse("尾部堆栈不该留下", lines.last().contains("C79"))
    }
}
