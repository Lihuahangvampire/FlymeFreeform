package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 软重启的触发判定：只认「严格变大」。
 *
 * 这里守的是最贵的一次错误：配置快照会因为任何开关改动重新下发，
 * 若用「不相等」判定，用户改一个无关开关就会把 zygote 重启一次。
 */
class SoftRebootRequestTest {

    @Test
    fun `请求号变大才执行`() {
        assertTrue(SoftRebootRequest.isNewRequest(previous = 0L, current = 1L))
        assertTrue(SoftRebootRequest.isNewRequest(previous = 1_700_000_000_000L, current = 1_700_000_000_001L))
    }

    @Test
    fun `同一个请求号重复下发不执行`() {
        assertFalse(SoftRebootRequest.isNewRequest(previous = 99L, current = 99L))
    }

    @Test
    fun `请求号没变或变小不执行`() {
        assertFalse(SoftRebootRequest.isNewRequest(previous = 99L, current = 98L))
        assertFalse(SoftRebootRequest.isNewRequest(previous = 5L, current = 0L))
    }

    @Test
    fun `首次观察到的非零旧请求不执行`() {
        // 首次观察把快照里的值当基线：上一个进程可能已执行过，不能开机再执行一次。
        assertFalse(SoftRebootRequest.isNewRequest(previous = 42L, current = 42L))
        assertFalse(SoftRebootRequest.isNewRequest(previous = 0L, current = 0L))
    }
}
