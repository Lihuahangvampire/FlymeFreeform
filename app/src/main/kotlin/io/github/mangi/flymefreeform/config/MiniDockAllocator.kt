package io.github.mangi.flymefreeform.config

import java.util.HashMap

/**
 * @author bomo 一批「收成迷你浮窗」里的落点记账。
 *
 * 为什么需要记账：`collapseAllToMini` 是逐扇调 `changeFullToMiniWindow` 的，几扇的动画几乎同时开始，
 * 第 2 扇算落点时第 1 扇还停在原状态（`getAllFlexibleTasksByFlag(1, …)` 里没有它），
 * 于是一批窗会算出同一个位置 —— 用户现场看到的就是「几个小方块叠在同一片区域」。
 *
 * 两种补法：
 * - 真串行（每扇等动画结束再收下一扇）：慢 1.5 秒，且中途任何手势都会打乱；
 * - 记账（本类）：模块自己记住「这一批已经分配了哪些格」，后面算的时候当障碍 ——
 *   **结果与串行一致，但没有等待**。
 *
 * 同一扇窗会被原厂反复问（动画目标一次、finalize 一次），所以按**稳定键**去重：
 * 问到第二次直接回第一次的结果，避免同一扇窗越排越往左。键用字符串（Task 身份哈希），
 * 不用 `IdentityHashMap` 直接吃参数对象 —— 6 参/4 参两个重载可能给出不同对象。
 */
internal class MiniDockAllocator {

    private data class Slot(val launch: MiniDockLayout.Box, val visible: MiniDockLayout.Box)

    private val assigned = HashMap<String, Slot>()

    /** 一批收起开始：清空上一批的账。 */
    fun reset() {
        synchronized(assigned) { assigned.clear() }
    }

    /**
     * 取本扇的落点。
     *
     * @param key 窗的稳定身份（见 MiniDockHook#keyOf）
     * @param occupied 原厂已经给出的占位（可见坐标）
     * @param visibleWidth / visibleHeight 本扇的可见尺寸
     * @param compute 传入「占位 + 本批已分配」后算落点（`MiniDockLayout.dock`）
     */
    fun allocate(
        key: String,
        occupied: List<MiniDockLayout.Box>,
        visibleWidth: Int,
        visibleHeight: Int,
        compute: (List<MiniDockLayout.Box>) -> MiniDockLayout.Box,
    ): MiniDockLayout.Box =
        synchronized(assigned) {
            assigned[key]?.let { return it.launch }
            val taken = occupied + assigned.values.map { it.visible }
            val launch = compute(taken)
            assigned[key] =
                Slot(
                    launch = launch,
                    visible =
                        MiniDockLayout.Box(
                            launch.left,
                            launch.top,
                            launch.left + visibleWidth,
                            launch.top + visibleHeight,
                        ),
                )
            launch
        }

    /** 本批已分配多少扇（只用于诊断日志）。 */
    fun size(): Int = synchronized(assigned) { assigned.size }
}
