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

/**
 * 联动写入：选「窗外单击/双击关闭」时，回收动作压回 [OutsideTapAction.Default]（把触摸区还给关闭手势）。
 * 放在这里而不是 Snapshot 里，是为了让 ModuleSettingsSnapshot.kt 走行数门禁时只变瘦不变胖。
 */
internal fun ModuleSettingsSnapshot.withOutsideTapCloseMode(mode: OutsideTapCloseMode): ModuleSettingsSnapshot =
    copy(
        outsideTapCloseMode = mode,
        outsideTapAction =
            if (mode == OutsideTapCloseMode.SingleTap || mode == OutsideTapCloseMode.DoubleTap) {
                OutsideTapAction.Default
            } else {
                outsideTapAction
            },
    )

/** 反向联动：选非默认回收档时，把关闭手势里与窗外区域冲突的两档压回 [OutsideTapCloseMode.Disabled]。 */
internal fun ModuleSettingsSnapshot.withOutsideTapAction(action: OutsideTapAction): ModuleSettingsSnapshot =
    copy(
        outsideTapAction = action,
        outsideTapCloseMode =
            if (action != OutsideTapAction.Default &&
                (outsideTapCloseMode == OutsideTapCloseMode.SingleTap ||
                    outsideTapCloseMode == OutsideTapCloseMode.DoubleTap)
            ) {
                OutsideTapCloseMode.Disabled
            } else {
                outsideTapCloseMode
            },
    )