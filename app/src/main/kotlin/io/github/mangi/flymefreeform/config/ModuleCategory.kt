package io.github.mangi.flymefreeform.config

/**
 * @author bomo 功能大类（三级门禁的第二级，也是底栏分类的骨架）。
 *
 * 底栏五类 = 这里四个带总闸的大类 + 一个不带总闸的「通用」
 * （通用只放横屏/游戏模式等环境策略与关于信息，没有可关的功能）。
 *
 * 硬规则：关掉一个大类必须**撤钩**，不能只在判定里返回 false——
 * 判定短路会留下仍在吞触摸的信号器、空转的 monitor 通道和吃触摸的透明 overlay。
 */
internal enum class ModuleCategory {
    /** 呼出菜单：角落热区、扇形/三角热区、手势引擎、扇形浮层、「更多」面板、固定应用。 */
    Radial,

    /** 小窗：小窗启动协议、窗口手势、贴边浮标、最近小窗。 */
    Zoom,

    /** 通知：通知态相关的增强（当前无子功能，占位保留）。 */
    Notify,

    /** 系统增强：点窗外关闭、手柄上滑收起、以及后续对系统手势/窗口的干预。 */
    System,
}

/** @author bomo 读取某大类总闸的当前状态。 */
internal fun ModuleSettingsSnapshot.isCategoryEnabled(category: ModuleCategory): Boolean =
    when (category) {
        ModuleCategory.Radial -> categoryRadialEnabled
        ModuleCategory.Zoom -> categoryZoomEnabled
        ModuleCategory.Notify -> categoryNotifyEnabled
        ModuleCategory.System -> categorySystemEnabled
    }
