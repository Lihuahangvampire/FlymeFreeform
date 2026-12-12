package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 「小窗快捷回收」（[OutsideTapAction]）与「小窗关闭手势」（[OutsideTapCloseMode]）的仲裁。
 *
 * 守四件事：
 * 1. 存储值只能追加，读旧值不认识的整数必须落到 [OutsideTapAction.Default]；
 * 2. 需要接住窗外点击的三档才扩触摸区，[OutsideTapAction.PassThrough] 必须不扩（否则吃掉下方应用点击）；
 * 3. 联动写入双向互斥：手势选了窗外单/双击 → 回收压回 Default；回收选了非 Default → 手势压回 Disabled；
 * 4. 大类总闸关闭时生效回收档一律 [OutsideTapAction.Default]，与生效手势的兜底口径一致。
 */
internal class OutsideTapActionLinkTest {

    @Test
    fun `存储值与枚举一一对应`() {
        assertEquals(0, OutsideTapAction.Default.storedValue)
        assertEquals(1, OutsideTapAction.PassThrough.storedValue)
        assertEquals(2, OutsideTapAction.MiniFloat.storedValue)
        assertEquals(3, OutsideTapAction.MiniBubble.storedValue)
        OutsideTapAction.entries.forEach { action ->
            assertEquals(action, OutsideTapAction.fromStoredValue(action.storedValue))
        }
    }

    @Test
    fun `未知存储值回落到默认`() {
        assertEquals(OutsideTapAction.Default, OutsideTapAction.fromStoredValue(-1))
        assertEquals(OutsideTapAction.Default, OutsideTapAction.fromStoredValue(99))
    }

    @Test
    fun `穿透档不扩触摸区`() {
        assertFalse(OutsideTapAction.PassThrough.needsOutsideRegion)
        assertTrue(OutsideTapAction.Default.needsOutsideRegion)
        assertTrue(OutsideTapAction.MiniFloat.needsOutsideRegion)
        assertTrue(OutsideTapAction.MiniBubble.needsOutsideRegion)
    }

    @Test
    fun `只有默认档与关闭手势不冲突`() {
        assertFalse(OutsideTapAction.Default.conflictsWithOutsideCloseGesture)
        assertTrue(OutsideTapAction.PassThrough.conflictsWithOutsideCloseGesture)
        assertTrue(OutsideTapAction.MiniFloat.conflictsWithOutsideCloseGesture)
    }

    @Test
    fun `选手势时把回收压回默认`() {
        val base = ModuleSettingsSnapshot(outsideTapAction = OutsideTapAction.MiniFloat)

        val single = base.withOutsideTapCloseMode(OutsideTapCloseMode.SingleTap)
        assertEquals(OutsideTapCloseMode.SingleTap, single.outsideTapCloseMode)
        assertEquals(OutsideTapAction.Default, single.outsideTapAction)

        val double = base.withOutsideTapCloseMode(OutsideTapCloseMode.DoubleTap)
        assertEquals(OutsideTapCloseMode.DoubleTap, double.outsideTapCloseMode)
        assertEquals(OutsideTapAction.Default, double.outsideTapAction)

        val disabled = base.withOutsideTapCloseMode(OutsideTapCloseMode.Disabled)
        assertEquals(OutsideTapCloseMode.Disabled, disabled.outsideTapCloseMode)
        assertEquals(
            "关掉手势不该顺手清掉用户选过的回收档",
            OutsideTapAction.MiniFloat,
            disabled.outsideTapAction,
        )
    }

    @Test
    fun `选回收档时把冲突手势压回禁用`() {
        val base = ModuleSettingsSnapshot(outsideTapCloseMode = OutsideTapCloseMode.DoubleTap)

        val mini = base.withOutsideTapAction(OutsideTapAction.MiniFloat)
        assertEquals(OutsideTapAction.MiniFloat, mini.outsideTapAction)
        assertEquals(OutsideTapCloseMode.Disabled, mini.outsideTapCloseMode)

        val pass = base.withOutsideTapAction(OutsideTapAction.PassThrough)
        assertEquals(OutsideTapCloseMode.Disabled, pass.outsideTapCloseMode)

        val back = base.withOutsideTapAction(OutsideTapAction.Default)
        assertEquals(
            "回到默认档不该清掉用户的手势选择（手势此时才重新接管）",
            OutsideTapCloseMode.DoubleTap,
            back.outsideTapCloseMode,
        )
    }

    @Test
    fun `总闸关闭时生效回收档为默认`() {
        val on = ModuleSettingsSnapshot(
            categorySystemEnabled = true,
            outsideTapCloseMode = OutsideTapCloseMode.Disabled,
            outsideTapAction = OutsideTapAction.MiniFloat,
        )
        assertEquals(OutsideTapAction.MiniFloat, on.effectiveOutsideTapAction)

        val off = on.copy(categorySystemEnabled = false)
        assertEquals(OutsideTapAction.Default, off.effectiveOutsideTapAction)
    }

    @Test
    fun `手势生效时生效回收档被兜底成默认`() {
        val conflicted = ModuleSettingsSnapshot(
            categorySystemEnabled = true,
            outsideTapCloseMode = OutsideTapCloseMode.SingleTap,
            outsideTapAction = OutsideTapAction.MiniFloat,
        )
        assertEquals(
            "设置层没写成互斥时的防御性兜底",
            OutsideTapAction.Default,
            conflicted.effectiveOutsideTapAction,
        )
    }
}
