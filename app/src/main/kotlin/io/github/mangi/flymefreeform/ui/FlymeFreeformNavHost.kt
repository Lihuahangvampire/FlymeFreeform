package io.github.mangi.flymefreeform.ui

import android.content.ComponentName
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.mangi.flymefreeform.ui.nav.AppPage
import io.github.mangi.flymefreeform.ui.coui.CouiOverlayController
import io.github.mangi.flymefreeform.ui.coui.CouiOverlayHost
import io.github.mangi.flymefreeform.ui.coui.LocalCouiBackdrop
import io.github.mangi.flymefreeform.ui.coui.LocalCouiOverlay
import io.github.mangi.flymefreeform.ui.coui.couiBackdropSource
import io.github.mangi.flymefreeform.ui.coui.rememberCouiBackdrop
import io.github.mangi.flymefreeform.ui.nav.PageStackHost
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.ModuleCategory
import io.github.mangi.flymefreeform.config.OutsideTapCloseMode
import io.github.mangi.flymefreeform.config.TriggerShape
import io.github.mangi.flymefreeform.config.SuggestionKind
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState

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
    onMorePanelGeometryChange: (widthPercent: Int, heightPercent: Int, cornerRadiusDp: Int, offsetXDp: Int, offsetYDp: Int) -> Unit,
    /** @author bomo 扇形外圈 / 内圈半径缩放百分比变更。 */
    onRadialRadiusChange: (Int) -> Unit,
    /** @author bomo 扇形选中圈描边厚度缩放百分比变更。 */
    onSelectionRingWidthChange: (Int) -> Unit,
    /** @author bomo 扇形选中圈颜色（ARGB）变更。 */
    onSelectionRingColorChange: (Int) -> Unit,
    /** @author bomo 扇形悬停超时（毫秒；0 = 禁用）变更。 */
    onHoverTimeoutChange: (Int) -> Unit,
    /** @author bomo 内圈惯性转动阻尼系数（百分比）变更。 */
    onInnerSpinDampingChange: (Int) -> Unit,
    /** @author bomo 内圈转动立体感开关变更。 */
    onInnerSpinDepthEffectChange: (Boolean) -> Unit,
    /** @author bomo 悬停消失超时（毫秒；0 = 不自动消失）变更。 */
    onHoverDismissTimeoutChange: (Int) -> Unit,
    onOutsideTapCloseModeChange: (OutsideTapCloseMode) -> Unit,
    onHandleSwipeUpToMiniEnabledChange: (Boolean) -> Unit,
    /** @author bomo 长按迷你窗静音（小窗域）。 */
    onMiniLongPressActionChange: (String) -> Unit,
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
    /** @author bomo 通知域：状态栏滚动通知的开关 / 轮数 / 速度。 */
    onStatusScrollEnabledChange: (Boolean) -> Unit,
    onStatusScrollRoundsChange: (Int) -> Unit,
    onStatusScrollSpeedChange: (Int) -> Unit,
    /** @author bomo 通知域：屏蔽系统悬浮横幅。 */
    onHeadsUpSilencedChange: (Boolean) -> Unit,
    /** @author bomo 通知域：屏蔽范围（全部 / 仅名单）与名单。 */
    onHeadsUpOnlyListedChange: (Boolean) -> Unit,
    onHeadsUpSilencePackagesChange: (List<String>) -> Unit,
    /** @author bomo 通知域：气泡通知（开关 / 名单 / 停留秒数 / 到点行为）。 */
    onBubbleEnabledChange: (Boolean) -> Unit,
    onBubblePackagesChange: (List<String>) -> Unit,
    onContactBarPackagesChange: (List<String>) -> Unit,
    onContactBarShapeChange: (String) -> Unit,
    onContactBarCornerDpChange: (Int) -> Unit,
    onContactBarOpenInWindowChange: (Boolean) -> Unit,
    onContactBarKeepAfterOpenChange: (Boolean) -> Unit,
    onContactBarAutoHideSecondsChange: (Int) -> Unit,
    onBubbleTimeoutSecondsChange: (Int) -> Unit,
    onBubbleTimeoutActionChange: (Int) -> Unit,
    onBubblePreviewEnabledChange: (Boolean) -> Unit,
    /** @author bomo 通知域：即时建议（总闸 + 四类子项）。 */
    onSuggestionEnabledChange: (Boolean) -> Unit,
    onSuggestionChildChange: (SuggestionKind, Boolean) -> Unit,
    /** @author bomo 外圈固定应用未满时用最近使用补齐（开关）。 */
    onFillOuterWithRecentChange: (Boolean) -> Unit,
    onPauseInLandscapeChange: (Boolean) -> Unit,
    onPauseInGameModeChange: (Boolean) -> Unit,
    /** @author bomo 功能大类总闸变更（三级门禁第二级）。 */
    onCategoryEnabledChange: (ModuleCategory, Boolean) -> Unit,
    onRequestScopes: () -> Unit,
    onPinnedComponentsChange: (List<ComponentName>) -> Unit,
    onInnerPinnedComponentsChange: (List<ComponentName>) -> Unit,
) {
    // @author bomo 自管页面栈（见 PageStackHost 注释：不用 navigation3 的原因）。
    var page by rememberSaveable { mutableStateOf(AppPage.Settings) }
    // @author bomo 底栏分类存在页面栈这一层：二级页返回时 ControlScreen 会离开组合，
    // 内部 rememberSaveable 会被登记表回收，导致「从名单页返回就跳回菜单页」。
    var settingsTab by rememberSaveable { mutableIntStateOf(0) }
    val navigateToPinnedApps: () -> Unit = { page = AppPage.PinnedApps }
    val navigateToAutoDockApps: () -> Unit = { page = AppPage.AutoDockApps }
    val navigateToHeadsUpApps: () -> Unit = { page = AppPage.HeadsUpApps }
    val navigateToDragUnlockApps: () -> Unit = { page = AppPage.DragUnlockApps }
    val navigateToBubbleApps: () -> Unit = { page = AppPage.BubbleApps }
    val navigateToContactBarApps: () -> Unit = { page = AppPage.ContactBarApps }
    val navigateToLogCenter: () -> Unit = { page = AppPage.LogCenter }
    val navigateToNotifBox: () -> Unit = { page = AppPage.NotifBox }
    val popBackStack: () -> Unit = { page = AppPage.Settings }

    // @author bomo 说明气泡与下拉菜单统一画在页面根部（见 CouiOverlay.kt）。
    val overlay = remember { CouiOverlayController() }
    // @author bomo 页面内容额外录一份给浮层的玻璃材质做模糊源（见 CouiGlass.kt）。
    val backdrop = rememberCouiBackdrop()
    CompositionLocalProvider(LocalCouiOverlay provides overlay, LocalCouiBackdrop provides backdrop) {
        Box(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize().couiBackdropSource(backdrop)) {
    PageStackHost(current = page, onBack = popBackStack) { current ->
        when (current) {
            AppPage.Settings ->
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
                        onHoverTimeoutChange = onHoverTimeoutChange,
                        onInnerSpinDampingChange = onInnerSpinDampingChange,
                        onInnerSpinDepthEffectChange = onInnerSpinDepthEffectChange,
                        onHoverDismissTimeoutChange = onHoverDismissTimeoutChange,
                        onOutsideTapCloseModeChange = onOutsideTapCloseModeChange,
                        onHandleSwipeUpToMiniEnabledChange =
                            onHandleSwipeUpToMiniEnabledChange,
                        onMiniLongPressActionChange = onMiniLongPressActionChange,
                        onAutoDockEnabledChange = onAutoDockEnabledChange,
                        onAutoDockPackagesChange = onAutoDockPackagesChange,
                        onNavigateToAutoDockApps = navigateToAutoDockApps,
                        onZoomMaxWindowsChange = onZoomMaxWindowsChange,
                        onCascadeStepDpChange = onCascadeStepDpChange,
                        onZoomAllowAnyAppChange = onZoomAllowAnyAppChange,
                        onEdgeDragFullScreenChange = onEdgeDragFullScreenChange,
                        onParallelZoomChange = onParallelZoomChange,
                        onNavHandleImmersiveChange = onNavHandleImmersiveChange,
                        onRecentsClearOnBootChange = onRecentsClearOnBootChange,
                        onRecentsHideMiniChange = onRecentsHideMiniChange,
                        onSideSwipeEnabledChange = onSideSwipeEnabledChange,
                        onSideSwipeModeChange = onSideSwipeModeChange,
                        onSideSwipeDistanceDpChange = onSideSwipeDistanceDpChange,
                        onNavigateToLogCenter = navigateToLogCenter,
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
                        onHeadsUpSilencedChange = onHeadsUpSilencedChange,
                        onHeadsUpOnlyListedChange = onHeadsUpOnlyListedChange,
                        onHeadsUpSilencePackagesChange = onHeadsUpSilencePackagesChange,
                        onNavigateToHeadsUpApps = navigateToHeadsUpApps,
                        onNavigateToNotifBox = navigateToNotifBox,
                        onBubbleEnabledChange = onBubbleEnabledChange,
                        onBubbleTimeoutSecondsChange = onBubbleTimeoutSecondsChange,
                        onBubbleTimeoutActionChange = onBubbleTimeoutActionChange,
                                onBubblePreviewEnabledChange = onBubblePreviewEnabledChange,
                        onNavigateToBubbleApps = navigateToBubbleApps,
                        onNavigateToContactBarApps = navigateToContactBarApps,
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
                        selectedTab = settingsTab,
                        onSelectTab = { settingsTab = it },
                    )

            AppPage.PinnedApps ->
                PinnedAppsScreen(
                    state = state,
                    apps = apps,
                    onBack = popBackStack,
                    onPinnedComponentsChange = onPinnedComponentsChange,
                    onInnerPinnedComponentsChange = onInnerPinnedComponentsChange,
                )

            AppPage.AutoDockApps ->
                AutoDockAppsScreen(
                    state = state,
                    apps = apps,
                    onBack = popBackStack,
                    onAutoDockPackagesChange = onAutoDockPackagesChange,
                )
            AppPage.DragUnlockApps ->
                DragUnlockAppsScreen(
                    state = state,
                    apps = apps,
                    onBack = popBackStack,
                    onDragUnlockPackagesChange = onDragUnlockPackagesChange,
                )
            AppPage.HeadsUpApps ->
                HeadsUpAppsScreen(
                    state = state,
                    apps = apps,
                    onBack = popBackStack,
                    onHeadsUpSilencePackagesChange = onHeadsUpSilencePackagesChange,
                )
            AppPage.LogCenter ->
                LogCenterScreen(state = state, onBack = popBackStack)

            AppPage.NotifBox -> NotifBoxScreen(apps = apps, onBack = popBackStack)

            AppPage.BubbleApps ->
                BubbleAppsScreen(
                    state = state,
                    apps = apps,
                    onBack = popBackStack,
                    onBubblePackagesChange = onBubblePackagesChange,
                )

            AppPage.ContactBarApps ->
                ContactBarAppsScreen(
                    state = state,
                    apps = apps,
                    onBack = popBackStack,
                    onContactBarPackagesChange = onContactBarPackagesChange,
                )
        }
    }
        }
            // 浮层必须是模糊源的兄弟节点：放进模糊源里会录到自己，渲染树自引用直接崩。
            CouiOverlayHost(overlay)
        }
    }
}
