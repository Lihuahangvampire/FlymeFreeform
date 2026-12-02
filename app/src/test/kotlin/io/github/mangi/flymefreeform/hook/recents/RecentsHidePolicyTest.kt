package io.github.mangi.flymefreeform.hook.recents

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 多任务过滤的判定口径。
 *
 * 这几条锁的是「别把用户的应用藏没了」：宁可多显示一条，也不要在拿不准时返回 true。
 */
class RecentsHidePolicyTest {

    @Test
    fun `只有迷你窗状态才隐藏`() {
        assertTrue(RecentsHidePolicy.shouldHide(true, false, 2))
        assertTrue(RecentsHidePolicy.shouldHide(true, false, 5))
        assertTrue(RecentsHidePolicy.shouldHide(true, false, 8))
    }

    @Test
    fun `正常小窗与悬浮不隐藏`() {
        // 1 = 正常小窗（用户关掉小窗后还要能从这里回到那个应用）
        assertFalse(RecentsHidePolicy.shouldHide(true, false, 1))
        assertFalse(RecentsHidePolicy.shouldHide(true, false, 3))
        assertFalse(RecentsHidePolicy.shouldHide(true, false, 4))
        assertFalse(RecentsHidePolicy.shouldHide(true, false, 0))
        assertFalse(RecentsHidePolicy.shouldHide(true, false, null))
    }

    @Test
    fun `分屏组不碰`() {
        assertFalse(RecentsHidePolicy.shouldHide(true, true, 2))
    }

    @Test
    fun `开关关闭时一律不动`() {
        assertFalse(RecentsHidePolicy.shouldHide(false, false, 2))
    }
}
