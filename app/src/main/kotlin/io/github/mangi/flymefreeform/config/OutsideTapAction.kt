package io.github.mangi.flymefreeform.config

/**
 * 窗外单击的去向（「小窗快捷回收」下拉）。
 *
 * 与 [OutsideTapCloseMode] 是两条通道的仲裁关系：
 * - [Default]：扩区、吞掉窗外点击；此时「小窗关闭手势」按 [OutsideTapCloseMode] 生效
 * - [PassThrough]：不扩区，窗外点击直接落到下方应用；关闭手势无从触发，UI 置灰
 * - [MiniFloat]：扩区，窗外单击把所有小窗收成框架迷你窗（`changeFullToMiniWindow`）
 * - [MiniBubble]：扩区，窗外单击把所有小窗收成迷你气泡（通道未接入，UI 不给选）
 *
 * 存储值属于配置格式，新增只能追加，不得改旧值含义。
 */
internal enum class OutsideTapAction(val storedValue: Int) {
    Default(0),
    PassThrough(1),
    MiniFloat(2),
    MiniBubble(3),
    ;

    /** 是否需要把标题栏触摸区扩成「窗外区域」（= 需要接住窗外点击）。 */
    val needsOutsideRegion: Boolean
        get() = this == Default || this == MiniFloat || this == MiniBubble

    /** 与「关闭手势（窗外单击/双击）」是否互斥。 */
    val conflictsWithOutsideCloseGesture: Boolean
        get() = this != Default

    companion object {
        fun fromStoredValue(value: Int): OutsideTapAction =
            entries.firstOrNull { it.storedValue == value } ?: Default
    }
}
