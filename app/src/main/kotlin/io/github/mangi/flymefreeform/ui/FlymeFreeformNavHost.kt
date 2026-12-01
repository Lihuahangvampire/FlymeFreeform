package io.github.mangi.flymefreeform.ui

import android.content.ComponentName
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import io.github.mangi.flymefreeform.apps.InstalledLauncherApp
import io.github.mangi.flymefreeform.config.ModuleCategory
import io.github.mangi.flymefreeform.config.OutsideTapCloseMode
import io.github.mangi.flymefreeform.config.TriggerShape
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import kotlinx.serialization.Serializable

@Serializable
internal sealed interface AppRoute : NavKey {
    @Serializable
    data object Settings : AppRoute

    @Serializable
    data object PinnedApps : AppRoute
}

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
    val backStack = rememberNavBackStack(AppRoute.Settings)
    val popBackStack = remember(backStack) {
        {
            if (backStack.size > 1) {
                backStack.removeLastOrNull()
            }
            Unit
        }
    }
    val navigateToPinnedApps = remember(backStack) {
        {
            if (backStack.lastOrNull() != AppRoute.PinnedApps) {
                backStack.add(AppRoute.PinnedApps)
            }
        }
    }

    NavDisplay(
        backStack = backStack,
        modifier = Modifier.fillMaxSize(),
        onBack = popBackStack,
        entryProvider =
            entryProvider {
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
                        onHoverTimeoutChange = onHoverTimeoutChange,
                        onInnerSpinDampingChange = onInnerSpinDampingChange,
                        onInnerSpinDepthEffectChange = onInnerSpinDepthEffectChange,
                        onHoverDismissTimeoutChange = onHoverDismissTimeoutChange,
                        onOutsideTapCloseModeChange = onOutsideTapCloseModeChange,
                        onHandleSwipeUpToMiniEnabledChange =
                            onHandleSwipeUpToMiniEnabledChange,
                        onFillOuterWithRecentChange = onFillOuterWithRecentChange,
                        onPauseInLandscapeChange = onPauseInLandscapeChange,
                        onPauseInGameModeChange = onPauseInGameModeChange,
                        onCategoryEnabledChange = onCategoryEnabledChange,
                        onRequestScopes = onRequestScopes,
                        onNavigateToPinnedApps = navigateToPinnedApps,
                    )
                }
                entry<AppRoute.PinnedApps> {
                    PinnedAppsScreen(
                        state = state,
                        apps = apps,
                        onBack = popBackStack,
                        onPinnedComponentsChange = onPinnedComponentsChange,
                        onInnerPinnedComponentsChange = onInnerPinnedComponentsChange,
                    )
                }
            },
    )
}
