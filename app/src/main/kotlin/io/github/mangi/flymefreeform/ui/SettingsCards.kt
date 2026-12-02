package io.github.mangi.flymefreeform.ui


import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.ElectricalServices
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SwipeUp
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.config.BubbleTimeoutAction
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.OutsideTapCloseMode
import io.github.mangi.flymefreeform.config.SuggestionKind
import io.github.mangi.flymefreeform.framework.FrameworkConnectionIssue
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.framework.FrameworkConnectionStatus
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiInfo
import io.github.mangi.flymefreeform.ui.coui.CouiRowGroup
import io.github.mangi.flymefreeform.ui.coui.CouiSlider
import io.github.mangi.flymefreeform.ui.coui.CouiSpinner
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch
import io.github.mangi.flymefreeform.ui.coui.CouiValueText
import kotlin.math.roundToInt

/*
 * @author bomo 设置页除扇形页主体以外的卡片（P2 已整体换成 COUI 组件）。
 *
 * 约定：一张卡 = 一个 [CouiRowGroup]，行与行之间的分割线、首尾圆角都由 COUI 自己算，
 * 这里只负责"放哪些行、行上挂什么数据"。四个大类总闸不在这里（各自页面的第一张卡）。
 */

@Composable
internal fun EnvironmentCard(
    state: FrameworkConnectionState,
    onPauseInLandscapeChange: (Boolean) -> Unit,
    onPauseInGameModeChange: (Boolean) -> Unit,
) {
    CouiRowGroup {
        item {
            CouiSwitch(
                icon = Icons.Rounded.ScreenRotation,
                title = stringResource(R.string.pause_in_landscape_title),
                summary = stringResource(R.string.pause_in_landscape_summary),
                checked = state.settings.pauseInLandscape,
                onCheckedChange = onPauseInLandscapeChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.SportsEsports,
                title = stringResource(R.string.pause_in_game_mode_title),
                summary = stringResource(R.string.pause_in_game_mode_summary),
                checked = state.settings.pauseInGameMode,
                onCheckedChange = onPauseInGameModeChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}

/**
 * @author bomo 扇形应用策略：外圈固定应用未满（少于 6 个）时，用最近使用的应用补齐空缺。
 * 开关写入远端配置，侧边栏进程下次构建目录即生效，无需重启。
 */
@Composable
internal fun RadialAppsPolicyCard(
    state: FrameworkConnectionState,
    onFillOuterWithRecentChange: (Boolean) -> Unit,
) {
    CouiRowGroup {
        item {
            CouiSwitch(
                icon = Icons.Rounded.History,
                title = stringResource(R.string.fill_outer_with_recent_title),
                summary = stringResource(R.string.fill_outer_with_recent_summary),
                checked = state.settings.fillOuterWithRecent,
                onCheckedChange = onFillOuterWithRecentChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}

/**
 * @author bomo 扇形悬停滚动：呼出后超时未选择进入悬停（外圈静止、内圈滚轮循环），
 * 松手惯性按阻尼系数衰减并吸附档位，可选转动立体感。
 */
@Composable
internal fun RadialHoverCard(
    state: FrameworkConnectionState,
    onHoverTimeoutChange: (Int) -> Unit,
    onInnerSpinDampingChange: (Int) -> Unit,
    onInnerSpinDepthEffectChange: (Boolean) -> Unit,
    onHoverDismissTimeoutChange: (Int) -> Unit,
) {
    CouiRowGroup {
        item {
            HoverTimeoutSlider(
                confirmedValue = state.settings.hoverTimeoutMs,
                isUpdating = state.isUpdating,
                enabled = state.canChangeSettings,
                onCommit = onHoverTimeoutChange,
            )
        }
        item {
            HoverDismissSlider(
                confirmedValue = state.settings.hoverDismissTimeoutMs,
                isUpdating = state.isUpdating,
                enabled = state.canChangeSettings,
                onCommit = onHoverDismissTimeoutChange,
            )
        }
        item {
            DampingSlider(
                confirmedValue = state.settings.innerSpinDampingPercent,
                isUpdating = state.isUpdating,
                enabled = state.canChangeSettings,
                onCommit = onInnerSpinDampingChange,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.Layers,
                title = stringResource(R.string.inner_spin_depth_title),
                summary = stringResource(R.string.inner_spin_depth_summary),
                checked = state.settings.innerSpinDepthEffect,
                onCheckedChange = onInnerSpinDepthEffectChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}

/** @author bomo 悬停超时滑条：0 = 禁用自动悬停，0.25~2 秒（步进 0.25s）。 */
@Composable
internal fun HoverTimeoutSlider(
    confirmedValue: Int,
    isUpdating: Boolean,
    enabled: Boolean,
    onCommit: (Int) -> Unit,
) {
    var draftValue by rememberSaveable { mutableFloatStateOf(confirmedValue.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    LaunchedEffect(confirmedValue, isUpdating, enabled) {
        if (!isDragging && !isUpdating) draftValue = confirmedValue.toFloat()
    }
    CouiSlider(
        icon = Icons.Rounded.Timer,
        title = stringResource(R.string.hover_timeout_title),
        summary = stringResource(R.string.hover_timeout_summary),
        valueText =
            if (draftValue.roundToInt() <= 0) {
                stringResource(R.string.hover_timeout_disabled)
            } else {
                stringResource(
                    R.string.hover_timeout_seconds,
                    formatHoverSeconds(draftValue.roundToInt()),
                )
            },
        value = draftValue,
        valueRange = 0f..ModulePreferences.MAX_HOVER_TIMEOUT_MS.toFloat(),
        steps =
            ModulePreferences.MAX_HOVER_TIMEOUT_MS /
                ModulePreferences.HOVER_TIMEOUT_STEP_MS - 1,
        enabled = enabled,
        onValueChange = { value ->
            isDragging = true
            draftValue = ModulePreferences.coerceHoverTimeoutMs(value.roundToInt()).toFloat()
        },
        onValueChangeFinished = {
            isDragging = false
            val committed = ModulePreferences.coerceHoverTimeoutMs(draftValue.roundToInt())
            draftValue = committed.toFloat()
            if (committed != confirmedValue) onCommit(committed)
        },
    )
}

/** @author bomo 把 250ms 步进的悬停超时毫秒值格式化为「0.25/0.5/0.75/1/1.25…」秒文案。 */
internal fun formatHoverSeconds(ms: Int): String {
    val quarters = ms / ModulePreferences.HOVER_TIMEOUT_STEP_MS
    val whole = quarters / 4
    return when (quarters % 4) {
        0 -> "$whole"
        1 -> "$whole.25"
        2 -> "$whole.5"
        else -> "$whole.75"
    }
}

/** @author bomo 悬停消失超时滑条：0 = 不自动消失，1~10 秒（步进 1s）。 */
@Composable
internal fun HoverDismissSlider(
    confirmedValue: Int,
    isUpdating: Boolean,
    enabled: Boolean,
    onCommit: (Int) -> Unit,
) {
    var draftValue by rememberSaveable { mutableFloatStateOf(confirmedValue.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    LaunchedEffect(confirmedValue, isUpdating, enabled) {
        if (!isDragging && !isUpdating) draftValue = confirmedValue.toFloat()
    }
    CouiSlider(
        icon = Icons.Rounded.HourglassEmpty,
        title = stringResource(R.string.hover_dismiss_timeout_title),
        summary = stringResource(R.string.hover_dismiss_timeout_summary),
        valueText =
            if (draftValue.roundToInt() <= 0) {
                stringResource(R.string.hover_dismiss_timeout_disabled)
            } else {
                stringResource(R.string.hover_dismiss_timeout_seconds, draftValue.roundToInt() / 1000)
            },
        value = draftValue,
        valueRange = 0f..ModulePreferences.MAX_HOVER_DISMISS_TIMEOUT_MS.toFloat(),
        steps =
            ModulePreferences.MAX_HOVER_DISMISS_TIMEOUT_MS /
                ModulePreferences.HOVER_DISMISS_TIMEOUT_STEP_MS - 1,
        enabled = enabled,
        onValueChange = { value ->
            isDragging = true
            draftValue = ModulePreferences.coerceHoverDismissTimeoutMs(value.roundToInt()).toFloat()
        },
        onValueChangeFinished = {
            isDragging = false
            val committed =
                ModulePreferences.coerceHoverDismissTimeoutMs(draftValue.roundToInt())
            draftValue = committed.toFloat()
            if (committed != confirmedValue) onCommit(committed)
        },
    )
}

/** @author bomo 内圈惯性转动阻尼系数滑条（85~98，值越小停得越快）。 */
@Composable
internal fun DampingSlider(
    confirmedValue: Int,
    isUpdating: Boolean,
    enabled: Boolean,
    onCommit: (Int) -> Unit,
) {
    var draftValue by rememberSaveable { mutableFloatStateOf(confirmedValue.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    LaunchedEffect(confirmedValue, isUpdating, enabled) {
        if (!isDragging && !isUpdating) draftValue = confirmedValue.toFloat()
    }
    CouiSlider(
        icon = Icons.Rounded.Speed,
        title = stringResource(R.string.inner_spin_damping_title),
        summary = stringResource(R.string.inner_spin_damping_summary),
        valueText = stringResource(R.string.percent_value, draftValue.roundToInt()),
        value = draftValue,
        valueRange =
            ModulePreferences.MIN_INNER_SPIN_DAMPING_PERCENT.toFloat()..
                ModulePreferences.MAX_INNER_SPIN_DAMPING_PERCENT.toFloat(),
        steps =
            ModulePreferences.MAX_INNER_SPIN_DAMPING_PERCENT -
                ModulePreferences.MIN_INNER_SPIN_DAMPING_PERCENT - 1,
        enabled = enabled,
        onValueChange = { value ->
            isDragging = true
            draftValue = ModulePreferences.coerceInnerSpinDampingPercent(value.roundToInt()).toFloat()
        },
        onValueChangeFinished = {
            isDragging = false
            val committed =
                ModulePreferences.coerceInnerSpinDampingPercent(draftValue.roundToInt())
            draftValue = committed.toFloat()
            if (committed != confirmedValue) onCommit(committed)
        },
    )
}

/**
 * @author bomo P3-A1 小窗数量上限与准入豁免（移植自 Free 的 `FlexibleWindowLimitHook`）。
 *
 * “跟随系统”= 本模块完全不干预数量，只保留准入豁免的子功能；两者独立开关，
 * 因为用户常常只想放开原厂黑名单，并不想改系统的小窗个数。
 */
@Composable
internal fun ZoomLimitCard(
    state: FrameworkConnectionState,
    onZoomMaxWindowsChange: (Int) -> Unit,
    onZoomAllowAnyAppChange: (Boolean) -> Unit,
) {
    val counts = (ModulePreferences.MIN_ZOOM_MAX_WINDOWS..ModulePreferences.MAX_ZOOM_MAX_WINDOWS).toList()
    CouiRowGroup {
        item {
            CouiSpinner(
                icon = Icons.Rounded.Layers,
                title = stringResource(R.string.zoom_limit_title),
                summary = stringResource(R.string.zoom_limit_summary),
                entries =
                    counts.map { count ->
                        if (count == 0) {
                            stringResource(R.string.zoom_limit_follow_system)
                        } else {
                            stringResource(R.string.zoom_limit_count, count)
                        }
                    },
                selectedIndex =
                    counts.indexOf(state.settings.zoomMaxWindows).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    counts.getOrNull(index)?.let(onZoomMaxWindowsChange)
                },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.TouchApp,
                title = stringResource(R.string.zoom_allow_any_app_title),
                summary = stringResource(R.string.zoom_allow_any_app_summary),
                checked = state.settings.zoomAllowAnyApp,
                onCheckedChange = onZoomAllowAnyAppChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}

/**
 * @author bomo 小窗手势（P3-A2）。
 *
 * 只放一条：边缘拖动变全屏。系统只在小窗底部注册了「最大化区域」，左右两侧在本机为空，
 * 所以「拖到边上不服帖、得往下拖到屏幕底部」不是手感问题；打开后左右拖动也能最大化。
 */
@Composable
internal fun ZoomGestureCard(
    state: FrameworkConnectionState,
    onEdgeDragFullScreenChange: (Boolean) -> Unit,
) {
    CouiRowGroup {
        item {
            CouiSwitch(
                icon = Icons.Rounded.OpenInFull,
                title = stringResource(R.string.edge_drag_full_screen_title),
                summary = stringResource(R.string.edge_drag_full_screen_summary),
                checked = state.settings.edgeDragFullScreen,
                onCheckedChange = onEdgeDragFullScreenChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}

/**
 * @author bomo 轻量打开（P3-A3）：从这些入口点进来时直接开成小窗，而不是全屏盖住当前界面。
 *
 * 三个场景独立开关，默认全关 —— 它改变的是「点通知」这种高频动作的形态，
 * 必须让用户自己一项项试过再留。
 */
@Composable
internal fun ZoomLaunchCard(
    state: FrameworkConnectionState,
    onZoomLaunchNoticeChange: (Boolean) -> Unit,
    onZoomLaunchControlCenterChange: (Boolean) -> Unit,
    onZoomLaunchInterAppChange: (Boolean) -> Unit,
) {
    CouiRowGroup {
        item {
            CouiSwitch(
                icon = Icons.Rounded.Notifications,
                title = stringResource(R.string.zoom_launch_notice_title),
                summary = stringResource(R.string.zoom_launch_notice_summary),
                checked = state.settings.zoomLaunchNotice,
                onCheckedChange = onZoomLaunchNoticeChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.Dashboard,
                title = stringResource(R.string.zoom_launch_control_center_title),
                summary = stringResource(R.string.zoom_launch_control_center_summary),
                checked = state.settings.zoomLaunchControlCenter,
                onCheckedChange = onZoomLaunchControlCenterChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.OpenInFull,
                title = stringResource(R.string.zoom_launch_inter_app_title),
                summary = stringResource(R.string.zoom_launch_inter_app_summary),
                checked = state.settings.zoomLaunchInterApp,
                onCheckedChange = onZoomLaunchInterAppChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}

/**
 * @author bomo 小窗位置与数量（P3-B1 / P3-B2）。
 *
 * 两项都放在小窗页、受小窗大类总闸约束：横屏落点只在横屏接管（竖屏落点是 ROM 按热区算好的），
 * 贴边浮标个数只在「不跟随系统」时才改，默认全不动。
 */
@Composable
internal fun ZoomPlacementCard(
    state: FrameworkConnectionState,
    onZoomLandscapeSideChange: (Int) -> Unit,
    onFloatHandleMaxChange: (Int) -> Unit,
) {
    val sides = listOf(0, 1, 2)
    val handles = (ModulePreferences.MIN_FLOAT_HANDLE_MAX..ModulePreferences.MAX_FLOAT_HANDLE_MAX).toList()
    CouiRowGroup {
        item {
            CouiSpinner(
                icon = Icons.Rounded.ScreenRotation,
                title = stringResource(R.string.zoom_landscape_side_title),
                summary = stringResource(R.string.zoom_landscape_side_summary),
                entries =
                    listOf(
                        stringResource(R.string.zoom_landscape_side_follow),
                        stringResource(R.string.zoom_landscape_side_left),
                        stringResource(R.string.zoom_landscape_side_right),
                    ),
                selectedIndex = sides.indexOf(state.settings.zoomLandscapeSide).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index -> sides.getOrNull(index)?.let(onZoomLandscapeSideChange) },
            )
        }
        item {
            CouiSpinner(
                icon = Icons.Rounded.Layers,
                title = stringResource(R.string.float_handle_max_title),
                summary = stringResource(R.string.float_handle_max_summary),
                entries =
                    handles.map { count ->
                        if (count == 0) {
                            stringResource(R.string.zoom_limit_follow_system)
                        } else {
                            stringResource(R.string.float_handle_max_count, count)
                        }
                    },
                selectedIndex = handles.indexOf(state.settings.floatHandleMax).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index -> handles.getOrNull(index)?.let(onFloatHandleMaxChange) },
            )
        }
    }
}

/**
 * @author bomo 通知域（P3-C1）：状态栏滚动通知。
 *
 * 三个设置刻意只有「开关 / 轮数 / 速度」：滚动条本身不提供字号与颜色，
 * 一律复制状态栏时钟，这样深浅色与状态栏着色都不用再单独适配。
 */
@Composable
internal fun StatusTickerCard(
    state: FrameworkConnectionState,
    onStatusScrollEnabledChange: (Boolean) -> Unit,
    onStatusScrollRoundsChange: (Int) -> Unit,
    onStatusScrollSpeedChange: (Int) -> Unit,
) {
    val rounds = (ModulePreferences.MIN_STATUS_SCROLL_ROUNDS..ModulePreferences.MAX_STATUS_SCROLL_ROUNDS).toList()
    val speeds =
        listOf(
            ModulePreferences.MIN_STATUS_SCROLL_SPEED,
            100,
            150,
            200,
            ModulePreferences.MAX_STATUS_SCROLL_SPEED,
        ).distinct()
    CouiRowGroup {
        item {
            CouiSwitch(
                icon = Icons.Rounded.Notifications,
                title = stringResource(R.string.status_scroll_title),
                summary = stringResource(R.string.status_scroll_summary),
                checked = state.settings.statusScrollEnabled,
                enabled = state.canChangeSettings,
                onCheckedChange = onStatusScrollEnabledChange,
            )
        }
        item {
            CouiSpinner(
                icon = Icons.Rounded.History,
                title = stringResource(R.string.status_scroll_rounds_title),
                summary = stringResource(R.string.status_scroll_rounds_summary),
                entries = rounds.map { stringResource(R.string.status_scroll_rounds_value, it) },
                selectedIndex = rounds.indexOf(state.settings.statusScrollRounds).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index -> rounds.getOrNull(index)?.let(onStatusScrollRoundsChange) },
            )
        }
        item {
            CouiSpinner(
                icon = Icons.Rounded.Speed,
                title = stringResource(R.string.status_scroll_speed_title),
                summary = stringResource(R.string.status_scroll_speed_summary),
                entries = speeds.map { stringResource(R.string.status_scroll_speed_value, it) },
                selectedIndex = speeds.indexOf(state.settings.statusScrollSpeed).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index -> speeds.getOrNull(index)?.let(onStatusScrollSpeedChange) },
            )
        }
    }
}

/**
 * @author bomo 通知域（P3-C2）：屏蔽悬浮通知。
 *
 * 只关「横幅」这一层：通知照常进通知栏、照常响铃震动，只是不再从顶部弹出来盖住屏幕。
 * 通话类通知保留横幅（见 HeadsUpSilenceHook 的豁免说明）。
 *
 * P3-C3 起可切「只屏蔽名单里的应用」：默认仍是全部屏蔽，切到名单后没进名单的一律照常弹。
 */
@Composable
internal fun HeadsUpSilenceCard(
    state: FrameworkConnectionState,
    onHeadsUpSilencedChange: (Boolean) -> Unit,
    onHeadsUpOnlyListedChange: (Boolean) -> Unit,
    onNavigateToHeadsUpApps: () -> Unit,
) {
    CouiRowGroup {
        item {
            CouiSwitch(
                icon = Icons.Rounded.VisibilityOff,
                title = stringResource(R.string.heads_up_silenced_title),
                summary = stringResource(R.string.heads_up_silenced_summary),
                checked = state.settings.headsUpSilenced,
                enabled = state.canChangeSettings,
                onCheckedChange = onHeadsUpSilencedChange,
            )
        }
        item {
            CouiSpinner(
                icon = Icons.Rounded.Apps,
                title = stringResource(R.string.heads_up_scope_title),
                summary = stringResource(R.string.heads_up_scope_summary),
                entries =
                    listOf(
                        stringResource(R.string.heads_up_scope_all),
                        stringResource(R.string.heads_up_scope_listed),
                    ),
                selectedIndex = if (state.settings.headsUpOnlyListed) 1 else 0,
                enabled = state.canChangeSettings && state.settings.headsUpSilenced,
                onSelectedIndexChange = { index -> onHeadsUpOnlyListedChange(index == 1) },
            )
        }
        if (state.settings.headsUpOnlyListed) {
            item {
                CouiArrow(
                    icon = Icons.Rounded.Notifications,
                    title = stringResource(R.string.heads_up_apps_row),
                    summary = stringResource(R.string.heads_up_apps_row_summary),
                    valueText =
                        if (state.settings.headsUpSilencePackages.isEmpty()) {
                            stringResource(R.string.auto_dock_apps_empty)
                        } else {
                            stringResource(
                                R.string.auto_dock_apps_value,
                                state.settings.headsUpSilencePackages.size,
                            )
                        },
                    onClick = onNavigateToHeadsUpApps,
                    enabled = state.canChangeSettings,
                )
            }
        }
    }
}

/**
 * @author bomo 气泡通知（P3-C5）：白名单应用来通知时，屏幕边上浮出一颗可拖动的图标气泡。
 *
 * 与「屏蔽悬浮通知」是一对：那个负责把不想看的横幅按掉，这个负责把想看的通知从横幅
 * 换成一颗不打断操作的小圆。所以两者的名单各自独立，互不联动。
 */
@Composable
internal fun BubbleCard(
    state: FrameworkConnectionState,
    onBubbleEnabledChange: (Boolean) -> Unit,
    onBubbleTimeoutSecondsChange: (Int) -> Unit,
    onBubbleTimeoutActionChange: (Int) -> Unit,
    onBubblePreviewEnabledChange: (Boolean) -> Unit,
    onNavigateToBubbleApps: () -> Unit,
) {
    val timeoutOptions = BUBBLE_TIMEOUT_OPTIONS
    val currentTimeout = state.settings.bubbleTimeoutSeconds
    val timeoutIndex = timeoutOptions.indexOf(currentTimeout).takeIf { it >= 0 } ?: 1
    val actionOptions = BubbleTimeoutAction.entries
    val actionIndex = actionOptions.indexOf(state.settings.bubbleTimeoutActionEffective).coerceAtLeast(0)
    CouiRowGroup {
        item {
            CouiSwitch(
                icon = Icons.Rounded.NotificationsActive,
                title = stringResource(R.string.bubble_title),
                summary = stringResource(R.string.bubble_summary),
                checked = state.settings.bubbleEnabled,
                enabled = state.canChangeSettings,
                onCheckedChange = onBubbleEnabledChange,
            )
        }
        item {
            CouiArrow(
                icon = Icons.Rounded.Apps,
                title = stringResource(R.string.bubble_apps_row),
                summary = stringResource(R.string.bubble_apps_row_summary),
                valueText =
                    if (state.settings.bubblePackages.isEmpty()) {
                        stringResource(R.string.auto_dock_apps_empty)
                    } else {
                        stringResource(
                            R.string.auto_dock_apps_value,
                            state.settings.bubblePackages.size,
                        )
                    },
                onClick = onNavigateToBubbleApps,
                enabled = state.canChangeSettings && state.settings.bubbleEnabled,
            )
        }
        item {
            CouiSpinner(
                icon = Icons.Rounded.Timer,
                title = stringResource(R.string.bubble_timeout_title),
                summary = stringResource(R.string.bubble_timeout_summary),
                entries = timeoutOptions.map { seconds -> bubbleTimeoutLabel(seconds) },
                selectedIndex = timeoutIndex,
                enabled = state.canChangeSettings && state.settings.bubbleEnabled,
                onSelectedIndexChange = { index ->
                    timeoutOptions.getOrNull(index)?.let(onBubbleTimeoutSecondsChange)
                },
            )
        }
        item {
            CouiSpinner(
                icon = Icons.Rounded.VisibilityOff,
                title = stringResource(R.string.bubble_timeout_action_title),
                summary = stringResource(R.string.bubble_timeout_action_summary),
                entries =
                    listOf(
                        stringResource(R.string.bubble_timeout_action_dim),
                        stringResource(R.string.bubble_timeout_action_dock),
                        stringResource(R.string.bubble_timeout_action_dismiss),
                    ),
                selectedIndex = actionIndex,
                enabled = state.canChangeSettings && state.settings.bubbleEnabled,
                onSelectedIndexChange = { index ->
                    actionOptions.getOrNull(index)?.let(onBubbleTimeoutActionChange)
                },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.Dashboard,
                title = stringResource(R.string.bubble_preview_title),
                summary = stringResource(R.string.bubble_preview_summary),
                checked = state.settings.bubblePreviewEnabled,
                enabled = state.canChangeSettings && state.settings.bubbleEnabled,
                onCheckedChange = onBubblePreviewEnabledChange,
            )
        }
    }
}

/** 气泡停留可选秒数：0 = 不自动处理。与 ModulePreferences 的钳制区间一致。 */
private val BUBBLE_TIMEOUT_OPTIONS = listOf(0, 5, 8, 10, 15, 30)

@Composable
private fun bubbleTimeoutLabel(seconds: Int): String =
    if (seconds <= 0) {
        stringResource(R.string.bubble_timeout_never)
    } else {
        stringResource(R.string.bubble_timeout_value, seconds)
    }

/**
 * @author bomo 即时建议（P3-C7）：手电筒 / 耳机 / 新装应用 / 剪贴板。
 *
 * 四类各自独立开关，总闸关时整张卡置灰 —— 与「大关必须撤钩」同一套逻辑：
 * 建议总闸关闭后 SuggestionCenter 不再注册监听（见 SuggestionCenter.release 的时机说明）。
 */
@Composable
internal fun SuggestionCard(
    state: FrameworkConnectionState,
    onSuggestionEnabledChange: (Boolean) -> Unit,
    onSuggestionChildChange: (SuggestionKind, Boolean) -> Unit,
) {
    val masterOn = state.settings.suggestionEnabled
    CouiRowGroup {
        item {
            CouiSwitch(
                icon = Icons.Rounded.Lightbulb,
                title = stringResource(R.string.suggestion_title),
                summary = stringResource(R.string.suggestion_summary),
                checked = masterOn,
                enabled = state.canChangeSettings,
                onCheckedChange = onSuggestionEnabledChange,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.FlashlightOn,
                title = stringResource(R.string.suggestion_torch_title),
                summary = stringResource(R.string.suggestion_torch_summary),
                checked = state.settings.suggestionTorch,
                enabled = state.canChangeSettings && masterOn,
                onCheckedChange = { onSuggestionChildChange(SuggestionKind.TORCH, it) },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.Headphones,
                title = stringResource(R.string.suggestion_music_title),
                summary = stringResource(R.string.suggestion_music_summary),
                checked = state.settings.suggestionMusic,
                enabled = state.canChangeSettings && masterOn,
                onCheckedChange = { onSuggestionChildChange(SuggestionKind.MUSIC, it) },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.Download,
                title = stringResource(R.string.suggestion_install_title),
                summary = stringResource(R.string.suggestion_install_summary),
                checked = state.settings.suggestionInstall,
                enabled = state.canChangeSettings && masterOn,
                onCheckedChange = { onSuggestionChildChange(SuggestionKind.INSTALL, it) },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.ContentPaste,
                title = stringResource(R.string.suggestion_clipboard_title),
                summary = stringResource(R.string.suggestion_clipboard_summary),
                checked = state.settings.suggestionClipboard,
                enabled = state.canChangeSettings && masterOn,
                onCheckedChange = { onSuggestionChildChange(SuggestionKind.CLIPBOARD, it) },
            )
        }
    }
}

/**
 * @author bomo 系统外观（P3-A2）：横条沉浸。
 *
 * 与系统自带的「隐藏手势指示条」不是一回事 —— 那个连 inset 一起撤，应用会重新布局下沉；
 * 这里只让横条空闲时不绘制，碰到底部才出现，布局从头到尾不动。
 */
@Composable
internal fun SystemChromeCard(
    state: FrameworkConnectionState,
    onNavHandleImmersiveChange: (Boolean) -> Unit,
) {
    CouiRowGroup {
        item {
            CouiSwitch(
                icon = Icons.Rounded.VisibilityOff,
                title = stringResource(R.string.nav_handle_immersive_title),
                summary = stringResource(R.string.nav_handle_immersive_summary),
                checked = state.settings.navHandleImmersive,
                onCheckedChange = onNavHandleImmersiveChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}

/**
 * @author bomo 系统域：多任务与桌面。
 *
 * 目前只有「重启后清空最近任务」一项；后续的多任务隐藏（小窗/迷你窗粒度）也会落在这张卡里，
 * 所以卡名用的是「多任务」，不是「重启清空」。
 */
@Composable
internal fun SystemRecentsCard(
    state: FrameworkConnectionState,
    onRecentsClearOnBootChange: (Boolean) -> Unit,
) {
    CouiRowGroup {
        item {
            CouiSwitch(
                icon = Icons.Rounded.History,
                title = stringResource(R.string.recents_clear_boot_title),
                summary = stringResource(R.string.recents_clear_boot_summary),
                checked = state.settings.recentsClearOnBoot,
                onCheckedChange = onRecentsClearOnBootChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}

@Composable
internal fun WindowInteractionCard(
    state: FrameworkConnectionState,
    onOutsideTapCloseModeChange: (OutsideTapCloseMode) -> Unit,
    onHandleSwipeUpToMiniEnabledChange: (Boolean) -> Unit,
    onMiniLongPressActionChange: (String) -> Unit,
    onAutoDockEnabledChange: (Boolean) -> Unit,
    onNavigateToAutoDockApps: () -> Unit,
) {
    val modes = OutsideTapCloseMode.entries
    val longPressActions =
        listOf(
            ModulePreferences.LONG_PRESS_ACTION_OFF,
            ModulePreferences.LONG_PRESS_ACTION_MUTE,
            ModulePreferences.LONG_PRESS_ACTION_PAUSE,
        )
    CouiRowGroup {
        item {
            CouiSpinner(
                icon = Icons.Rounded.TouchApp,
                title = stringResource(R.string.outside_tap_close_title),
                summary = stringResource(R.string.outside_tap_close_summary),
                entries =
                    listOf(
                        stringResource(R.string.outside_tap_mode_disabled),
                        stringResource(R.string.outside_tap_mode_single),
                        stringResource(R.string.outside_tap_mode_double),
                    ),
                selectedIndex = modes.indexOf(state.settings.outsideTapCloseMode),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    modes.getOrNull(index)?.let(onOutsideTapCloseModeChange)
                },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.SwipeUp,
                title = stringResource(R.string.handle_swipe_up_to_mini_title),
                summary = stringResource(R.string.handle_swipe_up_to_mini_summary),
                checked = state.settings.handleSwipeUpToMiniEnabled,
                onCheckedChange = onHandleSwipeUpToMiniEnabledChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiSpinner(
                icon = Icons.Rounded.VolumeOff,
                title = stringResource(R.string.mini_long_press_action_title),
                summary = stringResource(R.string.mini_long_press_action_summary),
                entries =
                    listOf(
                        stringResource(R.string.mini_long_press_action_off),
                        stringResource(R.string.mini_long_press_action_mute),
                        stringResource(R.string.mini_long_press_action_pause),
                    ),
                selectedIndex =
                    longPressActions.indexOf(state.settings.miniLongPressAction).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    longPressActions.getOrNull(index)?.let(onMiniLongPressActionChange)
                },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.OpenWith,
                title = stringResource(R.string.auto_dock_title),
                summary = stringResource(R.string.auto_dock_summary),
                checked = state.settings.autoDockEnabled,
                onCheckedChange = onAutoDockEnabledChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiArrow(
                icon = Icons.Rounded.Apps,
                title = stringResource(R.string.auto_dock_apps_row),
                summary = stringResource(R.string.auto_dock_apps_row_summary),
                valueText =
                    if (state.settings.autoDockPackages.isEmpty()) {
                        stringResource(R.string.auto_dock_apps_empty)
                    } else {
                        stringResource(
                            R.string.auto_dock_apps_value,
                            state.settings.autoDockPackages.size,
                        )
                    },
                onClick = onNavigateToAutoDockApps,
                enabled = state.canChangeSettings,
            )
        }
    }
}

@Composable
internal fun RuntimeCard(state: FrameworkConnectionState, onRequestScopes: () -> Unit) {
    val presentation = frameworkPresentation(state)
    CouiRowGroup {
        item {
            CouiInfo(
                icon = Icons.Rounded.ElectricalServices,
                title = stringResource(R.string.framework_service_title),
                summary = presentation.summary,
                endActions = { CouiValueText(presentation.label) },
            )
        }
        item {
            if (state.status == FrameworkConnectionStatus.Connected && state.missingScopes.isNotEmpty()) {
                CouiArrow(
                    icon = Icons.Rounded.AccountTree,
                    title = stringResource(R.string.scope_title),
                    summary =
                        if (state.isRequestingScope) stringResource(R.string.scope_requesting)
                        else if (state.issue == FrameworkConnectionIssue.ScopeRequestFailed) {
                            stringResource(R.string.scope_request_failed)
                        } else {
                            stringResource(R.string.scope_missing, state.missingScopes.joinToString(" · "))
                        },
                    onClick = onRequestScopes,
                    enabled = state.canRequestScope,
                )
            } else {
                CouiInfo(
                    icon = Icons.Rounded.AccountTree,
                    title = stringResource(R.string.scope_title),
                    summary =
                        if (state.status == FrameworkConnectionStatus.Connected) {
                            stringResource(R.string.scope_complete)
                        } else {
                            stringResource(R.string.scope_waiting)
                        },
                )
            }
        }
        item {
            CouiInfo(
                icon = Icons.Rounded.Dashboard,
                title = stringResource(R.string.implementation_state_title),
                summary = stringResource(R.string.implementation_state_summary),
                endActions = {
                    CouiValueText(stringResource(R.string.implementation_state_value))
                },
            )
        }
    }
}

@Composable
internal fun AboutCard() {
    CouiRowGroup {
        item {
            CouiInfo(
                icon = Icons.Rounded.Code,
                title = stringResource(R.string.implementation_principle_title),
                summary = stringResource(R.string.implementation_principle_summary),
            )
        }
        item {
            CouiInfo(
                icon = Icons.Rounded.Info,
                title = stringResource(R.string.independent_project_title),
                summary = stringResource(R.string.independent_project_summary),
            )
        }
    }
}