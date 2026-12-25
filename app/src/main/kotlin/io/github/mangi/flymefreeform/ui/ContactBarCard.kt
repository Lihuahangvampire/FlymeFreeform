package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Crop32
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPick
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch

/**
 * @author bomo 小窗联系人条（p4.17）：聊天应用开成小窗时，浮出一排跨应用会话气泡。
 *
 * 应用范围进二级页；形状 / 圆角 / 打开方式 / 点后保留 / 自动收起直接在这里改，
 * 经快照下发到 SystemUI 侧（设置进程写不进那边私有目录）。
 *
 * 从 `SettingsCards` 拆出来：那个文件已在行数基线里，只能变瘦。
 */
@Composable
internal fun ContactBarCard(
    state: FrameworkConnectionState,
    onNavigateToContactBarApps: () -> Unit,
    onContactBarEnabledChange: (Boolean) -> Unit,
    onContactBarShapeChange: (String) -> Unit,
    onContactBarCornerDpChange: (Int) -> Unit,
    onContactBarOpenInWindowChange: (Boolean) -> Unit,
    onContactBarKeepAfterOpenChange: (Boolean) -> Unit,
    onContactBarAutoHideSecondsChange: (Int) -> Unit,
) {
    val settings = state.settings
    val masterOn = settings.contactBarEnabled
    val childEnabled = state.canChangeSettings && masterOn
    val shapes = ModulePreferences.CONTACT_BAR_SHAPES
    val shapeIndex = shapes.indexOf(settings.contactBarShape).coerceAtLeast(0)
    val corners = ModulePreferences.CONTACT_BAR_CORNER_OPTIONS
    val cornerIndex = corners.indexOf(settings.contactBarCornerDp).takeIf { it >= 0 } ?: 1
    val autoHideOptions = ModulePreferences.CONTACT_BAR_AUTOHIDE_SECONDS
    val autoHideSeconds = (settings.contactBarAutoHideMs / 1000L).toInt()
    val autoHideIndex = autoHideOptions.indexOf(autoHideSeconds).takeIf { it >= 0 } ?: 0
    CouiCardGroup(title = stringResource(R.string.category_contact_bar_title)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.Face,
                title = stringResource(R.string.contact_bar_enabled_row),
                summary = stringResource(R.string.contact_bar_enabled_row_summary),
                checked = masterOn,
                enabled = state.canChangeSettings,
                onCheckedChange = onContactBarEnabledChange,
            )
        }
        item {
            CouiArrow(
                icon = Icons.Rounded.Apps,
                title = stringResource(R.string.contact_bar_apps_row),
                summary = stringResource(R.string.contact_bar_apps_row_summary),
                valueText =
                    if (settings.contactBarPackages.isEmpty()) {
                        stringResource(R.string.contact_bar_apps_builtin)
                    } else {
                        stringResource(
                            R.string.auto_dock_apps_value,
                            settings.contactBarPackages.size,
                        )
                    },
                onClick = onNavigateToContactBarApps,
                enabled = childEnabled,
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.OpenInFull,
                title = stringResource(R.string.contact_bar_open_row),
                summary = stringResource(R.string.contact_bar_open_row_summary),
                entries =
                    listOf(
                        stringResource(R.string.contact_bar_open_window),
                        stringResource(R.string.contact_bar_open_full),
                    ),
                selectedIndex = if (settings.contactBarOpenInWindow) 0 else 1,
                enabled = childEnabled,
                onSelectedIndexChange = { onContactBarOpenInWindowChange(it == 0) },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.Layers,
                title = stringResource(R.string.contact_bar_keep_row),
                summary = stringResource(R.string.contact_bar_keep_row_summary),
                checked = settings.contactBarKeepAfterOpen,
                enabled = childEnabled,
                onCheckedChange = onContactBarKeepAfterOpenChange,
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.Face,
                title = stringResource(R.string.contact_bar_shape_row),
                summary = stringResource(R.string.contact_bar_shape_row_summary),
                entries =
                    listOf(
                        stringResource(R.string.contact_bar_shape_circle),
                        stringResource(R.string.contact_bar_shape_rounded),
                        stringResource(R.string.contact_bar_shape_original),
                    ),
                selectedIndex = shapeIndex,
                enabled = childEnabled,
                onSelectedIndexChange = { index ->
                    shapes.getOrNull(index)?.let(onContactBarShapeChange)
                },
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.Crop32,
                title = stringResource(R.string.contact_bar_corner_row),
                summary = stringResource(R.string.contact_bar_corner_row_summary),
                entries = corners.map { stringResource(R.string.contact_bar_corner_value, it) },
                selectedIndex = cornerIndex,
                enabled = childEnabled && settings.contactBarShape == "rounded",
                onSelectedIndexChange = { index ->
                    corners.getOrNull(index)?.let(onContactBarCornerDpChange)
                },
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.Timer,
                title = stringResource(R.string.contact_bar_autohide_row),
                summary = stringResource(R.string.contact_bar_autohide_row_summary),
                entries =
                    autoHideOptions.map { seconds ->
                        if (seconds <= 0) {
                            stringResource(R.string.contact_bar_autohide_never)
                        } else {
                            stringResource(R.string.contact_bar_autohide_value, seconds)
                        }
                    },
                selectedIndex = autoHideIndex,
                enabled = childEnabled,
                onSelectedIndexChange = { index ->
                    autoHideOptions.getOrNull(index)?.let(onContactBarAutoHideSecondsChange)
                },
            )
        }
    }
}
