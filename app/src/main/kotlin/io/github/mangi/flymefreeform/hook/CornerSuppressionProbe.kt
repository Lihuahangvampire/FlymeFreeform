package io.github.mangi.flymefreeform.hook

/**
 * @author bomo 「这一次按下的落点算不算角落热区」的进程内探针。
 *
 * 为什么需要它：热区口径（形状、半径、横纵长度、左右开关、游戏/横屏/锁屏门禁）的唯一真源在
 * [io.github.mangi.flymefreeform.platform.coloros.ColorOsFreeformCoordinator]；
 * 而系统手势抑制的目标 `SystemGesturesPointerEventListener` 由 WMS 自己创建，拿不到协调器实例。
 * 与其在抑制侧用 `Resources.getSystem().displayMetrics` 再算一遍（两个进程/两条链路的口径必然漂移），
 * 不如让协调器把自己那套判定注册进来，抑制侧只做一次询问。
 *
 * 默认未绑定 = 一律不抑制。这样即使协调器还没起（或已关闭），系统手势行为保持原厂不变。
 */
internal object CornerSuppressionProbe {
    @Volatile
    private var probe: ((Float, Float) -> Boolean)? = null

    /** 由协调器绑定；传 null 表示撤销（模块总闸关闭时的撤钩语义）。 */
    fun bind(source: ((Float, Float) -> Boolean)?) {
        probe = source
    }

    /** 供 hook 侧调用：任何异常都按「不在热区」处理，绝不把异常抛进 WMS 的输入线程。 */
    fun isInCorner(x: Float, y: Float): Boolean {
        val current = probe ?: return false
        return try {
            current(x, y)
        } catch (_: RuntimeException) {
            false
        } catch (_: LinkageError) {
            false
        }
    }
}
