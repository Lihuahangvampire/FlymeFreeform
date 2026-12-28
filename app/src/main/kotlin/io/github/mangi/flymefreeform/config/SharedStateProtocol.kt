package io.github.mangi.flymefreeform.config

/**
 * Hook 进程 → 模块 App 的单向状态通道。
 *
 * 背景（实测）：libxposed 的 `RemotePreferences` 在 Hook 进程里是**只读**的
 * （`edit()` 抛 `UnsupportedOperationException: Read only implementation`），
 * 只有模块 App 自身能写。因此凡是 Hook 侧产生的共享状态（最近小窗、侧边栏工具目录），
 * 一律通过显式广播交给 App 落盘，Hook 侧再按只读方式读取。
 *
 * @author bomo
 */
internal object SharedStateProtocol {
    const val ACTION = "io.github.mangi.flymefreeform.action.SHARED_STATE"
    const val EXTRA_KIND = "kind"
    const val EXTRA_COMPONENT = "component"
    const val EXTRA_CATALOG = "catalog"

    /** 最近小窗应用：每次成功打开一个小窗发一条。 */
    const val KIND_RECENT_FREEFORM = 1

    /** 侧边栏工具目录：侧边栏进程启动与面板打开时发布。 */
    const val KIND_TOOL_CATALOG = 2

    /**
     * @author bomo 扇形菜单真机清单的**带图标**副本：system_server 目录刷新后发布。
     *
     * 顺序与内外圈划分走 `Settings.Global` 的纯文本（体积小、可跨进程直读），
     * 这里补图标（72px WEBP，整包约 50KB，`Settings.Global` 单值上限 32KB 存不下）。
     */
    const val KIND_RADIAL_CATALOG = 3

    /** 气泡/贴边位置记忆：拖动松手或左右换边后由 Hook 广播，App 写入 bubble_v4 位置字段。 */
    const val KIND_BUBBLE_POSITION = 4
    const val EXTRA_DOCK_SIDE = "dock_side"
    const val EXTRA_STACK_Y_PERCENT = "stack_y_percent"
    const val EXTRA_DOCK_ANCHOR_PERCENT = "dock_anchor_percent"

    /**
     * App 主动向 system_server 索要工具目录。
     * 被动等中继会被 ColorOS 的启动延迟策略拖住（实测 BootPressureHolder delay start），
     * 打开设置时主动要一次最可靠。
     */
    const val ACTION_REQUEST_TOOLS = "io.github.mangi.flymefreeform.action.REQUEST_TOOLS"

    /**
     * @author bomo App 改完设置后，把**整份配置**推给 Hook 进程（system_server）。
     *
     * 为什么必须推：`RemotePreferences` 在 Hook 进程只读且带**进程内缓存**，变更也不跨进程回调
     * （见 `ProcessConfiguration.refreshNow()` 注释）—— 不推这一把，用户改完设置就得重启手机
     * 才生效（曾因此被报「添加扇形应用无效」）。
     */
    const val ACTION_CONFIG_CHANGED = "io.github.mangi.flymefreeform.action.CONFIG_CHANGED"

    /**
     * @author bomo 通知收纳箱：App 请 SystemUI 清空。
     *
     * 为什么不直接写：收纳箱落在 `Settings.Global`，模块 App 没有 `WRITE_SECURE_SETTINGS`，
     * 而数据是 SystemUI 进程写的 —— 谁写谁清，最省事也最不容易两边打架。
     */
    const val ACTION_NOTIFICATION_BOX_CLEAR =
        "io.github.mangi.flymefreeform.action.NOTIFICATION_BOX_CLEAR"

    /** 撤销清空：把清空前的快照交回 SystemUI 合并写回（保留清空后新到的通知）。 */
    const val ACTION_NOTIFICATION_BOX_RESTORE =
        "io.github.mangi.flymefreeform.action.NOTIFICATION_BOX_RESTORE"

    /** [NotifBox.encode] 产出的文本快照。 */
    const val EXTRA_NOTIFICATION_BOX = "notification_box"

    /** 配置载荷：[ConfigSnapshotCodec.encode] 产出的文本。 */
    const val EXTRA_CONFIG = "config"

    /**
     * @author bomo 侧滑扩展：SystemUI 判出方向与距离后，把动作交给 system_server 执行。
     *
     * 为什么不让 SystemUI 自己执行：切窗口形态要动 WMS 里的 Task，打开「更多」面板的浮层
     * 也归 system_server 所有；SystemUI 只做手势识别。
     */
    const val ACTION_SIDE_SWIPE = "io.github.mangi.flymefreeform.action.SIDE_SWIPE"

    /** [io.github.mangi.flymefreeform.hook.back.SideSwipeAction] 的 name。 */
    const val EXTRA_SIDE_SWIPE_ACTION = "side_swipe_action"

    /**
     * @author bomo 小白条点击（2026-12-19）：SystemUI 判出「横条上的单击 / 双击」之后，
     * 把要执行的动作交给 system_server。
     *
     * 分工与侧滑完全相同：横条的触摸只存在于 SystemUI 的 View 里，而关窗 / 收迷你 / 收气泡
     * 都要动 WMS 里的 Task。回桌面不在此列 —— 那是 SystemUI 自己就能起的 HOME intent。
     */
    const val ACTION_NAV_HANDLE_TAP = "io.github.mangi.flymefreeform.action.NAV_HANDLE_TAP"

    /** [io.github.mangi.flymefreeform.config.WindowGestureAction] 的 name。 */
    const val EXTRA_NAV_HANDLE_ACTION = "nav_handle_action"

    /** 起手是否在屏幕左半边：打开面板时据此选分组。 */
    const val EXTRA_GESTURE_LEFT = "gesture_left"
    const val EXTRA_GESTURE_X = "gesture_x"
    const val EXTRA_GESTURE_Y = "gesture_y"

    /** 侧边栏包名；用于校验目录广播的来源。 */
    const val SIDEBAR_PACKAGE = "com.coloros.smartsidebar"

    /** @author bomo 深链：system_server 侧长按「全部」槽后，App 直接进「扇形应用」编辑页。 */
    const val EXTRA_OPEN_RADIAL_EDITOR = "open_radial_editor"

    /** @author bomo 深链附带侧别（true = 左下角），编辑页据此直接停在对应那一套上。 */
    const val EXTRA_RADIAL_EDITOR_SIDE = "radial_editor_left"

    /** 模块自身包名：广播必须显式指定，避免 Hook 进程（system_server）的 context 包名不是模块包。 */
    const val MODULE_PACKAGE = "io.github.mangi.flymefreeform"

    /**
     * @author bomo 迷你窗被「点击恢复」的预测信号：system_server → SystemUI。
     *
     * 为什么需要：小窗 → 迷你窗是拖拽 / fling，`zoomRect` 逐帧变；而迷你窗 → 小窗是 ColorOS
     * 自己的一次性恢复动画，实测从抬手到终态矩形 **862ms**，期间每 16ms 采样到的都是旧的迷你
     * 矩形，动画完全不写这个字段。等终态到了再动，气泡就是「小窗都变完了才突然跳大」。
     *
     * 抬手那一刻 system_server 的手势 monitor 就能判定「点在迷你窗内、没滑动」，比终态矩形早
     * 近 900ms，所以拿它当补间起点。
     */
    const val ACTION_MINI_RESTORE = "io.github.mangi.flymefreeform.action.MINI_RESTORE"

    /** 被点的那块迷你窗矩形（`Rect.flattenToString()`），SystemUI 侧用来校验不是伪造。 */
    const val EXTRA_MINI_RECT = "mini_rect"
}
