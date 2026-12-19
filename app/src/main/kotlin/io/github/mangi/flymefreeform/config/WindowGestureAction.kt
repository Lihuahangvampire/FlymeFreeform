package io.github.mangi.flymefreeform.config

/**
 * @author bomo 「手势位 → 功能」模型里，一个手势位可以绑定的功能。
 *
 * 取代旧的「小窗关闭手势（三档）+ 小窗快捷回收（三档）+ 联动互斥」三件套（2026-12-19）：
 * 旧模型把一个点击位置的动作拆在两条下拉里，还靠 [withOutsideTapCloseMode] /
 * [withOutsideTapAction] 互相压值，用户没法表达「单击收迷你、双击关闭」这类组合。
 * 新模型是二维表：每个手势位（窗外单击 / 窗外双击 / 小白条单击 / 小白条双击）各自选一个功能。
 *
 * 五档都已接线（2026-12-19）：[Close] 走 `exitFlexibleTask`、[MiniFloat] 走 `switchStateAll(2)`、
 * [MiniBubble] 走 `notifyFlexibleTaskEvent(2002)`、[Home] 起 HOME intent。
 * 第六档 [Exchange] 于 2026-12-20 接入，走 `notifyFlexibleTaskEvent(2004)`。
 *
 * 存储值属于配置格式，新增只能追加。
 */
internal enum class WindowGestureAction(val storedValue: Int) {
    /** 什么都不做；某个位置全是 [None] 时不扩触摸区，点击直接落到下方应用。 */
    None(0),

    /** 关闭小窗（多开时全部关闭，与原「窗外单击关闭」一致）。 */
    Close(1),

    /** 全部收成框架迷你浮窗（原厂 `switchStateAll(2)`，带位移补间）。 */
    MiniFloat(2),

    /** 全部收成迷你气泡（`notifyFlexibleTaskEvent` 的 2002）。 */
    MiniBubble(3),

    /** 回到桌面。 */
    Home(4),

    /**
     * @author bomo 交换应用（2026-12-20）。
     *
     * 与浮窗三点菜单里的「交换应用」、迷你浮窗双击是**同一条系统链路**：
     * `notifyFlexibleTaskEvent(taskId, 2004)` → `FlexibleTaskController#handleFlexibleExChange(task, "fromMenu")`。
     * 语义是「当前浮窗 ↔ 它下面那个全屏应用」互换位置：浮窗变全屏、全屏应用缩成迷你浮窗，
     * 带 350ms 弹簧动画（`FlexibleExChange`）。下方没有可交换的全屏应用时系统自己弹 toast，不动窗口。
     */
    Exchange(5),
    ;

    /** 是否需要在窗外接住点击（= 需要把标题栏触摸区扩成整屏）。 */
    val needsOutsideRegion: Boolean
        get() = this != None

    /** 是否已具备可执行通道。五档全部接线，保留此属性作为调用方的显式语义。 */
    val isReachable: Boolean
        get() = true

    companion object {
        fun fromStoredValue(value: Int): WindowGestureAction =
            entries.firstOrNull { it.storedValue == value } ?: None
    }
}

/**
 * @author bomo 旧双档配置 → 新手势位矩阵的一次性迁移（2026-12-19）。
 *
 * 旧模型下「关闭手势」和「快捷回收」互斥，一次点击只可能有一个动作，映射是单值的：
 *
 * | closeMode | action | 旧行为 | outsideSingle | outsideDouble |
 * |---|---|---|---|---|
 * | SingleTap | Default | 单击关闭 | [WindowGestureAction.Close] | None |
 * | DoubleTap | Default | 双击关闭 | None | [WindowGestureAction.Close] |
 * | Disabled | MiniFloat | 单击收迷你 | [WindowGestureAction.MiniFloat] | None |
 * | Disabled | MiniBubble | 单击收气泡（通道未接） | [WindowGestureAction.MiniBubble] | None |
 * | Disabled | Default / PassThrough | 不做动作 | None | None |
 *
 * 迁移只在新键从未落盘时执行一次（见 `KEY_WINDOW_GESTURE_MIGRATED`）。
 */
internal fun migrateLegacyOutsideTap(
    closeMode: OutsideTapCloseMode,
    action: OutsideTapAction,
): Pair<WindowGestureAction, WindowGestureAction> =
    when {
        closeMode == OutsideTapCloseMode.SingleTap ->
            WindowGestureAction.Close to WindowGestureAction.None
        closeMode == OutsideTapCloseMode.DoubleTap ->
            WindowGestureAction.None to WindowGestureAction.Close
        action == OutsideTapAction.MiniFloat ->
            WindowGestureAction.MiniFloat to WindowGestureAction.None
        action == OutsideTapAction.MiniBubble ->
            WindowGestureAction.MiniBubble to WindowGestureAction.None
        else -> WindowGestureAction.None to WindowGestureAction.None
    }

/**
 * @author bomo 某个手势位是否配了需要双击复合识别的动作。
 *
 * 当「双击位有动作」时，单击不能再当场判定（否则双击的第一下就把小窗关掉了），
 * 必须等 `ViewConfiguration.getDoubleTapTimeout()` 到期才执行 —— 见 hook 侧
 * `outsideTapSingleDeferMs`。
 */
internal fun WindowGestureAction.needsDeferredSingle(doubleArmed: Boolean): Boolean =
    doubleArmed && this != WindowGestureAction.None
