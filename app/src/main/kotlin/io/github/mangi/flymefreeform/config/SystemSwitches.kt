/*
 * 系统域三组「纯布尔」配置的读取。
 *
 * 和 [ZoomSwitches] 同一个理由：`ModuleSettingsSnapshot` 已经顶着行数基线，只许变小；
 * 这几项的读法完全同构（键 + 默认值），抽出来之后「加一个开关」在这里只加一行。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.config

import android.content.SharedPreferences

internal object SystemSwitches {
    data class Values(
        /** 横条沉浸：空闲时不绘制底部手势条（inset 不动）。 */
        val navHandleImmersive: Boolean,
        /** 重启后清空最近任务。 */
        val recentsClearOnBoot: Boolean,
        /** 锁屏数字键盘滑动输入。 */
        val keyguardSlide: Boolean,
    )

    fun read(preferences: SharedPreferences): Values =
        Values(
            navHandleImmersive =
                preferences.getBoolean(
                    ModulePreferences.KEY_SYSTEM_NAV_HANDLE_IMMERSIVE,
                    ModulePreferences.DEFAULT_SYSTEM_NAV_HANDLE_IMMERSIVE,
                ),
            recentsClearOnBoot =
                preferences.getBoolean(
                    ModulePreferences.KEY_SYSTEM_RECENTS_CLEAR_BOOT,
                    ModulePreferences.DEFAULT_SYSTEM_RECENTS_CLEAR_BOOT,
                ),
            keyguardSlide =
                preferences.getBoolean(
                    ModulePreferences.KEY_KEYGUARD_SLIDE,
                    ModulePreferences.DEFAULT_KEYGUARD_SLIDE,
                ),
        )
}

/** 锁屏滑动输入是否生效（受系统大类总闸约束）；放在这里是为了不撑大 Snapshot 的基线。 */
internal val ModuleSettingsSnapshot.keyguardSlideActive: Boolean
    get() = categorySystemEnabled && keyguardSlide
