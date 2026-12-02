package io.github.mangi.flymefreeform.config

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * @author bomo 聚合支付的动作表：顺序、上限、总闸三件事都在这里定，界面只消费结果。
 */
class PayActionsTest {

    @Test
    fun `总闸关时一格都没有`() {
        val selected = PayActions.select(enabled = false) { true }
        assertTrue(selected.isEmpty())
    }

    @Test
    fun `四个都开时按固定顺序全给`() {
        val selected = PayActions.select(enabled = true) { true }
        assertEquals(
            listOf(
                PayActions.WECHAT_PAYCODE,
                PayActions.WECHAT_SCAN,
                PayActions.ALIPAY_PAYCODE,
                PayActions.ALIPAY_SCAN,
            ),
            selected,
        )
    }

    @Test
    fun `只开中间两个时位置不乱`() {
        val selected =
            PayActions.select(enabled = true) { action ->
                action == PayActions.WECHAT_SCAN || action == PayActions.ALIPAY_PAYCODE
            }
        assertEquals(listOf(PayActions.WECHAT_SCAN, PayActions.ALIPAY_PAYCODE), selected)
    }

    /** 面板是固定的 2×2；就算以后动作表扩到五项，二级页也不会溢出。 */
    @Test
    fun `最多四项`() {
        val selected = PayActions.select(enabled = true) { true }
        assertTrue(selected.size <= PayActions.MAX_SLOTS)
        assertEquals(4, PayActions.MAX_SLOTS)
    }

    @Test
    fun `包名映射与动作一一对应`() {
        assertEquals(PayActions.PKG_WECHAT, PayActions.packageOf(PayActions.WECHAT_PAYCODE))
        assertEquals(PayActions.PKG_WECHAT, PayActions.packageOf(PayActions.WECHAT_SCAN))
        assertEquals(PayActions.PKG_ALIPAY, PayActions.packageOf(PayActions.ALIPAY_PAYCODE))
        assertEquals(PayActions.PKG_ALIPAY, PayActions.packageOf(PayActions.ALIPAY_SCAN))
        assertNull(PayActions.packageOf("paypal_paycode"))
    }

    @Test
    fun `每个动作都有文案且互不相同`() {
        val ids = PayActions.ALL.map(PayActions::labelResOf)
        assertEquals(ids.size, ids.distinct().size)
        assertTrue(ids.none { it == PayActions.labelResOf("unknown_action") })
    }
}
