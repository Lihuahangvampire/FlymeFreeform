package io.github.mangi.flymefreeform.config

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

/**
 * 跨进程共享状态的最终通道：**Settings.Global**。
 *
 * 演进史（均为实测，别再走回头路）：
 * 1. libxposed 远端配置在 Hook 进程只读，App 写入 Hook 读 —— 固定应用可用 ✓；
 * 2. Hook 侧产生的状态（最近小窗 / 工具目录）反向写不进远端配置；
 * 3. 改广播给 App 落盘：被 ColorOS `OplusAppStartupManager` 拦截（侧边栏进程发起）
 *    或 `BootPressureHolder` 延迟启动吞掉（App 冷启动时），且 App 在后台时收广播也不稳定；
 * 4. 最终：system_server（唯一既有写权限又有数据的一方）直接写 Settings.Global，
 *    侧边栏进程 / 模块 App 实时读取（Settings.Provider 每次读取都是最新值，无缓存问题）。
 *
 * @author bomo
 */
internal object SharedSettings {
    const val KEY_TOOL_CATALOG = "flymefreeform_tool_catalog_v1"
    const val KEY_RECENT_FREEFORM = "flymefreeform_recent_freeform_v1"

    /**
     * 扇形菜单**实际渲染**的应用清单（外圈数 + 每行 `组件\t名称`），
     * system_server 每次目录刷新后写入，模块 App 的模拟器预览直接读它 ——
     * 预览与真机共用同一份清单，不再各自算。
     */
    const val KEY_RADIAL_CATALOG = "flymefreeform_radial_catalog_v1"

    /** @author bomo 「更多」面板拖拽几何（宽度/高度百分比 + 水平/垂直偏移 dp），system_server 写入、模块 App 实时读取。 */
    const val KEY_MORE_PANEL_GEOMETRY = "flymefreeform_more_panel_geometry_v1"

    /** @author bomo 通知收纳箱：被我们按掉的横幅（编码见 [NotifBox]）。 */
    const val KEY_NOTIFICATION_BOX = "flymefreeform_notification_box_v1"

    /** @author bomo 读取通知收纳箱（最新的在前）；未写入或损坏时返回空列表。 */
    fun readNotificationBox(context: Context): List<NotifBoxEntry> =
        runCatching {
            NotifBox.decode(
                Settings.Global.getString(context.contentResolver, KEY_NOTIFICATION_BOX),
            )
        }.getOrDefault(emptyList())

    /** @author bomo 写入通知收纳箱（SystemUI 进程收、清空时也由这一侧执行）。 */
    fun writeNotificationBox(
        context: Context,
        entries: List<NotifBoxEntry>,
    ) {
        runCatching {
            Settings.Global.putString(
                context.contentResolver,
                KEY_NOTIFICATION_BOX,
                NotifBox.encode(entries),
            )
        }
    }

    /** 读取侧边栏工具目录文本；未写入时返回 null。 */
    fun readToolCatalog(context: Context): String? =
        runCatching {
            Settings.Global.getString(context.contentResolver, KEY_TOOL_CATALOG)
        }.getOrNull()

    /** 写入侧边栏工具目录（仅 system_server 调用）。 */
    fun writeToolCatalog(
        context: Context,
        value: String,
    ) {
        runCatching {
            Settings.Global.putString(context.contentResolver, KEY_TOOL_CATALOG, value)
        }
    }

    /** 读取扇形菜单真实清单（system_server 写入）；未写入时返回 null。 */
    fun readRadialCatalog(context: Context): String? =
        runCatching {
            Settings.Global.getString(context.contentResolver, KEY_RADIAL_CATALOG)
        }.getOrNull()

    /** 写入扇形菜单真实清单（仅 system_server 调用）。 */
    fun writeRadialCatalog(
        context: Context,
        value: String,
    ) {
        runCatching {
            Settings.Global.putString(context.contentResolver, KEY_RADIAL_CATALOG, value)
        }
    }

    /** 读取最近小窗应用（最近的在前）；未写入或损坏时返回空列表。 */
    fun readRecentFreeform(context: Context): List<ComponentName> {
        val raw =
            runCatching {
                Settings.Global.getString(context.contentResolver, KEY_RECENT_FREEFORM)
            }.getOrNull() ?: return emptyList()
        return PinnedComponentCodec
            .decodeRaw(raw, ModulePreferences.MAX_RECENT_FREEFORM)
            .mapNotNull(ComponentName::unflattenFromString)
    }

    /** 写入最近小窗应用（仅 system_server 调用）。 */
    fun writeRecentFreeform(
        context: Context,
        components: List<ComponentName>,
    ) {
        val value = components.joinToString("\n", transform = ComponentName::flattenToString)
        runCatching {
            Settings.Global.putString(context.contentResolver, KEY_RECENT_FREEFORM, value)
        }
    }

    /** @author bomo 写入「更多」面板拖拽几何（system_server 调用，面板拖拽松手时落盘）。 */
    fun writeMorePanelGeometry(
        context: Context,
        widthPercent: Int,
        heightPercent: Int,
        offsetXDp: Int,
        offsetYDp: Int,
    ) {
        val value = "$widthPercent,$heightPercent,$offsetXDp,$offsetYDp"
        runCatching {
            Settings.Global.putString(context.contentResolver, KEY_MORE_PANEL_GEOMETRY, value)
        }
    }

    /**
     * @author bomo 读取「更多」面板拖拽几何；未写入或损坏时返回 null。
     * 返回 [widthPercent, heightPercent, offsetXDp, offsetYDp]。
     */
    fun readMorePanelGeometry(context: Context): IntArray? {
        val raw =
            runCatching {
                Settings.Global.getString(context.contentResolver, KEY_MORE_PANEL_GEOMETRY)
            }.getOrNull() ?: return null
        val parts = raw.split(',')
        if (parts.size != 4) return null
        val values = parts.mapNotNull { it.trim().toIntOrNull() }
        if (values.size != 4) return null
        return intArrayOf(
            ModulePreferences.coerceMorePanelWidthPercent(values[0]),
            ModulePreferences.coerceMorePanelHeightPercent(values[1]),
            // @author bomo 偏移不截断：面板内拖拽允许越过设置页滑条范围（±120/160dp），
            // 读回仅做屏幕量级的安全钳制。
            values[2].coerceIn(-3000, 3000),
            values[3].coerceIn(-3000, 3000),
        )
    }
}
