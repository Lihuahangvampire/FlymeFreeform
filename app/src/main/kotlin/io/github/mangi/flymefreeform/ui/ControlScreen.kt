package io.github.mangi.flymefreeform.ui

import android.graphics.Color as AndroidColor
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.ElectricalServices
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.SwipeLeft
import androidx.compose.material.icons.rounded.SwipeRight
import androidx.compose.material.icons.rounded.SwipeUp
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.ModuleCategory
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.OutsideTapCloseMode
import io.github.mangi.flymefreeform.config.TriggerShape
import io.github.mangi.flymefreeform.config.SuggestionKind
import io.github.mangi.flymefreeform.framework.FrameworkConnectionIssue
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.framework.FrameworkConnectionStatus
import io.github.mangi.flymefreeform.ui.coui.CouiCardSpacing
import io.github.mangi.flymefreeform.ui.coui.CouiIcon
import io.github.mangi.flymefreeform.ui.coui.CouiNoteCard
import io.github.mangi.flymefreeform.ui.coui.CouiScreenMargin
import io.github.mangi.flymefreeform.ui.coui.CouiSlider
import io.github.mangi.flymefreeform.ui.coui.CouiSpinner
import io.github.mangi.flymefreeform.ui.coui.CouiSwitchRow
import io.github.suqi8.coui.kmp.basic.NavigationBar
import io.github.suqi8.coui.kmp.basic.NavigationBarItem
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.SmallTopAppBar
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlin.math.roundToInt

@Composable
internal fun ControlScreen(
    state: FrameworkConnectionState,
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
    /** @author bomo 「全部」面板缩放百分比变更（设置界面滑条，热生效）。 */
    onPanelScaleChange: (Int) -> Unit,
    /** @author bomo 自绘「更多」面板自定义几何变更（宽/高百分比 + 圆角 + 偏移，下次打开生效）。 */
    onMorePanelGeometryChange: (widthPercent: Int, heightPercent: Int, cornerRadiusDp: Int, offsetXDp: Int, offsetYDp: Int) -> Unit,
    /** @author bomo 扇形外圈 / 内圈半径缩放百分比变更（设置界面滑条，下次呼出生效）。 */
    onRadialRadiusChange: (Int) -> Unit,
    /** @author bomo 扇形选中圈描边厚度缩放百分比变更。 */
    onSelectionRingWidthChange: (Int) -> Unit,
    /** @author bomo 扇形选中圈颜色（ARGB）变更。 */
    onSelectionRingColorChange: (Int) -> Unit,
    /** @author bomo 扇形悬停超时（毫秒；0 = 禁用自动悬停）变更。 */
    onHoverTimeoutChange: (Int) -> Unit,
    /** @author bomo 内圈惯性转动阻尼系数（百分比，85 ~ 98）变更。 */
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
    onNavigateToAutoDockApps: () -> Unit,
    /** @author bomo 小窗数量上限（0 = 跟随系统）。 */
    onZoomMaxWindowsChange: (Int) -> Unit,
    /** @author bomo 解除应用准入限制。 */
    onZoomAllowAnyAppChange: (Boolean) -> Unit,
    /** @author bomo 边缘拖动变全屏。 */
    onEdgeDragFullScreenChange: (Boolean) -> Unit,
    /** @author bomo 横条沉浸（空闲时不绘制底部手势条）。 */
    onNavHandleImmersiveChange: (Boolean) -> Unit,
    /** @author bomo 系统域：重启后清空最近任务。 */
    onRecentsClearOnBootChange: (Boolean) -> Unit,
    /** @author bomo 系统域：多任务隐藏迷你窗卡片。 */
    onRecentsHideMiniChange: (Boolean) -> Unit,
    onSideSwipeEnabledChange: (Boolean) -> Unit,
    onSideSwipeModeChange: (Int) -> Unit,
    onSideSwipeDistanceDpChange: (Int) -> Unit,
    onNavigateToLogCenter: () -> Unit,
    onGameSilenceExtrasChange: (Boolean) -> Unit,
    onGameSilenceBubbleChange: (Boolean) -> Unit,
    onGameSilenceSuggestionChange: (Boolean) -> Unit,
    onGameSilenceAicyChange: (Boolean) -> Unit,
    onSoftRebootEnabledChange: (Boolean) -> Unit,
    onSoftRebootRequest: () -> Unit,
    onPayEnabledChange: (Boolean) -> Unit,
    onPayActionChange: (String, Boolean) -> Unit,
    /** @author bomo 通用页：导入配置备份（整份快照替换）。 */
    onSettingsRestore: (ModuleSettingsSnapshot) -> Unit,
    /** @author bomo 系统域：内容拖拽白名单（开关 + 名单页）。 */
    onDragUnlockEnabledChange: (Boolean) -> Unit,
    onNavigateToDragUnlockApps: () -> Unit,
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
    onNavigateToHeadsUpApps: () -> Unit,
    /** @author bomo 通知域：气泡通知（开关 / 名单 / 停留秒数 / 到点行为）。 */
    onBubbleEnabledChange: (Boolean) -> Unit,
    onBubbleTimeoutSecondsChange: (Int) -> Unit,
    onBubbleTimeoutActionChange: (Int) -> Unit,
    onBubblePreviewEnabledChange: (Boolean) -> Unit,
    onNavigateToBubbleApps: () -> Unit,
    /** @author bomo 通知域：即时建议（总闸 + 四类子项）。 */
    onSuggestionEnabledChange: (Boolean) -> Unit,
    onSuggestionChildChange: (SuggestionKind, Boolean) -> Unit,
    /** @author bomo 外圈固定应用未满时用最近使用补齐（开关）。 */
    onFillOuterWithRecentChange: (Boolean) -> Unit,
    onPauseInLandscapeChange: (Boolean) -> Unit,
    onPauseInGameModeChange: (Boolean) -> Unit,
    /** @author bomo 功能大类总闸变更（三级门禁第二级；关即撤钩）。 */
    onCategoryEnabledChange: (ModuleCategory, Boolean) -> Unit,
    onRequestScopes: () -> Unit,
    onNavigateToPinnedApps: () -> Unit,
    /**
     * @author bomo 当前底栏分类（0 菜单 / 1 小窗 / 2 通知 / 3 系统 / 4 通用）。
     *
     * 状态由 [FlymeFreeformNavHost] 持有：二级页（固定应用 / 名单页）返回走的是
     * `page = Settings`，本页会整块离开组合，`rememberSaveable` 在离开时会被登记表回收，
     * 于是回到分类 0。放在页面栈那一层才不会丢。
     */
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
) {
    // @author bomo P2：五底栏分类：0 菜单 / 1 小窗 / 2 通知 / 3 系统 / 4 通用。
    // 顶栏与底栏换成 COUI（ColorOS 17 转录），页内卡片按页逐批迁移；
    // 还没搬的卡片仍走 Miuix 主题（外层 COUITheme 里嵌着 FlymeFreeformTheme）。

    // @author bomo 拖动任一条触发热区滑条时，用「其余项的已确认值 + 正在拖动的草稿值」
    // 拼出预览快照；松手即置空收回预览。三条滑条共用同一个预览通道。
    var cornerRangePreview by remember { mutableStateOf<TriggerRangePreview?>(null) }
    LaunchedEffect(state.canChangeSettings) {
        if (!state.canChangeSettings) cornerRangePreview = null
    }
    val moduleSummary =
        when {
            !state.canChangeSettings -> stringResource(R.string.module_enabled_summary_waiting)
            state.settings.enabled -> stringResource(R.string.module_enabled_summary_on)
            else -> stringResource(R.string.module_enabled_summary_off)
        }
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val windowWidth = maxWidth
        // @author bomo 大类总闸关闭时本页其余卡片整体置灰：COUI 行按 enabled=false 变淡且不响应点击。
        // 只把 canChangeSettings 抹成 false 传给卡片，行本身的开关状态（checked）保持真实值，
        // 这样用户仍能看出"功能是关的"而不是"配置丢了"。
        val categoryOn =
            when (selectedTab) {
                0 -> state.settings.categoryRadialEnabled
                1 -> state.settings.categoryZoomEnabled
                2 -> state.settings.categoryNotifyEnabled
                3 -> state.settings.categorySystemEnabled
                else -> true
            }
        val cardState = if (categoryOn) state else state.copy(settingsLocked = true)

        Scaffold(
            topBar = {
                SmallTopAppBar(title = stringResource(R.string.screen_settings_title))
            },
            bottomBar = {
                SettingsBottomBar(selected = selectedTab, onSelect = onSelectTab)
            },
        ) { innerPadding ->
            val layoutDirection = LocalLayoutDirection.current
            val safeStart = innerPadding.calculateStartPadding(layoutDirection)
            val safeEnd = innerPadding.calculateEndPadding(layoutDirection)
            val safeWidth = (windowWidth - safeStart - safeEnd).coerceAtLeast(0.dp)
            val centeredSide = maxOf(CouiScreenMargin, (safeWidth - ScreenContentMaxWidth) / 2)
            LazyColumn(
                modifier = Modifier.fillMaxSize().consumeWindowInsets(innerPadding),
                verticalArrangement = Arrangement.spacedBy(CouiCardSpacing),
                contentPadding =
                    PaddingValues(
                        start = safeStart + centeredSide,
                        top = innerPadding.calculateTopPadding() + 8.dp,
                        end = safeEnd + centeredSide,
                        bottom = innerPadding.calculateBottomPadding() + 16.dp,
                    ),
            ) {
                when (selectedTab) {
                    0 -> {
                        // @author bomo 每个大类页第一张卡就是本大类总闸，关掉即撤钩。
                        item(key = "menu_gate") {
                            CouiSwitchRow(
                                title = stringResource(R.string.category_radial_title),
                                summary = stringResource(R.string.category_radial_summary),
                                checked = state.settings.categoryRadialEnabled,
                                enabled = state.canChangeSettings,
                                onCheckedChange = {
                                    onCategoryEnabledChange(ModuleCategory.Radial, it)
                                },
                            )
                        }
                        item(key = "settings") {
                            SettingsCard(
                                cardState,
                                onLeftCornerEnabledChange,
                                onRightCornerEnabledChange,
                                onCornerTriggerRangeChange,
                                onTriggerShapeChange = onTriggerShapeChange,
                                onTriggerHorizontalDpChange = onTriggerHorizontalDpChange,
                                onTriggerVerticalDpChange = onTriggerVerticalDpChange,
                                onCornerRangePreviewChange = { cornerRangePreview = it },
                                onPanelScaleChange = onPanelScaleChange,
                                onRadialRadiusChange = onRadialRadiusChange,
                                onSelectionRingWidthChange = onSelectionRingWidthChange,
                                onSelectionRingColorChange = onSelectionRingColorChange,
                                onNavigateToPinnedApps = onNavigateToPinnedApps,
                            )
                        }
                        item(key = "radial_apps_policy") {
                            RadialAppsPolicyCard(
                                state = cardState,
                                onFillOuterWithRecentChange = onFillOuterWithRecentChange,
                            )
                        }
                        item(key = "radial_hover") {
                            RadialHoverCard(
                                state = cardState,
                                onHoverTimeoutChange = onHoverTimeoutChange,
                                onInnerSpinDampingChange = onInnerSpinDampingChange,
                                onInnerSpinDepthEffectChange = onInnerSpinDepthEffectChange,
                                onHoverDismissTimeoutChange = onHoverDismissTimeoutChange,
                            )
                        }
                    }

                    1 -> {
                        item(key = "zoom_gate") {
                            CouiSwitchRow(
                                title = stringResource(R.string.category_zoom_title),
                                summary = stringResource(R.string.category_zoom_summary),
                                checked = state.settings.categoryZoomEnabled,
                                enabled = state.canChangeSettings,
                                onCheckedChange = {
                                    onCategoryEnabledChange(ModuleCategory.Zoom, it)
                                },
                            )
                        }
                        item(key = "zoom_limit") {
                            ZoomLimitCard(
                                state = cardState,
                                onZoomMaxWindowsChange = onZoomMaxWindowsChange,
                                onZoomAllowAnyAppChange = onZoomAllowAnyAppChange,
                            )
                        }
                        item(key = "zoom_gesture") {
                            ZoomGestureCard(
                                state = cardState,
                                onEdgeDragFullScreenChange = onEdgeDragFullScreenChange,
                            )
                        }
                        item(key = "zoom_launch") {
                            ZoomLaunchCard(
                                state = cardState,
                                onZoomLaunchNoticeChange = onZoomLaunchNoticeChange,
                                onZoomLaunchControlCenterChange = onZoomLaunchControlCenterChange,
                                onZoomLaunchInterAppChange = onZoomLaunchInterAppChange,
                            )
                        }
                        item(key = "zoom_placement") {
                            ZoomPlacementCard(
                                state = cardState,
                                onZoomLandscapeSideChange = onZoomLandscapeSideChange,
                                onFloatHandleMaxChange = onFloatHandleMaxChange,
                            )
                        }
                        item(key = "window_interaction") {
                            WindowInteractionCard(
                                state = cardState,
                                onOutsideTapCloseModeChange = onOutsideTapCloseModeChange,
                                onHandleSwipeUpToMiniEnabledChange =
                                    onHandleSwipeUpToMiniEnabledChange,
                                onMiniLongPressActionChange = onMiniLongPressActionChange,
                                onAutoDockEnabledChange = onAutoDockEnabledChange,
                                onNavigateToAutoDockApps = onNavigateToAutoDockApps,
                            )
                        }
                    }

                    2 -> {
                        item(key = "notify_gate") {
                            CouiSwitchRow(
                                title = stringResource(R.string.category_notify_title),
                                summary = stringResource(R.string.category_notify_summary),
                                checked = state.settings.categoryNotifyEnabled,
                                enabled = state.canChangeSettings,
                                onCheckedChange = {
                                    onCategoryEnabledChange(ModuleCategory.Notify, it)
                                },
                            )
                        }
                        item(key = "notify_ticker") {
                            StatusTickerCard(
                                state = cardState,
                                onStatusScrollEnabledChange = onStatusScrollEnabledChange,
                                onStatusScrollRoundsChange = onStatusScrollRoundsChange,
                                onStatusScrollSpeedChange = onStatusScrollSpeedChange,
                            )
                        }
                        item(key = "notify_headsup") {
                            HeadsUpSilenceCard(
                                state = cardState,
                                onHeadsUpSilencedChange = onHeadsUpSilencedChange,
                                onHeadsUpOnlyListedChange = onHeadsUpOnlyListedChange,
                                onNavigateToHeadsUpApps = onNavigateToHeadsUpApps,
                            )
                        }
                        item(key = "notify_bubble") {
                            BubbleCard(
                                state = cardState,
                                onBubbleEnabledChange = onBubbleEnabledChange,
                                onBubbleTimeoutSecondsChange = onBubbleTimeoutSecondsChange,
                                onBubbleTimeoutActionChange = onBubbleTimeoutActionChange,
                                onBubblePreviewEnabledChange = onBubblePreviewEnabledChange,
                                onNavigateToBubbleApps = onNavigateToBubbleApps,
                            )
                        }
                        item(key = "notify_suggestion") {
                            SuggestionCard(
                                state = cardState,
                                onSuggestionEnabledChange = onSuggestionEnabledChange,
                                onSuggestionChildChange = onSuggestionChildChange,
                            )
                        }
                        item(key = "notify_pending") {
                            CouiNoteCard(
                                title = stringResource(R.string.coui_page_pending_title),
                                summary = stringResource(R.string.notify_pending_summary),
                            )
                        }
                    }

                    3 -> {
                        item(key = "system_gate") {
                            CouiSwitchRow(
                                title = stringResource(R.string.category_system_title),
                                summary = stringResource(R.string.category_system_summary),
                                checked = state.settings.categorySystemEnabled,
                                enabled = state.canChangeSettings,
                                onCheckedChange = {
                                    onCategoryEnabledChange(ModuleCategory.System, it)
                                },
                            )
                        }
                        item(key = "system_chrome") {
                            SystemChromeCard(
                                state = cardState,
                                onNavHandleImmersiveChange = onNavHandleImmersiveChange,
                            )
                        }
                        item(key = "system_drag") {
                            SystemDragCard(
                                state = cardState,
                                onDragUnlockEnabledChange = onDragUnlockEnabledChange,
                                onNavigateToDragUnlockApps = onNavigateToDragUnlockApps,
                            )
                        }
                        item(key = "system_recents") {
                            SystemRecentsCard(
                                state = cardState,
                                onRecentsClearOnBootChange = onRecentsClearOnBootChange,
                                onRecentsHideMiniChange = onRecentsHideMiniChange,
                            )
                        }
                        item(key = "system_side_swipe") {
                            SystemSideSwipeCard(
                                state = cardState,
                                onSideSwipeEnabledChange = onSideSwipeEnabledChange,
                                onSideSwipeModeChange = onSideSwipeModeChange,
                                onSideSwipeDistanceChange = onSideSwipeDistanceDpChange,
                            )
                        }
                        item(key = "system_game_silence") {
                            SystemGameSilenceCard(
                                state = cardState,
                                onGameSilenceExtrasChange = onGameSilenceExtrasChange,
                                onGameSilenceBubbleChange = onGameSilenceBubbleChange,
                                onGameSilenceSuggestionChange = onGameSilenceSuggestionChange,
                                onGameSilenceAicyChange = onGameSilenceAicyChange,
                            )
                        }
                        item(key = "system_pay") {
                            SystemPayCard(
                                state = cardState,
                                onPayEnabledChange = onPayEnabledChange,
                                onPayActionChange = onPayActionChange,
                            )
                        }
                        item(key = "system_soft_reboot") {
                            SystemSoftRebootCard(
                                state = cardState,
                                onSoftRebootEnabledChange = onSoftRebootEnabledChange,
                                onSoftRebootRequest = onSoftRebootRequest,
                            )
                        }
                        item(key = "system_pending") {
                            CouiNoteCard(
                                title = stringResource(R.string.coui_page_pending_title),
                                summary = stringResource(R.string.coui_page_pending_summary),
                            )
                        }
                    }

                    else -> {
                        item(key = "module_gate") {
                            CouiSwitchRow(
                                title = stringResource(R.string.module_enabled_title),
                                summary = moduleSummary,
                                checked = state.settings.enabled,
                                enabled = state.canChangeSettings,
                                onCheckedChange = onModuleEnabledChange,
                            )
                        }
                        item(key = "runtime") { RuntimeCard(state, onRequestScopes) }
                        item(key = "backup") {
                            BackupCard(state = state, onRestore = onSettingsRestore)
                        }
                        item(key = "log_center") {
                            LogCenterCard(onNavigateToLogCenter = onNavigateToLogCenter)
                        }
                        item(key = "environment") {
                            EnvironmentCard(
                                state,
                                onPauseInLandscapeChange,
                                onPauseInGameModeChange,
                            )
                        }
                        item(key = "update") { UpdateCard() }
                        item(key = "about") { AboutCard() }
                    }
                }
            }
        }
        cornerRangePreview?.let { preview ->
            CornerRangePreview(
                shape = preview.shape,
                rangeDp = preview.rangeDp,
                horizontalDp = preview.horizontalDp,
                verticalDp = preview.verticalDp,
                leftEnabled = state.settings.leftCornerEnabled,
                rightEnabled = state.settings.rightCornerEnabled,
            )
        }
    }
}

/** @author bomo 五底栏：菜单 / 小窗 / 通知 / 系统 / 通用（COUI NavigationBar）。 */
@Composable
private fun SettingsBottomBar(selected: Int, onSelect: (Int) -> Unit) {
    NavigationBar {
        SettingsTab.entries.forEach { tab ->
            NavigationBarItem(
                selected = selected == tab.ordinal,
                onClick = { onSelect(tab.ordinal) },
                icon = tab.icon,
                label = stringResource(tab.labelRes),
            )
        }
    }
}

/** @author bomo 底栏分类项；顺序即下标，和 [ControlScreen] 的 `when (selectedTab)` 对齐。 */
private enum class SettingsTab(@StringRes val labelRes: Int, val icon: ImageVector) {
    Menu(R.string.tab_menu, Icons.Rounded.Adjust),
    Zoom(R.string.tab_zoom, Icons.Rounded.Layers),
    Notify(R.string.tab_notify, Icons.Rounded.Notifications),
    System(R.string.tab_system, Icons.Rounded.TouchApp),
    General(R.string.tab_general, Icons.Rounded.Info),
}

@Composable
internal fun TriggerShapePreference(
    shape: TriggerShape,
    enabled: Boolean,
    onShapeChange: (TriggerShape) -> Unit,
) {
    CouiSpinner(
        icon = Icons.Rounded.Category,
        title = stringResource(R.string.trigger_shape_title),
        summary = stringResource(R.string.trigger_shape_summary),
        entries =
            listOf(
                stringResource(R.string.trigger_shape_sector),
                stringResource(R.string.trigger_shape_triangle),
            ),
        selectedIndex = TriggerShape.entries.indexOf(shape),
        enabled = enabled,
        onSelectedIndexChange = { index -> TriggerShape.entries.getOrNull(index)?.let(onShapeChange) },
    )
}

/**
 * @author bomo dp 数值滑条。默认按「角落触发范围」（扇形半径）钳制与取值；
 * 三角形热区的横向 / 纵向长度通过 [coerce] 与 [minDp] / [maxDp] 覆盖为同一量纲的另一组范围。
 */
@Composable
internal fun RemoteDpSliderPreference(
    icon: ImageVector,
    confirmedValue: Int,
    isUpdating: Boolean,
    enabled: Boolean,
    title: String,
    summary: String,
    onPreviewChange: (Int?) -> Unit,
    onCommit: (Int) -> Unit,
    coerce: (Int) -> Int = { ModulePreferences.coerceCornerTriggerRangeDp(it) },
    minDp: Int = ModulePreferences.MIN_CORNER_TRIGGER_RANGE_DP,
    maxDp: Int = ModulePreferences.MAX_CORNER_TRIGGER_RANGE_DP,
) {
    var draftValue by rememberSaveable { mutableFloatStateOf(confirmedValue.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    LaunchedEffect(confirmedValue, isUpdating, enabled) {
        if (!enabled) {
            isDragging = false
            onPreviewChange(null)
        }
        if (!isDragging && !isUpdating) draftValue = confirmedValue.toFloat()
    }
    CouiSlider(
        icon = icon,
        title = title,
        summary = summary,
        valueText = stringResource(R.string.dp_value, draftValue.roundToInt()),
        value = draftValue,
        valueRange = minDp.toFloat()..maxDp.toFloat(),
        steps = (maxDp - minDp - 1).coerceAtLeast(0),
        enabled = enabled,
        onValueChange = { value ->
            isDragging = true
            val draft = coerce(value.roundToInt())
            draftValue = draft.toFloat()
            onPreviewChange(draft)
        },
        onValueChangeFinished = {
            isDragging = false
            onPreviewChange(null)
            val committed = coerce(draftValue.roundToInt())
            draftValue = committed.toFloat()
            if (committed != confirmedValue) onCommit(committed)
        },
    )
}

/**
 * @author bomo 百分比滑条（「全部」面板缩放专用）。
 *
 * 与 [RemoteDpSliderPreference] 的差异只有钳制函数与文案；刻意独立实现而不改写既有 dp 滑条，
 * 以免影响已发布行为。若以后出现第三个同类滑条，应抽出通用实现合并。
 */
@Composable
internal fun RemotePercentSliderPreference(
    icon: ImageVector,
    confirmedValue: Int,
    isUpdating: Boolean,
    enabled: Boolean,
    title: String,
    summary: String,
    /** @author bomo 滑条取值区间与钳制函数（面板缩放 / 扇形半径各有口径，不可共用）。 */
    valueRange: ClosedFloatingPointRange<Float>,
    coerceValue: (Int) -> Int,
    onCommit: (Int) -> Unit,
) {
    var draftValue by rememberSaveable { mutableFloatStateOf(confirmedValue.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    LaunchedEffect(confirmedValue, isUpdating, enabled) {
        if (!isDragging && !isUpdating) draftValue = confirmedValue.toFloat()
    }
    CouiSlider(
        icon = icon,
        title = title,
        summary = summary,
        valueText = stringResource(R.string.percent_value, draftValue.roundToInt()),
        value = draftValue,
        valueRange = valueRange,
        steps = valueRange.endInclusive.toInt() - valueRange.start.toInt() - 1,
        enabled = enabled,
        onValueChange = { value ->
            isDragging = true
            draftValue = coerceValue(value.roundToInt()).toFloat()
        },
        onValueChangeFinished = {
            isDragging = false
            val committed = coerceValue(draftValue.roundToInt())
            draftValue = committed.toFloat()
            if (committed != confirmedValue) onCommit(committed)
        },
    )
}

/** @author bomo 触发热区预览快照：拖动任一条滑条时，用「其余项已确认值 + 本条草稿值」组成。 */
internal data class TriggerRangePreview(
    val shape: TriggerShape,
    val rangeDp: Int,
    val horizontalDp: Int,
    val verticalDp: Int,
)

/**
 * @author bomo 触发热区预览。几何与命中判定同源（见 `CornerTriggerRegion`）：
 * 扇形为四分之一圆；三角形以屏幕角落为直角顶点，两条直角边分别沿底边（横向）与侧边（纵向），
 * 斜边朝内。预览只作示意，不参与任何手势判定。
 */
@Composable
internal fun CornerRangePreview(
    shape: TriggerShape,
    rangeDp: Int,
    horizontalDp: Int,
    verticalDp: Int,
    leftEnabled: Boolean,
    rightEnabled: Boolean,
) {
    val activeColor = COUITheme.colorScheme.primary
    val inactiveColor = COUITheme.colorScheme.labelTertiary
    Canvas(modifier = Modifier.fillMaxSize()) {
        val radius = rangeDp.dp.toPx()
        val horizontal = horizontalDp.dp.toPx()
        val vertical = verticalDp.dp.toPx()
        val bottom = size.height
        val arcSize = Size(radius * 2f, radius * 2f)
        val strokeWidth = 2.dp.toPx()
        val dash = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))

        fun drawSector(startAngle: Float, topLeft: Offset, enabled: Boolean) {
            val color = if (enabled) activeColor else inactiveColor
            drawArc(
                color = color.copy(alpha = if (enabled) 0.22f else 0.08f),
                startAngle = startAngle,
                sweepAngle = 90f,
                useCenter = true,
                topLeft = topLeft,
                size = arcSize,
            )
            drawArc(
                color = color.copy(alpha = if (enabled) 0.82f else 0.30f),
                startAngle = startAngle,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, pathEffect = dash),
            )
        }

        /** @param cornerX 直角顶点横坐标；[mirror] 为真时（右下角）直角边向左延伸。 */
        fun drawTriangle(cornerX: Float, mirror: Boolean, enabled: Boolean) {
            val color = if (enabled) activeColor else inactiveColor
            val path =
                Path().apply {
                    moveTo(cornerX, bottom)
                    lineTo(if (mirror) cornerX - horizontal else cornerX + horizontal, bottom)
                    lineTo(cornerX, bottom - vertical)
                    close()
                }
            drawPath(path, color = color.copy(alpha = if (enabled) 0.22f else 0.08f))
            drawPath(
                path,
                color = color.copy(alpha = if (enabled) 0.82f else 0.30f),
                style = Stroke(width = strokeWidth, pathEffect = dash),
            )
        }

        when (shape) {
            TriggerShape.Sector -> {
                drawSector(
                    startAngle = 270f,
                    topLeft = Offset(-radius, bottom - radius),
                    enabled = leftEnabled,
                )
                drawSector(
                    startAngle = 180f,
                    topLeft = Offset(size.width - radius, bottom - radius),
                    enabled = rightEnabled,
                )
            }

            TriggerShape.Triangle -> {
                drawTriangle(cornerX = 0f, mirror = false, enabled = leftEnabled)
                drawTriangle(cornerX = size.width, mirror = true, enabled = rightEnabled)
            }
        }
    }
}

@Composable
internal fun PreferenceIcon(imageVector: ImageVector, enabled: Boolean = true) {
    CouiIcon(icon = imageVector, enabled = enabled)
}

@Composable
internal fun frameworkPresentation(state: FrameworkConnectionState): FrameworkPresentation =
    when (state.status) {
        FrameworkConnectionStatus.Waiting -> FrameworkPresentation(stringResource(R.string.framework_status_waiting), stringResource(R.string.framework_waiting_summary))
        FrameworkConnectionStatus.Connected -> {
            val unknown = stringResource(R.string.framework_unknown_value)
            FrameworkPresentation(
                stringResource(R.string.framework_status_connected),
                stringResource(
                    R.string.framework_connected_summary,
                    state.frameworkName ?: unknown,
                    state.frameworkVersion ?: unknown,
                    state.apiVersion?.toString() ?: unknown,
                ),
            )
        }
        FrameworkConnectionStatus.Incompatible -> FrameworkPresentation(stringResource(R.string.framework_status_incompatible), stringResource(state.issue.incompatibleSummary()))
        FrameworkConnectionStatus.Error -> FrameworkPresentation(stringResource(R.string.framework_status_error), stringResource(state.issue.errorSummary()))
    }

@StringRes
private fun FrameworkConnectionIssue?.incompatibleSummary(): Int =
    when (this) {
        FrameworkConnectionIssue.ServiceApiTooOld -> R.string.framework_api_too_old_summary
        FrameworkConnectionIssue.RemoteCapabilityMissing -> R.string.framework_remote_missing_summary
        FrameworkConnectionIssue.SystemCapabilityMissing -> R.string.framework_system_missing_summary
        FrameworkConnectionIssue.MultipleServices -> R.string.framework_multiple_services_summary
        else -> R.string.framework_connection_failed_summary
    }

@StringRes
private fun FrameworkConnectionIssue?.errorSummary(): Int =
    when (this) {
        FrameworkConnectionIssue.WriteFailed -> R.string.framework_write_failed_summary
        else -> R.string.framework_connection_failed_summary
    }

internal data class FrameworkPresentation(val label: String, val summary: String)

internal val ScreenHorizontalMargin = 12.dp
internal val ScreenContentMaxWidth = 600.dp
internal val WideWindowMinWidth = 600.dp
internal val ScreenTopSpacing = 12.dp
internal val ScreenBottomSpacing = 12.dp
private val CardSpacing = 12.dp