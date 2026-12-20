package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SwipeUp
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.WindowGestureAction
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiInfo
import io.github.mangi.flymefreeform.ui.coui.CouiPick
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch
import io.github.mangi.flymefreeform.ui.coui.CouiValueText

/**
 * @author bomo 小窗手势（P3-A2），2026-12-19 改为「按交互位置」建模。
 *
 * 组织原则：一张卡 = 一个交互位置，卡内一行 = 一个手势。位置与手势的对应关系是从
 * `oplus-services.jar` 反编译（`FlexibleCaptionView` 的 actionFlag、`FlexibleTaskScaleManager`
 * 的 `getGestureMode`）核出来的，不是推测，所以每个位置下都先把「系统已有的手势」用只读行占住，
 * 再由我们的可配行去占系统留空的位置。
 *
 * 位置划分：
 * 1. 浮窗底部（系统叫 float bottom，即缩放手柄）：系统有上滑关闭 / 下滑全屏 / 左右快甩收浮标 /
 *    拖动缩放；系统没有点是「单击、双击、长按」，三行归我们。
 * 2. 四角与侧边：系统有角上滑收迷你窗、角下滑还原、角拖动对角缩放、外圈拖动移窗；系统没有点的
 *    是侧边拖拽全屏，所以这一行是开关。
 * 3. 窗口外：系统不拦截，点击直接落到下方应用（C17 实机验证；C16 反编译里那条「单击隐藏浮窗」
 *    在真机上不成立，已删掉，不留假标注）。
 * 4. 迷你窗与浮标：系统单击展开、上滑关闭、拖动移动、拖到边缘变浮标；长按空着。
 *
 * 所有可改项的默认值都取系统原生行为，下拉里原生那一档带「（原生）」后缀，用户不用猜。
 *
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
    onWindowGestureZoomHandleLongChange: (WindowGestureAction) -> Unit,
    onWindowGestureZoomHandleSwipeUpChange: (WindowGestureAction) -> Unit,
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
    // @author bomo 2026-12-19：下拉里给「系统原生的那一档」加后缀，用户不用点开猜。
    // 无动作＝系统原样（这一格不拦截）；上滑的关闭小窗＝系统原本的上滑行为。
    val nativeSuffix = stringResource(R.string.gesture_entry_native_suffix)
    val gestureEntries =
        gestureLabels.mapIndexed { index, label ->
            if (gestureOptions[index] == WindowGestureAction.None) label + nativeSuffix else label
        }
    val single = state.settings.windowGestureOutsideSingle
    val double = state.settings.windowGestureOutsideDouble
    val zoomHandleSingle = state.settings.windowGestureZoomHandleSingle
    val zoomHandleDouble = state.settings.windowGestureZoomHandleDouble
    val zoomHandleLong = state.settings.windowGestureZoomHandleLong
    val zoomHandleSwipeUp = state.settings.windowGestureZoomHandleSwipeUp

    /**
     * @author bomo 上滑这一位只有两档，因为它是**原生模式重映射**，不是我们抢事件：
     * 系统原生结果是 mode 0（关闭浮窗），模块以前无条件改成 mode 4（收成迷你窗）。
     * 现在让用户自己选，选什么就把 mode 交成什么，别的 mode 值没有可靠依据，不摆出来。
     */
    val swipeUpOptions = listOf(WindowGestureAction.Close, WindowGestureAction.MiniFloat)
    val swipeUpLabels =
        listOf(
            stringResource(R.string.window_gesture_action_close),
            stringResource(R.string.window_gesture_action_mini),
        )
    val swipeUpEntries =
        swipeUpLabels.mapIndexed { index, label ->
            if (swipeUpOptions[index] == WindowGestureAction.Close) label + nativeSuffix else label
        }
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
    val longPressEntries =
        longPressLabels.mapIndexed { index, label ->
            if (longPressActions[index] == ModulePreferences.LONG_PRESS_ACTION_OFF) {
                label + nativeSuffix
            } else {
                label
            }
        }
    val canChange = state.canChangeSettings
    // @author bomo 2026-12-20：系统默认手势只读行默认隐藏，由小窗页顶部的「系统默认手势」开关控制。
    val showSystemGestures = state.settings.showSystemGestures
    CouiCardGroup(title = stringResource(R.string.zoom_gesture_section_handle)) {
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
                entries = gestureEntries,
                selectedIndex = gestureOptions.indexOf(zoomHandleSingle).coerceAtLeast(0),
                enabled = canChange,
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
                entries = gestureEntries,
                selectedIndex = gestureOptions.indexOf(zoomHandleDouble).coerceAtLeast(0),
                enabled = canChange,
                onSelectedIndexChange = { index ->
                    gestureOptions.getOrNull(index)?.let(onWindowGestureZoomHandleDoubleChange)
                },
            )
        }
        // @author bomo 2026-12-19：系统在浮窗底部只认滑动与拖动，长按是空位，所以由我们占。
        item {
            CouiPick(
                icon = Icons.Rounded.TouchApp,
                title = stringResource(R.string.window_gesture_zoom_handle_long_title),
                summary = stringResource(R.string.window_gesture_zoom_handle_long_summary),
                entries = gestureEntries,
                selectedIndex = gestureOptions.indexOf(zoomHandleLong).coerceAtLeast(0),
                enabled = canChange,
                onSelectedIndexChange = { index ->
                    gestureOptions.getOrNull(index)?.let(onWindowGestureZoomHandleLongChange)
                },
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.SwipeUp,
                title = stringResource(R.string.window_gesture_zoom_handle_swipe_up_title),
                summary = stringResource(R.string.window_gesture_zoom_handle_swipe_up_summary),
                entries = swipeUpEntries,
                selectedIndex = swipeUpOptions.indexOf(zoomHandleSwipeUp).coerceAtLeast(0),
                enabled = canChange,
                onSelectedIndexChange = { index ->
                    swipeUpOptions.getOrNull(index)?.let(onWindowGestureZoomHandleSwipeUpChange)
                },
            )
        }
        if (showSystemGestures) {
            item { SystemGestureRow(R.string.system_gesture_swipe_down, R.string.system_action_fullscreen) }
            item { SystemGestureRow(R.string.system_gesture_swipe_side, R.string.system_action_side_pill) }
            item { SystemGestureRow(R.string.system_gesture_drag, R.string.system_action_resize) }
        }
    }
    CouiCardGroup(title = stringResource(R.string.zoom_gesture_section_corner)) {
        if (showSystemGestures) {
            item { SystemGestureRow(R.string.system_gesture_corner_up, R.string.system_action_to_mini) }
            item { SystemGestureRow(R.string.system_gesture_corner_down, R.string.system_action_restore) }
            item { SystemGestureRow(R.string.system_gesture_corner_drag, R.string.system_action_resize) }
            item { SystemGestureRow(R.string.system_gesture_outer_drag, R.string.system_action_move) }
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.OpenInFull,
                title = stringResource(R.string.edge_drag_full_screen_title),
                summary = stringResource(R.string.edge_drag_full_screen_summary),
                checked = state.settings.edgeDragFullScreen,
                onCheckedChange = onEdgeDragFullScreenChange,
                enabled = canChange,
            )
        }
    }
    CouiCardGroup(title = stringResource(R.string.zoom_gesture_section_outside)) {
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
                entries = gestureEntries,
                selectedIndex = gestureOptions.indexOf(single).coerceAtLeast(0),
                enabled = canChange,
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
                entries = gestureEntries,
                selectedIndex = gestureOptions.indexOf(double).coerceAtLeast(0),
                enabled = canChange,
                onSelectedIndexChange = { index ->
                    gestureOptions.getOrNull(index)?.let(onWindowGestureOutsideDoubleChange)
                },
            )
        }
        // @author bomo 2026-12-19：原来这里有两行只读标注「系统单击 → 隐藏浮窗」「双击 → 无动作」，
        // 那是照 C16 反编译矩阵写的；C17 实机无模块时，窗外单击与双击都不碰小窗，直接落到下方应用。
        // 留着会误导，删掉换成一句准确的：系统原生对窗外点击不拦截。
        if (showSystemGestures) {
            item { SystemGestureRow(R.string.system_gesture_outside_tap, R.string.system_action_passthrough) }
        }
        // 只有某个手势位选了「关闭小窗」时，这一行才有意义。
        if (single == WindowGestureAction.Close ||
            double == WindowGestureAction.Close ||
            zoomHandleSingle == WindowGestureAction.Close ||
            zoomHandleDouble == WindowGestureAction.Close ||
            zoomHandleLong == WindowGestureAction.Close
        ) {
            item {
                CouiSwitch(
                    icon = Icons.Rounded.Layers,
                    title = stringResource(R.string.close_includes_mini_title),
                    summary = stringResource(R.string.close_includes_mini_summary),
                    checked = state.settings.closeIncludesMini,
                    onCheckedChange = onCloseIncludesMiniChange,
                    enabled = canChange,
                )
            }
        }
    }
    CouiCardGroup(title = stringResource(R.string.zoom_gesture_section_mini)) {
        // @author bomo 2026-12-19：这四行是系统原生在迷你浮窗上的动作，改写成「对谁做什么」的说法，
        // 以前只写「单击 / 展开」这种，分不清说的是迷你浮窗还是普通小窗。
        if (showSystemGestures) {
            item { SystemGestureRow(R.string.mini_gesture_tap, R.string.mini_action_expand) }
            item { SystemGestureRow(R.string.mini_gesture_swipe_up, R.string.mini_action_close) }
            item { SystemGestureRow(R.string.mini_gesture_drag, R.string.mini_action_move) }
            item { SystemGestureRow(R.string.mini_gesture_drag_to_edge, R.string.mini_action_edge_pill) }
        }
        // @author bomo 长按拆成两条（2026-12-19）：迷你小窗与应用浮标条各一个三态，互不影响。
        item {
            CouiPick(
                icon = Icons.Rounded.VolumeOff,
                title = stringResource(R.string.mini_long_press_action_title),
                summary = stringResource(R.string.mini_long_press_action_summary),
                entries = longPressEntries,
                selectedIndex =
                    longPressActions.indexOf(state.settings.miniLongPressAction).coerceAtLeast(0),
                enabled = canChange,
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
                entries = longPressEntries,
                selectedIndex =
                    longPressActions
                        .indexOf(
                            ModulePreferences.longPressActionOf(
                                state.settings.floatStripLongPressMute,
                                state.settings.floatStripLongPressPause,
                            ),
                        ).coerceAtLeast(0),
                enabled = canChange,
                onSelectedIndexChange = { index ->
                    longPressActions.getOrNull(index)?.let(onFloatStripLongPressActionChange)
                },
            )
        }
    }
}

/**
 * @author bomo 系统自带手势的只读行（2026-12-19）：左边手势名，右边系统动作，灰字 + 锁图标。
 *
 * 这些行不可点、不写配置，作用是把「这个位置系统已经占了什么」摆出来，避免把我们的开关
 * 误当成系统的行为，也避免以后重复实现系统已有的手势。
 */
@Composable
private fun SystemGestureRow(
    gestureRes: Int,
    actionRes: Int,
) {
    CouiInfo(
        icon = Icons.Rounded.Lock,
        title = stringResource(gestureRes),
        endActions = {
            CouiValueText(
                text = stringResource(actionRes),
                modifier = Modifier.weight(1f),
            )
        },
    )
}

