/*
 * FlymeFreeform — 系统域：聚合支付（移植 Oupao 的 Pay，去掉分身维度）。
 *
 * 全部是纯函数（除了 [intentOf] 需要拼 Intent），判定与顺序都能离线单测：
 * 面板二级页只负责把 [select] 的结果画出来，不在界面里再写一份「哪个该显示」。
 */

package io.github.mangi.flymefreeform.config

import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import io.github.mangi.flymefreeform.R

internal object PayActions {
    const val WECHAT_PAYCODE = "wechat_paycode"
    const val WECHAT_SCAN = "wechat_scan"
    const val ALIPAY_PAYCODE = "alipay_paycode"
    const val ALIPAY_SCAN = "alipay_scan"

    const val PKG_WECHAT = "com.tencent.mm"
    const val PKG_ALIPAY = "com.eg.android.AlipayGphone"

    /** 二级页最多几格：**固定 2×2**。多出来的开关无效，所以顺序即优先级。 */
    const val MAX_SLOTS = 4

    /** 展示顺序：微信两个在前、支付宝两个在后 —— 与「先付自己常用的」习惯一致。 */
    val ALL = listOf(WECHAT_PAYCODE, WECHAT_SCAN, ALIPAY_PAYCODE, ALIPAY_SCAN)

    fun isKnown(action: String): Boolean = action in ALL

    /** 是不是「扫一扫」类动作：界面靠它决定角标画码还是画扫描框。 */
    fun isScan(action: String): Boolean = action == WECHAT_SCAN || action == ALIPAY_SCAN

    fun packageOf(action: String): String? =
        when (action) {
            WECHAT_PAYCODE, WECHAT_SCAN -> PKG_WECHAT
            ALIPAY_PAYCODE, ALIPAY_SCAN -> PKG_ALIPAY
            else -> null
        }

    @StringRes
    fun labelResOf(action: String): Int =
        when (action) {
            WECHAT_PAYCODE -> R.string.pay_wechat_paycode
            WECHAT_SCAN -> R.string.pay_wechat_scan
            ALIPAY_PAYCODE -> R.string.pay_alipay_paycode
            ALIPAY_SCAN -> R.string.pay_alipay_scan
            else -> R.string.pay_unknown
        }

    /**
     * 二级页该显示哪几格：总闸关＝一格都不显示（入口也不出现），
     * 否则按 [ALL] 顺序取开着的、截到 [MAX_SLOTS]。
     */
    fun select(
        enabled: Boolean,
        isOn: (String) -> Boolean,
    ): List<String> = if (enabled) ALL.filter(isOn).take(MAX_SLOTS) else emptyList()

    /**
     * 动作 → 启动 Intent。
     *
     * 微信走显式 Activity（收付款页 `WalletOfflineCoinPurseUI`，扫码页 `BaseScanUI`）；
     * 支付宝走 `alipays://` 的 startapp 深链（appId 20000056 = 付款码，10000007 = 扫一扫），
     * 与 Oupao 用的是同一组 id，也带 `chInfo` 便于支付页自己识别来源。
     *
     * 一律加 `FLAG_ACTIVITY_NEW_TASK`：调用方是 system_server 侧的面板，不是 Activity 上下文。
     */
    fun intentOf(action: String): Intent? =
        when (action) {
            WECHAT_PAYCODE ->
                explicit(
                    PKG_WECHAT,
                    "com.tencent.mm.plugin.offline.ui.WalletOfflineCoinPurseUI",
                )
            WECHAT_SCAN -> explicit(PKG_WECHAT, "com.tencent.mm.plugin.scanner.ui.BaseScanUI")
            ALIPAY_PAYCODE -> alipay("20000056")
            ALIPAY_SCAN -> alipay("10000007")
            else -> null
        }

    private fun explicit(
        pkg: String,
        cls: String,
    ): Intent =
        Intent()
            .setClassName(pkg, cls)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun alipay(appId: String): Intent =
        Intent(
            Intent.ACTION_VIEW,
            Uri.parse("alipays://platformapi/startapp?appId=$appId&chInfo=ch_oppoSide"),
        ).setPackage(PKG_ALIPAY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
