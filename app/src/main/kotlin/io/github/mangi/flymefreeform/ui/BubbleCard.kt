package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.BubbleTimeoutAction
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPick
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch

/**
 * @author bomo 气泡通知（P3-C5）：白名单应用来通知时，屏幕边上浮出一颗可拖动的图标气泡。
 *
 * 与「屏蔽悬浮通知」是一对：那个负责把不想看的横幅按掉，这个负责把想看的通知从横幅
 * 换成一颗不打断操作的小圆。所以两者的名单各自独立，互不联动。
 *
 * 单独成文件是为了不把已到行数门禁基线的 `SettingsCards.kt` 继续撑大。
 */
@Composable
internal fun BubbleCard(
    state: FrameworkConnectionState,
    onBubbleEnabledChange: (Boolean) -> Unit,
    onBubbleTimeoutSecondsChange: (Int) -> Unit,
    onBubbleTimeoutActionChange: (Int) -> Unit,
    onBubblePreviewEnabledChange: (Boolean) -> Unit,
    onBubbleMaxExpandedChange: (Int) -> Unit,
    onNavigateToBubbleApps: () -> Unit,
) {
    val timeoutOptions = BUBBLE_TIMEOUT_OPTIONS
    val currentTimeout = state.settings.bubbleTimeoutSeconds
    val timeoutIndex = timeoutOptions.indexOf(currentTimeout).takeIf { it >= 0 } ?: 1
    val actionOptions = BubbleTimeoutAction.entries
    val actionIndex = actionOptions.indexOf(state.settings.bubbleTimeoutActionEffective).coerceAtLeast(0)
    val maxOptions = BUBBLE_MAX_EXPANDED_OPTIONS
    val maxIndex = (state.settings.bubbleMaxExpandedClamped - ModulePreferences.MIN_BUBBLE_MAX_EXPANDED).coerceIn(0, maxOptions.lastIndex)
    CouiCardGroup(title = stringResource(R.string.category_bubble_title)) {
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
            CouiPick(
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
            CouiPick(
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
        item {
            CouiPick(
                icon = Icons.Rounded.Layers,
                title = stringResource(R.string.bubble_max_expanded_title),
                summary = stringResource(R.string.bubble_max_expanded_summary),
                entries = maxOptions.map { count -> stringResource(R.string.bubble_max_expanded_value, count) },
                selectedIndex = maxIndex,
                enabled = state.canChangeSettings && state.settings.bubbleEnabled && state.settings.bubblePreviewEnabled,
                onSelectedIndexChange = { index ->
                    maxOptions.getOrNull(index)?.let(onBubbleMaxExpandedChange)
                },
            )
        }
    }
}

/** 气泡停留可选秒数：0 = 不自动处理。与 ModulePreferences 的钳制区间一致。 */
private val BUBBLE_TIMEOUT_OPTIONS = listOf(0, 5, 8, 10, 15, 30)

/** 展开条数可选值：与 ModulePreferences.MIN/MAX 一致。 */
private val BUBBLE_MAX_EXPANDED_OPTIONS =
    (ModulePreferences.MIN_BUBBLE_MAX_EXPANDED..ModulePreferences.MAX_BUBBLE_MAX_EXPANDED).toList()

@Composable
private fun bubbleTimeoutLabel(seconds: Int): String =
    if (seconds <= 0) {
        stringResource(R.string.bubble_timeout_never)
    } else {
        stringResource(R.string.bubble_timeout_value, seconds)
    }