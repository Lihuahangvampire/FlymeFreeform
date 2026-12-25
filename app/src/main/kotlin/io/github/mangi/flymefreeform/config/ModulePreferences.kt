package io.github.mangi.flymefreeform.config

import android.content.ComponentName

/** App 与 Hook 进程共享的框架配置协议；已发布的名称和类型不可随意复用。 */
internal object ModulePreferences {
    const val GROUP = "module_runtime"
    const val KEY_MODULE_ENABLED = "enabled"
    const val KEY_LEFT_CORNER_ENABLED = "corner_left_enabled"
    const val KEY_RIGHT_CORNER_ENABLED = "corner_right_enabled"
    const val KEY_CORNER_TRIGGER_RANGE_DP = "corner_trigger_range_dp"

    /** @author bomo 触发热区形状（存 [TriggerShape.storedValue]）。 */
    const val KEY_TRIGGER_SHAPE = "trigger_shape_v1"

    /** @author bomo 触发热区横向长度（沿屏幕底边，dp）；矩形 / 三角形使用。 */
    const val KEY_TRIGGER_HORIZONTAL_DP = "trigger_horizontal_dp_v1"

    /** @author bomo 触发热区纵向高度（沿屏幕侧边，dp）；矩形 / 三角形使用。 */
    const val KEY_TRIGGER_VERTICAL_DP = "trigger_vertical_dp_v1"
    const val KEY_CORNER_PINS = "corner_pins_v1"
    const val KEY_OUTSIDE_TAP_CLOSE_MODE = "outside_tap_close_mode_v1"

    /** 窗外单击去向（「小窗快捷回收」）。 */
    const val KEY_OUTSIDE_TAP_ACTION = "outside_tap_action_v1"

    /**
     * @author bomo 「手势位 → 功能」模型（2026-12-19）。上面两个键从此只读，用于一次性迁移。
     *
     * 旧模型把一次点击的动作拆在「关闭手势」和「快捷回收」两条下拉里，靠互相压值保证互斥，
     * 表达不出「单击收迷你 + 双击关闭」这类组合。新模型给每个手势位单独一个键。
     */
    const val KEY_WINDOW_GESTURE_OUTSIDE_SINGLE = "window_gesture_outside_single_v1"
    const val KEY_WINDOW_GESTURE_OUTSIDE_DOUBLE = "window_gesture_outside_double_v1"

    /** 迁移标记：写过新键之后置 true，旧键从此不再参与计算。 */
    const val KEY_WINDOW_GESTURE_MIGRATED = "window_gesture_migrated_v1"

    /**
     * @author bomo 「关闭小窗」是否连带关掉已经收起的迷你浮窗（2026-12-19，默认否）。
     *
     * 旧实现关窗时按 `mFlexibleTasks` 全表逐个 `exitFlexibleTask`，而迷你窗也在表里 ——
     * 用户 2026-12-19 反馈「双击关闭小窗时，会把迷你小窗也关闭了」。默认只关还开着的小窗，
     * 想要一次清空的人可以打开这个开关。
     */
    const val KEY_CLOSE_INCLUDES_MINI = "close_includes_mini_v1"
    const val DEFAULT_CLOSE_INCLUDES_MINI = false

    /**
     * @author bomo 小白条（底部手势横条）的两个手势位（2026-12-19）。
     *
     * 默认 [DEFAULT_WINDOW_GESTURE_HANDLE]＝0（无动作）：装了模块但没进设置页的人，
     * 点小白条的行为应当和原厂完全一致。
     */
    const val KEY_WINDOW_GESTURE_HANDLE_SINGLE = "window_gesture_handle_single_v1"
    const val KEY_WINDOW_GESTURE_HANDLE_DOUBLE = "window_gesture_handle_double_v1"
    const val DEFAULT_WINDOW_GESTURE_HANDLE = 0

    /**
     * @author bomo 小窗自己那条底部小白条（2026-12-19）。
     *
     * 和上面那组不是一回事：上面是屏幕最底部的系统导航条（全局生效，走 SystemUI），
     * 这里是每个小窗窗口下方的横条（`FlexibleCaptionView#mBottomHandleView`，走 system_server）。
     * 默认同样是 0（无动作），不改变原厂手感。
     */
    const val KEY_WINDOW_GESTURE_ZOOM_HANDLE_SINGLE = "window_gesture_zoom_handle_single_v1"
    const val KEY_WINDOW_GESTURE_ZOOM_HANDLE_DOUBLE = "window_gesture_zoom_handle_double_v1"

    /**
     * @author bomo 浮窗底部手柄长按（2026-12-19）。
     *
     * 系统在这条手柄上只定义了滑动（上滑关闭 / 下滑全屏 / 左右甩收浮标）与拖动（缩放），
     * 长按是空位，占它不会和原厂抢事件。默认无动作。
     */
    const val KEY_WINDOW_GESTURE_ZOOM_HANDLE_LONG = "window_gesture_zoom_handle_long_v1"

    /**
     * @author bomo 浮窗底部（手柄）上滑（2026-12-19）。
     *
     * 系统原生结果是「关闭浮窗」（`FlexibleTaskScaleManager.getGestureMode` 返回 mode 0），
     * 0.2.2 起本模块把这个返回值无条件重映射成 mode 4（收成迷你窗），所以用户看到的是「上滑变小窗」。
     * 现在做成可配：默认关闭小窗，想保留以前的手感就选「收成迷你浮窗」。
     */
    const val KEY_WINDOW_GESTURE_ZOOM_HANDLE_SWIPE_UP = "window_gesture_zoom_handle_swipe_up_v1"

    /**
     * @author bomo 手势调试日志（2026-12-19，默认关）。
     *
     * 调手感那阵子在三条热路径上留了探针：`OUTSIDE_DOWN_*`（每次按下都打）、
     * `GESTURE_DOWN_* / GESTURE_MOVE_*`（角落手势每帧前三条）、`MINI_TOUCH_MISS_*`（静音链路每次按下）。
     * 它们只在调参时需要，正式使用会刷屏、也会让日志中心全是噪声，所以默认关掉；
     * 需要复现问题的人在「通用 → 日志中心」里打开即可。
     */
    const val KEY_DEBUG_GESTURE_TRACE = "debug_gesture_trace_v1"
    const val DEFAULT_DEBUG_GESTURE_TRACE = false
    const val KEY_PAUSE_IN_LANDSCAPE = "pause_in_landscape"
    const val KEY_PAUSE_IN_GAME_MODE = "pause_in_game_mode"

    /** 最近以小窗打开的应用（system_server 写入，侧边栏进程读取后渲染「最近小窗」区块）。 */
    const val KEY_RECENT_FREEFORM = "recent_freeform_v1"

    /** 内圈固定应用（v2 配置，与外圈 KEY_CORNER_PINS 相互独立）。 */
    const val KEY_CORNER_INNER_PINS = "corner_inner_pins_v1"

    /**
     * @author bomo 左右扇形分别使用**不同的**内外圈应用。
     *
     * 关闭（默认）时两侧都读 [KEY_CORNER_PINS] / [KEY_CORNER_INNER_PINS]，行为与改造前完全一致；
     * 开启后各读自己的四份列表，某一侧未保存过就回落共享列表（打开开关的瞬间不会突然变空）。
     */
    const val KEY_PER_SIDE_PINS = "per_side_pins_v1"
    const val DEFAULT_PER_SIDE_PINS = false

    /** @author bomo 分侧外圈固定应用（左 / 右）。 */
    const val KEY_CORNER_PINS_LEFT = "corner_pins_left_v1"
    const val KEY_CORNER_PINS_RIGHT = "corner_pins_right_v1"

    /** @author bomo 分侧内圈固定应用（左 / 右）。 */
    const val KEY_CORNER_INNER_PINS_LEFT = "corner_inner_pins_left_v1"
    const val KEY_CORNER_INNER_PINS_RIGHT = "corner_inner_pins_right_v1"

    /**
     * @author bomo 外圈固定应用未满（少于 [OUTER_PINNED_APPS]）时，用最近使用的应用补齐
     * （排除已固定的外圈 / 内圈应用）。默认关闭，保持「固定几个就显示几个」的既有行为。
     */
    const val KEY_FILL_OUTER_WITH_RECENT = "fill_outer_with_recent_v1"
    const val DEFAULT_FILL_OUTER_WITH_RECENT = false

    /**
     * 侧边栏工具目录（侧边栏进程写入，App 与 system_server 读取）。
     * 工具（小布识屏 / 屏幕翻译 / 截屏等）不是独立应用，无法用 LauncherApps 枚举，
     * 只能由侧边栏进程从原厂 ToolEntryHelper 导出。
     */
    const val KEY_TOOL_CATALOG = "tool_catalog_v1"

    /**
     * @author bomo 扇形菜单「真机清单」的**带图标**副本（system_server 广播、App 落盘）。
     *
     * 顺序与内外圈划分以 `Settings.Global` 的 `flymefreeform_radial_catalog_v1` 为准，
     * 这里只补图标（72px WEBP），保证预览不依赖本机 `PackageManager` 也能画出同一套图标。
     */
    const val KEY_RADIAL_ICON_CATALOG = "radial_icon_catalog_v1"

    /**
     * @author bomo 「全部」面板整体缩放百分比（80 = 原尺寸的 80%）。
     * 写入方是模块 App（设置界面的滑条），侧边栏进程开面板时按只读方式取值，
     * 因此改完滑条**下次打开面板即生效**，无需重启。
     */
    const val KEY_PANEL_SCALE_PERCENT = "panel_scale_percent_v1"
    const val DEFAULT_PANEL_SCALE_PERCENT = 80
    const val MIN_PANEL_SCALE_PERCENT = 50
    const val MAX_PANEL_SCALE_PERCENT = 100

    /**
     * @author bomo 扇形外圈 / 内圈半径缩放百分比（100 = 原尺寸）。
     * 写入方是模块 App（设置界面的滑条），侧边栏进程每次呼出扇形时按只读方式取值，
     * 因此改完滑条**下次呼出即生效**，无需重启。两圈同心缩放，间距随比例等比变化。
     */
    const val KEY_RADIAL_RADIUS_PERCENT = "radial_radius_percent_v1"
    const val DEFAULT_RADIAL_RADIUS_PERCENT = 100
    const val MIN_RADIAL_RADIUS_PERCENT = 60
    const val MAX_RADIAL_RADIUS_PERCENT = 150

    /**
     * @author bomo 扇形选中圈描边厚度缩放百分比（100 = 默认 3.25dp 观感）。
     * 写入方是模块 App（设置界面的滑条），侧边栏进程每次呼出扇形时按只读方式取值，
     * 改完滑条**下次呼出即生效**。范围 50% ~ 250%。
     */
    const val KEY_SELECTION_RING_WIDTH_PERCENT = "selection_ring_width_percent_v1"
    const val DEFAULT_SELECTION_RING_WIDTH_PERCENT = 100
    const val MIN_SELECTION_RING_WIDTH_PERCENT = 50
    const val MAX_SELECTION_RING_WIDTH_PERCENT = 250

    /**
     * @author bomo 扇形选中圈颜色（ARGB Int；[SELECTION_RING_COLOR_SYSTEM] 表示跟随系统强调蓝）。
     * 写入方是模块 App（设置界面的色板），侧边栏进程每次呼出扇形时按只读方式取值。
     */
    const val KEY_SELECTION_RING_COLOR = "selection_ring_color_v1"

    /** 选中圈颜色取「跟随系统」时的特殊存储值（默认；解析失败回退 ColorOS 风格蓝）。 */
    const val SELECTION_RING_COLOR_SYSTEM = -2

    /**
     * @author bomo 选中圈可调色板（不含「跟随系统」项）：ARGB Int 列表。
     * 顺序即设置界面色块展示顺序；「跟随系统」色块固定在列表最前。
     */
    val SELECTION_RING_COLOR_PRESETS: List<Int> =
        listOf(
            0xFF0A84FF.toInt(), // ColorOS 风格蓝
            0xFFFFFFFF.toInt(), // 白
            0xFF34C759.toInt(), // 绿
            0xFFFF9500.toInt(), // 橙
            0xFFFF3B30.toInt(), // 红
            0xFFAF52DE.toInt(), // 紫
        )

    /**
     * @author bomo 「更多」槽的呈现方式（见 [MoreButtonStyle]）。默认「只换图标」。
     *
     * 写入方是模块 App；system_server 每次呼出扇形时只读，改完**下次呼出**即生效。
     */
    const val KEY_MORE_BUTTON_STYLE = "more_button_style_v1"

    /**
     * @author bomo 自定义「更多」素材（Base64 编码的 PNG；空串 = 没导入过）。
     *
     * 直接塞进 prefs 是刻意的：配置推送链路（`ConfigSnapshotCodec`）会把 String 原样带进
     * system_server，素材不必落到任何共享目录。导入端会先压到 ≤256×256 再编码，控制体积。
     */
    const val KEY_MORE_CUSTOM_IMAGE = "more_custom_image_v1"

    /** 自定义素材边长缩放百分比（100 = 铺满槽位；过大只裁不撑破槽位）。 */
    const val KEY_MORE_CUSTOM_SCALE_PERCENT = "more_custom_scale_percent_v1"
    const val DEFAULT_MORE_CUSTOM_SCALE_PERCENT = 100
    const val MIN_MORE_CUSTOM_SCALE_PERCENT = 50
    const val MAX_MORE_CUSTOM_SCALE_PERCENT = 150

    /**
     * 外观调节（缩放 / 圆角 / 不透明度）对四档都生效：内置三档同样是「一张素材」。
     *
     * 圆角口径（用户 2026-12-11 定稿）：0 = 直角，[RECOMMENDED_MORE_CUSTOM_CORNER_PERCENT]
     * = 推荐（旧口径的 100%，超椭圆满圆角），100 = 纯圆，中间按比例过渡。
     */
    const val RECOMMENDED_MORE_CUSTOM_CORNER_PERCENT = 90

    const val KEY_MORE_CUSTOM_CORNER_PERCENT = "more_custom_corner_percent_v1"
    const val DEFAULT_MORE_CUSTOM_CORNER_PERCENT = RECOMMENDED_MORE_CUSTOM_CORNER_PERCENT

    /** 推荐档的 Float 口径，给绘制层与滑条用。 */
    val RECOMMENDED_MORE_CUSTOM_CORNER_PERCENT_F = RECOMMENDED_MORE_CUSTOM_CORNER_PERCENT.toFloat()

    /** 自定义素材不透明度百分比（10 ~ 100）。 */
    const val KEY_MORE_CUSTOM_ALPHA_PERCENT = "more_custom_alpha_percent_v1"
    const val DEFAULT_MORE_CUSTOM_ALPHA_PERCENT = 100
    const val MIN_MORE_CUSTOM_ALPHA_PERCENT = 10

    /** 扇形预览是否固定在页面顶部（默认固定：改参数时一直能看见效果）。 */
    const val KEY_MORE_PREVIEW_PINNED = "more_preview_pinned_v1"
    const val DEFAULT_MORE_PREVIEW_PINNED = true

    const val DEFAULT_ENABLED = false
    const val DEFAULT_CORNER_ENABLED = true

    /**
     * @author bomo 四大类总闸的键与默认值。
     *
     * 三级门禁：模块总闸 [KEY_MODULE_ENABLED] → 大类总闸（下面四个）→ 各功能开关。
     * 大类关闭必须是「撤钩」而不是「判定为 false」：否则信号器照样吞触摸、monitor 通道照样
     * 占着输入流、overlay 残留一层吃触摸的透明窗口。默认全开，保证升级后功能不凭空消失。
     */
    const val KEY_CATEGORY_RADIAL_ENABLED = "category_radial_enabled_v1"
    const val KEY_CATEGORY_ZOOM_ENABLED = "category_zoom_enabled_v1"

    /** @author bomo 同时存在的普通小窗上限；0 = 跟随系统。迷你窗不占额度。 */
    const val KEY_ZOOM_MAX_WINDOWS = "zoom_max_windows_v1"

    /** @author bomo 叠放错开幅度（dp）；0 = 跟随推荐值（按数量与屏幕自动算）。 */
    const val KEY_CASCADE_STEP_DP = "zoom_cascade_step_dp_v1"
    const val DEFAULT_CASCADE_STEP_DP = 0
    const val MAX_CASCADE_STEP_DP = 300

    /** @author bomo 解除应用准入限制：让原厂黑名单里的应用也能进小窗。 */
    const val KEY_ZOOM_ALLOW_ANY_APP = "zoom_allow_any_app_v1"

    /**
     * @author bomo 边缘拖动变全屏：把小窗拖到屏幕左右边缘即最大化。
     *
     * 系统本来只在窗口底部注册了缩放区与「最大化区域」，左右两侧在全景工作台 / 小屏
     * 多比例机型上才有；本机为空，所以左右拖一直是拖不动的（不是手感问题）。
     */
    const val KEY_ZOOM_EDGE_DRAG_FULL_SCREEN = "zoom_edge_drag_full_screen_v1"

    /**
     * @author bomo 2026-12-20 小窗手势卡片里「系统默认手势」只读行的显示开关（纯界面观感）。
     *
     * 默认关：只读行默认隐藏，避免可配手势被系统说明淹没；打开后各卡片展示系统原生动作说明。
     */
    const val KEY_ZOOM_SHOW_SYSTEM_GESTURES = "zoom_show_system_gestures_v1"
    const val DEFAULT_ZOOM_SHOW_SYSTEM_GESTURES = false

    /**
     * @author bomo 平行小窗（P4-F）：应用正停在全屏「二级页」时，再以小窗打开同一应用
     * 不再把那页缩成小窗，而是另开一个显示主界面的小窗，全屏那页原地留着。
     *
     * 默认关：它会改变「小窗应该是同一个应用的那一份」这个直觉，开着时同一个应用会有两个实例。
     */
    const val KEY_PARALLEL_ZOOM = "parallel_zoom_v1"
    const val DEFAULT_PARALLEL_ZOOM = false

    /**
     * @author bomo 横条沉浸：底部手势横条空闲时不绘制，碰到底部才出现。
     *
     * 与系统「隐藏手势指示条」的区别：不动 inset、不撤导航栏，应用不会重新布局下沉。
     */
    const val KEY_SYSTEM_NAV_HANDLE_IMMERSIVE = "system_nav_handle_immersive_v1"

    /**
     * @author bomo 轻量打开三场景（P3-A3）：通知点击 / 控制中心磁贴 / 应用间跳转。
     *
     * 命中时在系统派发前把 ActivityOptions 换成小窗参数，让该次启动直接落成小窗。
     * 三个默认全关：这会改变「点通知」这类高频操作的形态，必须由用户显式开启。
     */
    const val KEY_ZOOM_LAUNCH_NOTICE = "zoom_launch_notice_v1"
    const val KEY_ZOOM_LAUNCH_CONTROL_CENTER = "zoom_launch_control_center_v1"
    const val KEY_ZOOM_LAUNCH_INTER_APP = "zoom_launch_inter_app_v1"

    /**
     * @author bomo 横屏小窗落点（P3-B1）：0 = 跟随系统、1 = 靠左、2 = 靠右。
     *
     * 只在横屏接管：竖屏的落点是 ROM 按扇形热区算好的，动它反而别扭。
     */
    const val KEY_ZOOM_LANDSCAPE_SIDE = "zoom_landscape_side_v1"
    const val DEFAULT_ZOOM_LANDSCAPE_SIDE = 0
    const val MIN_ZOOM_LANDSCAPE_SIDE = 0
    const val MAX_ZOOM_LANDSCAPE_SIDE = 2

    /**
     * @author bomo 贴边浮标同时保留个数（P3-B2）：0 = 跟随系统（手机 2 个）。
     *
     * 上限在 `FloatHandleController#getLimitMaxFloatNum` 里按机型定死，这里改成可控值。
     */
    const val KEY_FLOAT_HANDLE_MAX = "float_handle_max_v1"
    const val DEFAULT_FLOAT_HANDLE_MAX = 0
    const val MIN_FLOAT_HANDLE_MAX = 0
    const val MAX_FLOAT_HANDLE_MAX = 6

    /**
     * @author bomo 长按迷你窗静音（P3-D1）：长按迷你窗把该窗口的声音按应用静音，再长按恢复。
     *
     * 只认**迷你窗**：长按普通小窗是系统自己的「缩成迷你窗」手势，在同一段长按里静音
     * 会让用户每次想缩小窗口都把应用弄成静音。默认关：它改的是整应用的播放音量，
     * 属于「用户不主动开就不该发生」的那一类。
     */
    const val KEY_ZOOM_MIN_LONG_PRESS_MUTE = "zoom_mini_long_press_mute_v1"
    const val DEFAULT_ZOOM_MIN_LONG_PRESS_MUTE = false

    /**
     * @author bomo 长按动作的第二形态：暂停播放（P3-D1）。
     *
     * 与 [KEY_ZOOM_MIN_LONG_PRESS_MUTE] 互斥，两者都不为真就是关闭。分开存是为了兼容
     * 已经装了旧版、只写过 `..._mute_v1` 的设备：升级后静音选项不会丢。
     */
    const val KEY_ZOOM_MIN_LONG_PRESS_PAUSE = "zoom_mini_long_press_pause_v1"
    const val DEFAULT_ZOOM_MIN_LONG_PRESS_PAUSE = false

    /**
     * @author bomo 长按**贴边浮标条**（应用浮标）静音 / 暂停（2026-12-19 拆分）。
     *
     * 原来它和迷你小窗共用一个三态：一个键管两个完全不同的触摸目标，用户没法只给其中
     * 一个开。拆开之后迷你小窗仍用上面那对键，浮标条用这对，互不影响。
     * 默认关，理由同迷你窗：静音改的是整应用音量，必须用户主动开。
     */
    const val KEY_ZOOM_FLOAT_STRIP_LONG_PRESS_MUTE = "zoom_float_strip_long_press_mute_v1"
    const val DEFAULT_ZOOM_FLOAT_STRIP_LONG_PRESS_MUTE = false
    const val KEY_ZOOM_FLOAT_STRIP_LONG_PRESS_PAUSE = "zoom_float_strip_long_press_pause_v1"
    const val DEFAULT_ZOOM_FLOAT_STRIP_LONG_PRESS_PAUSE = false

    /** @author bomo 长按动作三态（UI 用），与上面两个开关一一对应。 */
    const val LONG_PRESS_ACTION_OFF = "off"
    const val LONG_PRESS_ACTION_MUTE = "mute"
    const val LONG_PRESS_ACTION_PAUSE = "pause"

    fun longPressActionOf(mute: Boolean, pause: Boolean): String =
        when {
            pause -> LONG_PRESS_ACTION_PAUSE
            mute -> LONG_PRESS_ACTION_MUTE
            else -> LONG_PRESS_ACTION_OFF
        }

    fun isLongPressMute(action: String): Boolean = action == LONG_PRESS_ACTION_MUTE

    fun isLongPressPause(action: String): Boolean = action == LONG_PRESS_ACTION_PAUSE

    /**
     * @author bomo 自动贴边（P3-D2）：名单里的应用全屏时上滑回桌面，自动收成贴边浮标。
     *
     * 默认关，且**名单为空时等于关**：这是会改变「返回桌面」结果的功能，用户没点名应用
     * 就不该发生。判定只看一次前台切换的终点是不是桌面（见 AutoDockPolicy）。
     */
    const val KEY_AUTO_DOCK_ENABLED = "zoom_auto_dock_enabled_v1"
    const val DEFAULT_AUTO_DOCK_ENABLED = false

    /** 自动贴边的应用名单（包名，分隔符拼接）。 */
    const val KEY_AUTO_DOCK_PACKAGES = "zoom_auto_dock_packages_v1"

    /**
     * @author bomo 状态栏滚动通知（P3-C1）：新通知的「应用·标题 正文」占用状态栏时钟位置滚一遍。
     *
     * 与气泡不同，这一项**不设应用白名单**：默认对全部应用生效，用户只在过滤名单里挑掉不想要的。
     * 默认关 —— 它会临时顶掉时钟，属于改变状态栏外观，交用户显式打开。
     */
    const val KEY_STATUS_SCROLL_ENABLED = "status_scroll_enabled_v1"
    const val DEFAULT_STATUS_SCROLL_ENABLED = false

    /** 滚动轮数：一条通知滚几遍才收。 */
    const val KEY_STATUS_SCROLL_ROUNDS = "status_scroll_rounds_v1"
    const val DEFAULT_STATUS_SCROLL_ROUNDS = 1
    const val MIN_STATUS_SCROLL_ROUNDS = 1
    const val MAX_STATUS_SCROLL_ROUNDS = 5

    /** 滚动速度（像素/秒）。150 在 640dpi 上约每秒 1.5 个字。 */
    const val KEY_STATUS_SCROLL_SPEED = "status_scroll_speed_px_v1"
    const val DEFAULT_STATUS_SCROLL_SPEED = 150
    const val MIN_STATUS_SCROLL_SPEED = 40
    const val MAX_STATUS_SCROLL_SPEED = 300

    /**
     * @author bomo 滚动文字在状态栏内的垂直位置（0..100，归一化，跨设备自适应）：
     * 0 = 文字字形底部贴状态栏底边，100 = 文字字形顶部贴状态栏顶边，50 = 状态栏垂直几何居中（默认）。
     * 实际像素范围在运行时按目标设备状态栏高度折算，不写死分辨率。
     */
    const val KEY_STATUS_SCROLL_POSITION = "status_scroll_position_percent_v1"
    const val DEFAULT_STATUS_SCROLL_POSITION = 50
    const val MIN_STATUS_SCROLL_POSITION = 0
    const val MAX_STATUS_SCROLL_POSITION = 100

    /**
     * @author bomo 滚动文字字号（dp）：默认 12dp 延续旧版「照抄时钟后夹在 9~12dp」的观感；
     * 上限在运行时按目标设备状态栏高度封顶（见 TickerLayout.fontSizePx）。
     */
    const val KEY_STATUS_SCROLL_FONT_DP = "status_scroll_font_dp_v1"
    const val DEFAULT_STATUS_SCROLL_FONT_DP = 12
    const val MIN_STATUS_SCROLL_FONT_DP = 9
    const val MAX_STATUS_SCROLL_FONT_DP = 128

    /** 过滤名单（逗号分隔）：主应用写包名，分身写 `包名#userId`；表内应用的通知不进滚动。 */
    const val KEY_STATUS_SCROLL_EXCLUDED = "status_scroll_excluded_v1"

    /**
     * @author bomo P3-C2 屏蔽悬浮通知：裁决入口是 SystemUI 的
     * `VisualInterruptionDecisionProviderImpl.makeAndLogHeadsUpDecision`。
     * 默认关 —— 静音全系统横幅是很强的改动，交用户显式打开。
     */
    const val KEY_HEADS_UP_SILENCED = "heads_up_silenced_v1"
    const val DEFAULT_HEADS_UP_SILENCED = false

    /**
     * @author bomo 屏蔽范围：false = 屏蔽全部应用（原行为），true = 只屏蔽名单里的应用。
     *
     * 默认 false 保持老用户升级后的手感不变；想「只收拾几个吵的应用」的人再切到名单。
     */
    const val KEY_HEADS_UP_ONLY_LISTED = "heads_up_only_listed_v1"
    const val DEFAULT_HEADS_UP_ONLY_LISTED = false

    /** 只屏蔽这几个应用的横幅（包名，分隔符拼接）；键格式同滚动通知名单。 */
    const val KEY_HEADS_UP_PACKAGES = "heads_up_silence_packages_v1"

    /**
     * @author bomo 气泡通知（P3-C5）：白名单应用来通知时，从屏幕边缘浮出一颗可拖动的图标气泡。
     *
     * 默认关且**名单为空等于关**：气泡会长时间占着屏幕、还能拖动，属于「用户不点名应用就不该
     * 自己冒出来」的功能。点气泡等于点那条通知的 contentIntent，读过的通知不会丢。
     */
    const val KEY_BUBBLE_ENABLED = "bubble_enabled_v1"
    const val DEFAULT_BUBBLE_ENABLED = false

    /** 气泡的应用白名单（包名，分隔符拼接）。 */
    const val KEY_BUBBLE_PACKAGES = "bubble_packages_v1"

    /** 联系人条总开关：默认开，保持已有用户升级后的行为；关闭即收掉整条会话栏。 */
    const val KEY_CONTACT_BAR_ENABLED = "contact_bar_enabled_v1"
    const val DEFAULT_CONTACT_BAR_ENABLED = true

    /** 联系人条认哪些聊天应用（空 = 用内置聊天应用清单）。 */
    const val KEY_CONTACT_BAR_PACKAGES = "contact_bar_packages_v1"

    /** 联系人条外观与行为（原来只能手写 SystemUI 侧的 `contact_bar_config.txt`，设置进程写不进去）。 */
    const val KEY_CONTACT_BAR_SHAPE = "contact_bar_shape_v1"
    const val KEY_CONTACT_BAR_CORNER_DP = "contact_bar_corner_dp_v1"
    const val KEY_CONTACT_BAR_OPEN_IN_WINDOW = "contact_bar_open_window_v1"
    const val KEY_CONTACT_BAR_KEEP_AFTER_OPEN = "contact_bar_keep_v1"
    const val KEY_CONTACT_BAR_AUTOHIDE_MS = "contact_bar_autohide_ms_v1"

    const val DEFAULT_CONTACT_BAR_SHAPE = "circle"
    const val DEFAULT_CONTACT_BAR_CORNER_DP = 8
    const val DEFAULT_CONTACT_BAR_OPEN_IN_WINDOW = true
    const val DEFAULT_CONTACT_BAR_KEEP_AFTER_OPEN = true
    const val DEFAULT_CONTACT_BAR_AUTOHIDE_MS = 0L

    /** 联系人条头像形状可选值，与 SystemUI 侧 `BarConfig.shape` 的字符串一一对应。 */
    val CONTACT_BAR_SHAPES = listOf("circle", "rounded", "original")

    /** 自动收起可选秒数：0 = 常驻（不自动处理）。 */
    val CONTACT_BAR_AUTOHIDE_SECONDS = listOf(0, 5, 10, 20, 30)

    /** 圆角半径可选值（dp）：只在 `shape=rounded` 时生效。 */
    val CONTACT_BAR_CORNER_OPTIONS = listOf(4, 8, 12, 16)

    /**
     * 气泡停留秒数：到点按「变暗」或「消失」处理（见 [KEY_BUBBLE_DISMISS_ON_TIMEOUT]）。
     * 0 = 不自动处理，气泡一直留到被点掉 / 划掉。
     */
    const val KEY_BUBBLE_TIMEOUT_SECONDS = "bubble_timeout_seconds_v1"
    const val DEFAULT_BUBBLE_TIMEOUT_SECONDS = 8
    const val MIN_BUBBLE_TIMEOUT_SECONDS = 0
    const val MAX_BUBBLE_TIMEOUT_SECONDS = 30

    /**
     * 到点行为（三选一，见 [BubbleTimeoutAction]）：变暗保留 / 贴边收起 / 直接消失。
     *
     * 三种都保留：变暗是「别打扰但别丢」，贴边是「不挡内容但还在边上」，消失是「看完就走」。
     * 默认变暗 —— 到点就消失会让「刚好没看到」的通知彻底断线。
     */
    const val KEY_BUBBLE_TIMEOUT_ACTION = "bubble_timeout_action_v1"
    const val DEFAULT_BUBBLE_TIMEOUT_ACTION = BubbleTimeoutAction.DIM

    /** 旧键（P3-C5 首版只有两态）；读到 true 且没有新键时迁移成 [BubbleTimeoutAction.DISMISS]。 */
    const val KEY_BUBBLE_DISMISS_ON_TIMEOUT = "bubble_dismiss_on_timeout_v1"

    /**
     * 内容浮层：气泡旁边展开一小块内容卡（应用名 / 标题 / 正文）。
     *
     * 默认关：卡片会占掉一块屏幕并且会拦截触摸，属于「用户明确想要才开」的东西。
     * 关掉时气泡只显示图标与角标。
     */
    const val KEY_BUBBLE_PREVIEW_ENABLED = "bubble_preview_enabled_v1"
    const val DEFAULT_BUBBLE_PREVIEW_ENABLED = false

    /** 展开态最多同时展示几条；超出的进入排队，底部提示还有多少条。 */
    const val KEY_BUBBLE_MAX_EXPANDED = "bubble_max_expanded_v1"
    const val DEFAULT_BUBBLE_MAX_EXPANDED = 2
    const val MIN_BUBBLE_MAX_EXPANDED = 1
    const val MAX_BUBBLE_MAX_EXPANDED = 3

    /**
     * @author bomo 即时建议（P3-C7）：手电筒没关、新装了应用、插上耳机这几件事发生时，
     * 借气泡的位置给一条「点一下就好」的建议。
     *
     * 默认关：建议是主动冒出来的东西，不点名打开就不该出现。总闸关时所有子项都不生效。
     */
    const val KEY_SUGGESTION_ENABLED = "suggestion_enabled_v1"
    const val DEFAULT_SUGGESTION_ENABLED = false

    /** 手电筒还开着：建议关掉（在亮着的灯下面看手机最容易忘）。 */
    const val KEY_SUGGESTION_TORCH = "suggestion_torch_v1"

    /** 插上耳机：建议打开音乐应用。 */
    const val KEY_SUGGESTION_MUSIC = "suggestion_music_v1"

    /** 新装了应用：建议直接打开（省得去桌面翻）。 */
    const val KEY_SUGGESTION_INSTALL = "suggestion_install_v1"

    /** 复制了电话 / 链接 / 快递单号：建议直接拨号、打开或查件。 */
    const val KEY_SUGGESTION_CLIPBOARD = "suggestion_clipboard_v1"
    const val DEFAULT_SUGGESTION_CHILD_ENABLED = true


    const val KEY_CATEGORY_NOTIFY_ENABLED = "category_notify_enabled_v1"

    /** @author bomo 系统大类（点窗外关闭 / 横条沉浸等）总闸。 */
    const val KEY_CATEGORY_SYSTEM_ENABLED = "category_system_enabled_v1"
    const val DEFAULT_CATEGORY_ENABLED = true

    /** @author bomo 小窗数量上限默认 0 = 跟随系统（等于本模块不干预数量）。 */
    const val DEFAULT_ZOOM_MAX_WINDOWS = 0
    const val MIN_ZOOM_MAX_WINDOWS = 0
    const val MAX_ZOOM_MAX_WINDOWS = 12

    /** @author bomo 应用准入默认不解除：原厂黑名单有它的道理，交用户显式打开。 */
    const val DEFAULT_ZOOM_ALLOW_ANY_APP = false

    /** @author bomo 边缘拖动默认关：它会扩大小窗侧边的触摸区，属于改变系统手感，交用户显式打开。 */
    const val DEFAULT_ZOOM_EDGE_DRAG_FULL_SCREEN = false

    /** @author bomo 横条沉浸默认关：系统自带「隐藏手势指示条」已能满足多数人。 */
    const val DEFAULT_SYSTEM_NAV_HANDLE_IMMERSIVE = false

    /** @author bomo 重启后清空最近任务：默认关，这是「一次性抹掉用户历史」的动作。 */
    const val KEY_SYSTEM_RECENTS_CLEAR_BOOT = "system_recents_clear_boot_v1"
    const val DEFAULT_SYSTEM_RECENTS_CLEAR_BOOT = false

    /**
     * @author bomo 内容拖拽白名单（系统域）：解除「内容传送门」长按拖拽的准入限制。
     *
     * 只对名单内的应用补配置：全局补会随 ContentProvider 数量放大 binder 载荷，
     * 部分应用在 bind 阶段直接崩，所以精确到应用。
     */
    const val KEY_DRAG_UNLOCK_ENABLED = "drag_unlock_enabled_v1"
    const val KEY_DRAG_UNLOCK_PACKAGES = "drag_unlock_packages_v1"
    const val DEFAULT_DRAG_UNLOCK_ENABLED = false

    /**
     * @author bomo 多任务界面隐藏迷你窗卡片（系统域）。
     *
     * 只隐藏「迷你窗」，不隐藏「正常小窗」：正常小窗是多任务里的正常一条记录，
     * 用户点它的目的大多是回到那个窗口；迷你窗缩在边上、多任务里再出现一次是重复。
     */
    const val KEY_RECENTS_HIDE_MINI = "recents_hide_mini_v1"
    const val DEFAULT_RECENTS_HIDE_MINI = false

    /**
     * @author bomo 侧滑扩展（系统域）：边缘内滑后不松手、继续上滑或下拉，越过距离就执行动作。
     *
     * 默认关：它会抢在「松手返回」之前动手，属于改变系统手感的功能，交用户显式打开。
     */
    const val KEY_SIDE_SWIPE_ENABLED = "side_swipe_enabled_v1"
    const val DEFAULT_SIDE_SWIPE_ENABLED = false

    /** 模式：0 = 上滑切小窗 / 下拉更多；1 = 上滑更多 / 下拉切小窗。 */
    const val KEY_SIDE_SWIPE_MODE = "side_swipe_mode_v1"
    const val SIDE_SWIPE_MODE_FORM_UP = 0
    const val SIDE_SWIPE_MODE_PANEL_UP = 1
    const val DEFAULT_SIDE_SWIPE_MODE = SIDE_SWIPE_MODE_FORM_UP

    /** 竖向滑动距离（dp）：下拉用这个值，上滑按 0.4 折算（见 SideSwipeMath.UPWARD_FACTOR）。 */
    const val KEY_SIDE_SWIPE_DISTANCE_DP = "side_swipe_distance_dp_v1"
    const val DEFAULT_SIDE_SWIPE_DISTANCE_DP = 100
    const val MIN_SIDE_SWIPE_DISTANCE_DP = 16
    const val MAX_SIDE_SWIPE_DISTANCE_DP = 200

    /**
     * @author bomo 游戏模式下额外静默（系统域）：除「暂停角区呼出」之外，再让气泡与即时建议不打扰。
     *
     * 默认开：只在游戏模式里生效，且那一场景本来就要求别弹东西；关掉它是为了保留「边玩边看通知」的人。
     */
    const val KEY_GAME_SILENCE_EXTRAS = "game_silence_extras_v1"
    const val DEFAULT_GAME_SILENCE_EXTRAS = true

    /** 游戏模式下不出气泡通知。 */
    const val KEY_GAME_SILENCE_BUBBLE = "game_silence_bubble_v1"
    const val DEFAULT_GAME_SILENCE_BUBBLE = true

    /** 游戏模式下不出即时建议。 */
    const val KEY_GAME_SILENCE_SUGGESTION = "game_silence_suggestion_v1"
    const val DEFAULT_GAME_SILENCE_SUGGESTION = true

    /**
     * 游戏模式下让系统的「语音助手/Aicy 建议」也安静（跟随系统的游戏免打扰开关，退出还原原值）。
     *
     * 默认开：它只在游戏里动作，退出就还回去；系统没有这个开关的机型读了是 null，什么都不写。
     */
    const val KEY_GAME_SILENCE_AICY = "game_silence_aicy_v1"
    const val DEFAULT_GAME_SILENCE_AICY = true

    /**
     * @author bomo 软重启（系统域）：只重启 zygote/system_server，不重启内核。
     *
     * 默认关：它是不可撤销的一次动作，用户没点名要就不该出现在设置里能误点。
     */
    const val KEY_SOFT_REBOOT_ENABLED = "soft_reboot_enabled_v1"
    const val DEFAULT_SOFT_REBOOT_ENABLED = false

    /** 软重启请求号：点一次写一个新的毫秒值，system_server 侧只认「严格变大」。 */
    const val KEY_SOFT_REBOOT_REQUEST = "soft_reboot_request_v1"
    const val DEFAULT_SOFT_REBOOT_REQUEST = 0L

    /**
     * @author bomo 聚合支付（系统域）：更多面板顶栏多一个入口，点开是 2×2 的支付格。
     *
     * 默认关：它是往面板里加一个入口，用户没点名要就不该自己出现。
     * 四个子项默认开 —— 总闸一开就是「微信收付款 / 微信扫一扫 / 支付宝付款码 / 支付宝扫一扫」四格。
     * 二级页只有 [PayActions.MAX_SLOTS] 格，所以顺序即优先级（见 [PayActions.ALL]）。
     */
    const val KEY_PAY_ENABLED = "pay_enabled_v1"
    const val DEFAULT_PAY_ENABLED = false

    const val KEY_PAY_WECHAT_PAYCODE = "pay_wechat_paycode_v1"
    const val KEY_PAY_WECHAT_SCAN = "pay_wechat_scan_v1"
    const val KEY_PAY_ALIPAY_PAYCODE = "pay_alipay_paycode_v1"
    const val KEY_PAY_ALIPAY_SCAN = "pay_alipay_scan_v1"
    const val DEFAULT_PAY_ACTION_ENABLED = true

    /**
     * @author bomo 锁屏数字键盘滑动输入（系统域）。
     *
     * 默认关：它会改变锁屏密码键盘的手感（按下即输入、滑过就接着输入），属于
     * 「想用的人自己去开」的功能；开关关掉时键盘行为与原厂完全一致。
     */
    const val KEY_KEYGUARD_SLIDE = "keyguard_slide_v1"
    const val DEFAULT_KEYGUARD_SLIDE = false

    /** 换格命中区：按键中心直径占键宽的比例（2/3）。 */
    const val KEYGUARD_HIT_DIAMETER_SCALE = 2f / 3f

    fun coerceSideSwipeMode(mode: Int): Int =
        if (mode == SIDE_SWIPE_MODE_PANEL_UP) SIDE_SWIPE_MODE_PANEL_UP else SIDE_SWIPE_MODE_FORM_UP

    fun coerceSideSwipeDistanceDp(distanceDp: Int): Int =
        distanceDp.coerceIn(MIN_SIDE_SWIPE_DISTANCE_DP, MAX_SIDE_SWIPE_DISTANCE_DP)

    /** @author bomo 轻量打开三个场景默认全关，交用户逐项打开。 */
    const val DEFAULT_ZOOM_LAUNCH_NOTICE = false
    const val DEFAULT_ZOOM_LAUNCH_CONTROL_CENTER = false
    const val DEFAULT_ZOOM_LAUNCH_INTER_APP = false

    const val DEFAULT_CORNER_TRIGGER_RANGE_DP = 84
    val DEFAULT_OUTSIDE_TAP_CLOSE_MODE = OutsideTapCloseMode.SingleTap

    /** 默认「不可点」——行为与 0.3.2 之前的窗外关闭完全一致。 */
    val DEFAULT_OUTSIDE_TAP_ACTION = OutsideTapAction.Default

    /** 浮窗底部上滑默认「关闭小窗」——就是系统原生结果，不再覆盖成迷你窗。 */
    val DEFAULT_WINDOW_GESTURE_ZOOM_HANDLE_SWIPE_UP = WindowGestureAction.Close
    const val DEFAULT_PAUSE_IN_LANDSCAPE = true
    const val DEFAULT_PAUSE_IN_GAME_MODE = true
    const val MIN_CORNER_TRIGGER_RANGE_DP = 24
    const val MAX_CORNER_TRIGGER_RANGE_DP = 160

    /**
     * @author bomo 触发热区横/纵向长度（三角形用）的取值范围（dp）。
     * **与扇形半径共用同一上下限**（用户 2026-09-22 定）：三者在热区里同属"延伸长度"，
     * 各留一套数字只会让口径漂移；上限一致后，三角形拉到最大与扇形最大半径等价。
     */
    const val MIN_TRIGGER_EXTENT_DP = MIN_CORNER_TRIGGER_RANGE_DP
    const val MAX_TRIGGER_EXTENT_DP = MAX_CORNER_TRIGGER_RANGE_DP

    /**
     * 外圈固定应用编码的宽松上限（历史兼容值）：外圈实际最多显示 [OUTER_PINNED_APPS] 个，
     * 内圈独立存储且数量无限制（见 [MAX_INNER_APPS]）。
     */
    const val MAX_PINNED_APPS = 11

    /** 外圈应用上限。 */
    const val OUTER_PINNED_APPS = 6

    /** 内圈应用数量上限：无限制（滚轮循环展示，可视窗口最多 5 个档位由渲染层决定）。 */
    const val MAX_INNER_APPS = Int.MAX_VALUE

    /** 「最近小窗」区块最多展示几个最近应用；超出按时间截断（最近的在最左）。 */
    const val MAX_RECENT_FREEFORM = 8

    /**
     * 工具在固定列表里的伪包名：`ComponentName(TOOL_PACKAGE, alias)`。
     * 复用既有 ComponentName 存储与去重逻辑，不新增一套固定项格式。
     */
    const val TOOL_PACKAGE = "io.github.mangi.flymefreeform.tool"

    fun isToolComponent(component: ComponentName): Boolean =
        component.packageName == TOOL_PACKAGE && component.className.isNotEmpty()

    /** @author bomo 小窗数量上限钳制；0 = 跟随系统。 */
    fun coerceZoomMaxWindows(value: Int): Int =
        value.coerceIn(MIN_ZOOM_MAX_WINDOWS, MAX_ZOOM_MAX_WINDOWS)

    /** @author bomo 叠放错开幅度钳制（dp）；0 = 跟随推荐。 */
    fun coerceCascadeStepDp(value: Int): Int = value.coerceIn(0, MAX_CASCADE_STEP_DP)

    /** @author bomo 横屏落点钳制；0 = 跟随系统。 */
    fun coerceZoomLandscapeSide(value: Int): Int =
        value.coerceIn(MIN_ZOOM_LANDSCAPE_SIDE, MAX_ZOOM_LANDSCAPE_SIDE)

    /** @author bomo 贴边浮标个数钳制；0 = 跟随系统。 */
    fun coerceFloatHandleMax(value: Int): Int =
        value.coerceIn(MIN_FLOAT_HANDLE_MAX, MAX_FLOAT_HANDLE_MAX)

    /** @author bomo 滚动轮数钳制。 */
    fun coerceStatusScrollRounds(value: Int): Int =
        value.coerceIn(MIN_STATUS_SCROLL_ROUNDS, MAX_STATUS_SCROLL_ROUNDS)

    /** @author bomo 滚动速度钳制（px/s）；下限保证读得清，上限避免一闪而过。 */
    fun coerceStatusScrollSpeed(value: Int): Int =
        value.coerceIn(MIN_STATUS_SCROLL_SPEED, MAX_STATUS_SCROLL_SPEED)

    /** @author bomo 滚动文字垂直位置百分比钳制（底部 0 → 顶部 100）。 */
    fun coerceStatusScrollPosition(value: Int): Int =
        value.coerceIn(MIN_STATUS_SCROLL_POSITION, MAX_STATUS_SCROLL_POSITION)

    /** @author bomo 滚动文字字号钳制（dp）；运行时会再按目标设备状态栏高度封顶。 */
    fun coerceStatusScrollFontDp(value: Int): Int =
        value.coerceIn(MIN_STATUS_SCROLL_FONT_DP, MAX_STATUS_SCROLL_FONT_DP)

    /** @author bomo 气泡停留秒数钳制；0 保留原意（不自动处理）。 */
    fun coerceBubbleTimeoutSeconds(value: Int): Int =
        value.coerceIn(MIN_BUBBLE_TIMEOUT_SECONDS, MAX_BUBBLE_TIMEOUT_SECONDS)

    /** 气泡展开条数钳制在 1..3；默认 2 条，兼顾信息量与不遮挡屏幕。 */
    fun coerceBubbleMaxExpanded(value: Int): Int =
        value.coerceIn(MIN_BUBBLE_MAX_EXPANDED, MAX_BUBBLE_MAX_EXPANDED)

    fun coerceCornerTriggerRangeDp(value: Int): Int =
        value.coerceIn(MIN_CORNER_TRIGGER_RANGE_DP, MAX_CORNER_TRIGGER_RANGE_DP)

    /** @author bomo 触发热区横/纵向长度钳制（三角形用）。 */
    fun coerceTriggerExtentDp(value: Int): Int =
        value.coerceIn(MIN_TRIGGER_EXTENT_DP, MAX_TRIGGER_EXTENT_DP)

    /** @author bomo 面板缩放百分比钳制；下限防止条目小到点不中，上限即原尺寸。 */
    fun coercePanelScalePercent(value: Int): Int =
        value.coerceIn(MIN_PANEL_SCALE_PERCENT, MAX_PANEL_SCALE_PERCENT)

    /** @author bomo 扇形半径缩放百分比钳制；下限避免图标贴得太近，上限由屏幕安全区兜底。 */
    fun coerceRadialRadiusPercent(value: Int): Int =
        value.coerceIn(MIN_RADIAL_RADIUS_PERCENT, MAX_RADIAL_RADIUS_PERCENT)

    /** @author bomo 选中圈描边厚度缩放百分比钳制；下限保证选中圈可见，上限避免盖满图标。 */
    fun coerceSelectionRingWidthPercent(value: Int): Int =
        value.coerceIn(MIN_SELECTION_RING_WIDTH_PERCENT, MAX_SELECTION_RING_WIDTH_PERCENT)

    fun coerceMoreCustomScalePercent(value: Int): Int =
        value.coerceIn(MIN_MORE_CUSTOM_SCALE_PERCENT, MAX_MORE_CUSTOM_SCALE_PERCENT)

    fun coerceMoreCustomCornerPercent(value: Int): Int = value.coerceIn(0, 100)

    fun coerceMoreCustomAlphaPercent(value: Int): Int = value.coerceIn(MIN_MORE_CUSTOM_ALPHA_PERCENT, 100)

    /**
     * @author bomo 自绘「更多」面板宽度/高度百分比（100 = 自适应几何计算的结果）。
     * 写入方是模块 App（设置界面滑条），system_server 每次打开面板时按只读取值，
     * 改完滑条**下次打开面板即生效**，无需重启。范围 60% ~ 120%。
     */
    const val KEY_MORE_PANEL_WIDTH_PERCENT = "more_panel_width_percent_v1"
    const val DEFAULT_MORE_PANEL_WIDTH_PERCENT = 100
    const val MIN_MORE_PANEL_WIDTH_PERCENT = 60
    const val MAX_MORE_PANEL_WIDTH_PERCENT = 120

    const val KEY_MORE_PANEL_HEIGHT_PERCENT = "more_panel_height_percent_v1"
    const val DEFAULT_MORE_PANEL_HEIGHT_PERCENT = 100
    const val MIN_MORE_PANEL_HEIGHT_PERCENT = 60
    const val MAX_MORE_PANEL_HEIGHT_PERCENT = 120

    /** @author bomo 自绘「更多」面板圆角（dp；0 = 跟随自适应几何的圆角）。范围 0 ~ 48dp。 */
    const val KEY_MORE_PANEL_CORNER_RADIUS_DP = "more_panel_corner_radius_dp_v1"
    const val DEFAULT_MORE_PANEL_CORNER_RADIUS_DP = 0
    const val MIN_MORE_PANEL_CORNER_RADIUS_DP = 0
    const val MAX_MORE_PANEL_CORNER_RADIUS_DP = 48

    /** @author bomo 自绘「更多」面板水平偏移（dp；正 = 向右，负 = 向左；0 = 自适应锚点）。 */
    const val KEY_MORE_PANEL_OFFSET_X_DP = "more_panel_offset_x_dp_v1"
    const val DEFAULT_MORE_PANEL_OFFSET_X_DP = 0
    const val MIN_MORE_PANEL_OFFSET_X_DP = -120
    const val MAX_MORE_PANEL_OFFSET_X_DP = 120

    /** @author bomo 自绘「更多」面板垂直偏移（dp；正 = 向上，负 = 向下；0 = 自适应锚点）。 */
    const val KEY_MORE_PANEL_OFFSET_Y_DP = "more_panel_offset_y_dp_v1"
    const val DEFAULT_MORE_PANEL_OFFSET_Y_DP = 0
    const val MIN_MORE_PANEL_OFFSET_Y_DP = -160
    const val MAX_MORE_PANEL_OFFSET_Y_DP = 160

    fun coerceMorePanelWidthPercent(value: Int): Int =
        value.coerceIn(MIN_MORE_PANEL_WIDTH_PERCENT, MAX_MORE_PANEL_WIDTH_PERCENT)

    fun coerceMorePanelHeightPercent(value: Int): Int =
        value.coerceIn(MIN_MORE_PANEL_HEIGHT_PERCENT, MAX_MORE_PANEL_HEIGHT_PERCENT)

    fun coerceMorePanelCornerRadiusDp(value: Int): Int =
        value.coerceIn(MIN_MORE_PANEL_CORNER_RADIUS_DP, MAX_MORE_PANEL_CORNER_RADIUS_DP)

    fun coerceMorePanelOffsetXDp(value: Int): Int =
        value.coerceIn(MIN_MORE_PANEL_OFFSET_X_DP, MAX_MORE_PANEL_OFFSET_X_DP)

    fun coerceMorePanelOffsetYDp(value: Int): Int =
        value.coerceIn(MIN_MORE_PANEL_OFFSET_Y_DP, MAX_MORE_PANEL_OFFSET_Y_DP)

    /**
     * @author bomo 扇形悬停超时（毫秒）：呼出后超过此时长仍未选择，进入「悬停模式」
     * （外圈静止、内圈可滚动转动）。0 = 立即悬停；有效范围 100~2000ms，步进 100ms（0.1 秒），
     * 默认 2000ms。写入方是模块 App（设置界面滑条），system_server 每次呼出扇形时按只读取值。
     */
    const val KEY_HOVER_TIMEOUT_MS = "hover_timeout_ms_v1"
    const val DEFAULT_HOVER_TIMEOUT_MS = 2000
    const val MIN_HOVER_TIMEOUT_MS = 100
    const val MAX_HOVER_TIMEOUT_MS = 2000
    const val HOVER_TIMEOUT_STEP_MS = 100

    /**
     * @author bomo 内圈惯性转动阻尼系数（百分比，95 = 0.95/帧）：值越小停得越快。
     * 范围 85~98，默认 95。松手后内圈按此系数逐帧衰减角速度。
     */
    const val KEY_INNER_SPIN_DAMPING_PERCENT = "inner_spin_damping_percent_v1"
    const val DEFAULT_INNER_SPIN_DAMPING_PERCENT = 95
    const val MIN_INNER_SPIN_DAMPING_PERCENT = 85
    const val MAX_INNER_SPIN_DAMPING_PERCENT = 98

    /** @author bomo 内圈转动立体感（默认关）：item 随角度靠近正面时轻微放大 + 提亮。 */
    const val KEY_INNER_SPIN_DEPTH_EFFECT = "inner_spin_depth_effect_v1"
    const val DEFAULT_INNER_SPIN_DEPTH_EFFECT = false

    /**
     * @author bomo 悬停消失超时（毫秒）：进入悬停模式后静止超过此时长自动关闭扇形。
     * 0 = 不自动消失；有效范围 1000~10000ms，步进 1000ms，默认 5000ms。
     */
    const val KEY_HOVER_DISMISS_TIMEOUT_MS = "hover_dismiss_timeout_ms_v1"
    const val DEFAULT_HOVER_DISMISS_TIMEOUT_MS = 5000
    const val MIN_HOVER_DISMISS_TIMEOUT_MS = 1000
    const val MAX_HOVER_DISMISS_TIMEOUT_MS = 10000
    const val HOVER_DISMISS_TIMEOUT_STEP_MS = 1000

    fun coerceHoverTimeoutMs(value: Int): Int =
        when {
            value <= 0 -> 0
            else ->
                (value / HOVER_TIMEOUT_STEP_MS * HOVER_TIMEOUT_STEP_MS)
                    .coerceIn(MIN_HOVER_TIMEOUT_MS, MAX_HOVER_TIMEOUT_MS)
        }

    fun coerceHoverDismissTimeoutMs(value: Int): Int =
        when {
            value <= 0 -> 0
            else ->
                (value / HOVER_DISMISS_TIMEOUT_STEP_MS * HOVER_DISMISS_TIMEOUT_STEP_MS)
                    .coerceIn(MIN_HOVER_DISMISS_TIMEOUT_MS, MAX_HOVER_DISMISS_TIMEOUT_MS)
        }

    fun coerceInnerSpinDampingPercent(value: Int): Int =
        value.coerceIn(MIN_INNER_SPIN_DAMPING_PERCENT, MAX_INNER_SPIN_DAMPING_PERCENT)
}
