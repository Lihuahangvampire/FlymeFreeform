package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.SidebarPauseSettings
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiNoteCard
import io.github.mangi.flymefreeform.ui.coui.CouiSlider
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch
import kotlin.math.roundToInt

/**
 * SidebarPause 移植卡片（系统页，紧挨「侧滑返回」）。
 *
 * 打开后：屏幕边缘内滑并停住（默认 200ms）直接呼出智能侧边栏面板；直接滑走仍是系统返回。
 * 隐藏全局浮标需要侧边栏进程配合，故 Hook 同时装在 SystemUI 与智慧侧边栏两个作用域。
 */
@Composable
internal fun SystemSidebarPauseCard(
    state: FrameworkConnectionState,
    onSidebarPauseChange: (SidebarPauseSettings) -> Unit,
) {
    val pause = state.settings.sidebarPause
    val enabled = pause.enabled && state.canChangeSettings
    CouiCardGroup(title = stringResource(R.string.category_system_sidebar_pause_title)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.Swipe,
                title = stringResource(R.string.sidebar_pause_title),
                summary = stringResource(R.string.sidebar_pause_summary),
                checked = pause.enabled,
                onCheckedChange = { onSidebarPauseChange(pause.copy(enabled = it)) },
                enabled = state.canChangeSettings,
            )
        }
        item {
            SidebarPauseHoldSlider(
                confirmedValue = pause.holdMs,
                isUpdating = state.isUpdating,
                enabled = enabled,
                onCommit = { onSidebarPauseChange(pause.copy(holdMs = it)) },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.ArrowBack,
                title = stringResource(R.string.sidebar_pause_left_title),
                summary = stringResource(R.string.sidebar_pause_edge_summary),
                checked = pause.left,
                onCheckedChange = { onSidebarPauseChange(pause.copy(left = it)) },
                enabled = enabled,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.ArrowForward,
                title = stringResource(R.string.sidebar_pause_right_title),
                summary = stringResource(R.string.sidebar_pause_edge_summary),
                checked = pause.right,
                onCheckedChange = { onSidebarPauseChange(pause.copy(right = it)) },
                enabled = enabled,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.VisibilityOff,
                title = stringResource(R.string.sidebar_pause_hide_bar_title),
                summary = stringResource(R.string.sidebar_pause_hide_bar_summary),
                checked = pause.hideBar,
                onCheckedChange = { onSidebarPauseChange(pause.copy(hideBar = it)) },
                enabled = enabled,
            )
        }
    }
    CouiNoteCard(
        title = stringResource(R.string.sidebar_pause_note_title),
        summary = stringResource(R.string.sidebar_pause_note_summary),
    )
}

@Composable
private fun SidebarPauseHoldSlider(
    confirmedValue: Int,
    isUpdating: Boolean,
    enabled: Boolean,
    onCommit: (Int) -> Unit,
) {
    var draftValue by rememberSaveable { mutableFloatStateOf(confirmedValue.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(confirmedValue, isUpdating, enabled) {
        if (!dragging && !isUpdating) draftValue = confirmedValue.toFloat()
    }
    CouiSlider(
        icon = Icons.Rounded.Timer,
        title = stringResource(R.string.sidebar_pause_hold_title),
        summary = stringResource(R.string.sidebar_pause_hold_summary),
        valueText = stringResource(R.string.sidebar_pause_hold_value, draftValue.roundToInt()),
        value = draftValue,
        valueRange =
            SidebarPauseSettings.MIN_HOLD_MS.toFloat()..SidebarPauseSettings.MAX_HOLD_MS.toFloat(),
        steps =
            (SidebarPauseSettings.MAX_HOLD_MS - SidebarPauseSettings.MIN_HOLD_MS) /
                SidebarPauseSettings.HOLD_STEP_MS - 1,
        enabled = enabled,
        onValueChange = { value ->
            dragging = true
            draftValue = SidebarPauseSettings.coerceHoldMs(value.roundToInt()).toFloat()
        },
        onValueChangeFinished = {
            dragging = false
            val value = SidebarPauseSettings.coerceHoldMs(draftValue.roundToInt())
            if (value != confirmedValue) onCommit(value)
        },
    )
}