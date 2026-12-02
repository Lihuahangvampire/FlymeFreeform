/*
 * FlymeFreeform — 系统页的三张卡（系统外观 / 多任务 / 内容拖拽）。
 *
 * 从 `SettingsCards.kt` 拆出来：那个文件已经进了行数基线，规则是「基线内只许变小」，
 * 所以系统域后续新增的卡片都落在这里，不再往 `SettingsCards.kt` 里加。
 */

package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiRowGroup
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch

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
    onRecentsHideMiniChange: (Boolean) -> Unit,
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
        item {
            CouiSwitch(
                icon = Icons.Rounded.VisibilityOff,
                title = stringResource(R.string.recents_hide_mini_title),
                summary = stringResource(R.string.recents_hide_mini_summary),
                checked = state.settings.recentsHideMini,
                onCheckedChange = onRecentsHideMiniChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}

/**
 * @author bomo 系统域：内容拖拽（长按文本/图片拖出 → 拖到侧边或另一个应用）。
 *
 * 开关与名单分开两行：名单为空时开关本身不生效（`dragUnlockActive`），
 * 所以先点开关不会有任何效果 —— 这一点写在 summary 里，避免用户以为坏了。
 */
@Composable
internal fun SystemDragCard(
    state: FrameworkConnectionState,
    onDragUnlockEnabledChange: (Boolean) -> Unit,
    onNavigateToDragUnlockApps: () -> Unit,
) {
    CouiRowGroup {
        item {
            CouiSwitch(
                icon = Icons.Rounded.OpenWith,
                title = stringResource(R.string.drag_unlock_title),
                summary = stringResource(R.string.drag_unlock_summary),
                checked = state.settings.dragUnlockEnabled,
                onCheckedChange = onDragUnlockEnabledChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiArrow(
                icon = Icons.Rounded.Apps,
                title = stringResource(R.string.drag_unlock_apps_row),
                summary = stringResource(R.string.drag_unlock_apps_row_summary),
                valueText =
                    if (state.settings.dragUnlockPackages.isEmpty()) {
                        stringResource(R.string.drag_unlock_apps_empty)
                    } else {
                        stringResource(
                            R.string.drag_unlock_apps_value,
                            state.settings.dragUnlockPackages.size,
                        )
                    },
                onClick = onNavigateToDragUnlockApps,
                enabled = state.canChangeSettings,
            )
        }
    }
}
