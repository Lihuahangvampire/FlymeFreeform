package io.github.mangi.flymefreeform.config

/*
 * @author bomo 手势位模型的「生效值」派生（2026-12-19 从 ModuleSettingsSnapshot 抽出）。
 *
 * 抽出来的原因只有行数门禁：ModuleSettingsSnapshot.kt 早已顶到基线，只许变瘦。
 * 语义一个字没改 —— 存储值 + 大类总闸 + 通道可达性三者同时成立才算生效。
 *
 * 同包引用无需 import；hook 包与 UI 包用到时补 `config.effectiveWindowGestureOutsideSingle`
 * 这类单名 import（顶层扩展属性按名字解析）。
 */

/**
 * @author bomo 窗外单击 / 双击的**生效**动作（系统大类总闸关闭时一律 [WindowGestureAction.None]）。
 *
 * 未接入通道的档位按 [WindowGestureAction.None] 处理：宁可什么都不做，
 * 也不要扩了触摸区却不响应 —— 那会变成「点窗外没反应、下方应用也被吃掉」。
 */
internal val ModuleSettingsSnapshot.effectiveWindowGestureOutsideSingle: WindowGestureAction
    get() = effective(windowGestureOutsideSingle)

internal val ModuleSettingsSnapshot.effectiveWindowGestureOutsideDouble: WindowGestureAction
    get() = effective(windowGestureOutsideDouble)

/** 窗外是否还需要接住点击（两个位置全 [WindowGestureAction.None] 时直接穿透）。 */
internal val ModuleSettingsSnapshot.windowGestureNeedsOutsideRegion: Boolean
    get() =
        effectiveWindowGestureOutsideSingle != WindowGestureAction.None ||
            effectiveWindowGestureOutsideDouble != WindowGestureAction.None

/** 双击位配了动作时，单击必须等双击超时才能执行，否则双击第一下就会误触。 */
internal val ModuleSettingsSnapshot.windowGestureSingleDeferred: Boolean
    get() = effectiveWindowGestureOutsideDouble != WindowGestureAction.None

/**
 * @author bomo 小白条（底部横条）两个手势位的**生效**动作（2026-12-19）。
 *
 * 与窗外同一条总闸：系统大类关掉就一律不做动作，避免「关了大类还能点出动作」。
 */
internal val ModuleSettingsSnapshot.effectiveWindowGestureHandleSingle: WindowGestureAction
    get() = effective(windowGestureHandleSingle)

internal val ModuleSettingsSnapshot.effectiveWindowGestureHandleDouble: WindowGestureAction
    get() = effective(windowGestureHandleDouble)

/** 小白条双击位配了动作时，单击同样要等双击超时。 */
internal val ModuleSettingsSnapshot.windowGestureHandleSingleDeferred: Boolean
    get() = effectiveWindowGestureHandleDouble != WindowGestureAction.None

/**
 * @author bomo 小窗自己那条底部小白条的两个手势位（2026-12-19）。
 *
 * 与全局导航条共用一套动作枚举，但键、通道、判定都分开：这一组在 system_server 里，
 * 通过 `FlexibleCaptionView#dispatchTouchEvent` 旁听，只在小窗普通态下生效。
 */
internal val ModuleSettingsSnapshot.effectiveWindowGestureZoomHandleSingle: WindowGestureAction
    get() = effective(windowGestureZoomHandleSingle)

internal val ModuleSettingsSnapshot.effectiveWindowGestureZoomHandleDouble: WindowGestureAction
    get() = effective(windowGestureZoomHandleDouble)

/** @author bomo 浮窗底部手柄长按（2026-12-19，系统空位）。 */
internal val ModuleSettingsSnapshot.effectiveWindowGestureZoomHandleLong: WindowGestureAction
    get() = effective(windowGestureZoomHandleLong)

/**
 * @author bomo 浮窗底部手柄上滑（2026-12-19）。
 *
 * 这一位不靠抢事件实现，而是靠把系统 `getGestureMode` 的返回值重映射：
 * 只有 [WindowGestureAction.MiniFloat] 会映射成 MINI（mode 4），其余一律原样交回系统（= 关闭浮窗）。
 * 所以判「要不要接管」不能用 None 当空值——None 在这里等价于「按系统关窗」。
 */
internal val ModuleSettingsSnapshot.effectiveWindowGestureZoomHandleSwipeUp: WindowGestureAction
    get() = effective(windowGestureZoomHandleSwipeUp)

/** 我们是否要把这一位重映射成「收成迷你窗」。 */
internal val ModuleSettingsSnapshot.windowGestureZoomHandleSwipeUpToMini: Boolean
    get() = effectiveWindowGestureZoomHandleSwipeUp == WindowGestureAction.MiniFloat

/** 小窗小白条双击位配了动作时，单击同样要等双击超时。 */
internal val ModuleSettingsSnapshot.windowGestureZoomHandleSingleDeferred: Boolean
    get() = effectiveWindowGestureZoomHandleDouble != WindowGestureAction.None

private fun ModuleSettingsSnapshot.effective(action: WindowGestureAction): WindowGestureAction =
    action.takeIf { categorySystemEnabled && it.isReachable } ?: WindowGestureAction.None
