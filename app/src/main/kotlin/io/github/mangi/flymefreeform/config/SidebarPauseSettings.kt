package io.github.mangi.flymefreeform.config

import android.content.SharedPreferences

/**
 * SidebarPause 移植配置：边缘内滑后停顿呼出侧边栏、隐藏侧边栏全局浮标。
 *
 * 作为 [ModuleSettingsSnapshot] 的一个组合字段携带，随配置快照一起下发给
 * SystemUI / 侧边栏两个 Hook 进程，不额外扩大快照字段列表。
 */
internal data class SidebarPauseSettings(
    val enabled: Boolean = DEFAULT_ENABLED,
    val holdMs: Int = DEFAULT_HOLD_MS,
    val left: Boolean = DEFAULT_LEFT,
    val right: Boolean = DEFAULT_RIGHT,
    val hideBar: Boolean = DEFAULT_HIDE_BAR,
) {
    fun coerced(): SidebarPauseSettings = copy(holdMs = coerceHoldMs(holdMs))

    fun writeTo(editor: SharedPreferences.Editor): SharedPreferences.Editor =
        editor
            .putBoolean(KEY_ENABLED, enabled)
            .putInt(KEY_HOLD_MS, coerceHoldMs(holdMs))
            .putBoolean(KEY_LEFT, left)
            .putBoolean(KEY_RIGHT, right)
            .putBoolean(KEY_HIDE_BAR, hideBar)

    companion object {
        const val KEY_ENABLED = "sidebar_pause_enabled_v1"
        const val KEY_HOLD_MS = "sidebar_pause_hold_ms_v1"
        const val KEY_LEFT = "sidebar_pause_left_v1"
        const val KEY_RIGHT = "sidebar_pause_right_v1"
        const val KEY_HIDE_BAR = "sidebar_pause_hide_bar_v1"

        const val MIN_HOLD_MS = 150
        const val MAX_HOLD_MS = 1200
        const val HOLD_STEP_MS = 50
        const val DEFAULT_HOLD_MS = 200
        const val DEFAULT_ENABLED = false
        const val DEFAULT_LEFT = true
        const val DEFAULT_RIGHT = true
        const val DEFAULT_HIDE_BAR = true

        fun coerceHoldMs(value: Int): Int = value.coerceIn(MIN_HOLD_MS, MAX_HOLD_MS)

        fun read(preferences: SharedPreferences): SidebarPauseSettings =
            SidebarPauseSettings(
                enabled = preferences.getBoolean(KEY_ENABLED, DEFAULT_ENABLED),
                holdMs = coerceHoldMs(preferences.getInt(KEY_HOLD_MS, DEFAULT_HOLD_MS)),
                left = preferences.getBoolean(KEY_LEFT, DEFAULT_LEFT),
                right = preferences.getBoolean(KEY_RIGHT, DEFAULT_RIGHT),
                hideBar = preferences.getBoolean(KEY_HIDE_BAR, DEFAULT_HIDE_BAR),
            )
    }
}

/** 功能是否生效（受系统域总闸约束）；Hook 侧统一读这个派生属性。 */
internal val ModuleSettingsSnapshot.sidebarPauseActive: Boolean
    get() = enabled && categorySystemEnabled && sidebarPause.enabled &&
        (sidebarPause.left || sidebarPause.right)