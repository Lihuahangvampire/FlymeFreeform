package io.github.mangi.flymefreeform.ui

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * @author bomo system_server 浮层 → App 的一次性导航请求。
 *
 * 场景：长按扇形「全部」槽要直接进「扇形应用」编辑页。浮层跑在 system_server 里，用显式组件 +
 * `EXTRA_OPEN_RADIAL_EDITOR` 拉起 [io.github.mangi.flymefreeform.MainActivity]；App 这时可能
 * 已经在跑（`onNewIntent`），也可能冷启（`onCreate`），两条都往这里发一次计数，由
 * [FlymeFreeformNavHost] 收到后补一次 `PinnedApps` 入栈 —— 用计数而不是布尔，是为了连续长按
 * 也能每次都生效。
 */
internal object PendingNavigation {
    /** 请求计数；每次长按 +1，NavHost 以最新值补导航。 */
    val radialEditorRequests = MutableStateFlow(0)

    /**
     * @author bomo 本次长按来自哪个角（true = 左下角）。null 表示没带侧别（老版本浮层），
     * 编辑页按默认左侧展示。
     */
    var requestedEditorSide: Boolean? = null

    fun requestRadialEditor(left: Boolean? = null) {
        requestedEditorSide = left
        radialEditorRequests.value += 1
    }
}
