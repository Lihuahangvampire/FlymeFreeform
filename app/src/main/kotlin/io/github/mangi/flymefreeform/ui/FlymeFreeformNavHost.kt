package io.github.mangi.flymefreeform.ui

import android.content.ComponentName
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.flymefreeform.config.ModuleCategory
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.SidebarPauseSettings
import io.github.mangi.flymefreeform.config.MoreButtonStyle
import io.github.mangi.flymefreeform.config.WindowGestureAction
import io.github.mangi.flymefreeform.config.SuggestionKind
import io.github.mangi.flymefreeform.config.TriggerShape
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.appearance.AppAccent
import io.github.mangi.flymefreeform.ui.appearance.AppAppearance
import io.github.mangi.flymefreeform.ui.appearance.AppLanguage
import io.github.mangi.flymefreeform.ui.appearance.AppThemeMode
import io.github.mangi.flymefreeform.ui.nav.AppRoute
import io.github.suqi8.coui.kmp.nav.core.NavDisplay
import io.github.suqi8.coui.kmp.nav.core.rememberNavBackStack

/*
 * @author bomo COUI 17 重写：导航换成 coui-nav 的 NavDisplay + rememberNavBackStack，
 * 路由是 @Serializable 的 AppRoute；返回（含系统返回手势）统一走 backStack.removeLastOrNull()。
 * 页面栈状态由这里持有，ControlScreen 整块离开组合也不会丢底栏分类。
 */
@Composable
internal fun FlymeFreeformNavHost(
    state: FrameworkConnectionState,
    apps: List<InstalledLauncherApp>,
    onModuleEnabledChange: (Boolean) -> Unit,
    onLeftCornerEnabledChange: (Boolean) -> Unit,
    onRightCornerEnabledChange: (Boolean) -> Unit,
    onCornerTriggerRangeChange: (Int) -> Unit,
    /** @author bomo 触发热区形状（扇形 / 三角形）变更。 */
    onTriggerShapeChange: (TriggerShape) -> Unit,
    /** @author bomo 三角形热区横向长度变更（沿屏幕底边）。 */
    onTriggerHorizontalDpChange: (Int) -> Unit,
    /** @author bomo 三角形热区纵向高度变更（沿屏幕侧边）。 */
    onTriggerVerticalDpChange: (Int) -> Unit,
    /** @author bomo 「全部」面板缩放百分比变更。 */
    onPanelScaleChange: (Int) -> Unit,
    /** @author bomo 自绘「更多」面板自定义几何变更（宽/高百分比 + 圆角 + 偏移）。 */
    onMorePanelGeometryChange: (
        widthPercent: Int,
        heightPercent: Int,
        cornerRadiusDp: Int,
        offsetXDp: Int,
        offsetYDp: Int,
    ) -> Unit,
    /** @author bomo 扇形外圈 / 内圈半径缩放百分比变更。 */
    onRadialRadiusChange: (Int) -> Unit,
    /** @author bomo 扇形选中圈描边厚度缩放百分比变更。 */
    onSelectionRingWidthChange: (Int) -> Unit,
    /** @author bomo 扇形选中圈颜色（ARGB）变更。 */
    onSelectionRingColorChange: (Int) -> Unit,
    /** @author bomo 「更多」槽呈现方式（四档）变更。 */
    onMoreButtonStyleChange: (MoreButtonStyle) -> Unit,
    /** @author bomo 自定义「更多」素材（Base64 PNG；空串 = 清除）变更。 */
    onMoreCustomImageChange: (String) -> Unit,
    /** @author bomo 自定义素材缩放 / 圆角 / 不透明度（百分比）变更。 */
    onMoreCustomTuningChange: (Int, Int, Int) -> Unit,
    /** @author bomo 扇形预览是否固定在页面顶部（App 侧观感开关）。 */
    onMorePreviewPinChange: (Boolean) -> Unit,
    /** @author bomo 扇形悬停超时（毫秒；0 = 禁用）变更。 */
    onHoverTimeoutChange: (Int) -> Unit,
    /** @author bomo 内圈惯性转动阻尼系数（百分比）变更。 */
    onInnerSpinDampingChange: (Int) -> Unit,
    /** @author bomo 内圈转动立体感开关变更。 */
    onInnerSpinDepthEffectChange: (Boolean) -> Unit,
    /** @author bomo 悬停消失超时（毫秒；0 = 不自动消失）变更。 */
    onHoverDismissTimeoutChange: (Int) -> Unit,
    /** @author bomo 手势位模型：窗外单击 / 双击各绑一个功能（2026-12-19）。 */
    onWindowGestureOutsideSingleChange: (WindowGestureAction) -> Unit,
    onWindowGestureOutsideDoubleChange: (WindowGestureAction) -> Unit,
    /** @author bomo 小白条单击 / 双击各绑一个功能（2026-12-19）。 */
    onWindowGestureHandleSingleChange: (WindowGestureAction) -> Unit,
    onWindowGestureHandleDoubleChange: (WindowGestureAction) -> Unit,
    /** @author bomo 小窗自己那条底部小白条（2026-12-19）。 */
    onWindowGestureZoomHandleSingleChange: (WindowGestureAction) -> Unit,
    onWindowGestureZoomHandleDoubleChange: (WindowGestureAction) -> Unit,
    /** @author bomo 浮窗底部长按（系统该位为空，2026-12-19）。 */
    onWindowGestureZoomHandleLongChange: (WindowGestureAction) -> Unit,
    /** @author bomo 浮窗底部上滑（系统这一位原本是退后台，2026-12-19 改为可配、默认关闭小窗）。 */
    onWindowGestureZoomHandleSwipeUpChange: (WindowGestureAction) -> Unit,
    onCloseIncludesMiniChange: (Boolean) -> Unit,
    /** @author bomo 长按迷你窗静音（小窗域）。 */
    onMiniLongPressActionChange: (String) -> Unit,
    onFloatStripLongPressActionChange: (String) -> Unit,
    /** @author bomo 小窗域：自动贴边。 */
    onAutoDockEnabledChange: (Boolean) -> Unit,
    onAutoDockPackagesChange: (List<String>) -> Unit,
    /** @author bomo 小窗数量上限（0 = 跟随系统）。 */
    onZoomMaxWindowsChange: (Int) -> Unit,
    /** @author bomo 叠放错开幅度（dp，0 = 跟随推荐）。 */
    onCascadeStepDpChange: (Int) -> Unit,
    /** @author bomo 解除应用准入限制。 */
    onZoomAllowAnyAppChange: (Boolean) -> Unit,
    /** @author bomo 边缘拖动变全屏。 */
    onEdgeDragFullScreenChange: (Boolean) -> Unit,
    /** @author bomo 小窗手势卡片里系统默认手势只读行的显示开关。 */
    onShowSystemGesturesChange: (Boolean) -> Unit,
    /** @author bomo 平行小窗（应用停在全屏二级页时另开主界面小窗）。 */
    onParallelZoomChange: (Boolean) -> Unit,
    /** @author bomo 横条沉浸（空闲时不绘制底部手势条）。 */
    onNavHandleImmersiveChange: (Boolean) -> Unit,
    /** @author bomo 系统域：重启后清空最近任务。 */
    onRecentsClearOnBootChange: (Boolean) -> Unit,
    /** @author bomo 系统域：多任务隐藏迷你窗卡片。 */
    onRecentsHideMiniChange: (Boolean) -> Unit,
    onSideSwipeEnabledChange: (Boolean) -> Unit,
    onSideSwipeModeChange: (Int) -> Unit,
    onSideSwipeDistanceDpChange: (Int) -> Unit,
    /** SidebarPause 移植：边缘内滑停顿呼出侧边栏 / 浮标隐藏。 */
    onSidebarPauseChange: (SidebarPauseSettings) -> Unit,
    onGameSilenceExtrasChange: (Boolean) -> Unit,
    onGameSilenceBubbleChange: (Boolean) -> Unit,
    onGameSilenceSuggestionChange: (Boolean) -> Unit,
    onGameSilenceAicyChange: (Boolean) -> Unit,
    /** @author bomo 系统域：锁屏数字键盘滑动输入。 */
    onKeyguardSlideChange: (Boolean) -> Unit,
    onSoftRebootEnabledChange: (Boolean) -> Unit,
    onSoftRebootRequest: () -> Unit,
    onPayEnabledChange: (Boolean) -> Unit,
    onPayActionChange: (String, Boolean) -> Unit,
    /** @author bomo 通用页：导入配置备份（整份快照替换）。 */
    onSettingsRestore: (ModuleSettingsSnapshot) -> Unit,
    /** @author bomo 系统域：内容拖拽白名单。 */
    onDragUnlockEnabledChange: (Boolean) -> Unit,
    onDragUnlockPackagesChange: (List<String>) -> Unit,
    /** @author bomo 轻量打开：通知 / 控制中心 / 应用间跳转。 */
    onZoomLaunchNoticeChange: (Boolean) -> Unit,
    onZoomLaunchControlCenterChange: (Boolean) -> Unit,
    onZoomLaunchInterAppChange: (Boolean) -> Unit,
    /** @author bomo 横屏小窗落点（0 跟随 / 1 左 / 2 右）。 */
    onZoomLandscapeSideChange: (Int) -> Unit,
    /** @author bomo 贴边浮标同时保留个数（0 = 跟随系统）。 */
    onFloatHandleMaxChange: (Int) -> Unit,
    /** @author bomo 通知域：状态栏滚动通知的开关 / 轮数 / 速度 / 位置 / 字号。 */
    onStatusScrollEnabledChange: (Boolean) -> Unit,
    onStatusScrollRoundsChange: (Int) -> Unit,
    onStatusScrollSpeedChange: (Int) -> Unit,
    onStatusScrollPositionChange: (Int) -> Unit,
    onStatusScrollFontDpChange: (Int) -> Unit,
    /** @author bomo 通知域：屏蔽系统悬浮横幅。 */
    onHeadsUpSilencedChange: (Boolean) -> Unit,
    /** @author bomo 通知域：屏蔽范围（全部 / 仅名单）与名单。 */
    onHeadsUpOnlyListedChange: (Boolean) -> Unit,
    onHeadsUpSilencePackagesChange: (List<String>) -> Unit,
    /** @author bomo 通知域：气泡通知（开关 / 名单 / 停留秒数 / 到点行为）。 */
    onBubbleEnabledChange: (Boolean) -> Unit,
    onBubblePackagesChange: (List<String>) -> Unit,
    onContactBarEnabledChange: (Boolean) -> Unit,
    onContactBarPackagesChange: (List<String>) -> Unit,
    onContactBarShapeChange: (String) -> Unit,
    onContactBarCornerDpChange: (Int) -> Unit,
    onContactBarOpenInWindowChange: (Boolean) -> Unit,
    onContactBarKeepAfterOpenChange: (Boolean) -> Unit,
    onContactBarAutoHideSecondsChange: (Int) -> Unit,
    onBubbleTimeoutSecondsChange: (Int) -> Unit,
    onBubbleTimeoutActionChange: (Int) -> Unit,
    onBubblePreviewEnabledChange: (Boolean) -> Unit,
    onBubbleMaxExpandedChange: (Int) -> Unit,
    /** @author bomo 通知域：即时建议（总闸 + 四类子项）。 */
    onSuggestionEnabledChange: (Boolean) -> Unit,
    onSuggestionChildChange: (SuggestionKind, Boolean) -> Unit,
    /** @author bomo 外圈固定应用未满时用最近使用补齐（开关）。 */
    onFillOuterWithRecentChange: (Boolean) -> Unit,
    onPauseInLandscapeChange: (Boolean) -> Unit,
    onPauseInGameModeChange: (Boolean) -> Unit,
    /** @author bomo 通用页：手势调试日志开关（探针，默认关）。 */
    onDebugGestureTraceChange: (Boolean) -> Unit,
    /** @author bomo 功能大类总闸变更（三级门禁第二级）。 */
    onCategoryEnabledChange: (ModuleCategory, Boolean) -> Unit,
    onRequestScopes: () -> Unit,
    onPinnedComponentsChange: (List<ComponentName>) -> Unit,
    onInnerPinnedComponentsChange: (List<ComponentName>) -> Unit,
    /** @author bomo 左右扇形分别配置应用（见 [io.github.mangi.flymefreeform.config.ModulePreferences.KEY_PER_SIDE_PINS]）。 */
    onPerSidePinsEnabledChange: (Boolean) -> Unit,
    onSidePinnedComponentsChange: (left: Boolean, List<ComponentName>) -> Unit,
    onSideInnerPinnedComponentsChange: (left: Boolean, List<ComponentName>) -> Unit,
    /** @author bomo 通用页：应用自身外观（深色模式 / 主题色）与语言。 */
    appearance: AppAppearance,
    onThemeModeChange: (AppThemeMode) -> Unit,
    onAccentChange: (AppAccent) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
) {
    // @author bomo 底栏分类存在导航层：二级页返回时 ControlScreen 会离开组合，
    // 内部 rememberSaveable 会被登记表回收，导致「从名单页返回就跳回菜单页」。
    var settingsTab by rememberSaveable { mutableIntStateOf(0) }
    val backStack = rememberNavBackStack<AppRoute>(AppRoute.Settings)
    // @author bomo 深链：system_server 长按「全部」槽 → 直接进「扇形应用」编辑页。
    // 冷启 / 已在跑（onNewIntent）都落到 PendingNavigation 的计数上，这里收到就补一次入栈。
    val radialEditorRequests by PendingNavigation.radialEditorRequests.collectAsStateWithLifecycle()
    LaunchedEffect(radialEditorRequests) {
        if (radialEditorRequests <= 0) return@LaunchedEffect
        if (backStack.lastOrNull() != AppRoute.PinnedApps) backStack.add(AppRoute.PinnedApps)
    }
    val navigateToPinnedApps: () -> Unit = { backStack.add(AppRoute.PinnedApps) }
    val navigateToAutoDockApps: () -> Unit = { backStack.add(AppRoute.AutoDockApps) }
    val navigateToHeadsUpApps: () -> Unit = { backStack.add(AppRoute.HeadsUpApps) }
    val navigateToDragUnlockApps: () -> Unit = { backStack.add(AppRoute.DragUnlockApps) }
    val navigateToBubbleApps: () -> Unit = { backStack.add(AppRoute.BubbleApps) }
    val navigateToContactBarApps: () -> Unit = { backStack.add(AppRoute.ContactBarApps) }
    val navigateToLogCenter: () -> Unit = { backStack.add(AppRoute.LogCenter) }
    val navigateToNotifBox: () -> Unit = { backStack.add(AppRoute.NotifBox) }
    val popBackStack: () -> Unit = { backStack.removeLastOrNull() }

    NavDisplay(backStack = backStack, onBack = popBackStack) {
        entry<AppRoute.Settings> {
            ControlScreen(
                state = state,
                onModuleEnabledChange = onModuleEnabledChange,
                onLeftCornerEnabledChange = onLeftCornerEnabledChange,
                onRightCornerEnabledChange = onRightCornerEnabledChange,
                onCornerTriggerRangeChange = onCornerTriggerRangeChange,
                onTriggerShapeChange = onTriggerShapeChange,
                onTriggerHorizontalDpChange = onTriggerHorizontalDpChange,
                onTriggerVerticalDpChange = onTriggerVerticalDpChange,
                onPanelScaleChange = onPanelScaleChange,
                onMorePanelGeometryChange = onMorePanelGeometryChange,
                onRadialRadiusChange = onRadialRadiusChange,
                onSelectionRingWidthChange = onSelectionRingWidthChange,
                onSelectionRingColorChange = onSelectionRingColorChange,
                onMoreButtonStyleChange = onMoreButtonStyleChange,
                onMoreCustomImageChange = onMoreCustomImageChange,
                onMoreCustomTuningChange = onMoreCustomTuningChange,
                onMorePreviewPinChange = onMorePreviewPinChange,
                onHoverTimeoutChange = onHoverTimeoutChange,
                onInnerSpinDampingChange = onInnerSpinDampingChange,
                onInnerSpinDepthEffectChange = onInnerSpinDepthEffectChange,
                onHoverDismissTimeoutChange = onHoverDismissTimeoutChange,
                onWindowGestureOutsideSingleChange = onWindowGestureOutsideSingleChange,
                onWindowGestureOutsideDoubleChange = onWindowGestureOutsideDoubleChange,
                onWindowGestureHandleSingleChange = onWindowGestureHandleSingleChange,
                onWindowGestureHandleDoubleChange = onWindowGestureHandleDoubleChange,
                onWindowGestureZoomHandleSingleChange = onWindowGestureZoomHandleSingleChange,
                onWindowGestureZoomHandleDoubleChange = onWindowGestureZoomHandleDoubleChange,
                onWindowGestureZoomHandleLongChange = onWindowGestureZoomHandleLongChange,
                onWindowGestureZoomHandleSwipeUpChange = onWindowGestureZoomHandleSwipeUpChange,
                onCloseIncludesMiniChange = onCloseIncludesMiniChange,
                onMiniLongPressActionChange = onMiniLongPressActionChange,
        onFloatStripLongPressActionChange = onFloatStripLongPressActionChange,
                onAutoDockEnabledChange = onAutoDockEnabledChange,
                onAutoDockPackagesChange = onAutoDockPackagesChange,
                onNavigateToAutoDockApps = navigateToAutoDockApps,
                onZoomMaxWindowsChange = onZoomMaxWindowsChange,
                onCascadeStepDpChange = onCascadeStepDpChange,
                onZoomAllowAnyAppChange = onZoomAllowAnyAppChange,
                onEdgeDragFullScreenChange = onEdgeDragFullScreenChange,
                onShowSystemGesturesChange = onShowSystemGesturesChange,
                onParallelZoomChange = onParallelZoomChange,
                onNavHandleImmersiveChange = onNavHandleImmersiveChange,
                onRecentsClearOnBootChange = onRecentsClearOnBootChange,
                onRecentsHideMiniChange = onRecentsHideMiniChange,
                onSideSwipeEnabledChange = onSideSwipeEnabledChange,
                onSideSwipeModeChange = onSideSwipeModeChange,
                onSideSwipeDistanceDpChange = onSideSwipeDistanceDpChange,
                onSidebarPauseChange = onSidebarPauseChange,
                onNavigateToLogCenter = navigateToLogCenter,
                onDebugGestureTraceChange = onDebugGestureTraceChange,
                onGameSilenceExtrasChange = onGameSilenceExtrasChange,
                onGameSilenceBubbleChange = onGameSilenceBubbleChange,
                onGameSilenceSuggestionChange = onGameSilenceSuggestionChange,
                onGameSilenceAicyChange = onGameSilenceAicyChange,
                onKeyguardSlideChange = onKeyguardSlideChange,
                onSoftRebootEnabledChange = onSoftRebootEnabledChange,
                onSoftRebootRequest = onSoftRebootRequest,
                onPayEnabledChange = onPayEnabledChange,
                onPayActionChange = onPayActionChange,
                onSettingsRestore = onSettingsRestore,
                onDragUnlockEnabledChange = onDragUnlockEnabledChange,
                onNavigateToDragUnlockApps = navigateToDragUnlockApps,
                onZoomLaunchNoticeChange = onZoomLaunchNoticeChange,
                onZoomLaunchControlCenterChange = onZoomLaunchControlCenterChange,
                onZoomLaunchInterAppChange = onZoomLaunchInterAppChange,
                onZoomLandscapeSideChange = onZoomLandscapeSideChange,
                onFloatHandleMaxChange = onFloatHandleMaxChange,
                onStatusScrollEnabledChange = onStatusScrollEnabledChange,
                onStatusScrollRoundsChange = onStatusScrollRoundsChange,
                onStatusScrollSpeedChange = onStatusScrollSpeedChange,
                onStatusScrollPositionChange = onStatusScrollPositionChange,
                onStatusScrollFontDpChange = onStatusScrollFontDpChange,
                onHeadsUpSilencedChange = onHeadsUpSilencedChange,
                onHeadsUpOnlyListedChange = onHeadsUpOnlyListedChange,
                onHeadsUpSilencePackagesChange = onHeadsUpSilencePackagesChange,
                onNavigateToHeadsUpApps = navigateToHeadsUpApps,
                onNavigateToNotifBox = navigateToNotifBox,
                onBubbleEnabledChange = onBubbleEnabledChange,
                onBubbleTimeoutSecondsChange = onBubbleTimeoutSecondsChange,
                onBubbleTimeoutActionChange = onBubbleTimeoutActionChange,
                onBubblePreviewEnabledChange = onBubblePreviewEnabledChange,
                onBubbleMaxExpandedChange = onBubbleMaxExpandedChange,
                onNavigateToBubbleApps = navigateToBubbleApps,
                onNavigateToContactBarApps = navigateToContactBarApps,
                onContactBarEnabledChange = onContactBarEnabledChange,
                onContactBarShapeChange = onContactBarShapeChange,
                onContactBarCornerDpChange = onContactBarCornerDpChange,
                onContactBarOpenInWindowChange = onContactBarOpenInWindowChange,
                onContactBarKeepAfterOpenChange = onContactBarKeepAfterOpenChange,
                onContactBarAutoHideSecondsChange = onContactBarAutoHideSecondsChange,
                onSuggestionEnabledChange = onSuggestionEnabledChange,
                onSuggestionChildChange = onSuggestionChildChange,
                onFillOuterWithRecentChange = onFillOuterWithRecentChange,
                onPauseInLandscapeChange = onPauseInLandscapeChange,
                onPauseInGameModeChange = onPauseInGameModeChange,
                onCategoryEnabledChange = onCategoryEnabledChange,
                onRequestScopes = onRequestScopes,
                onNavigateToPinnedApps = navigateToPinnedApps,
                appearance = appearance,
                onThemeModeChange = onThemeModeChange,
                onAccentChange = onAccentChange,
                onLanguageChange = onLanguageChange,
                selectedTab = settingsTab,
                onSelectTab = { settingsTab = it },
            )
        }

        entry<AppRoute.PinnedApps> {
            PinnedAppsScreen(
                state = state,
                apps = apps,
                onBack = popBackStack,
                onPinnedComponentsChange = onPinnedComponentsChange,
                onInnerPinnedComponentsChange = onInnerPinnedComponentsChange,
                onPerSidePinsEnabledChange = onPerSidePinsEnabledChange,
                onSidePinnedComponentsChange = onSidePinnedComponentsChange,
                onSideInnerPinnedComponentsChange = onSideInnerPinnedComponentsChange,
                initialLeftSide = PendingNavigation.requestedEditorSide ?: true,
            )
        }
        entry<AppRoute.AutoDockApps> {
            AutoDockAppsScreen(
                state = state,
                apps = apps,
                onBack = popBackStack,
                onAutoDockPackagesChange = onAutoDockPackagesChange,
            )
        }
        entry<AppRoute.DragUnlockApps> {
            DragUnlockAppsScreen(
                state = state,
                apps = apps,
                onBack = popBackStack,
                onDragUnlockPackagesChange = onDragUnlockPackagesChange,
            )
        }
        entry<AppRoute.HeadsUpApps> {
            HeadsUpAppsScreen(
                state = state,
                apps = apps,
                onBack = popBackStack,
                onHeadsUpSilencePackagesChange = onHeadsUpSilencePackagesChange,
            )
        }
        entry<AppRoute.LogCenter> { LogCenterScreen(state = state, onBack = popBackStack) }
        entry<AppRoute.NotifBox> { NotifBoxScreen(apps = apps, onBack = popBackStack) }
        entry<AppRoute.BubbleApps> {
            BubbleAppsScreen(
                state = state,
                apps = apps,
                onBack = popBackStack,
                onBubblePackagesChange = onBubblePackagesChange,
            )
        }
        entry<AppRoute.ContactBarApps> {
            ContactBarAppsScreen(
                state = state,
                apps = apps,
                onBack = popBackStack,
                onContactBarPackagesChange = onContactBarPackagesChange,
            )
        }
    }
}
