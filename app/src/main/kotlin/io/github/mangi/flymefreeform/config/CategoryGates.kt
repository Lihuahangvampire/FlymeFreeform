/*
 * FlymeFreeform — 大类总闸的升级推导。
 *
 * 四个大类总闸（菜单 / 小窗 / 通知 / 系统）是 P2 才加的键，老版本安装里根本没有。
 * 直接取默认 true 会把「用户其实只开了某一子项」的大类强行打开；
 * 直接取 false 又会把正在用的功能整块关掉。因此「键不存在」时按子项推导，
 * 键存在时一律以用户存的值为准（哪怕它把所有子项都关了，也不该被推导翻案）。
 *
 * 单独成文件的两个原因：一是 `ModuleSettingsSnapshot` 已到行数门禁基线、只许变小；
 * 二是这段「升级语义」值得单独一组单测 —— 它错了，用户升级后功能会静默消失。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.config

/** 四个大类总闸的读取结果；字段名与 [ModuleSettingsSnapshot] 一一对应。 */
internal data class CategoryGates(
    val radial: Boolean,
    val zoom: Boolean,
    val notify: Boolean,
    val system: Boolean,
) {
    companion object {
        /**
         * @param contains 键是否存在（`SharedPreferences#contains`）。
         * @param value 读布尔值（`SharedPreferences#getBoolean(key, true)`）。
         * @param radialFallback 菜单大类：只开了左下或右下任一角区就算「在用」。
         * @param systemFallback 系统大类：上滑变迷你窗开了，或点了外部关闭不是「关闭」。
         *
         * 两个参数用函数而不是直接收 [SharedPreferences]：这段推导值得单测，
         * 而本机单测里没有真的 SharedPreferences（`android.jar` 是空壳）。
         */
        fun read(
            contains: (String) -> Boolean,
            value: (String) -> Boolean,
            radialFallback: Boolean,
            systemFallback: Boolean,
        ): CategoryGates =
            CategoryGates(
                radial = read(contains, value, ModulePreferences.KEY_CATEGORY_RADIAL_ENABLED) { radialFallback },
                zoom = read(contains, value, ModulePreferences.KEY_CATEGORY_ZOOM_ENABLED) { true },
                notify = read(contains, value, ModulePreferences.KEY_CATEGORY_NOTIFY_ENABLED) { true },
                system = read(contains, value, ModulePreferences.KEY_CATEGORY_SYSTEM_ENABLED) { systemFallback },
            )

        private fun read(
            contains: (String) -> Boolean,
            value: (String) -> Boolean,
            key: String,
            derive: () -> Boolean,
        ): Boolean = if (contains(key)) value(key) else derive()
    }
}
