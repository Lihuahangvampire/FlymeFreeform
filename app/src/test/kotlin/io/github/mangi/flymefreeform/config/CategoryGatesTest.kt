package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 大类总闸的升级推导。
 *
 * 这段逻辑只在「老版本装上新版本」时生效一次，出错的方式又特别安静（功能凭空消失或被强行打开），
 * 所以每个分支都用假的 contains / value 单独钉一遍，不依赖真的 SharedPreferences。
 */
class CategoryGatesTest {
    private fun gatesOf(
        stored: Map<String, Boolean>,
        radialFallback: Boolean = false,
        systemFallback: Boolean = false,
    ): CategoryGates =
        CategoryGates.read(
            contains = stored::containsKey,
            value = { key -> stored[key] ?: true },
            radialFallback = radialFallback,
            systemFallback = systemFallback,
        )

    @Test
    fun freshInstallLightsUpZoomAndNotifyOnly() {
        val gates = gatesOf(emptyMap())

        assertFalse("菜单大类没有任何子项在用 → 关", gates.radial)
        assertTrue("小窗大类没有子项可推导 → 沿用默认开", gates.zoom)
        assertTrue("通知大类同上", gates.notify)
        assertFalse("系统大类没有子项在用 → 关", gates.system)
    }

    @Test
    fun radialFollowsCornerSwitches() {
        assertTrue(gatesOf(emptyMap(), radialFallback = true).radial)
    }

    @Test
    fun systemFollowsItsTwoChildren() {
        assertTrue(gatesOf(emptyMap(), systemFallback = true).system)
    }

    @Test
    fun storedValueWinsOverDerivation() {
        val gates =
            gatesOf(
                mapOf(
                    ModulePreferences.KEY_CATEGORY_RADIAL_ENABLED to true,
                    ModulePreferences.KEY_CATEGORY_SYSTEM_ENABLED to true,
                ),
                radialFallback = false,
                systemFallback = false,
            )

        assertTrue("存了开就不能被推导翻回关", gates.radial)
        assertTrue("存了开就不能被推导翻回关", gates.system)
    }

    @Test
    fun storedOffIsRespectedEvenIfChildrenActive() {
        val gates =
            gatesOf(
                mapOf(
                    ModulePreferences.KEY_CATEGORY_RADIAL_ENABLED to false,
                    ModulePreferences.KEY_CATEGORY_SYSTEM_ENABLED to false,
                    ModulePreferences.KEY_CATEGORY_ZOOM_ENABLED to false,
                    ModulePreferences.KEY_CATEGORY_NOTIFY_ENABLED to false,
                ),
                radialFallback = true,
                systemFallback = true,
            )

        assertEquals(CategoryGates(false, false, false, false), gates)
    }
}
