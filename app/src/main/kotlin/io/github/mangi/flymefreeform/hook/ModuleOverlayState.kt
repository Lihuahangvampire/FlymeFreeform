package io.github.mangi.flymefreeform.hook

/**
 * @author bomo 模块自己的角区浮层（`FlymeFreeformCornerOverlay`）当前是否可见。
 *
 * 浮层由 `ColorOsFreeformCoordinator` 在 **system_server 进程内**直接 addView，
 * 所以这里用一个进程内标志即可，不需要跨进程通道。
 *
 * 用途：浮层是全屏 `FLAG_NOT_TOUCHABLE` 的 overlay，环区之外的触摸会**穿透**到
 * 下面的窗口（包括小窗标题输入层）。若不屏蔽，呼出菜单后随手一点就会被当成
 * 「点小窗外部」，把小窗关掉或收成迷你浮窗（用户 2026-12-17 现场）。
 */
internal object ModuleOverlayState {
    @Volatile
    var visible: Boolean = false
}
