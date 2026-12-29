package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.BubbleSettingChange
import io.github.mangi.flymefreeform.config.BubbleSettingKey
import io.github.mangi.flymefreeform.config.BubbleV4Settings
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPick
import io.github.mangi.flymefreeform.ui.coui.CouiSlider
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch
import kotlin.math.roundToInt

/**
 * 气泡通知 v5 设置卡：主开关/应用名单 + 消息提示 + 贴边把手与展开图标组 + 动效。
 *
 * v5 把旧四态（独立气泡/把手/对话态/全量态）收敛成一个容器：
 * 新消息提示 → 同高贴边把手 → 展开图标组，位置、图标大小与间距由下面一组参数控制。
 * 全部改动统一封装成 [BubbleSettingChange] 走唯一写入口。
 */
@Composable
internal fun BubbleCard(
    state: FrameworkConnectionState,
    onSettingChange: (BubbleSettingChange) -> Unit,
    onNavigateToBubbleApps: () -> Unit,
) {
    val settings = state.settings
    val v = settings.bubbleV4
    val editable = state.canChangeSettings
    val enabled = editable && settings.bubbleEnabled
    val res = LocalContext.current.resources

    CouiCardGroup(title = stringResource(R.string.bubble_group_main)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.NotificationsActive,
                title = stringResource(R.string.bubble_title),
                summary = stringResource(R.string.bubble_summary),
                checked = settings.bubbleEnabled,
                enabled = editable,
                onCheckedChange = { onSettingChange(BubbleSettingChange(BubbleSettingKey.ENABLED, flag = it)) },
            )
        }
        item {
            CouiArrow(
                icon = Icons.Rounded.Apps,
                title = stringResource(R.string.bubble_apps_row),
                summary = stringResource(R.string.bubble_apps_row_summary),
                valueText =
                    if (settings.bubblePackages.isEmpty()) {
                        stringResource(R.string.auto_dock_apps_empty)
                    } else {
                        stringResource(R.string.auto_dock_apps_value, settings.bubblePackages.size)
                    },
                onClick = onNavigateToBubbleApps,
                enabled = enabled,
            )
        }
        item {
            SettingSlider(
                icon = Icons.Rounded.Timer,
                title = stringResource(R.string.bubble_hint_duration_title),
                summary = stringResource(R.string.bubble_hint_duration_summary),
                value = v.hintDurationSeconds,
                range = BubbleV4Settings.MIN_HINT_DURATION_SECONDS..BubbleV4Settings.MAX_HINT_DURATION_SECONDS,
                enabled = enabled,
                valueLabel = { res.getString(R.string.bubble_value_seconds, it) },
                onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.HINT_DURATION, number = it)) },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.Layers,
                title = stringResource(R.string.bubble_handle_show_title),
                summary = stringResource(R.string.bubble_handle_show_summary),
                checked = v.showDockHandle,
                enabled = enabled,
                onCheckedChange = { onSettingChange(BubbleSettingChange(BubbleSettingKey.SHOW_DOCK_HANDLE, flag = it)) },
            )
        }
    }

    CouiCardGroup(title = stringResource(R.string.bubble_group_dock)) {
        item {
            SettingSlider(
                icon = Icons.Rounded.FormatSize,
                title = stringResource(R.string.bubble_icon_size_title),
                summary = stringResource(R.string.bubble_icon_size_summary),
                value = v.dockIconSizeDp,
                range = BubbleV4Settings.MIN_DOCK_ICON_SIZE_DP..BubbleV4Settings.MAX_DOCK_ICON_SIZE_DP,
                enabled = enabled,
                valueLabel = { res.getString(R.string.bubble_value_dp, it) },
                onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.DOCK_ICON_SIZE, number = it)) },
            )
        }
        item {
            SettingSlider(
                icon = Icons.Rounded.OpenWith,
                title = stringResource(R.string.bubble_icon_spacing_title),
                summary = stringResource(R.string.bubble_icon_spacing_summary),
                value = v.dockIconSpacingPercent,
                range = BubbleV4Settings.MIN_ICON_SPACING_PERCENT..BubbleV4Settings.MAX_ICON_SPACING_PERCENT,
                enabled = enabled,
                valueLabel = { value ->
                    val signed = (if (value > 0) "+" else "") + res.getString(R.string.bubble_value_percent, value)
                    signed
                },
                onCommit =
                    { onSettingChange(BubbleSettingChange(BubbleSettingKey.ICON_SPACING_PERCENT, number = it)) },
            )
        }
        item {
            SettingSlider(
                icon = Icons.Rounded.Adjust,
                title = stringResource(R.string.bubble_anchor_title),
                summary = stringResource(R.string.bubble_anchor_summary),
                value = v.dockAnchorPercent,
                range = BubbleV4Settings.MIN_DOCK_ANCHOR_PERCENT..BubbleV4Settings.MAX_DOCK_ANCHOR_PERCENT,
                enabled = enabled,
                valueLabel = { res.getString(R.string.bubble_value_percent, it) },
                onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.DOCK_ANCHOR, number = it)) },
            )
        }
        item {
            SettingPick(
                icon = Icons.Rounded.SwapHoriz,
                title = stringResource(R.string.bubble_dock_side_title),
                summary = stringResource(R.string.bubble_dock_side_summary),
                entries =
                    listOf(
                        stringResource(R.string.bubble_dock_side_right),
                        stringResource(R.string.bubble_dock_side_left),
                    ),
                selectedIndex = indexOf(v.dockSide, BubbleV4Settings.SIDES),
                enabled = enabled,
                onSelect = { index ->
                    BubbleV4Settings.SIDES.getOrNull(index)?.let {
                        onSettingChange(BubbleSettingChange(BubbleSettingKey.DOCK_SIDE, text = it))
                    }
                },
            )
        }
        item {
            val sideLabel =
                stringResource(
                    if (v.dockOnLeft) R.string.bubble_dock_side_left else R.string.bubble_dock_side_right,
                )
            CouiArrow(
                icon = Icons.Rounded.TouchApp,
                title = stringResource(R.string.bubble_reset_position_title),
                summary = stringResource(R.string.bubble_reset_position_summary),
                valueText = res.getString(R.string.bubble_position_value, sideLabel, v.stackYPercent, v.dockAnchorPercent),
                onClick = { onSettingChange(BubbleSettingChange(BubbleSettingKey.RESET_POSITION)) },
                enabled = enabled,
            )
        }
    }

    CouiCardGroup(title = stringResource(R.string.bubble_group_motion)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.Speed,
                title = stringResource(R.string.bubble_motion_title),
                summary = stringResource(R.string.bubble_motion_summary),
                checked = v.motion,
                enabled = enabled,
                onCheckedChange = { onSettingChange(BubbleSettingChange(BubbleSettingKey.MOTION, flag = it)) },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.TouchApp,
                title = stringResource(R.string.bubble_haptic_title),
                summary = stringResource(R.string.bubble_haptic_summary),
                checked = v.haptic,
                enabled = enabled,
                onCheckedChange = { onSettingChange(BubbleSettingChange(BubbleSettingKey.HAPTIC, flag = it)) },
            )
        }
    }
}

@Composable
private fun SettingPick(
    icon: ImageVector,
    title: String,
    summary: String,
    entries: List<String>,
    selectedIndex: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    CouiPick(
        icon = icon,
        title = title,
        summary = summary,
        entries = entries,
        selectedIndex = selectedIndex.coerceIn(0, entries.lastIndex.coerceAtLeast(0)),
        enabled = enabled,
        onSelectedIndexChange = onSelect,
    )
}

@Composable
private fun SettingSlider(
    icon: ImageVector,
    title: String,
    summary: String,
    value: Int,
    range: IntRange,
    enabled: Boolean,
    valueLabel: (Int) -> String,
    onCommit: (Int) -> Unit,
) {
    var draft by remember(value) { mutableStateOf(value) }
    CouiSlider(
        icon = icon,
        title = title,
        summary = summary,
        valueText = valueLabel(draft),
        value = draft.toFloat(),
        valueRange = range.first.toFloat()..range.last.toFloat(),
        steps = (range.last - range.first - 1).coerceAtLeast(0),
        enabled = enabled,
        onValueChange = { raw ->
            val next = raw.roundToInt().coerceIn(range.first, range.last)
            if (next != draft) draft = next
        },
        onValueChangeFinished = {
            if (draft != value) onCommit(draft)
        },
    )
}

private fun indexOf(value: String, allowed: List<String>): Int =
    allowed.indexOf(value).takeIf { it >= 0 } ?: 0