package io.github.mangi.flymefreeform.config

import android.content.SharedPreferences

/*
 * @author bomo 手势位配置的读取（2026-12-19 从 ModuleSettingsSnapshot 抽出）。
 *
 * 抽出来的原因只有行数门禁：六个手势位（窗外单击/双击、导航条单击/双击、小窗小白条单击/双击）
 * 连同旧档迁移一共有五十多行，留在快照工厂里把它顶过了基线。
 *
 * 语义没动：新键落过盘就一律读新键；没落过盘时窗外两位按旧「关闭手势 + 快捷回收」推一次。
 */

/** 六个手势位的读取结果，字段顺序与设置页四行 + 小窗两行一致。 */
internal class WindowGestureRead(
    val outsideSingle: WindowGestureAction,
    val outsideDouble: WindowGestureAction,
    val handleSingle: WindowGestureAction,
    val handleDouble: WindowGestureAction,
    val zoomHandleSingle: WindowGestureAction,
    val zoomHandleDouble: WindowGestureAction,
    /** @author bomo 2026-12-19：浮窗底部手柄长按（系统该区域只认滑动，这个位置是空的）。 */
    val zoomHandleLong: WindowGestureAction,
    /** @author bomo 2026-12-19：浮窗底部上滑（系统自带，默认改为关闭小窗）。 */
    val zoomHandleSwipeUp: WindowGestureAction,
)

internal fun readWindowGestures(
    preferences: SharedPreferences,
    legacyMode: OutsideTapCloseMode,
    legacyAction: OutsideTapAction,
): WindowGestureRead {
    val migrated = preferences.getBoolean(ModulePreferences.KEY_WINDOW_GESTURE_MIGRATED, false)
    val legacy = migrateLegacyOutsideTap(legacyMode, legacyAction)
    val outsideSingle =
        if (migrated) {
            // @author bomo 2026-12-19：窗外单击的原生行为就是不拦截（点击落到下方应用），
            // 所以默认位是「无动作」，模块不再自说自话地默认关窗。
            readAction(
                preferences,
                ModulePreferences.KEY_WINDOW_GESTURE_OUTSIDE_SINGLE,
                WindowGestureAction.None.storedValue,
            )
        } else {
            legacy.first
        }
    val outsideDouble =
        if (migrated) {
            readAction(
                preferences,
                ModulePreferences.KEY_WINDOW_GESTURE_OUTSIDE_DOUBLE,
                WindowGestureAction.None.storedValue,
            )
        } else {
            legacy.second
        }
    // 导航条与小窗小白条都是新键，没有迁移来源，默认无动作。
    return WindowGestureRead(
        outsideSingle = outsideSingle,
        outsideDouble = outsideDouble,
        handleSingle = readAction(preferences, ModulePreferences.KEY_WINDOW_GESTURE_HANDLE_SINGLE),
        handleDouble = readAction(preferences, ModulePreferences.KEY_WINDOW_GESTURE_HANDLE_DOUBLE),
        zoomHandleSingle = readAction(preferences, ModulePreferences.KEY_WINDOW_GESTURE_ZOOM_HANDLE_SINGLE),
        zoomHandleDouble = readAction(preferences, ModulePreferences.KEY_WINDOW_GESTURE_ZOOM_HANDLE_DOUBLE),
        zoomHandleLong = readAction(preferences, ModulePreferences.KEY_WINDOW_GESTURE_ZOOM_HANDLE_LONG),

        // 上滑这一位系统本来就会执行（原生＝关闭浮窗），模块以前无条件改成收迷你窗，
        // 所以默认值不是「无动作」而是关闭小窗。
        zoomHandleSwipeUp =
            readAction(
                preferences,
                ModulePreferences.KEY_WINDOW_GESTURE_ZOOM_HANDLE_SWIPE_UP,
                ModulePreferences.DEFAULT_WINDOW_GESTURE_ZOOM_HANDLE_SWIPE_UP.storedValue,
            ),
    )
}

private fun readAction(
    preferences: SharedPreferences,
    key: String,
    default: Int = ModulePreferences.DEFAULT_WINDOW_GESTURE_HANDLE,
): WindowGestureAction = WindowGestureAction.fromStoredValue(preferences.getInt(key, default))
