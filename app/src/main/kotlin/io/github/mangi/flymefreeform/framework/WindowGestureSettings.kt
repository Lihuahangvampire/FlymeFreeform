package io.github.mangi.flymefreeform.framework

import io.github.mangi.flymefreeform.config.WindowGestureAction

/**
 * @author bomo 手势位模型的写入口（2026-12-19）。
 *
 * 单独成文件是因为 `FrameworkConnectionRepository.kt` 已经顶到行数门禁基线（只许变瘦），
 * 每加一个 setter 都要先从这里挪两行出去。这两个写入口配合 `ModuleSettingsSnapshot` 里
 * 的 `effectiveWindowGestureOutside*` 使用，不再需要旧模型的联动压值。
 */
internal fun FrameworkConnectionRepository.setWindowGestureOutsideSingle(action: WindowGestureAction) {
    updateSettings { it.copy(windowGestureOutsideSingle = action) }
}

internal fun FrameworkConnectionRepository.setWindowGestureOutsideDouble(action: WindowGestureAction) {
    updateSettings { it.copy(windowGestureOutsideDouble = action) }
}

/** @author bomo 「关闭小窗」是否连带关掉已收起的迷你浮窗（2026-12-19，默认否）。 */
internal fun FrameworkConnectionRepository.setCloseIncludesMini(enabled: Boolean) {
    updateSettings { it.copy(closeIncludesMini = enabled) }
}

/** @author bomo 小白条单击 / 双击绑定（2026-12-19）。 */
internal fun FrameworkConnectionRepository.setWindowGestureHandleSingle(action: WindowGestureAction) {
    updateSettings { it.copy(windowGestureHandleSingle = action) }
}

internal fun FrameworkConnectionRepository.setWindowGestureHandleDouble(action: WindowGestureAction) {
    updateSettings { it.copy(windowGestureHandleDouble = action) }
}

/** @author bomo 小窗自己那条底部小白条（2026-12-19），与全局导航条那组键互不影响。 */
internal fun FrameworkConnectionRepository.setWindowGestureZoomHandleSingle(action: WindowGestureAction) {
    updateSettings { it.copy(windowGestureZoomHandleSingle = action) }
}

internal fun FrameworkConnectionRepository.setWindowGestureZoomHandleDouble(action: WindowGestureAction) {
    updateSettings { it.copy(windowGestureZoomHandleDouble = action) }
}

/** @author bomo 浮窗底部手柄长按（2026-12-19）。系统该位为空，只在 UP 后补动作，不抢事件。 */
internal fun FrameworkConnectionRepository.setWindowGestureZoomHandleLong(action: WindowGestureAction) {
    updateSettings { it.copy(windowGestureZoomHandleLong = action) }
}

/** @author bomo 浮窗底部手柄上滑（2026-12-19）。默认关闭小窗；选「交给系统」时放行原厂退后台。 */
internal fun FrameworkConnectionRepository.setWindowGestureZoomHandleSwipeUp(action: WindowGestureAction) {
    updateSettings { it.copy(windowGestureZoomHandleSwipeUp = action) }
}

/** @author bomo 手势调试日志开关（2026-12-19，默认关）。只影响探针日志，不影响任何行为。 */
internal fun FrameworkConnectionRepository.setDebugGestureTrace(enabled: Boolean) {
    updateSettings { it.copy(debugGestureTrace = enabled) }
}
