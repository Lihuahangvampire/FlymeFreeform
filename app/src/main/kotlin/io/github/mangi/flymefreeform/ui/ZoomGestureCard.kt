package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SwipeUp
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.WindowGestureAction
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPick
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch

/**
 * @author bomo 小窗手势（P3-A2）。
 *
 * 垂直顺序按「先高频、后长按」排：四档点按手势（窗外两档、白条两档）→ 关闭连带开关 →
 * 侧边拖拽全屏 → 两条长按。
 *
 * 2026-12-19 重分组：小窗窗口自身的交互全部收进本卡。
 * 全局导航条与自动贴边不在这里（它们跟「平行小窗」一起在「拓展功能」卡）。
 */
@Composable
internal fun ZoomGestureCard(
    state: FrameworkConnectionState,
    onEdgeDragFullScreenChange: (Boolean) -> Unit,
    onWindowGestureOutsideSingleChange: (WindowGestureAction) -> Unit,
    onWindowGestureOutsideDoubleChange: (WindowGestureAction) -> Unit,
    onWindowGestureZoomHandleSingleChange: (WindowGestureAction) -> Unit,
    onWindowGestureZoomHandleDoubleChange: (WindowGestureAction) -> Unit,
    onCloseIncludesMiniChange: (Boolean) -> Unit,
    onMiniLongPressActionChange: (String) -> Unit,
    onFloatStripLongPressActionChange: (String) -> Unit,
) {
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
    val zoomHandleSingle = state.settings.windowGestureZoomHandleSingle
    val zoomHandleDouble = state.settings.windowGestureZoomHandleDouble
    val doubleArmed = double != WindowGestureAction.None
    val zoomHandleDoubleArmed = zoomHandleDouble != WindowGestureAction.None
    val longPressActions =
        listOf(
            ModulePreferences.LONG_PRESS_ACTION_OFF,
            ModulePreferences.LONG_PRESS_ACTION_MUTE,
            ModulePreferences.LONG_PRESS_ACTION_PAUSE,
        )
    val longPressLabels =
        listOf(
            stringResource(R.string.mini_long_press_action_off),
            stringResource(R.string.mini_long_press_action_mute),
            stringResource(R.string.mini_long_press_action_pause),
        )
    CouiCardGroup(title = stringResource(R.string.category_zoom_gesture_title)) {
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
        // @author bomo 小窗自己那条底部小白条（2026-12-19）：与系统导航条分属两张卡。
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
            CouiSwitch(
                icon = Icons.Rounded.OpenInFull,
                title = stringResource(R.string.edge_drag_full_screen_title),
                summary = stringResource(R.string.edge_drag_full_screen_summary),
                checked = state.settings.edgeDragFullScreen,
                onCheckedChange = onEdgeDragFullScreenChange,
                enabled = state.canChangeSettings,
            )
        }
        // @author bomo 长按拆成两条（2026-12-19）：迷你小窗与应用浮标条各一个三态，互不影响。
        item {
            CouiPick(
                icon = Icons.Rounded.VolumeOff,
                title = stringResource(R.string.mini_long_press_action_title),
                summary = stringResource(R.string.mini_long_press_action_summary),
                entries = longPressLabels,
                selectedIndex =
                    longPressActions.indexOf(state.settings.miniLongPressAction).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    longPressActions.getOrNull(index)?.let(onMiniLongPressActionChange)
                },
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.Smartphone,
                title = stringResource(R.string.float_strip_long_press_action_title),
                summary = stringResource(R.string.float_strip_long_press_action_summary),
                entries = longPressLabels,
                selectedIndex =
                    longPressActions
                        .indexOf(
                            ModulePreferences.longPressActionOf(
                                state.settings.floatStripLongPressMute,
                                state.settings.floatStripLongPressPause,
                            ),
                        ).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    longPressActions.getOrNull(index)?.let(onFloatStripLongPressActionChange)
                },
            )
        }
    }
}
