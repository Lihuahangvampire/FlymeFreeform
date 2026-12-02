package io.github.mangi.flymefreeform.hook.back

/** @author bomo 侧滑扩展越过距离后要执行的动作。 */
internal enum class SideSwipeAction {
    /** 焦点应用在「全屏 ↔ 小窗」之间切换。 */
    ToggleForm,

    /** 打开「更多」面板，从起手那一侧展开。 */
    OpenPanel,
}
