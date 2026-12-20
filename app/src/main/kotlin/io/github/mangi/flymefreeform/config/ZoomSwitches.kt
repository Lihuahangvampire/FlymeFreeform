/*
 * 小窗域四个「开关式」配置的读取。
 *
 * 从 `ModuleSettingsSnapshot.readFrom` 里抽出来的原因很实际：那个文件已经顶着行数门禁的基线，
 * 每加一个小窗开关就要它涨 6 行；而这几项的读法完全同构（键 + 默认值 + 个别要钳制的数字），
 * 抽出来之后「加一个开关」在这里只加一行。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.config

import android.content.SharedPreferences

internal object ZoomSwitches {
    data class Values(
        /** 同时存在的普通小窗上限；0 = 跟随系统。 */
        val maxWindows: Int,
        /** 叠放错开幅度（dp）；0 = 跟随推荐。 */
        val cascadeStepDp: Int,
        /** 解除应用准入限制。 */
        val allowAnyApp: Boolean,
        /** 拖小窗左右边缘变全屏。 */
        val edgeDragFullScreen: Boolean,
        /** 平行小窗：停在全屏二级页时另开主界面小窗。 */
        val parallelZoom: Boolean,
        /** 轻量打开：通知点击 / 控制中心磁贴 / 应用间跳转。 */
        val zoomLaunchNotice: Boolean,
        val zoomLaunchControlCenter: Boolean,
        val zoomLaunchInterApp: Boolean,
        /** 小窗手势卡片里系统默认手势只读行是否显示（纯界面观感）。 */
        val showSystemGestures: Boolean,
    )

    fun read(preferences: SharedPreferences): Values =
        Values(
            maxWindows =
                ModulePreferences.coerceZoomMaxWindows(
                    preferences.getInt(
                        ModulePreferences.KEY_ZOOM_MAX_WINDOWS,
                        ModulePreferences.DEFAULT_ZOOM_MAX_WINDOWS,
                    ),
                ),
            cascadeStepDp =
                ModulePreferences.coerceCascadeStepDp(
                    preferences.getInt(
                        ModulePreferences.KEY_CASCADE_STEP_DP,
                        ModulePreferences.DEFAULT_CASCADE_STEP_DP,
                    ),
                ),
            allowAnyApp =
                preferences.getBoolean(
                    ModulePreferences.KEY_ZOOM_ALLOW_ANY_APP,
                    ModulePreferences.DEFAULT_ZOOM_ALLOW_ANY_APP,
                ),
            edgeDragFullScreen =
                preferences.getBoolean(
                    ModulePreferences.KEY_ZOOM_EDGE_DRAG_FULL_SCREEN,
                    ModulePreferences.DEFAULT_ZOOM_EDGE_DRAG_FULL_SCREEN,
                ),
            parallelZoom =
                preferences.getBoolean(
                    ModulePreferences.KEY_PARALLEL_ZOOM,
                    ModulePreferences.DEFAULT_PARALLEL_ZOOM,
                ),
            zoomLaunchNotice =
                preferences.getBoolean(
                    ModulePreferences.KEY_ZOOM_LAUNCH_NOTICE,
                    ModulePreferences.DEFAULT_ZOOM_LAUNCH_NOTICE,
                ),
            zoomLaunchControlCenter =
                preferences.getBoolean(
                    ModulePreferences.KEY_ZOOM_LAUNCH_CONTROL_CENTER,
                    ModulePreferences.DEFAULT_ZOOM_LAUNCH_CONTROL_CENTER,
                ),
            zoomLaunchInterApp =
                preferences.getBoolean(
                    ModulePreferences.KEY_ZOOM_LAUNCH_INTER_APP,
                    ModulePreferences.DEFAULT_ZOOM_LAUNCH_INTER_APP,
                ),
            showSystemGestures =
                preferences.getBoolean(
                    ModulePreferences.KEY_ZOOM_SHOW_SYSTEM_GESTURES,
                    ModulePreferences.DEFAULT_ZOOM_SHOW_SYSTEM_GESTURES,
                ),
        )
}
