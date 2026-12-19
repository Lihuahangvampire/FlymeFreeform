package io.github.mangi.flymefreeform.ui

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModuleCategory
import io.github.mangi.flymefreeform.config.WindowGestureAction
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiNoteCard
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch
import io.github.mangi.flymefreeform.ui.coui.CouiSwitchRow

/**
 * @author bomo 小窗域（底栏第二页）的卡片序列。
 *
 * 与 `NotifyTab` 同样的理由从 `ControlScreen` 抽出来：那个文件已顶到行数门禁基线，
 * 每加一项小窗功能都要它涨几行。这里只管「小窗页有哪些卡片、按什么顺序」。
 *
 * [state] 用来画大类总闸（它永远可点），[cardState] 是总闸关闭后置灰过的副本。
 */
internal fun LazyListScope.zoomTab(
    state: FrameworkConnectionState,
    cardState: FrameworkConnectionState,
    onCategoryEnabledChange: (ModuleCategory, Boolean) -> Unit,
    onZoomMaxWindowsChange: (Int) -> Unit,
    onCascadeStepDpChange: (Int) -> Unit,
    onZoomAllowAnyAppChange: (Boolean) -> Unit,
    onEdgeDragFullScreenChange: (Boolean) -> Unit,
    onParallelZoomChange: (Boolean) -> Unit,
    onZoomLaunchNoticeChange: (Boolean) -> Unit,
    onZoomLaunchControlCenterChange: (Boolean) -> Unit,
    onZoomLaunchInterAppChange: (Boolean) -> Unit,
    onZoomLandscapeSideChange: (Int) -> Unit,
    onFloatHandleMaxChange: (Int) -> Unit,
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
    item(key = "zoom_gate") {
        CouiSwitchRow(
            title = stringResource(R.string.category_zoom_title),
            summary = stringResource(R.string.category_zoom_summary),
            checked = state.settings.categoryZoomEnabled,
            enabled = state.canChangeSettings,
            onCheckedChange = { onCategoryEnabledChange(ModuleCategory.Zoom, it) },
        )
    }
    // 总闸关掉时整页只留总闸：撤钩之后这些开关改不了任何行为，摆着只会让人以为「开了」。
    if (!state.settings.categoryZoomEnabled) {
        item(key = "zoom_off_note") {
            CouiNoteCard(
                title = stringResource(R.string.category_off_note_title),
                summary = stringResource(R.string.category_off_note_summary),
            )
        }
        return
    }
    item(key = "zoom_limit") {
        ZoomLimitCard(
            state = cardState,
            onZoomMaxWindowsChange = onZoomMaxWindowsChange,
            onCascadeStepDpChange = onCascadeStepDpChange,
            onZoomAllowAnyAppChange = onZoomAllowAnyAppChange,
        )
    }
    item(key = "zoom_gesture") {
        ZoomGestureCard(
            state = cardState,
            onEdgeDragFullScreenChange = onEdgeDragFullScreenChange,
        )
    }
    item(key = "zoom_parallel") {
        // @author bomo 平行小窗（P4-F）：默认关，独立成卡，不与「轻量打开」混在一起。
        CouiCardGroup(title = stringResource(R.string.category_parallel_title)) {
            item {
                CouiSwitch(
                    icon = Icons.Rounded.Splitscreen,
                    title = stringResource(R.string.parallel_zoom_title),
                    summary = stringResource(R.string.parallel_zoom_summary),
                    checked = cardState.settings.parallelZoomEnabled,
                    onCheckedChange = onParallelZoomChange,
                    enabled = cardState.canChangeSettings,
                )
            }
        }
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
            onWindowGestureOutsideSingleChange = onWindowGestureOutsideSingleChange,
            onWindowGestureOutsideDoubleChange = onWindowGestureOutsideDoubleChange,
            onWindowGestureHandleSingleChange = onWindowGestureHandleSingleChange,
            onWindowGestureHandleDoubleChange = onWindowGestureHandleDoubleChange,
            onWindowGestureZoomHandleSingleChange = onWindowGestureZoomHandleSingleChange,
            onWindowGestureZoomHandleDoubleChange = onWindowGestureZoomHandleDoubleChange,
            onCloseIncludesMiniChange = onCloseIncludesMiniChange,
            onMiniLongPressActionChange = onMiniLongPressActionChange,
            onAutoDockEnabledChange = onAutoDockEnabledChange,
            onNavigateToAutoDockApps = onNavigateToAutoDockApps,
        )
    }
}
