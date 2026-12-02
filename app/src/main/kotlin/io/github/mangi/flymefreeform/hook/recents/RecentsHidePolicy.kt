package io.github.mangi.flymefreeform.hook.recents

/**
 * @author bomo 多任务过滤的判定部分：不碰反射、不碰 Android，纯函数，可在 JVM 单测里锁住。
 *
 * 单独拆出来是因为这里的取值口径被踩过：
 * 迷你窗状态里 **1 = 正常小窗（ZOOM_STATE）**，早期实现用 `state != 0` 判断，
 * 结果把正常小窗的卡片也一起藏了 —— 用户关掉小窗后进多任务找不到刚用过的应用。
 *
 * 值来自 `OplusZoomWindowManager$ZoomConstant`（ColorOS 16/17 一致）：
 * ```
 * 0 IDLE / 1 正常小窗 / 2 迷你窗 / 3 悬浮 / 4 手动缩放 / 5 贴边迷你 / 8 迷你窗稳定态 / 9 分屏
 * ```
 */
internal object RecentsHidePolicy {

    /** 迷你窗的三种状态：2 迷你、5 贴边迷你、8 迷你稳定态。 */
    private val MINI_STATES = intArrayOf(2, 5, 8)

    /** `TaskInfo.mOplusExtraBundle` 里的状态键。 */
    const val STATE_KEY = "key_flexible_task_state"

    /** 取值缺失（读不到 Bundle / 没有这个键）时的默认值。 */
    const val STATE_UNKNOWN = 0

    fun isMiniState(state: Int): Boolean = MINI_STATES.contains(state)

    /**
     * 这一条要不要从多任务列表里拿掉。
     *
     * @param enabled 生效位（已含系统大类总闸）
     * @param isSplitGroup 这条记录是分屏组（含第二个任务）：分屏原厂另有逻辑，一律不碰
     * @param miniState 迷你窗状态；读不到传 null
     */
    fun shouldHide(enabled: Boolean, isSplitGroup: Boolean, miniState: Int?): Boolean {
        if (!enabled) return false
        if (isSplitGroup) return false
        return miniState != null && isMiniState(miniState)
    }
}
