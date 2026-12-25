package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.SidebarPauseSettings
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiNoteCard
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch

/**
 * SidebarPause 卡片（系统页，紧挨「侧滑返回」）。
 *
 * 打开后：从屏幕边缘向内滑到最远距离，系统返回图标变为四宫格「更多」，此时松手呼出
 * 智能侧边栏；未到最远距离就松手则保持系统原生取消行为，不再有「停顿时长」概念。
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