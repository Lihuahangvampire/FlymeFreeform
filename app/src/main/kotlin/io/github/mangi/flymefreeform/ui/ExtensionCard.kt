package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material.icons.rounded.SwipeUp
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.WindowGestureAction
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPick
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch

/*
 * @author bomo 「拓展功能」卡（2026-12-19 由原「平行小窗」卡扩成）。
 *
 * 分组口径（用户定）：跟「窗口本身」直接相关的手势放「小窗手势」卡；
 * 这一张放的是平行小窗，以及作用于窗口之外的几条 —— 全局导航条单击 / 双击、自动贴边与贴边名单。
 */

@Composable
internal fun ExtensionCard(
    state: FrameworkConnectionState,
    onParallelZoomChange: (Boolean) -> Unit,
    onWindowGestureHandleSingleChange: (WindowGestureAction) -> Unit,
    onWindowGestureHandleDoubleChange: (WindowGestureAction) -> Unit,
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
            WindowGestureAction.Exchange,
        )
    val gestureLabels =
        listOf(
            stringResource(R.string.window_gesture_action_none),
            stringResource(R.string.window_gesture_action_close),
            stringResource(R.string.window_gesture_action_mini),
            stringResource(R.string.window_gesture_action_bubble),
            stringResource(R.string.window_gesture_action_home),
            stringResource(R.string.window_gesture_action_exchange),
        )
    val handleSingle = state.settings.windowGestureHandleSingle
    val handleDouble = state.settings.windowGestureHandleDouble
    val handleDoubleArmed = handleDouble != WindowGestureAction.None
    CouiCardGroup(title = stringResource(R.string.category_extension_title)) {
        // @author bomo 平行小窗（P4-F）：默认关，并入本卡。
        item {
            CouiSwitch(
                icon = Icons.Rounded.Splitscreen,
                title = stringResource(R.string.parallel_zoom_title),
                summary = stringResource(R.string.parallel_zoom_summary),
                checked = state.settings.parallelZoomEnabled,
                onCheckedChange = onParallelZoomChange,
                enabled = state.canChangeSettings,
            )
        }
        // @author bomo 系统导航条（2026-12-19）：旁听 SystemUI 的 OplusNavigationHandle，两档。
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
