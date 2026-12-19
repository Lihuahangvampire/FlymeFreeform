package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.SwipeUp
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.WindowGestureAction
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPick
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch

/*
 * @author bomo 「窗口交互」卡（2026-12-19 从 SettingsCards.kt 拆出）。
 *
 * 拆出来的原因只有一条：这张卡随手势位模型一路长，把 SettingsCards.kt 顶过了行数门禁基线。
 * 内容没动：小窗关闭手势四行（窗外单击 / 窗外双击 / 小白条单击 / 小白条双击）、
 * 「同时关闭迷你浮窗」条件开关、长按迷你窗动作、自动贴边与名单入口。
 */

@Composable
internal fun WindowInteractionCard(
    state: FrameworkConnectionState,
    onWindowGestureOutsideSingleChange: (WindowGestureAction) -> Unit,
    onWindowGestureOutsideDoubleChange: (WindowGestureAction) -> Unit,
    onWindowGestureHandleSingleChange: (WindowGestureAction) -> Unit,
    onWindowGestureHandleDoubleChange: (WindowGestureAction) -> Unit,
    onWindowGestureZoomHandleSingleChange: (WindowGestureAction) -> Unit,
    onWindowGestureZoomHandleDoubleChange: (WindowGestureAction) -> Unit,
    onCloseIncludesMiniChange: (Boolean) -> Unit,
    onMiniLongPressActionChange: (String) -> Unit,
    onAutoDockEnabledChange: (Boolean) -> Unit,
    onNavigateToAutoDockApps: () -> Unit,
) {
    // @author bomo 手势位模型（2026-12-19 全接线）：五档都有真实执行通道 ——
    // 关窗 / 收迷你浮窗走原厂 exitFlexibleTask 与 switchStateAll，
    // 收迷你气泡走 notifyFlexibleTaskEvent(2002)，回桌面起 HOME intent。
    val gestureOptions =
        listOf(
            WindowGestureAction.None,
            WindowGestureAction.Close,
            WindowGestureAction.MiniFloat,
            WindowGestureAction.MiniBubble,
            WindowGestureAction.Home,
        )
    val gestureLabels =
        listOf(
            stringResource(R.string.window_gesture_action_none),
            stringResource(R.string.window_gesture_action_close),
            stringResource(R.string.window_gesture_action_mini),
            stringResource(R.string.window_gesture_action_bubble),
            stringResource(R.string.window_gesture_action_home),
        )
    val single = state.settings.windowGestureOutsideSingle
    val double = state.settings.windowGestureOutsideDouble
    val handleSingle = state.settings.windowGestureHandleSingle
    val handleDouble = state.settings.windowGestureHandleDouble
    val zoomHandleSingle = state.settings.windowGestureZoomHandleSingle
    val zoomHandleDouble = state.settings.windowGestureZoomHandleDouble
    val doubleArmed = double != WindowGestureAction.None
    val handleDoubleArmed = handleDouble != WindowGestureAction.None
    val zoomHandleDoubleArmed = zoomHandleDouble != WindowGestureAction.None
    val longPressActions =
        listOf(
            ModulePreferences.LONG_PRESS_ACTION_OFF,
            ModulePreferences.LONG_PRESS_ACTION_MUTE,
            ModulePreferences.LONG_PRESS_ACTION_PAUSE,
        )
    CouiCardGroup(title = stringResource(R.string.category_window_interaction_title)) {
        item {
            CouiPick(
                icon = Icons.Rounded.TouchApp,
                title = stringResource(R.string.window_gesture_outside_single_title),
                summary =
                    if (doubleArmed) {
                        stringResource(R.string.window_gesture_outside_single_deferred_summary)
                    } else {
                        stringResource(R.string.window_gesture_outside_single_summary)
                    },
                entries = gestureLabels,
                selectedIndex = gestureOptions.indexOf(single).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    gestureOptions.getOrNull(index)?.let(onWindowGestureOutsideSingleChange)
                },
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.TouchApp,
                title = stringResource(R.string.window_gesture_outside_double_title),
                summary = stringResource(R.string.window_gesture_outside_double_summary),
                entries = gestureLabels,
                selectedIndex = gestureOptions.indexOf(double).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    gestureOptions.getOrNull(index)?.let(onWindowGestureOutsideDoubleChange)
                },
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.SwipeUp,
                title = stringResource(R.string.window_gesture_handle_single_title),
                summary =
                    if (handleDoubleArmed) {
                        stringResource(R.string.window_gesture_outside_single_deferred_summary)
                    } else {
                        stringResource(R.string.window_gesture_handle_single_summary)
                    },
                entries = gestureLabels,
                selectedIndex = gestureOptions.indexOf(handleSingle).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    gestureOptions.getOrNull(index)?.let(onWindowGestureHandleSingleChange)
                },
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.SwipeUp,
                title = stringResource(R.string.window_gesture_handle_double_title),
                summary = stringResource(R.string.window_gesture_handle_double_summary),
                entries = gestureLabels,
                selectedIndex = gestureOptions.indexOf(handleDouble).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    gestureOptions.getOrNull(index)?.let(onWindowGestureHandleDoubleChange)
                },
            )
        }
        // @author bomo 小窗自己那条底部小白条（2026-12-19）：与上面两条系统导航条分开两行。
        item {
            CouiPick(
                icon = Icons.Rounded.SwipeUp,
                title = stringResource(R.string.window_gesture_zoom_handle_single_title),
                summary =
                    if (zoomHandleDoubleArmed) {
                        stringResource(R.string.window_gesture_outside_single_deferred_summary)
                    } else {
                        stringResource(R.string.window_gesture_zoom_handle_single_summary)
                    },
                entries = gestureLabels,
                selectedIndex = gestureOptions.indexOf(zoomHandleSingle).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    gestureOptions.getOrNull(index)?.let(onWindowGestureZoomHandleSingleChange)
                },
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.SwipeUp,
                title = stringResource(R.string.window_gesture_zoom_handle_double_title),
                summary = stringResource(R.string.window_gesture_zoom_handle_double_summary),
                entries = gestureLabels,
                selectedIndex = gestureOptions.indexOf(zoomHandleDouble).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    gestureOptions.getOrNull(index)?.let(onWindowGestureZoomHandleDoubleChange)
                },
            )
        }
        // 只有某个手势位选了「关闭小窗」时，这一行才有意义。
        if (single == WindowGestureAction.Close ||
            double == WindowGestureAction.Close ||
            handleSingle == WindowGestureAction.Close ||
            handleDouble == WindowGestureAction.Close ||
            zoomHandleSingle == WindowGestureAction.Close ||
            zoomHandleDouble == WindowGestureAction.Close
        ) {
            item {
                CouiSwitch(
                    icon = Icons.Rounded.Layers,
                    title = stringResource(R.string.close_includes_mini_title),
                    summary = stringResource(R.string.close_includes_mini_summary),
                    checked = state.settings.closeIncludesMini,
                    onCheckedChange = onCloseIncludesMiniChange,
                    enabled = state.canChangeSettings,
                )
            }
        }
        item {
            CouiPick(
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
