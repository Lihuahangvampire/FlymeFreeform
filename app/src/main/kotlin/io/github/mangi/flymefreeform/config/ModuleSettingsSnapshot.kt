package io.github.mangi.flymefreeform.config

import android.content.ComponentName
import android.content.SharedPreferences

/**
 * @author bomo 单个角落的扇形固定项（外圈 + 内圈），配合
 * [ModulePreferences.KEY_PER_SIDE_PINS] 实现「左手一套、右手一套」。
 *
 * `*Saved` 的含义与全局那两个一致：没保存过就读共享列表，保存过（哪怕是空列表）就以自己为准。
 */
internal data class SidePinnedApps(
    val outerSaved: Boolean = false,
    val outer: List<ComponentName> = emptyList(),
    val innerSaved: Boolean = false,
    val inner: List<ComponentName> = emptyList(),
)

internal data class ModuleSettingsSnapshot(
    val enabled: Boolean = ModulePreferences.DEFAULT_ENABLED,
    val leftCornerEnabled: Boolean = ModulePreferences.DEFAULT_CORNER_ENABLED,
    val rightCornerEnabled: Boolean = ModulePreferences.DEFAULT_CORNER_ENABLED,
    val cornerTriggerRangeDp: Int = ModulePreferences.DEFAULT_CORNER_TRIGGER_RANGE_DP,
    /** @author bomo 触发热区形状（见 [TriggerShape]）；默认扇形，即改造前的原有行为。 */
    val triggerShape: TriggerShape = TriggerShape.DEFAULT,
    /** @author bomo 触发热区横向长度 dp（三角形使用）；未配置时沿用扇形半径值。 */
    val triggerHorizontalDp: Int = ModulePreferences.DEFAULT_CORNER_TRIGGER_RANGE_DP,
    /** @author bomo 触发热区纵向高度 dp（三角形使用）；未配置时沿用扇形半径值。 */
    val triggerVerticalDp: Int = ModulePreferences.DEFAULT_CORNER_TRIGGER_RANGE_DP,
    /** @author bomo 「全部」面板整体缩放百分比（见 `ModulePreferences.KEY_PANEL_SCALE_PERCENT`）。 */
    val panelScalePercent: Int = ModulePreferences.DEFAULT_PANEL_SCALE_PERCENT,
    /** @author bomo 扇形外圈 / 内圈半径缩放百分比（见 `ModulePreferences.KEY_RADIAL_RADIUS_PERCENT`）。 */
    val radialRadiusPercent: Int = ModulePreferences.DEFAULT_RADIAL_RADIUS_PERCENT,
    /** @author bomo 扇形选中圈描边厚度缩放百分比（见 `ModulePreferences.KEY_SELECTION_RING_WIDTH_PERCENT`）。 */
    val selectionRingWidthPercent: Int = ModulePreferences.DEFAULT_SELECTION_RING_WIDTH_PERCENT,
    /** @author bomo 扇形选中圈颜色 ARGB（[ModulePreferences.SELECTION_RING_COLOR_SYSTEM] = 跟随系统）。 */
    val selectionRingColorArgb: Int = ModulePreferences.SELECTION_RING_COLOR_SYSTEM,
    /** @author bomo 「更多」槽呈现方式（见 [MoreButtonStyle]）；默认「只换图标」。 */
    val moreButtonStyle: MoreButtonStyle = MoreButtonStyle.DEFAULT,
    /** @author bomo 自定义「更多」素材（Base64 PNG；空串 = 未导入）。 */
    val moreCustomImage: String = "",
    /** @author bomo 自定义素材边长缩放百分比。 */
    val moreCustomScalePercent: Int = ModulePreferences.DEFAULT_MORE_CUSTOM_SCALE_PERCENT,
    /** @author bomo 自定义素材圆角百分比（90 = 推荐 / 超椭圆，100 = 纯圆）。 */
    val moreCustomCornerPercent: Int = ModulePreferences.DEFAULT_MORE_CUSTOM_CORNER_PERCENT,
    /** @author bomo 扇形预览是否固定在页面顶部（见 `ModulePreferences.KEY_MORE_PREVIEW_PINNED`）。 */
    val morePreviewPinned: Boolean = ModulePreferences.DEFAULT_MORE_PREVIEW_PINNED,
    /** @author bomo 自定义素材不透明度百分比。 */
    val moreCustomAlphaPercent: Int = ModulePreferences.DEFAULT_MORE_CUSTOM_ALPHA_PERCENT,
    /** @author bomo 自绘「更多」面板宽度百分比（100 = 自适应）。 */
    val morePanelWidthPercent: Int = ModulePreferences.DEFAULT_MORE_PANEL_WIDTH_PERCENT,
    /** @author bomo 自绘「更多」面板高度百分比（100 = 自适应）。 */
    val morePanelHeightPercent: Int = ModulePreferences.DEFAULT_MORE_PANEL_HEIGHT_PERCENT,
    /** @author bomo 自绘「更多」面板圆角 dp（0 = 跟随自适应几何）。 */
    val morePanelCornerRadiusDp: Int = ModulePreferences.DEFAULT_MORE_PANEL_CORNER_RADIUS_DP,
    /** @author bomo 自绘「更多」面板水平偏移 dp（0 = 自适应锚点）。 */
    val morePanelOffsetXDp: Int = ModulePreferences.DEFAULT_MORE_PANEL_OFFSET_X_DP,
    /** @author bomo 自绘「更多」面板垂直偏移 dp（0 = 自适应锚点）。 */
    val morePanelOffsetYDp: Int = ModulePreferences.DEFAULT_MORE_PANEL_OFFSET_Y_DP,
    val pinsSaved: Boolean = false,
    val pinnedComponents: List<ComponentName> = emptyList(),
    val innerPinsSaved: Boolean = false,
    val innerPinnedComponents: List<ComponentName> = emptyList(),
    /** @author bomo 左右扇形分别配置（见 [ModulePreferences.KEY_PER_SIDE_PINS]）。 */
    val perSidePinsEnabled: Boolean = ModulePreferences.DEFAULT_PER_SIDE_PINS,
    /** @author bomo 左下角那一套固定项；[perSidePinsEnabled] 关闭时不参与渲染。 */
    val leftPinned: SidePinnedApps = SidePinnedApps(),
    /** @author bomo 右下角那一套固定项；[perSidePinsEnabled] 关闭时不参与渲染。 */
    val rightPinned: SidePinnedApps = SidePinnedApps(),
    /** @author bomo 外圈固定应用未满时，用最近使用的应用补齐（排除已固定项）。 */
    val fillOuterWithRecent: Boolean = ModulePreferences.DEFAULT_FILL_OUTER_WITH_RECENT,
    val outsideTapCloseMode: OutsideTapCloseMode =
        ModulePreferences.DEFAULT_OUTSIDE_TAP_CLOSE_MODE,

    /** @author bomo 窗外单击去向（「小窗快捷回收」）。 */
    val outsideTapAction: OutsideTapAction =
        ModulePreferences.DEFAULT_OUTSIDE_TAP_ACTION,

    /**
     * @author bomo 「手势位 → 功能」模型（2026-12-19）：窗外单击 / 窗外双击各自绑定的功能。
     *
     * [outsideTapCloseMode] / [outsideTapAction] 上面两个旧字段只保留给迁移与兼容读取，
     * 生效判定一律走 [effectiveWindowGestureOutsideSingle] / [...Double]。
     */
    /** @author bomo 窗外单击 / 双击（2026-12-19 默认改为「无动作」＝系统原生的点击穿透）。 */
    val windowGestureOutsideSingle: WindowGestureAction = WindowGestureAction.None,
    val windowGestureOutsideDouble: WindowGestureAction = WindowGestureAction.None,

    /** @author bomo 「关闭小窗」是否连带关掉已收起的迷你浮窗（默认否）。 */
    val closeIncludesMini: Boolean = ModulePreferences.DEFAULT_CLOSE_INCLUDES_MINI,

    /** @author bomo 小白条单击 / 双击绑定（默认 0 = 无动作，与未装模块一致）。 */
    val windowGestureHandleSingle: WindowGestureAction = WindowGestureAction.None,
    val windowGestureHandleDouble: WindowGestureAction = WindowGestureAction.None,

    /** @author bomo 小窗自己那条底部小白条（默认无动作，见 [ModulePreferences] 同名注释）。 */
    val windowGestureZoomHandleSingle: WindowGestureAction = WindowGestureAction.None,
    val windowGestureZoomHandleDouble: WindowGestureAction = WindowGestureAction.None,
    val windowGestureZoomHandleLong: WindowGestureAction = WindowGestureAction.None,

    /** @author bomo 小窗底部手柄上滑（默认关闭小窗，见 [ModulePreferences] 同名注释）。 */
    val windowGestureZoomHandleSwipeUp: WindowGestureAction =
        ModulePreferences.DEFAULT_WINDOW_GESTURE_ZOOM_HANDLE_SWIPE_UP,
    /** @author bomo 手势调试日志（默认关，见 [ModulePreferences] 同名注释）。 */
    val debugGestureTrace: Boolean = ModulePreferences.DEFAULT_DEBUG_GESTURE_TRACE,
    val pauseInLandscape: Boolean = ModulePreferences.DEFAULT_PAUSE_IN_LANDSCAPE,
    val pauseInGameMode: Boolean = ModulePreferences.DEFAULT_PAUSE_IN_GAME_MODE,
    /** @author bomo 扇形悬停超时（毫秒；0 = 禁用自动悬停）。 */
    val hoverTimeoutMs: Int = ModulePreferences.DEFAULT_HOVER_TIMEOUT_MS,
    /** @author bomo 内圈惯性转动阻尼系数（百分比，95 = 0.95/帧）。 */
    val innerSpinDampingPercent: Int = ModulePreferences.DEFAULT_INNER_SPIN_DAMPING_PERCENT,
    /** @author bomo 内圈转动立体感开关（默认关）。 */
    val innerSpinDepthEffect: Boolean = ModulePreferences.DEFAULT_INNER_SPIN_DEPTH_EFFECT,
    /** @author bomo 悬停消失超时（毫秒；0 = 不自动消失）。 */
    val hoverDismissTimeoutMs: Int = ModulePreferences.DEFAULT_HOVER_DISMISS_TIMEOUT_MS,

    /** @author bomo 四大类总闸（三级门禁的第二级）：关闭 = 该类 Hook / 通道 / 窗口全部撤销，而不是判定里短路。 */
    val categoryRadialEnabled: Boolean = ModulePreferences.DEFAULT_CATEGORY_ENABLED,
    val categoryZoomEnabled: Boolean = ModulePreferences.DEFAULT_CATEGORY_ENABLED,
    val categoryNotifyEnabled: Boolean = ModulePreferences.DEFAULT_CATEGORY_ENABLED,
    val categorySystemEnabled: Boolean = ModulePreferences.DEFAULT_CATEGORY_ENABLED,

    /** @author bomo 同时存在的普通小窗上限；0 = 跟随系统。迷你窗不计入额度。 */
    val zoomMaxWindows: Int = ModulePreferences.DEFAULT_ZOOM_MAX_WINDOWS,

    /** @author bomo 叠放错开幅度（dp）；0 = 跟随推荐（按数量与屏幕自动算）。 */
    val cascadeStepDp: Int = ModulePreferences.DEFAULT_CASCADE_STEP_DP,

    /** @author bomo 解除应用准入限制（原厂黑名单里的应用也能进小窗）。 */
    val zoomAllowAnyApp: Boolean = ModulePreferences.DEFAULT_ZOOM_ALLOW_ANY_APP,

    /** @author bomo 边缘拖动变全屏（小窗拖到左右边缘即最大化）。 */
    val edgeDragFullScreen: Boolean = ModulePreferences.DEFAULT_ZOOM_EDGE_DRAG_FULL_SCREEN,

    /** @author bomo 平行小窗：应用停在全屏二级页时，另开小窗显示主界面。 */
    val parallelZoomEnabled: Boolean = ModulePreferences.DEFAULT_PARALLEL_ZOOM,

    /** @author bomo 小窗手势卡片里系统默认手势只读行的显示开关（纯界面观感，默认隐藏）。 */
    val showSystemGestures: Boolean = ModulePreferences.DEFAULT_ZOOM_SHOW_SYSTEM_GESTURES,

    /** @author bomo 横条沉浸（空闲时不绘制底部手势条，inset 不动）。 */
    val navHandleImmersive: Boolean = ModulePreferences.DEFAULT_SYSTEM_NAV_HANDLE_IMMERSIVE,

    /** @author bomo 重启后清空最近任务（开机解锁后一次性清掉多任务列表）。 */
    val recentsClearOnBoot: Boolean = ModulePreferences.DEFAULT_SYSTEM_RECENTS_CLEAR_BOOT,

    /** @author bomo 锁屏数字键盘滑动输入：按下即输入，滑过别的数字继续输入。 */
    val keyguardSlide: Boolean = ModulePreferences.DEFAULT_KEYGUARD_SLIDE,

    /** SidebarPause 移植：边缘内滑停顿呼出侧边栏与浮标隐藏（组合字段，避免撑大构造列表）。 */
    val sidebarPause: SidebarPauseSettings = SidebarPauseSettings(),

    /** @author bomo 轻量打开：通知点击 / 控制中心磁贴 / 应用间跳转。 */
    val zoomLaunchNotice: Boolean = ModulePreferences.DEFAULT_ZOOM_LAUNCH_NOTICE,
    val zoomLaunchControlCenter: Boolean = ModulePreferences.DEFAULT_ZOOM_LAUNCH_CONTROL_CENTER,
    val zoomLaunchInterApp: Boolean = ModulePreferences.DEFAULT_ZOOM_LAUNCH_INTER_APP,

    /** @author bomo 横屏小窗落点：0 = 跟随系统、1 = 靠左、2 = 靠右。 */
    val zoomLandscapeSide: Int = ModulePreferences.DEFAULT_ZOOM_LANDSCAPE_SIDE,

    /** @author bomo 贴边浮标同时保留个数；0 = 跟随系统。 */
    val floatHandleMax: Int = ModulePreferences.DEFAULT_FLOAT_HANDLE_MAX,

    /** @author bomo 状态栏滚动通知（通知域）：原始开关、轮数、速度、位置/字号微调与过滤名单。 */
    val statusScrollEnabled: Boolean = ModulePreferences.DEFAULT_STATUS_SCROLL_ENABLED,
    val statusScrollRounds: Int = ModulePreferences.DEFAULT_STATUS_SCROLL_ROUNDS,
    val statusScrollSpeed: Int = ModulePreferences.DEFAULT_STATUS_SCROLL_SPEED,
    /** 垂直位置（0 底部 → 100 顶部，50 默认）；运行时按设备状态栏高度折算。 */
    val statusScrollPosition: Int = ModulePreferences.DEFAULT_STATUS_SCROLL_POSITION,
    /** 字号（dp）；运行时按设备状态栏高度封顶。 */
    val statusScrollFontDp: Int = ModulePreferences.DEFAULT_STATUS_SCROLL_FONT_DP,
    /** 键格式：主应用 `包名`，分身 `包名#userId`。 */
    val statusScrollExcluded: List<String> = emptyList(),

    /** @author bomo 屏蔽悬浮通知（通知域）：关掉系统的横幅裁决。 */
    val headsUpSilenced: Boolean = ModulePreferences.DEFAULT_HEADS_UP_SILENCED,

    /** @author bomo 屏蔽范围：true = 只屏蔽名单里的应用；false = 全部屏蔽。 */
    val headsUpOnlyListed: Boolean = ModulePreferences.DEFAULT_HEADS_UP_ONLY_LISTED,

    /** @author bomo 只屏蔽的应用名单（包名）；仅 [headsUpOnlyListed] 为 true 时参与判定。 */
    val headsUpSilencePackages: List<String> = emptyList(),

    /** @author bomo 长按迷你窗静音（小窗域）：按窗口静音，窗口真的关掉才恢复。 */
    val miniLongPressMute: Boolean = ModulePreferences.DEFAULT_ZOOM_MIN_LONG_PRESS_MUTE,

    /** @author bomo 长按改成「暂停播放」而不是静音（小窗域）。两者互斥，由同一个选项切换。 */
    val miniLongPressPause: Boolean = false,

    /** @author bomo 长按**贴边浮标条**静音（2026-12-19 与迷你小窗拆开，各管一条触摸目标）。 */
    val floatStripLongPressMute: Boolean = ModulePreferences.DEFAULT_ZOOM_FLOAT_STRIP_LONG_PRESS_MUTE,

    /** @author bomo 浮标条长按改成「暂停播放」。两者互斥，由同一个选项切换。 */
    val floatStripLongPressPause: Boolean = false,

    /** @author bomo 自动贴边开关（小窗域）：名单里的应用上滑回桌面时收成浮标。 */
    val autoDockEnabled: Boolean = ModulePreferences.DEFAULT_AUTO_DOCK_ENABLED,

    /** @author bomo 自动贴边的应用名单（包名）。 */
    val autoDockPackages: List<String> = emptyList(),

    /** @author bomo 内容拖拽白名单（系统域）：开关 + 名单。 */
    val dragUnlockEnabled: Boolean = ModulePreferences.DEFAULT_DRAG_UNLOCK_ENABLED,
    val dragUnlockPackages: List<String> = emptyList(),

    /** @author bomo 多任务隐藏迷你窗卡片（系统域）。 */
    val recentsHideMini: Boolean = ModulePreferences.DEFAULT_RECENTS_HIDE_MINI,

    /** @author bomo 侧滑扩展（系统域）：开关、模式（哪个方向做哪件事）、竖向距离（dp）。 */
    val sideSwipeEnabled: Boolean = ModulePreferences.DEFAULT_SIDE_SWIPE_ENABLED,
    val sideSwipeMode: Int = ModulePreferences.DEFAULT_SIDE_SWIPE_MODE,
    val sideSwipeDistanceDp: Int = ModulePreferences.DEFAULT_SIDE_SWIPE_DISTANCE_DP,

    /** @author bomo 游戏模式下额外静默（系统域）：总开关 + 气泡 + 即时建议。 */
    val gameSilenceExtras: Boolean = ModulePreferences.DEFAULT_GAME_SILENCE_EXTRAS,
    val gameSilenceBubble: Boolean = ModulePreferences.DEFAULT_GAME_SILENCE_BUBBLE,
    val gameSilenceSuggestion: Boolean = ModulePreferences.DEFAULT_GAME_SILENCE_SUGGESTION,
    val gameSilenceAicy: Boolean = ModulePreferences.DEFAULT_GAME_SILENCE_AICY,

    /** @author bomo 软重启（系统域）：开关 + 请求号（请求号只增不减，system_server 靠它认新请求）。 */
    val softRebootEnabled: Boolean = ModulePreferences.DEFAULT_SOFT_REBOOT_ENABLED,
    val softRebootRequest: Long = ModulePreferences.DEFAULT_SOFT_REBOOT_REQUEST,

    /** @author bomo 聚合支付（系统域）：总开关 + 四个支付动作。 */
    val payEnabled: Boolean = ModulePreferences.DEFAULT_PAY_ENABLED,
    val payWechatPaycode: Boolean = ModulePreferences.DEFAULT_PAY_ACTION_ENABLED,
    val payWechatScan: Boolean = ModulePreferences.DEFAULT_PAY_ACTION_ENABLED,
    val payAlipayPaycode: Boolean = ModulePreferences.DEFAULT_PAY_ACTION_ENABLED,
    val payAlipayScan: Boolean = ModulePreferences.DEFAULT_PAY_ACTION_ENABLED,

    /** @author bomo 气泡通知（通知域）：开关、白名单、停留秒数、到点三态、内容浮层。 */
    val bubbleEnabled: Boolean = ModulePreferences.DEFAULT_BUBBLE_ENABLED,
    val bubblePackages: List<String> = emptyList(),
    val bubbleTimeoutSeconds: Int = ModulePreferences.DEFAULT_BUBBLE_TIMEOUT_SECONDS,
    val bubbleTimeoutAction: Int = ModulePreferences.DEFAULT_BUBBLE_TIMEOUT_ACTION,
    val bubblePreviewEnabled: Boolean = ModulePreferences.DEFAULT_BUBBLE_PREVIEW_ENABLED,
    val bubbleMaxExpanded: Int = ModulePreferences.DEFAULT_BUBBLE_MAX_EXPANDED,

    /** 气泡 v4（四态）：气泡外观 / 贴边把手与图标组 / 对话与全量消息态 / 自动贴边等行为。 */
    val bubbleV4: BubbleV4Settings = BubbleV4Settings(),

    /** 联系人条总开关 + 认哪些聊天应用；名单空 = 用内置聊天应用清单。 */
    val contactBarEnabled: Boolean = ModulePreferences.DEFAULT_CONTACT_BAR_ENABLED,
    val contactBarPackages: List<String> = emptyList(),

    /** 联系人条外观与行为：形状 / 圆角 / 打开方式 / 点后保留 / 自动收起。 */
    val contactBarShape: String = ModulePreferences.DEFAULT_CONTACT_BAR_SHAPE,
    val contactBarCornerDp: Int = ModulePreferences.DEFAULT_CONTACT_BAR_CORNER_DP,
    val contactBarOpenInWindow: Boolean = ModulePreferences.DEFAULT_CONTACT_BAR_OPEN_IN_WINDOW,
    val contactBarKeepAfterOpen: Boolean = ModulePreferences.DEFAULT_CONTACT_BAR_KEEP_AFTER_OPEN,
    val contactBarAutoHideMs: Long = ModulePreferences.DEFAULT_CONTACT_BAR_AUTOHIDE_MS,

    /** @author bomo 即时建议（通知域）：总闸 + 四类建议。 */
    val suggestionEnabled: Boolean = ModulePreferences.DEFAULT_SUGGESTION_ENABLED,
    val suggestionTorch: Boolean = ModulePreferences.DEFAULT_SUGGESTION_CHILD_ENABLED,
    val suggestionMusic: Boolean = ModulePreferences.DEFAULT_SUGGESTION_CHILD_ENABLED,
    val suggestionInstall: Boolean = ModulePreferences.DEFAULT_SUGGESTION_CHILD_ENABLED,
    val suggestionClipboard: Boolean = ModulePreferences.DEFAULT_SUGGESTION_CHILD_ENABLED,
) {
    fun isPausedByEnvironment(landscape: Boolean, gameMode: Boolean): Boolean =
        (pauseInLandscape && landscape) || (pauseInGameMode && gameMode)

    /** @author bomo 某个角落那一套固定项。 */
    fun sidePins(left: Boolean): SidePinnedApps = if (left) leftPinned else rightPinned

    /**
     * @author bomo **生效的**外圈固定项。
     *
     * 分侧关闭 → 共享列表（改造前行为）；分侧打开且该侧保存过 → 该侧列表；未保存过 → 回落共享列表，
     * 保证刚打开开关时两侧不会突然空掉。
     */
    fun outerPinsFor(left: Boolean): List<ComponentName> =
        if (!perSidePinsEnabled) {
            pinnedComponents
        } else {
            sidePins(left).let { if (it.outerSaved) it.outer else pinnedComponents }
        }

    /** @author bomo **生效的**内圈固定项，规则同 [outerPinsFor]。 */
    fun innerPinsFor(left: Boolean): List<ComponentName> =
        if (!perSidePinsEnabled) {
            innerPinnedComponents
        } else {
            sidePins(left).let { if (it.innerSaved) it.inner else innerPinnedComponents }
        }

    /** @author bomo 外圈是否「保存过」（未保存时真机铺「最近 + 全量」）。 */
    fun outerPinsSavedFor(left: Boolean): Boolean =
        if (!perSidePinsEnabled) pinsSaved else sidePins(left).outerSaved

    /** @author bomo 内圈是否「保存过」。 */
    fun innerPinsSavedFor(left: Boolean): Boolean =
        if (!perSidePinsEnabled) innerPinsSaved else sidePins(left).innerSaved

    /**
     * @author bomo 「点窗外关闭小窗」的**生效**模式。
     *
     * 大类（系统增强）总闸关闭时按 [OutsideTapCloseMode.Disabled] 处理，
     * 让 hook 侧走「不写触摸区」的分支，等于不干预原厂行为。
     */
    val effectiveOutsideTapCloseMode: OutsideTapCloseMode
        get() = if (categorySystemEnabled) outsideTapCloseMode else OutsideTapCloseMode.Disabled

    /**
     * @author bomo 窗外单击去向的**生效**值。
     *
     * 与「小窗关闭手势（窗外单击/双击）」共用同一块触摸区，两者只能有一个生效：
     * 关闭手势是窗外单/双击时，回收动作一律按 [OutsideTapAction.Default] 处理（防御性兜底，
     * 正常情况由设置层联动写入，不会走到这里）。
     */
    val effectiveOutsideTapAction: OutsideTapAction
        get() =
            when {
                !categorySystemEnabled -> OutsideTapAction.Default
                outsideTapCloseMode == OutsideTapCloseMode.SingleTap ||
                    outsideTapCloseMode == OutsideTapCloseMode.DoubleTap -> OutsideTapAction.Default
                else -> outsideTapAction
            }

    // 手势位的「生效值」派生在 WindowGestureEffective.kt（同包扩展属性，行数门禁所致）。

    /** @author bomo 数量上限是否生效（受小窗大类总闸约束；0 = 跟随系统即不干预）。 */
    val zoomLimitActive: Boolean
        get() = categoryZoomEnabled && zoomMaxWindows > 0

    /** @author bomo 准入豁免是否生效（受小窗大类总闸约束）。 */
    val zoomAllowAnyAppEffective: Boolean
        get() = categoryZoomEnabled && zoomAllowAnyApp

    /** @author bomo 边缘拖动是否生效（受小窗大类总闸约束）。 */
    val edgeDragFullScreenActive: Boolean
        get() = categoryZoomEnabled && edgeDragFullScreen

    /** @author bomo 平行小窗是否生效（受小窗大类总闸约束）。 */
    val parallelZoomActive: Boolean
        get() = categoryZoomEnabled && parallelZoomEnabled

    /** @author bomo 横条沉浸是否生效（受系统大类总闸约束）。 */
    val navHandleImmersiveActive: Boolean
        get() = categorySystemEnabled && navHandleImmersive

    /** @author bomo 重启清空最近任务是否生效（受系统大类总闸约束）。 */
    val recentsClearOnBootActive: Boolean
        get() = categorySystemEnabled && recentsClearOnBoot

    /** @author bomo 屏蔽悬浮通知是否生效（受通知大类总闸约束）。 */
    val headsUpSilencedActive: Boolean
        get() = categoryNotifyEnabled && headsUpSilenced

    /**
     * @author bomo 这条通知的横幅该不该被拦。
     *
     * 总闸关闭、或切到「只屏蔽名单」但名单为空 → 一律不拦（等于不干预）。
     * 包名读不出来时按「不拦」处理：名单模式下误拦所有应用，比漏一条更糟。
     */
    fun shouldSilenceHeadsUp(packageName: String?): Boolean {
        if (!headsUpSilencedActive) return false
        if (!headsUpOnlyListed) return true
        if (headsUpSilencePackages.isEmpty()) return false
        if (packageName.isNullOrEmpty()) return false
        return packageName in headsUpSilencePackages
    }

    // @author bomo 长按相关的 4 个 effective 属性与 2 个聚合属性在 LongPressActive.kt 里，见文件底部注释。


    /** @author bomo 自动贴边是否生效（受小窗大类总闸约束；名单为空视为关闭）。 */
    val autoDockActive: Boolean
        get() = categoryZoomEnabled && autoDockEnabled && autoDockPackages.isNotEmpty()

    /** @author bomo 内容拖拽白名单是否生效（受系统大类总闸约束；名单为空视为关闭）。 */
    val dragUnlockActive: Boolean
        get() = categorySystemEnabled && dragUnlockEnabled && dragUnlockPackages.isNotEmpty()

    /** @author bomo 多任务隐藏迷你窗是否生效（受系统大类总闸约束）。 */
    val recentsHideMiniActive: Boolean
        get() = categorySystemEnabled && recentsHideMini

    /** @author bomo 侧滑扩展是否生效（受系统大类总闸约束）。 */
    val sideSwipeActive: Boolean
        get() = categorySystemEnabled && sideSwipeEnabled
    /** @author bomo 气泡是否生效：通知总闸 + 开关 + 非空名单三者同时成立（没点名 = 整个功能没开）。 */
    val bubbleActive: Boolean
        get() = categoryNotifyEnabled && bubbleEnabled && bubblePackages.isNotEmpty()

    /** @author bomo 这条通知要不要冒气泡。读不出包名时按「不冒」处理。 */
    fun acceptsBubble(packageName: String?): Boolean =
        bubbleActive && !packageName.isNullOrEmpty() && packageName in bubblePackages

    /** @author bomo 气泡停留秒数（已钳制）；0 = 不自动处理。 */
    val bubbleTimeoutClamped: Int
        get() = ModulePreferences.coerceBubbleTimeoutSeconds(bubbleTimeoutSeconds)

    /** @author bomo 到点三态（已收敛到合法值）。 */
    val bubbleTimeoutActionEffective: Int
        get() = BubbleTimeoutAction.coerce(bubbleTimeoutAction)

    /** @author bomo 内容浮层是否生效（受气泡本身约束，气泡不冒时也不需要卡）。 */
    val bubblePreviewActive: Boolean
        get() = bubbleActive && bubblePreviewEnabled

    /** 展开态同时展示的条数（已钳制）；排队项在底部提示，不占展开高度。 */
    val bubbleMaxExpandedClamped: Int
        get() = ModulePreferences.coerceBubbleMaxExpanded(bubbleMaxExpanded)

    /** @author bomo 即时建议是否生效：通知总闸 + 建议总闸同时成立；**不**受气泡白名单约束。 */
    val suggestionActive: Boolean
        get() = categoryNotifyEnabled && suggestionEnabled

    /** @author bomo 某一类建议是否该冒。 */
    fun acceptsSuggestion(kind: SuggestionKind): Boolean =
        suggestionActive &&
            when (kind) {
                SuggestionKind.TORCH -> suggestionTorch
                SuggestionKind.MUSIC -> suggestionMusic
                SuggestionKind.INSTALL -> suggestionInstall
                SuggestionKind.CLIPBOARD -> suggestionClipboard
            }

    /** @author bomo 游戏里是否静默气泡（受系统大类总闸约束）；游戏态本身由 [GameModeSilence] 合并判定，便于离线单测。 */
    val bubbleSilencedInGameMode: Boolean
        get() = categorySystemEnabled && gameSilenceExtras && gameSilenceBubble

    /** @author bomo 游戏模式下要不要静默即时建议（同 [bubbleSilencedInGameMode]）。 */
    val suggestionSilencedInGameMode: Boolean
        get() = categorySystemEnabled && gameSilenceExtras && gameSilenceSuggestion

    /**
     * @author bomo 游戏模式下要不要让系统的 Aicy/语音助手建议也安静（同 [bubbleSilencedInGameMode]）。
     *
     * 这一项改的是系统自己的开关（[AicyGameSilence.KEY_GAME_DND]），所以关闸必须表现为「不写」：
     * 判定为 false 时执行侧会走还原分支，而不是写一个「开着打扰」的反值。
     */
    val aicySilencedInGameMode: Boolean
        get() = categorySystemEnabled && gameSilenceExtras && gameSilenceAicy

    /** @author bomo 软重启是否可点（同 [bubbleSilencedInGameMode]，受系统大类总闸约束）。 */
    val softRebootAvailable: Boolean
        get() = categorySystemEnabled && softRebootEnabled

    /**
     * @author bomo 二级页实际要显示的支付格（顺序即展示顺序，最多四格）。
     *
     * 受系统大类总闸 + 支付总闸 + 各动作三处约束，**空列表就等于「这个功能不存在」**：
     * 面板据此决定连入口都不画，不出现「点进去是空的」。
     */
    val enabledPayActions: List<String>
        get() =
            PayActions.select(enabled = categorySystemEnabled && payEnabled) { action ->
                when (action) {
                    PayActions.WECHAT_PAYCODE -> payWechatPaycode
                    PayActions.WECHAT_SCAN -> payWechatScan
                    PayActions.ALIPAY_PAYCODE -> payAlipayPaycode
                    PayActions.ALIPAY_SCAN -> payAlipayScan
                    else -> false
                }
            }

    /** @author bomo 长按动作对外的三态：关闭 / 静音 / 暂停播放。 */
    val miniLongPressAction: String
        get() =
            when {
                miniLongPressPause -> ModulePreferences.LONG_PRESS_ACTION_PAUSE
                miniLongPressMute -> ModulePreferences.LONG_PRESS_ACTION_MUTE
                else -> ModulePreferences.LONG_PRESS_ACTION_OFF
            }

    /** @author bomo 浮标条长按动作的三态由 [ModulePreferences.longPressActionOf] 现算，不再复制一份。 */

    /** @author bomo 轻量打开：通知场景。 */
    val zoomLaunchNoticeActive: Boolean
        get() = categoryZoomEnabled && zoomLaunchNotice

    /** @author bomo 轻量打开：控制中心磁贴场景。 */
    val zoomLaunchControlCenterActive: Boolean
        get() = categoryZoomEnabled && zoomLaunchControlCenter

    /** @author bomo 轻量打开：应用间跳转（含链接跳转）。 */
    val zoomLaunchInterAppActive: Boolean
        get() = categoryZoomEnabled && zoomLaunchInterApp

    /** @author bomo 三个场景里是否有任意一个开着；全关时连配置都不读。 */
    val zoomLaunchAnyActive: Boolean
        get() = zoomLaunchNoticeActive || zoomLaunchControlCenterActive || zoomLaunchInterAppActive

    /** @author bomo 横屏接管落点是否生效（受小窗大类总闸约束；0 = 跟随系统即不干预）。 */
    val zoomLandscapeSideActive: Boolean
        get() = categoryZoomEnabled && zoomLandscapeSide != ModulePreferences.DEFAULT_ZOOM_LANDSCAPE_SIDE

    /** @author bomo 贴边浮标个数是否生效（受小窗大类总闸约束；0 = 跟随系统即不干预）。 */
    val floatHandleMaxActive: Boolean
        get() = categoryZoomEnabled && floatHandleMax > 0

    /**
     * @author bomo 状态栏滚动是否生效（受通知大类总闸约束）。
     *
     * 与其它派生属性一样：大类关掉 = 钩子根本不装，而不是判 false。
     */
    val statusScrollActive: Boolean
        get() = categoryNotifyEnabled && statusScrollEnabled

    fun writeTo(editor: SharedPreferences.Editor): SharedPreferences.Editor {
        editor
            .putBoolean(ModulePreferences.KEY_MODULE_ENABLED, enabled)
            .putBoolean(ModulePreferences.KEY_LEFT_CORNER_ENABLED, leftCornerEnabled)
            .putBoolean(ModulePreferences.KEY_RIGHT_CORNER_ENABLED, rightCornerEnabled)
            .putBoolean(ModulePreferences.KEY_PAUSE_IN_LANDSCAPE, pauseInLandscape)
            .putBoolean(ModulePreferences.KEY_PAUSE_IN_GAME_MODE, pauseInGameMode)
            .putBoolean(ModulePreferences.KEY_CATEGORY_RADIAL_ENABLED, categoryRadialEnabled)
            .putBoolean(ModulePreferences.KEY_CATEGORY_ZOOM_ENABLED, categoryZoomEnabled)
            .putBoolean(ModulePreferences.KEY_CATEGORY_NOTIFY_ENABLED, categoryNotifyEnabled)
            .putBoolean(ModulePreferences.KEY_CATEGORY_SYSTEM_ENABLED, categorySystemEnabled)
            .putInt(ModulePreferences.KEY_ZOOM_MAX_WINDOWS, ModulePreferences.coerceZoomMaxWindows(zoomMaxWindows))
            .putInt(ModulePreferences.KEY_CASCADE_STEP_DP, ModulePreferences.coerceCascadeStepDp(cascadeStepDp))
            .putBoolean(ModulePreferences.KEY_ZOOM_ALLOW_ANY_APP, zoomAllowAnyApp)
            .putBoolean(ModulePreferences.KEY_ZOOM_EDGE_DRAG_FULL_SCREEN, edgeDragFullScreen)
            .putBoolean(ModulePreferences.KEY_PARALLEL_ZOOM, parallelZoomEnabled)
            .putBoolean(ModulePreferences.KEY_ZOOM_SHOW_SYSTEM_GESTURES, showSystemGestures)
            .putBoolean(ModulePreferences.KEY_SYSTEM_NAV_HANDLE_IMMERSIVE, navHandleImmersive)
            .putBoolean(ModulePreferences.KEY_SYSTEM_RECENTS_CLEAR_BOOT, recentsClearOnBoot)
            .putBoolean(ModulePreferences.KEY_KEYGUARD_SLIDE, keyguardSlide)
            .putBoolean(ModulePreferences.KEY_ZOOM_LAUNCH_NOTICE, zoomLaunchNotice)
            .putBoolean(ModulePreferences.KEY_ZOOM_LAUNCH_CONTROL_CENTER, zoomLaunchControlCenter)
            .putBoolean(ModulePreferences.KEY_ZOOM_LAUNCH_INTER_APP, zoomLaunchInterApp)
            .putInt(ModulePreferences.KEY_ZOOM_LANDSCAPE_SIDE, ModulePreferences.coerceZoomLandscapeSide(zoomLandscapeSide))
            .putInt(ModulePreferences.KEY_FLOAT_HANDLE_MAX, ModulePreferences.coerceFloatHandleMax(floatHandleMax))
            .putBoolean(ModulePreferences.KEY_STATUS_SCROLL_ENABLED, statusScrollEnabled)
            .putInt(ModulePreferences.KEY_STATUS_SCROLL_ROUNDS, ModulePreferences.coerceStatusScrollRounds(statusScrollRounds))
            .putInt(ModulePreferences.KEY_STATUS_SCROLL_SPEED, ModulePreferences.coerceStatusScrollSpeed(statusScrollSpeed))
            .putInt(ModulePreferences.KEY_STATUS_SCROLL_POSITION, ModulePreferences.coerceStatusScrollPosition(statusScrollPosition))
            .putInt(ModulePreferences.KEY_STATUS_SCROLL_FONT_DP, ModulePreferences.coerceStatusScrollFontDp(statusScrollFontDp))
            .putString(ModulePreferences.KEY_STATUS_SCROLL_EXCLUDED, statusScrollExcluded.joinToString(SEPARATOR))
            .putBoolean(ModulePreferences.KEY_HEADS_UP_SILENCED, headsUpSilenced)
            .putBoolean(ModulePreferences.KEY_HEADS_UP_ONLY_LISTED, headsUpOnlyListed)
            .putString(ModulePreferences.KEY_HEADS_UP_PACKAGES, headsUpSilencePackages.joinToString(SEPARATOR))
            .putBoolean(ModulePreferences.KEY_ZOOM_MIN_LONG_PRESS_MUTE, miniLongPressMute)
            .putBoolean(ModulePreferences.KEY_ZOOM_MIN_LONG_PRESS_PAUSE, miniLongPressPause)
            .putBoolean(ModulePreferences.KEY_ZOOM_FLOAT_STRIP_LONG_PRESS_MUTE, floatStripLongPressMute)
            .putBoolean(ModulePreferences.KEY_ZOOM_FLOAT_STRIP_LONG_PRESS_PAUSE, floatStripLongPressPause)
            .putBoolean(ModulePreferences.KEY_AUTO_DOCK_ENABLED, autoDockEnabled)
            .putBoolean(ModulePreferences.KEY_DRAG_UNLOCK_ENABLED, dragUnlockEnabled)
            .putString(ModulePreferences.KEY_DRAG_UNLOCK_PACKAGES, dragUnlockPackages.joinToString(SEPARATOR))
            .putBoolean(ModulePreferences.KEY_RECENTS_HIDE_MINI, recentsHideMini)
            .putBoolean(ModulePreferences.KEY_SIDE_SWIPE_ENABLED, sideSwipeEnabled)
            .putInt(ModulePreferences.KEY_SIDE_SWIPE_MODE, ModulePreferences.coerceSideSwipeMode(sideSwipeMode))
            .putInt(ModulePreferences.KEY_SIDE_SWIPE_DISTANCE_DP, ModulePreferences.coerceSideSwipeDistanceDp(sideSwipeDistanceDp))
            .putBoolean(ModulePreferences.KEY_GAME_SILENCE_EXTRAS, gameSilenceExtras)
            .putBoolean(ModulePreferences.KEY_GAME_SILENCE_BUBBLE, gameSilenceBubble)
            .putBoolean(ModulePreferences.KEY_GAME_SILENCE_SUGGESTION, gameSilenceSuggestion)
            .putBoolean(ModulePreferences.KEY_GAME_SILENCE_AICY, gameSilenceAicy)
            .putBoolean(ModulePreferences.KEY_SOFT_REBOOT_ENABLED, softRebootEnabled)
            .putLong(ModulePreferences.KEY_SOFT_REBOOT_REQUEST, softRebootRequest)
            .putBoolean(ModulePreferences.KEY_PAY_ENABLED, payEnabled)
            .putBoolean(ModulePreferences.KEY_PAY_WECHAT_PAYCODE, payWechatPaycode)
            .putBoolean(ModulePreferences.KEY_PAY_WECHAT_SCAN, payWechatScan)
            .putBoolean(ModulePreferences.KEY_PAY_ALIPAY_PAYCODE, payAlipayPaycode)
            .putBoolean(ModulePreferences.KEY_PAY_ALIPAY_SCAN, payAlipayScan)
            .putString(ModulePreferences.KEY_AUTO_DOCK_PACKAGES, autoDockPackages.joinToString(SEPARATOR))
            .putBoolean(ModulePreferences.KEY_BUBBLE_ENABLED, bubbleEnabled)
            .putString(ModulePreferences.KEY_BUBBLE_PACKAGES, bubblePackages.joinToString(SEPARATOR))
            .putInt(ModulePreferences.KEY_BUBBLE_TIMEOUT_SECONDS, ModulePreferences.coerceBubbleTimeoutSeconds(bubbleTimeoutSeconds))
            .putInt(ModulePreferences.KEY_BUBBLE_TIMEOUT_ACTION, BubbleTimeoutAction.coerce(bubbleTimeoutAction))
            .putBoolean(ModulePreferences.KEY_BUBBLE_PREVIEW_ENABLED, bubblePreviewEnabled)
            .putInt(ModulePreferences.KEY_BUBBLE_MAX_EXPANDED, ModulePreferences.coerceBubbleMaxExpanded(bubbleMaxExpanded))
            .putBoolean(ModulePreferences.KEY_CONTACT_BAR_ENABLED, contactBarEnabled)
            .putString(ModulePreferences.KEY_CONTACT_BAR_PACKAGES, contactBarPackages.joinToString(SEPARATOR))
            .putString(ModulePreferences.KEY_CONTACT_BAR_SHAPE, contactBarShape)
            .putInt(ModulePreferences.KEY_CONTACT_BAR_CORNER_DP, contactBarCornerDp)
            .putBoolean(ModulePreferences.KEY_CONTACT_BAR_OPEN_IN_WINDOW, contactBarOpenInWindow)
            .putBoolean(ModulePreferences.KEY_CONTACT_BAR_KEEP_AFTER_OPEN, contactBarKeepAfterOpen)
            .putLong(ModulePreferences.KEY_CONTACT_BAR_AUTOHIDE_MS, contactBarAutoHideMs)
            .putBoolean(ModulePreferences.KEY_SUGGESTION_ENABLED, suggestionEnabled)
            .putBoolean(ModulePreferences.KEY_SUGGESTION_TORCH, suggestionTorch)
            .putBoolean(ModulePreferences.KEY_SUGGESTION_MUSIC, suggestionMusic)
            .putBoolean(ModulePreferences.KEY_SUGGESTION_INSTALL, suggestionInstall)
            .putBoolean(ModulePreferences.KEY_SUGGESTION_CLIPBOARD, suggestionClipboard)
            .putInt(ModulePreferences.KEY_CORNER_TRIGGER_RANGE_DP, ModulePreferences.coerceCornerTriggerRangeDp(cornerTriggerRangeDp))
            .putInt(ModulePreferences.KEY_TRIGGER_SHAPE, triggerShape.storedValue)
            .putInt(ModulePreferences.KEY_TRIGGER_HORIZONTAL_DP, ModulePreferences.coerceTriggerExtentDp(triggerHorizontalDp))
            .putInt(ModulePreferences.KEY_TRIGGER_VERTICAL_DP, ModulePreferences.coerceTriggerExtentDp(triggerVerticalDp))
            .putInt(ModulePreferences.KEY_PANEL_SCALE_PERCENT, ModulePreferences.coercePanelScalePercent(panelScalePercent))
            .putInt(ModulePreferences.KEY_RADIAL_RADIUS_PERCENT, ModulePreferences.coerceRadialRadiusPercent(radialRadiusPercent))
            .putInt(ModulePreferences.KEY_SELECTION_RING_WIDTH_PERCENT, ModulePreferences.coerceSelectionRingWidthPercent(selectionRingWidthPercent))
            .putInt(ModulePreferences.KEY_SELECTION_RING_COLOR, selectionRingColorArgb).putInt(ModulePreferences.KEY_MORE_BUTTON_STYLE, moreButtonStyle.storedValue).putString(ModulePreferences.KEY_MORE_CUSTOM_IMAGE, moreCustomImage).putInt(ModulePreferences.KEY_MORE_CUSTOM_SCALE_PERCENT, ModulePreferences.coerceMoreCustomScalePercent(moreCustomScalePercent)).putInt(ModulePreferences.KEY_MORE_CUSTOM_CORNER_PERCENT, ModulePreferences.coerceMoreCustomCornerPercent(moreCustomCornerPercent)).putInt(ModulePreferences.KEY_MORE_CUSTOM_ALPHA_PERCENT, ModulePreferences.coerceMoreCustomAlphaPercent(moreCustomAlphaPercent)).putBoolean(ModulePreferences.KEY_MORE_PREVIEW_PINNED, morePreviewPinned)
            .putInt(ModulePreferences.KEY_MORE_PANEL_WIDTH_PERCENT, ModulePreferences.coerceMorePanelWidthPercent(morePanelWidthPercent))
            .putInt(ModulePreferences.KEY_MORE_PANEL_HEIGHT_PERCENT, ModulePreferences.coerceMorePanelHeightPercent(morePanelHeightPercent))
            .putInt(ModulePreferences.KEY_MORE_PANEL_CORNER_RADIUS_DP, ModulePreferences.coerceMorePanelCornerRadiusDp(morePanelCornerRadiusDp))
            .putInt(ModulePreferences.KEY_MORE_PANEL_OFFSET_X_DP, ModulePreferences.coerceMorePanelOffsetXDp(morePanelOffsetXDp))
            .putInt(ModulePreferences.KEY_MORE_PANEL_OFFSET_Y_DP, ModulePreferences.coerceMorePanelOffsetYDp(morePanelOffsetYDp))
            .putInt(ModulePreferences.KEY_OUTSIDE_TAP_CLOSE_MODE, outsideTapCloseMode.storedValue)
            .putInt(ModulePreferences.KEY_OUTSIDE_TAP_ACTION, outsideTapAction.storedValue)
            .putInt(
                ModulePreferences.KEY_WINDOW_GESTURE_OUTSIDE_SINGLE,
                windowGestureOutsideSingle.storedValue,
            )
            .putInt(
                ModulePreferences.KEY_WINDOW_GESTURE_OUTSIDE_DOUBLE,
                windowGestureOutsideDouble.storedValue,
            )
            // @author bomo 只要写过新键就置位：之后读取一律走新模型，旧键不再参与计算。
            .putBoolean(ModulePreferences.KEY_WINDOW_GESTURE_MIGRATED, true)
            .putBoolean(ModulePreferences.KEY_CLOSE_INCLUDES_MINI, closeIncludesMini)
            .putInt(
                ModulePreferences.KEY_WINDOW_GESTURE_HANDLE_SINGLE,
                windowGestureHandleSingle.storedValue,
            )
            .putInt(
                ModulePreferences.KEY_WINDOW_GESTURE_HANDLE_DOUBLE,
                windowGestureHandleDouble.storedValue,
            )
            .putInt(
                ModulePreferences.KEY_WINDOW_GESTURE_ZOOM_HANDLE_SINGLE,
                windowGestureZoomHandleSingle.storedValue,
            )
            .putInt(
                ModulePreferences.KEY_WINDOW_GESTURE_ZOOM_HANDLE_DOUBLE,
                windowGestureZoomHandleDouble.storedValue,
            )
            .putInt(
                ModulePreferences.KEY_WINDOW_GESTURE_ZOOM_HANDLE_LONG,
                windowGestureZoomHandleLong.storedValue,
            )
            .putInt(
                ModulePreferences.KEY_WINDOW_GESTURE_ZOOM_HANDLE_SWIPE_UP,
                windowGestureZoomHandleSwipeUp.storedValue,
            )
            .putBoolean(ModulePreferences.KEY_FILL_OUTER_WITH_RECENT, fillOuterWithRecent)
            .putBoolean(ModulePreferences.KEY_DEBUG_GESTURE_TRACE, debugGestureTrace)
            .putInt(ModulePreferences.KEY_HOVER_TIMEOUT_MS, ModulePreferences.coerceHoverTimeoutMs(hoverTimeoutMs))
            .putInt(ModulePreferences.KEY_INNER_SPIN_DAMPING_PERCENT, ModulePreferences.coerceInnerSpinDampingPercent(innerSpinDampingPercent))
            .putBoolean(ModulePreferences.KEY_INNER_SPIN_DEPTH_EFFECT, innerSpinDepthEffect)
            .putInt(ModulePreferences.KEY_HOVER_DISMISS_TIMEOUT_MS, ModulePreferences.coerceHoverDismissTimeoutMs(hoverDismissTimeoutMs))
        sidebarPause.writeTo(editor)
        bubbleV4.writeTo(editor)
        if (pinsSaved) {
            editor.putString(ModulePreferences.KEY_CORNER_PINS, encodePinnedComponents(pinnedComponents))
        } else {
            editor.remove(ModulePreferences.KEY_CORNER_PINS)
        }
        if (innerPinsSaved) {
            editor.putString(
                ModulePreferences.KEY_CORNER_INNER_PINS,
                encodeComponents(innerPinnedComponents, ModulePreferences.MAX_INNER_APPS),
            )
        } else {
            editor.remove(ModulePreferences.KEY_CORNER_INNER_PINS)
        }
        editor.putBoolean(ModulePreferences.KEY_PER_SIDE_PINS, perSidePinsEnabled)
        writeSidePins(editor, ModulePreferences.KEY_CORNER_PINS_LEFT, ModulePreferences.KEY_CORNER_INNER_PINS_LEFT, leftPinned)
        writeSidePins(
            editor,
            ModulePreferences.KEY_CORNER_PINS_RIGHT,
            ModulePreferences.KEY_CORNER_INNER_PINS_RIGHT,
            rightPinned,
        )
        return editor
    }

    /** @author bomo 写一个角落的两份列表；未保存过就删键，语义与全局的 pinsSaved 一致。 */
    private fun writeSidePins(
        editor: SharedPreferences.Editor,
        outerKey: String,
        innerKey: String,
        side: SidePinnedApps,
    ) {
        if (side.outerSaved) {
            editor.putString(outerKey, encodePinnedComponents(side.outer))
        } else {
            editor.remove(outerKey)
        }
        if (side.innerSaved) {
            editor.putString(innerKey, encodeComponents(side.inner, ModulePreferences.MAX_INNER_APPS))
        } else {
            editor.remove(innerKey)
        }
    }

    companion object {
        /** 名单类字段的统一分隔符：逗号，写入前会 trim 掉空格。 */
        private const val SEPARATOR = ","

        fun readFrom(preferences: SharedPreferences): ModuleSettingsSnapshot {
            // @author bomo 五个「建议」开关共用同一个默认值，短打一行免得把构造器撑成一片。
            fun child(key: String): Boolean =
                preferences.getBoolean(key, ModulePreferences.DEFAULT_SUGGESTION_CHILD_ENABLED)

            val enabled =
                preferences.getBoolean(
                    ModulePreferences.KEY_MODULE_ENABLED,
                    ModulePreferences.DEFAULT_ENABLED,
                )
            val leftEnabled =
                preferences.getBoolean(
                    ModulePreferences.KEY_LEFT_CORNER_ENABLED,
                    ModulePreferences.DEFAULT_CORNER_ENABLED,
                )
            val rightEnabled =
                preferences.getBoolean(
                    ModulePreferences.KEY_RIGHT_CORNER_ENABLED,
                    ModulePreferences.DEFAULT_CORNER_ENABLED,
                )
            val cornerTriggerRangeDp =
                ModulePreferences.coerceCornerTriggerRangeDp(
                    preferences.getInt(
                        ModulePreferences.KEY_CORNER_TRIGGER_RANGE_DP,
                        ModulePreferences.DEFAULT_CORNER_TRIGGER_RANGE_DP,
                    ),
                )
            // @author bomo 触发热区：形状默认扇形（即改造前的行为）；横/纵向长度未配置时
            // 沿用扇形半径值，这样从扇形切到三角形时热区尺度不会突变。
            val triggerShape =
                TriggerShape.fromStoredValue(
                    preferences.getInt(
                        ModulePreferences.KEY_TRIGGER_SHAPE,
                        TriggerShape.DEFAULT.storedValue,
                    ),
                )
            fun storedTriggerExtentDp(key: String): Int =
                ModulePreferences.coerceTriggerExtentDp(
                    if (preferences.contains(key)) {
                        preferences.getInt(key, cornerTriggerRangeDp)
                    } else {
                        cornerTriggerRangeDp
                    },
                )
            val triggerHorizontalDp =
                storedTriggerExtentDp(ModulePreferences.KEY_TRIGGER_HORIZONTAL_DP)
            val triggerVerticalDp =
                storedTriggerExtentDp(ModulePreferences.KEY_TRIGGER_VERTICAL_DP)
            val panelScalePercent =
                ModulePreferences.coercePanelScalePercent(
                    preferences.getInt(
                        ModulePreferences.KEY_PANEL_SCALE_PERCENT,
                        ModulePreferences.DEFAULT_PANEL_SCALE_PERCENT,
                    ),
                )
            val radialRadiusPercent =
                ModulePreferences.coerceRadialRadiusPercent(
                    preferences.getInt(
                        ModulePreferences.KEY_RADIAL_RADIUS_PERCENT,
                        ModulePreferences.DEFAULT_RADIAL_RADIUS_PERCENT,
                    ),
                )
            val selectionRingWidthPercent =
                ModulePreferences.coerceSelectionRingWidthPercent(
                    preferences.getInt(
                        ModulePreferences.KEY_SELECTION_RING_WIDTH_PERCENT,
                        ModulePreferences.DEFAULT_SELECTION_RING_WIDTH_PERCENT,
                    ),
                )
            val selectionRingColorArgb =
                preferences.getInt(
                    ModulePreferences.KEY_SELECTION_RING_COLOR,
                    ModulePreferences.SELECTION_RING_COLOR_SYSTEM,
                )
            val moreButtonStyle =
                MoreButtonStyle.fromStored(
                    preferences.getInt(
                        ModulePreferences.KEY_MORE_BUTTON_STYLE,
                        MoreButtonStyle.DEFAULT.storedValue,
                    ),
                )
            val moreCustomImage = preferences.getString(ModulePreferences.KEY_MORE_CUSTOM_IMAGE, "") ?: ""
            val moreCustomScalePercent =
                ModulePreferences.coerceMoreCustomScalePercent(
                    preferences.getInt(
                        ModulePreferences.KEY_MORE_CUSTOM_SCALE_PERCENT,
                        ModulePreferences.DEFAULT_MORE_CUSTOM_SCALE_PERCENT,
                    ),
                )
            val moreCustomCornerPercent =
                ModulePreferences.coerceMoreCustomCornerPercent(
                    preferences.getInt(
                        ModulePreferences.KEY_MORE_CUSTOM_CORNER_PERCENT,
                        ModulePreferences.DEFAULT_MORE_CUSTOM_CORNER_PERCENT,
                    ),
                )
            val moreCustomAlphaPercent =
                ModulePreferences.coerceMoreCustomAlphaPercent(
                    preferences.getInt(
                        ModulePreferences.KEY_MORE_CUSTOM_ALPHA_PERCENT,
                        ModulePreferences.DEFAULT_MORE_CUSTOM_ALPHA_PERCENT,
                    ),
                )
            val morePreviewPinned =
                preferences.getBoolean(
                    ModulePreferences.KEY_MORE_PREVIEW_PINNED,
                    ModulePreferences.DEFAULT_MORE_PREVIEW_PINNED,
                )
            val morePanelWidthPercent =
                ModulePreferences.coerceMorePanelWidthPercent(
                    preferences.getInt(
                        ModulePreferences.KEY_MORE_PANEL_WIDTH_PERCENT,
                        ModulePreferences.DEFAULT_MORE_PANEL_WIDTH_PERCENT,
                    ),
                )
            val morePanelHeightPercent =
                ModulePreferences.coerceMorePanelHeightPercent(
                    preferences.getInt(
                        ModulePreferences.KEY_MORE_PANEL_HEIGHT_PERCENT,
                        ModulePreferences.DEFAULT_MORE_PANEL_HEIGHT_PERCENT,
                    ),
                )
            val morePanelCornerRadiusDp =
                ModulePreferences.coerceMorePanelCornerRadiusDp(
                    preferences.getInt(
                        ModulePreferences.KEY_MORE_PANEL_CORNER_RADIUS_DP,
                        ModulePreferences.DEFAULT_MORE_PANEL_CORNER_RADIUS_DP,
                    ),
                )
            val morePanelOffsetXDp =
                ModulePreferences.coerceMorePanelOffsetXDp(
                    preferences.getInt(
                        ModulePreferences.KEY_MORE_PANEL_OFFSET_X_DP,
                        ModulePreferences.DEFAULT_MORE_PANEL_OFFSET_X_DP,
                    ),
                )
            val morePanelOffsetYDp =
                ModulePreferences.coerceMorePanelOffsetYDp(
                    preferences.getInt(
                        ModulePreferences.KEY_MORE_PANEL_OFFSET_Y_DP,
                        ModulePreferences.DEFAULT_MORE_PANEL_OFFSET_Y_DP,
                    ),
                )
            val outsideTapCloseMode =
                OutsideTapCloseMode.fromStoredValue(
                    preferences.getInt(
                        ModulePreferences.KEY_OUTSIDE_TAP_CLOSE_MODE,
                        ModulePreferences.DEFAULT_OUTSIDE_TAP_CLOSE_MODE.storedValue,
                    ),
                )
            val outsideTapAction =
                OutsideTapAction.fromStoredValue(
                    preferences.getInt(
                        ModulePreferences.KEY_OUTSIDE_TAP_ACTION,
                        ModulePreferences.DEFAULT_OUTSIDE_TAP_ACTION.storedValue,
                    ),
                )
            // @author bomo 六个手势位（含旧双档迁移）整体搬到 WindowGestureRead.kt 读取。
            val gestures = readWindowGestures(preferences, outsideTapCloseMode, outsideTapAction)
            val windowGestureOutsideSingle = gestures.outsideSingle
            val windowGestureOutsideDouble = gestures.outsideDouble
            val windowGestureHandleSingle = gestures.handleSingle
            val windowGestureHandleDouble = gestures.handleDouble
            val windowGestureZoomHandleSingle = gestures.zoomHandleSingle
            val windowGestureZoomHandleDouble = gestures.zoomHandleDouble
            val windowGestureZoomHandleLong = gestures.zoomHandleLong
            val windowGestureZoomHandleSwipeUp = gestures.zoomHandleSwipeUp
            val fillOuterWithRecent =
                preferences.getBoolean(
                    ModulePreferences.KEY_FILL_OUTER_WITH_RECENT,
                    ModulePreferences.DEFAULT_FILL_OUTER_WITH_RECENT,
                )
            val hoverTimeoutMs =
                ModulePreferences.coerceHoverTimeoutMs(
                    preferences.getInt(
                        ModulePreferences.KEY_HOVER_TIMEOUT_MS,
                        ModulePreferences.DEFAULT_HOVER_TIMEOUT_MS,
                    ),
                )
            val innerSpinDampingPercent =
                ModulePreferences.coerceInnerSpinDampingPercent(
                    preferences.getInt(
                        ModulePreferences.KEY_INNER_SPIN_DAMPING_PERCENT,
                        ModulePreferences.DEFAULT_INNER_SPIN_DAMPING_PERCENT,
                    ),
                )
            val innerSpinDepthEffect =
                preferences.getBoolean(
                    ModulePreferences.KEY_INNER_SPIN_DEPTH_EFFECT,
                    ModulePreferences.DEFAULT_INNER_SPIN_DEPTH_EFFECT,
                )
            val hoverDismissTimeoutMs =
                ModulePreferences.coerceHoverDismissTimeoutMs(
                    preferences.getInt(
                        ModulePreferences.KEY_HOVER_DISMISS_TIMEOUT_MS,
                        ModulePreferences.DEFAULT_HOVER_DISMISS_TIMEOUT_MS,
                    ),
                )
            // @author bomo 大类总闸的升级推导见 [CategoryGates]：老版本没有这四个键，
            // 直接取默认 true 会让「用户其实只开了某一子项」的大类被强行打开，
            // 直接取 false 又会把正在用的功能整块关掉。所以「键不存在」时按子项推导。
            val gates =
                CategoryGates.read(
                    contains = preferences::contains,
                    value = { key -> preferences.getBoolean(key, true) },
                    radialFallback = leftEnabled || rightEnabled,
                    systemFallback =
                        outsideTapCloseMode != OutsideTapCloseMode.Disabled ||
                            outsideTapAction != OutsideTapAction.Default,
                )
            val categoryRadialEnabled = gates.radial
            val categoryZoomEnabled = gates.zoom
            val categoryNotifyEnabled = gates.notify
            val categorySystemEnabled = gates.system
            val zoomSwitches = ZoomSwitches.read(preferences)
            val systemSwitches = SystemSwitches.read(preferences)
            val zoomMaxWindows = zoomSwitches.maxWindows
            val cascadeStepDp = zoomSwitches.cascadeStepDp
            val zoomAllowAnyApp = zoomSwitches.allowAnyApp
            val edgeDragFullScreen = zoomSwitches.edgeDragFullScreen
            val parallelZoomEnabled = zoomSwitches.parallelZoom
            val navHandleImmersive = systemSwitches.navHandleImmersive
            val recentsClearOnBoot = systemSwitches.recentsClearOnBoot
            val keyguardSlide = systemSwitches.keyguardSlide
            val sidebarPause = SidebarPauseSettings.read(preferences)
            val zoomLaunchNotice = zoomSwitches.zoomLaunchNotice
            val zoomLaunchControlCenter = zoomSwitches.zoomLaunchControlCenter
            val zoomLaunchInterApp = zoomSwitches.zoomLaunchInterApp
            val showSystemGestures = zoomSwitches.showSystemGestures
            val zoomLandscapeSide =
                ModulePreferences.coerceZoomLandscapeSide(
                    preferences.getInt(
                        ModulePreferences.KEY_ZOOM_LANDSCAPE_SIDE,
                        ModulePreferences.DEFAULT_ZOOM_LANDSCAPE_SIDE,
                    ),
                )
            val floatHandleMax =
                ModulePreferences.coerceFloatHandleMax(
                    preferences.getInt(
                        ModulePreferences.KEY_FLOAT_HANDLE_MAX,
                        ModulePreferences.DEFAULT_FLOAT_HANDLE_MAX,
                    ),
                )
            val statusScrollExcluded =
                (preferences.getString(ModulePreferences.KEY_STATUS_SCROLL_EXCLUDED, "") ?: "")
                    .split(SEPARATOR)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
            val pinsSaved = preferences.contains(ModulePreferences.KEY_CORNER_PINS)
            val innerPinsSaved = preferences.contains(ModulePreferences.KEY_CORNER_INNER_PINS)
            val pins =
                if (pinsSaved) {
                    decodePinnedComponents(
                        preferences.getString(ModulePreferences.KEY_CORNER_PINS, "") ?: "",
                    )
                } else {
                    emptyList()
                }
            val perSidePinsEnabled =
                preferences.getBoolean(
                    ModulePreferences.KEY_PER_SIDE_PINS,
                    ModulePreferences.DEFAULT_PER_SIDE_PINS,
                )
            val leftPinned =
                readSidePins(
                    preferences,
                    ModulePreferences.KEY_CORNER_PINS_LEFT,
                    ModulePreferences.KEY_CORNER_INNER_PINS_LEFT,
                )
            val rightPinned =
                readSidePins(
                    preferences,
                    ModulePreferences.KEY_CORNER_PINS_RIGHT,
                    ModulePreferences.KEY_CORNER_INNER_PINS_RIGHT,
                )
            return ModuleSettingsSnapshot(
                enabled = enabled,
                innerPinsSaved = innerPinsSaved,
                innerPinnedComponents =
                    if (innerPinsSaved) {
                        decodeComponents(
                            preferences.getString(ModulePreferences.KEY_CORNER_INNER_PINS, "") ?: "",
                        )
                    } else {
                        emptyList()
                    },
                perSidePinsEnabled = perSidePinsEnabled,
                leftPinned = leftPinned,
                rightPinned = rightPinned,
                leftCornerEnabled = leftEnabled,
                rightCornerEnabled = rightEnabled,
                cornerTriggerRangeDp = cornerTriggerRangeDp,
                triggerShape = triggerShape,
                triggerHorizontalDp = triggerHorizontalDp,
                triggerVerticalDp = triggerVerticalDp,
                panelScalePercent = panelScalePercent,
                radialRadiusPercent = radialRadiusPercent,
                selectionRingWidthPercent = selectionRingWidthPercent,
                selectionRingColorArgb = selectionRingColorArgb,
                moreButtonStyle = moreButtonStyle,
                moreCustomImage = moreCustomImage,
                moreCustomScalePercent = moreCustomScalePercent,
                moreCustomCornerPercent = moreCustomCornerPercent,
                moreCustomAlphaPercent = moreCustomAlphaPercent,
                morePreviewPinned = morePreviewPinned,
                morePanelWidthPercent = morePanelWidthPercent,
                morePanelHeightPercent = morePanelHeightPercent,
                morePanelCornerRadiusDp = morePanelCornerRadiusDp,
                morePanelOffsetXDp = morePanelOffsetXDp,
                morePanelOffsetYDp = morePanelOffsetYDp,
                pinsSaved = pinsSaved,
                pinnedComponents = pins,
                outsideTapCloseMode = outsideTapCloseMode,
            outsideTapAction = outsideTapAction,
                windowGestureOutsideSingle = windowGestureOutsideSingle,
                windowGestureOutsideDouble = windowGestureOutsideDouble,
                closeIncludesMini = preferences.getBoolean(
                    ModulePreferences.KEY_CLOSE_INCLUDES_MINI, ModulePreferences.DEFAULT_CLOSE_INCLUDES_MINI,
                ),
                windowGestureHandleSingle = windowGestureHandleSingle,
                windowGestureHandleDouble = windowGestureHandleDouble,
                windowGestureZoomHandleSingle = windowGestureZoomHandleSingle,
                windowGestureZoomHandleDouble = windowGestureZoomHandleDouble,
                windowGestureZoomHandleLong = windowGestureZoomHandleLong,
                windowGestureZoomHandleSwipeUp = windowGestureZoomHandleSwipeUp,
                debugGestureTrace = preferences.getBoolean(
                    ModulePreferences.KEY_DEBUG_GESTURE_TRACE, ModulePreferences.DEFAULT_DEBUG_GESTURE_TRACE,
                ),
                fillOuterWithRecent = fillOuterWithRecent,
                pauseInLandscape = preferences.getBoolean(
                    ModulePreferences.KEY_PAUSE_IN_LANDSCAPE, ModulePreferences.DEFAULT_PAUSE_IN_LANDSCAPE,
                ),
                pauseInGameMode = preferences.getBoolean(
                    ModulePreferences.KEY_PAUSE_IN_GAME_MODE, ModulePreferences.DEFAULT_PAUSE_IN_GAME_MODE,
                ),
                hoverTimeoutMs = hoverTimeoutMs,
                innerSpinDampingPercent = innerSpinDampingPercent,
                innerSpinDepthEffect = innerSpinDepthEffect,
                hoverDismissTimeoutMs = hoverDismissTimeoutMs,
                categoryRadialEnabled = categoryRadialEnabled,
                categoryZoomEnabled = categoryZoomEnabled,
                categoryNotifyEnabled = categoryNotifyEnabled,
                categorySystemEnabled = categorySystemEnabled,
                zoomMaxWindows = zoomMaxWindows,
                cascadeStepDp = cascadeStepDp,
                zoomAllowAnyApp = zoomAllowAnyApp,
                edgeDragFullScreen = edgeDragFullScreen,
                parallelZoomEnabled = parallelZoomEnabled,
                showSystemGestures = showSystemGestures,
                navHandleImmersive = navHandleImmersive,
                recentsClearOnBoot = recentsClearOnBoot,
                keyguardSlide = keyguardSlide,
                sidebarPause = sidebarPause,
                bubbleV4 = BubbleV4Settings.readFrom(preferences),
                zoomLaunchNotice = zoomLaunchNotice,
                zoomLaunchControlCenter = zoomLaunchControlCenter,
                zoomLaunchInterApp = zoomLaunchInterApp,
                zoomLandscapeSide = zoomLandscapeSide,
                floatHandleMax = floatHandleMax,
                statusScrollEnabled =
                    preferences.getBoolean(
                        ModulePreferences.KEY_STATUS_SCROLL_ENABLED,
                        ModulePreferences.DEFAULT_STATUS_SCROLL_ENABLED,
                    ),
                statusScrollRounds =
                    ModulePreferences.coerceStatusScrollRounds(
                        preferences.getInt(
                            ModulePreferences.KEY_STATUS_SCROLL_ROUNDS,
                            ModulePreferences.DEFAULT_STATUS_SCROLL_ROUNDS,
                        ),
                    ),
                statusScrollSpeed =
                    ModulePreferences.coerceStatusScrollSpeed(
                        preferences.getInt(
                            ModulePreferences.KEY_STATUS_SCROLL_SPEED,
                            ModulePreferences.DEFAULT_STATUS_SCROLL_SPEED,
                        ),
                    ),
                statusScrollPosition =
                    ModulePreferences.coerceStatusScrollPosition(
                        preferences.getInt(
                            ModulePreferences.KEY_STATUS_SCROLL_POSITION,
                            ModulePreferences.DEFAULT_STATUS_SCROLL_POSITION,
                        ),
                    ),
                statusScrollFontDp =
                    ModulePreferences.coerceStatusScrollFontDp(
                        preferences.getInt(
                            ModulePreferences.KEY_STATUS_SCROLL_FONT_DP,
                            ModulePreferences.DEFAULT_STATUS_SCROLL_FONT_DP,
                        ),
                    ),
                statusScrollExcluded = statusScrollExcluded,
                headsUpSilenced =
                    preferences.getBoolean(
                        ModulePreferences.KEY_HEADS_UP_SILENCED,
                        ModulePreferences.DEFAULT_HEADS_UP_SILENCED,
                    ),
                headsUpOnlyListed =
                    preferences.getBoolean(
                        ModulePreferences.KEY_HEADS_UP_ONLY_LISTED,
                        ModulePreferences.DEFAULT_HEADS_UP_ONLY_LISTED,
                    ),
                headsUpSilencePackages =
                    (preferences.getString(ModulePreferences.KEY_HEADS_UP_PACKAGES, "") ?: "")
                        .split(SEPARATOR)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct(),
                miniLongPressMute =
                    preferences.getBoolean(
                        ModulePreferences.KEY_ZOOM_MIN_LONG_PRESS_MUTE,
                        ModulePreferences.DEFAULT_ZOOM_MIN_LONG_PRESS_MUTE,
                    ),
                miniLongPressPause =
                    preferences.getBoolean(
                        ModulePreferences.KEY_ZOOM_MIN_LONG_PRESS_PAUSE,
                        ModulePreferences.DEFAULT_ZOOM_MIN_LONG_PRESS_PAUSE,
                    ),
                floatStripLongPressMute = preferences.getBoolean(
                    ModulePreferences.KEY_ZOOM_FLOAT_STRIP_LONG_PRESS_MUTE,
                    ModulePreferences.DEFAULT_ZOOM_FLOAT_STRIP_LONG_PRESS_MUTE,
                ),
                floatStripLongPressPause = preferences.getBoolean(
                    ModulePreferences.KEY_ZOOM_FLOAT_STRIP_LONG_PRESS_PAUSE,
                    ModulePreferences.DEFAULT_ZOOM_FLOAT_STRIP_LONG_PRESS_PAUSE,
                ),
                autoDockEnabled =
                    preferences.getBoolean(
                        ModulePreferences.KEY_AUTO_DOCK_ENABLED,
                        ModulePreferences.DEFAULT_AUTO_DOCK_ENABLED,
                    ),
                autoDockPackages =
                    (preferences.getString(ModulePreferences.KEY_AUTO_DOCK_PACKAGES, "") ?: "")
                        .split(SEPARATOR)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct(),
                dragUnlockEnabled =
                    preferences.getBoolean(
                        ModulePreferences.KEY_DRAG_UNLOCK_ENABLED,
                        ModulePreferences.DEFAULT_DRAG_UNLOCK_ENABLED,
                    ),
                dragUnlockPackages =
                    (preferences.getString(ModulePreferences.KEY_DRAG_UNLOCK_PACKAGES, "") ?: "")
                        .split(SEPARATOR)
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct(),
                recentsHideMini =
                    preferences.getBoolean(
                        ModulePreferences.KEY_RECENTS_HIDE_MINI,
                        ModulePreferences.DEFAULT_RECENTS_HIDE_MINI,
                    ),
                sideSwipeEnabled =
                    preferences.getBoolean(
                        ModulePreferences.KEY_SIDE_SWIPE_ENABLED,
                        ModulePreferences.DEFAULT_SIDE_SWIPE_ENABLED,
                    ),
                sideSwipeMode =
                    ModulePreferences.coerceSideSwipeMode(
                        preferences.getInt(
                            ModulePreferences.KEY_SIDE_SWIPE_MODE,
                            ModulePreferences.DEFAULT_SIDE_SWIPE_MODE,
                        ),
                    ),
                sideSwipeDistanceDp =
                    ModulePreferences.coerceSideSwipeDistanceDp(
                        preferences.getInt(
                            ModulePreferences.KEY_SIDE_SWIPE_DISTANCE_DP,
                            ModulePreferences.DEFAULT_SIDE_SWIPE_DISTANCE_DP,
                        ),
                    ),
                gameSilenceExtras =
                    preferences.getBoolean(
                        ModulePreferences.KEY_GAME_SILENCE_EXTRAS,
                        ModulePreferences.DEFAULT_GAME_SILENCE_EXTRAS,
                    ),
                gameSilenceBubble =
                    preferences.getBoolean(
                        ModulePreferences.KEY_GAME_SILENCE_BUBBLE,
                        ModulePreferences.DEFAULT_GAME_SILENCE_BUBBLE,
                    ),
                gameSilenceSuggestion =
                    preferences.getBoolean(
                        ModulePreferences.KEY_GAME_SILENCE_SUGGESTION,
                        ModulePreferences.DEFAULT_GAME_SILENCE_SUGGESTION,
                    ),
                gameSilenceAicy =
                    preferences.getBoolean(
                        ModulePreferences.KEY_GAME_SILENCE_AICY,
                        ModulePreferences.DEFAULT_GAME_SILENCE_AICY,
                    ),
                softRebootEnabled =
                    preferences.getBoolean(
                        ModulePreferences.KEY_SOFT_REBOOT_ENABLED,
                        ModulePreferences.DEFAULT_SOFT_REBOOT_ENABLED,
                    ),
                softRebootRequest =
                    preferences.getLong(
                        ModulePreferences.KEY_SOFT_REBOOT_REQUEST,
                        ModulePreferences.DEFAULT_SOFT_REBOOT_REQUEST,
                    ),
                payEnabled =
                    preferences.getBoolean(
                        ModulePreferences.KEY_PAY_ENABLED,
                        ModulePreferences.DEFAULT_PAY_ENABLED,
                    ),
                payWechatPaycode =
                    preferences.getBoolean(
                        ModulePreferences.KEY_PAY_WECHAT_PAYCODE,
                        ModulePreferences.DEFAULT_PAY_ACTION_ENABLED,
                    ),
                payWechatScan =
                    preferences.getBoolean(
                        ModulePreferences.KEY_PAY_WECHAT_SCAN,
                        ModulePreferences.DEFAULT_PAY_ACTION_ENABLED,
                    ),
                payAlipayPaycode =
                    preferences.getBoolean(
                        ModulePreferences.KEY_PAY_ALIPAY_PAYCODE,
                        ModulePreferences.DEFAULT_PAY_ACTION_ENABLED,
                    ),
                payAlipayScan =
                    preferences.getBoolean(
                        ModulePreferences.KEY_PAY_ALIPAY_SCAN,
                        ModulePreferences.DEFAULT_PAY_ACTION_ENABLED,
                    ),
                bubbleEnabled =
                    preferences.getBoolean(
                        ModulePreferences.KEY_BUBBLE_ENABLED,
                        ModulePreferences.DEFAULT_BUBBLE_ENABLED,
                    ),
                bubblePackages = (preferences.getString(ModulePreferences.KEY_BUBBLE_PACKAGES, "") ?: "").split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                bubbleTimeoutSeconds =
                    ModulePreferences.coerceBubbleTimeoutSeconds(
                        preferences.getInt(
                            ModulePreferences.KEY_BUBBLE_TIMEOUT_SECONDS,
                            ModulePreferences.DEFAULT_BUBBLE_TIMEOUT_SECONDS,
                        ),
                    ),
                bubbleTimeoutAction =
                    BubbleTimeoutAction.coerce(
                        if (preferences.contains(ModulePreferences.KEY_BUBBLE_TIMEOUT_ACTION)) {
                            preferences.getInt(
                                ModulePreferences.KEY_BUBBLE_TIMEOUT_ACTION,
                                ModulePreferences.DEFAULT_BUBBLE_TIMEOUT_ACTION,
                            )
                        } else if (
                            preferences.getBoolean(ModulePreferences.KEY_BUBBLE_DISMISS_ON_TIMEOUT, false)
                        ) {
                            // P3-C5 首版只有「变暗 / 消失」两态：老键为 true 的等价于「直接消失」。
                            BubbleTimeoutAction.DISMISS
                        } else {
                            ModulePreferences.DEFAULT_BUBBLE_TIMEOUT_ACTION
                        },
                    ),
                bubblePreviewEnabled =
                    preferences.getBoolean(
                        ModulePreferences.KEY_BUBBLE_PREVIEW_ENABLED,
                        ModulePreferences.DEFAULT_BUBBLE_PREVIEW_ENABLED,
                    ),
                bubbleMaxExpanded =
                    ModulePreferences.coerceBubbleMaxExpanded(
                        preferences.getInt(
                            ModulePreferences.KEY_BUBBLE_MAX_EXPANDED,
                            ModulePreferences.DEFAULT_BUBBLE_MAX_EXPANDED,
                        ),
                    ),
                contactBarEnabled =
                    preferences.getBoolean(
                        ModulePreferences.KEY_CONTACT_BAR_ENABLED,
                        ModulePreferences.DEFAULT_CONTACT_BAR_ENABLED,
                    ),
                contactBarPackages = (preferences.getString(ModulePreferences.KEY_CONTACT_BAR_PACKAGES, "") ?: "").split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                contactBarShape = preferences.getString(ModulePreferences.KEY_CONTACT_BAR_SHAPE, ModulePreferences.DEFAULT_CONTACT_BAR_SHAPE)?.takeIf { it in ModulePreferences.CONTACT_BAR_SHAPES } ?: ModulePreferences.DEFAULT_CONTACT_BAR_SHAPE,
                contactBarCornerDp = (preferences.getInt(ModulePreferences.KEY_CONTACT_BAR_CORNER_DP, ModulePreferences.DEFAULT_CONTACT_BAR_CORNER_DP)).coerceIn(0, 28),
                contactBarOpenInWindow = preferences.getBoolean(ModulePreferences.KEY_CONTACT_BAR_OPEN_IN_WINDOW, ModulePreferences.DEFAULT_CONTACT_BAR_OPEN_IN_WINDOW),
                contactBarKeepAfterOpen = preferences.getBoolean(ModulePreferences.KEY_CONTACT_BAR_KEEP_AFTER_OPEN, ModulePreferences.DEFAULT_CONTACT_BAR_KEEP_AFTER_OPEN),
                contactBarAutoHideMs = preferences.getLong(ModulePreferences.KEY_CONTACT_BAR_AUTOHIDE_MS, ModulePreferences.DEFAULT_CONTACT_BAR_AUTOHIDE_MS).coerceIn(0L, 120_000L),
                suggestionEnabled =
                    preferences.getBoolean(
                        ModulePreferences.KEY_SUGGESTION_ENABLED, ModulePreferences.DEFAULT_SUGGESTION_ENABLED,
                    ),
                suggestionTorch = child(ModulePreferences.KEY_SUGGESTION_TORCH),
                suggestionMusic = child(ModulePreferences.KEY_SUGGESTION_MUSIC),
                suggestionInstall = child(ModulePreferences.KEY_SUGGESTION_INSTALL),
                suggestionClipboard = child(ModulePreferences.KEY_SUGGESTION_CLIPBOARD),
            )
        }

        fun encodePinnedComponents(components: List<ComponentName>): String =
            encodeComponents(components, ModulePreferences.MAX_PINNED_APPS)

        fun encodeComponents(components: List<ComponentName>, limit: Int): String =
            components
                .asSequence()
                .distinct()
                .take(limit)
                .joinToString("\n", transform = ComponentName::flattenToString)

        fun decodeComponents(value: String): List<ComponentName> =
            PinnedComponentCodec
                .decodeRaw(value, Int.MAX_VALUE)
                .asSequence()
                .mapNotNull(ComponentName::unflattenFromString)
                .toList()

        fun decodePinnedComponents(value: String): List<ComponentName> =
            PinnedComponentCodec
                .decodeRaw(value)
                .asSequence()
                .mapNotNull(ComponentName::unflattenFromString)
                .toList()

        /** @author bomo 读一个角落的两份列表；「键存在即已保存」，与全局 pinsSaved 语义一致。 */
        private fun readSidePins(
            preferences: SharedPreferences,
            outerKey: String,
            innerKey: String,
        ): SidePinnedApps {
            val outerSaved = preferences.contains(outerKey)
            val innerSaved = preferences.contains(innerKey)
            return SidePinnedApps(
                outerSaved = outerSaved,
                outer =
                    if (outerSaved) {
                        decodePinnedComponents(preferences.getString(outerKey, "") ?: "")
                    } else {
                        emptyList()
                    },
                innerSaved = innerSaved,
                inner =
                    if (innerSaved) {
                        decodeComponents(preferences.getString(innerKey, "") ?: "")
                    } else {
                        emptyList()
                    },
            )
        }
    }
}
