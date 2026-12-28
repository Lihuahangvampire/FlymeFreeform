package io.github.mangi.flymefreeform.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Crop32
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwipeRight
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
 * 气泡通知 v4 设置卡：总开关/应用名单 + 外观 + 贴边把手/图标组 + 消息态/动效。
 *
 * 旧 v3 的「停留时长 / 到点行为 / 显示内容 / 展开条数」已被四态方案取代：
 * 自动贴边时间、新消息行为、消息态自动收起都收到第一组；全部改动统一封装成
 * [BubbleSettingChange] 走唯一写入口 `setBubbleSetting`。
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
                title = stringResource(R.string.bubble_auto_dock_title),
                summary = stringResource(R.string.bubble_auto_dock_summary),
                value = v.autoDockSeconds,
                range = 0..15,
                enabled = enabled,
                valueLabel = { seconds ->
                    if (seconds <= 0) res.getString(R.string.bubble_value_off) else res.getString(R.string.bubble_value_seconds, seconds)
                },
                onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.AUTO_DOCK, number = it)) },
            )
        }
        item {
            SettingPick(
                icon = Icons.Rounded.Layers,
                title = stringResource(R.string.bubble_dock_new_title),
                summary = stringResource(R.string.bubble_dock_new_summary),
                entries =
                    listOf(
                        stringResource(R.string.bubble_dock_new_popup),
                        stringResource(R.string.bubble_dock_new_breathe),
                    ),
                selectedIndex = indexOf(v.dockNewBehavior, BubbleV4Settings.DOCK_NEW_BEHAVIORS),
                enabled = enabled,
                onSelect = { index ->
                    BubbleV4Settings.DOCK_NEW_BEHAVIORS.getOrNull(index)?.let {
                        onSettingChange(BubbleSettingChange(BubbleSettingKey.DOCK_NEW_BEHAVIOR, text = it))
                    }
                },
            )
        }
        item {
            val panelAutoOptions = PANEL_AUTO_COLLAPSE_OPTIONS
            SettingPick(
                icon = Icons.Rounded.Timer,
                title = stringResource(R.string.bubble_panel_auto_title),
                summary = stringResource(R.string.bubble_panel_auto_summary),
                entries = panelAutoOptions.map { seconds -> panelAutoLabel(res, seconds) },
                selectedIndex = panelAutoOptions.indexOf(v.panelAutoCollapseSeconds).takeIf { it >= 0 } ?: 0,
                enabled = enabled,
                onSelect = { index ->
                    panelAutoOptions.getOrNull(index)?.let {
                        onSettingChange(BubbleSettingChange(BubbleSettingKey.PANEL_AUTO_COLLAPSE, number = it))
                    }
                },
            )
        }
    }

    CouiCardGroup(title = stringResource(R.string.bubble_group_appearance)) {
        item {
            SettingPick(
                icon = Icons.Rounded.Crop32,
                title = stringResource(R.string.bubble_shape_title),
                summary = stringResource(R.string.bubble_shape_summary),
                entries =
                    listOf(
                        stringResource(R.string.bubble_shape_squircle),
                        stringResource(R.string.bubble_shape_circle),
                        stringResource(R.string.bubble_shape_pill),
                    ),
                selectedIndex = indexOf(v.bubbleShape, BubbleV4Settings.SHAPES),
                enabled = enabled,
                onSelect = { index ->
                    BubbleV4Settings.SHAPES.getOrNull(index)?.let {
                        onSettingChange(BubbleSettingChange(BubbleSettingKey.SHAPE, text = it))
                    }
                },
            )
        }
        item {
            SettingSlider(
                icon = Icons.Rounded.Straighten,
                title = stringResource(R.string.bubble_size_title),
                summary = stringResource(R.string.bubble_size_summary),
                value = v.bubbleSizeDp,
                range = BubbleV4Settings.MIN_BUBBLE_SIZE_DP..BubbleV4Settings.MAX_BUBBLE_SIZE_DP,
                enabled = enabled,
                valueLabel = { res.getString(R.string.bubble_value_dp, it) },
                onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.SIZE, number = it)) },
            )
        }
        item {
            SettingPick(
                icon = Icons.Rounded.FormatSize,
                title = stringResource(R.string.bubble_name_layout_title),
                summary = stringResource(R.string.bubble_name_layout_summary),
                entries =
                    listOf(
                        stringResource(R.string.bubble_name_inside),
                        stringResource(R.string.bubble_name_tag),
                    ),
                selectedIndex = indexOf(v.bubbleNameLayout, BubbleV4Settings.NAME_LAYOUTS),
                enabled = enabled && v.bubbleShape != BubbleV4Settings.SHAPE_PILL,
                onSelect = { index ->
                    BubbleV4Settings.NAME_LAYOUTS.getOrNull(index)?.let {
                        onSettingChange(BubbleSettingChange(BubbleSettingKey.NAME_LAYOUT, text = it))
                    }
                },
            )
        }
        item {
            SettingPick(
                icon = Icons.Rounded.Adjust,
                title = stringResource(R.string.bubble_badge_pos_title),
                summary = stringResource(R.string.bubble_badge_pos_summary),
                entries =
                    listOf(
                        stringResource(R.string.bubble_badge_top),
                        stringResource(R.string.bubble_badge_bottom),
                    ),
                selectedIndex = indexOf(v.bubbleBadgePos, BubbleV4Settings.BADGE_POSITIONS),
                enabled = enabled && v.showBubbleBadge,
                onSelect = { index ->
                    BubbleV4Settings.BADGE_POSITIONS.getOrNull(index)?.let {
                        onSettingChange(BubbleSettingChange(BubbleSettingKey.BADGE_POS, text = it))
                    }
                },
            )
        }
        item {
            SettingSlider(
                icon = Icons.Rounded.OpenWith,
                title = stringResource(R.string.bubble_gap_title),
                summary = stringResource(R.string.bubble_gap_summary),
                value = v.bubbleGapDp,
                range = BubbleV4Settings.MIN_BUBBLE_GAP_DP..BubbleV4Settings.MAX_BUBBLE_GAP_DP,
                enabled = enabled,
                valueLabel = { res.getString(R.string.bubble_value_dp, it) },
                onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.GAP, number = it)) },
            )
        }
        item {
            SettingSlider(
                icon = Icons.Rounded.Opacity,
                title = stringResource(R.string.bubble_opacity_title),
                summary = stringResource(R.string.bubble_opacity_summary),
                value = v.bubbleOpacity,
                range = BubbleV4Settings.MIN_OPACITY..100,
                enabled = enabled,
                valueLabel = { res.getString(R.string.bubble_value_percent, it) },
                onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.OPACITY, number = it)) },
            )
        }
        item {
            SettingPick(
                icon = Icons.Rounded.Palette,
                title = stringResource(R.string.bubble_surface_title),
                summary = stringResource(R.string.bubble_surface_summary),
                entries =
                    listOf(
                        stringResource(R.string.bubble_surface_glass),
                        stringResource(R.string.bubble_surface_solid),
                        stringResource(R.string.bubble_surface_tint),
                    ),
                selectedIndex = indexOf(v.bubbleSurface, BubbleV4Settings.SURFACES),
                enabled = enabled,
                onSelect = { index ->
                    BubbleV4Settings.SURFACES.getOrNull(index)?.let {
                        onSettingChange(BubbleSettingChange(BubbleSettingKey.SURFACE, text = it))
                    }
                },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.NotificationsActive,
                title = stringResource(R.string.bubble_show_badge_title),
                summary = stringResource(R.string.bubble_show_badge_summary),
                checked = v.showBubbleBadge,
                enabled = enabled,
                onCheckedChange = { onSettingChange(BubbleSettingChange(BubbleSettingKey.SHOW_BADGE, flag = it)) },
            )
        }
    }

    CouiCardGroup(title = stringResource(R.string.bubble_group_dock)) {
        item {
            SettingPick(
                icon = Icons.Rounded.SwipeRight,
                title = stringResource(R.string.bubble_dock_style_title),
                summary = stringResource(R.string.bubble_dock_style_summary),
                entries =
                    listOf(
                        stringResource(R.string.bubble_dock_style_capsule),
                        stringResource(R.string.bubble_dock_style_icon),
                        stringResource(R.string.bubble_dock_style_bar),
                    ),
                selectedIndex = indexOf(v.dockHandleStyle, BubbleV4Settings.DOCK_HANDLE_STYLES),
                enabled = enabled,
                onSelect = { index ->
                    BubbleV4Settings.DOCK_HANDLE_STYLES.getOrNull(index)?.let {
                        onSettingChange(BubbleSettingChange(BubbleSettingKey.DOCK_STYLE, text = it))
                    }
                },
            )
        }
        when (v.dockHandleStyle) {
            BubbleV4Settings.DOCK_STYLE_CAPSULE -> {
                item {
                    SettingSlider(
                        icon = Icons.Rounded.Straighten,
                        title = stringResource(R.string.bubble_dock_height_title),
                        summary = stringResource(R.string.bubble_dock_height_summary),
                        value = v.dockHandleHeightDp,
                        range = BubbleV4Settings.MIN_DOCK_HANDLE_HEIGHT_DP..BubbleV4Settings.MAX_DOCK_HANDLE_HEIGHT_DP,
                        enabled = enabled,
                        valueLabel = { res.getString(R.string.bubble_value_dp, it) },
                        onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.DOCK_HEIGHT, number = it)) },
                    )
                }
                item {
                    SettingSlider(
                        icon = Icons.Rounded.OpenWith,
                        title = stringResource(R.string.bubble_dock_width_title),
                        summary = stringResource(R.string.bubble_dock_width_summary),
                        value = v.dockHandleWidthDp,
                        range = BubbleV4Settings.MIN_DOCK_HANDLE_WIDTH_DP..BubbleV4Settings.MAX_DOCK_HANDLE_WIDTH_DP,
                        enabled = enabled,
                        valueLabel = { res.getString(R.string.bubble_value_dp, it) },
                        onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.DOCK_WIDTH, number = it)) },
                    )
                }
                item {
                    SettingSlider(
                        icon = Icons.Rounded.Opacity,
                        title = stringResource(R.string.bubble_capsule_opacity_title),
                        summary = stringResource(R.string.bubble_capsule_opacity_summary),
                        value = v.capsuleOpacity,
                        range = BubbleV4Settings.MIN_DOCK_HANDLE_OPACITY..100,
                        enabled = enabled,
                        valueLabel = { res.getString(R.string.bubble_value_percent, it) },
                        onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.CAPSULE_OPACITY, number = it)) },
                    )
                }
                item {
                    SettingPick(
                        icon = Icons.Rounded.Palette,
                        title = stringResource(R.string.bubble_dock_color_title),
                        summary = stringResource(R.string.bubble_dock_color_summary),
                        entries =
                            listOf(
                                stringResource(R.string.bubble_dock_color_gray),
                                stringResource(R.string.bubble_dock_color_app),
                                stringResource(R.string.bubble_dock_color_dark),
                            ),
                        selectedIndex = indexOf(v.dockColor, BubbleV4Settings.DOCK_COLORS),
                        enabled = enabled,
                        onSelect = { index ->
                            BubbleV4Settings.DOCK_COLORS.getOrNull(index)?.let {
                                onSettingChange(BubbleSettingChange(BubbleSettingKey.DOCK_COLOR, text = it))
                            }
                        },
                    )
                }
            }
            BubbleV4Settings.DOCK_STYLE_ICON -> {
                item {
                    SettingSlider(
                        icon = Icons.Rounded.Straighten,
                        title = stringResource(R.string.bubble_icon_handle_size_title),
                        summary = stringResource(R.string.bubble_icon_handle_size_summary),
                        value = v.iconHandleSizeDp,
                        range = BubbleV4Settings.MIN_ICON_HANDLE_SIZE_DP..BubbleV4Settings.MAX_ICON_HANDLE_SIZE_DP,
                        enabled = enabled,
                        valueLabel = { res.getString(R.string.bubble_value_dp, it) },
                        onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.ICON_HANDLE_SIZE, number = it)) },
                    )
                }
                item {
                    SettingPick(
                        icon = Icons.Rounded.Layers,
                        title = stringResource(R.string.bubble_icon_handle_peek_title),
                        summary = stringResource(R.string.bubble_icon_handle_peek_summary),
                        entries =
                            BubbleV4Settings.ICON_HANDLE_PEEK_OPTIONS.map { percent ->
                                res.getString(R.string.bubble_icon_handle_peek_value, percent)
                            },
                        selectedIndex = BubbleV4Settings.ICON_HANDLE_PEEK_OPTIONS.indexOf(v.iconHandlePeekPercent),
                        enabled = enabled,
                        onSelect = { index ->
                            BubbleV4Settings.ICON_HANDLE_PEEK_OPTIONS.getOrNull(index)?.let {
                                onSettingChange(BubbleSettingChange(BubbleSettingKey.ICON_HANDLE_PEEK, number = it))
                            }
                        },
                    )
                }
                item {
                    SettingSlider(
                        icon = Icons.Rounded.Opacity,
                        title = stringResource(R.string.bubble_icon_handle_opacity_title),
                        summary = stringResource(R.string.bubble_icon_handle_opacity_summary),
                        value = v.iconHandleOpacity,
                        range = BubbleV4Settings.MIN_DOCK_HANDLE_OPACITY..100,
                        enabled = enabled,
                        valueLabel = { res.getString(R.string.bubble_value_percent, it) },
                        onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.ICON_OPACITY, number = it)) },
                    )
                }
            }
            else -> {
                item {
                    SettingSlider(
                        icon = Icons.Rounded.OpenWith,
                        title = stringResource(R.string.bubble_bar_width_title),
                        summary = stringResource(R.string.bubble_bar_width_summary),
                        value = v.barWidthDp,
                        range = BubbleV4Settings.MIN_BAR_WIDTH_DP..BubbleV4Settings.MAX_BAR_WIDTH_DP,
                        enabled = enabled,
                        valueLabel = { res.getString(R.string.bubble_value_dp, it) },
                        onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.BAR_WIDTH, number = it)) },
                    )
                }
                item {
                    SettingSlider(
                        icon = Icons.Rounded.Straighten,
                        title = stringResource(R.string.bubble_bar_height_title),
                        summary = stringResource(R.string.bubble_bar_height_summary),
                        value = v.barHeightDp,
                        range = BubbleV4Settings.MIN_BAR_HEIGHT_DP..BubbleV4Settings.MAX_BAR_HEIGHT_DP,
                        enabled = enabled,
                        valueLabel = { res.getString(R.string.bubble_value_dp, it) },
                        onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.BAR_HEIGHT, number = it)) },
                    )
                }
                item {
                    SettingSlider(
                        icon = Icons.Rounded.Opacity,
                        title = stringResource(R.string.bubble_bar_opacity_title),
                        summary = stringResource(R.string.bubble_bar_opacity_summary),
                        value = v.barOpacity,
                        range = BubbleV4Settings.MIN_DOCK_HANDLE_OPACITY..100,
                        enabled = enabled,
                        valueLabel = { res.getString(R.string.bubble_value_percent, it) },
                        onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.BAR_OPACITY, number = it)) },
                    )
                }
                item {
                    SettingPick(
                        icon = Icons.Rounded.Palette,
                        title = stringResource(R.string.bubble_bar_color_title),
                        summary = stringResource(R.string.bubble_bar_color_summary),
                        entries =
                            listOf(
                                stringResource(R.string.bubble_bar_color_gray),
                                stringResource(R.string.bubble_bar_color_white),
                                stringResource(R.string.bubble_bar_color_app),
                            ),
                        selectedIndex = indexOf(v.barColor, BubbleV4Settings.BAR_COLORS),
                        enabled = enabled,
                        onSelect = { index ->
                            BubbleV4Settings.BAR_COLORS.getOrNull(index)?.let {
                                onSettingChange(BubbleSettingChange(BubbleSettingKey.BAR_COLOR, text = it))
                            }
                        },
                    )
                }
            }
        }
        item {
            SettingSlider(
                icon = Icons.Rounded.Dashboard,
                title = stringResource(R.string.bubble_dock_icon_size_title),
                summary = stringResource(R.string.bubble_dock_icon_size_summary),
                value = v.dockIconSizeDp,
                range = BubbleV4Settings.MIN_DOCK_ICON_SIZE_DP..BubbleV4Settings.MAX_DOCK_ICON_SIZE_DP,
                enabled = enabled,
                valueLabel = { res.getString(R.string.bubble_value_dp, it) },
                onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.DOCK_ICON_SIZE, number = it)) },
            )
        }
        item {
            SettingSlider(
                icon = Icons.Rounded.Layers,
                title = stringResource(R.string.bubble_dock_spacing_title),
                summary = stringResource(R.string.bubble_dock_spacing_summary),
                value = v.dockIconSpacingDp,
                range = BubbleV4Settings.MIN_DOCK_ICON_SPACING_DP..BubbleV4Settings.MAX_DOCK_ICON_SPACING_DP,
                enabled = enabled,
                valueLabel = { res.getString(R.string.bubble_value_dp, it) },
                onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.DOCK_SPACING, number = it)) },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.NotificationsActive,
                title = stringResource(R.string.bubble_dock_badge_title),
                summary = stringResource(R.string.bubble_dock_badge_summary),
                checked = v.dockBadge,
                enabled = enabled,
                onCheckedChange = { onSettingChange(BubbleSettingChange(BubbleSettingKey.DOCK_BADGE, flag = it)) },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.Speed,
                title = stringResource(R.string.bubble_dock_breathe_title),
                summary = stringResource(R.string.bubble_dock_breathe_summary),
                checked = v.dockBreathe,
                enabled = enabled,
                onCheckedChange = { onSettingChange(BubbleSettingChange(BubbleSettingKey.DOCK_BREATHE, flag = it)) },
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

    CouiCardGroup(title = stringResource(R.string.bubble_group_panel)) {
        item {
            SettingPick(
                icon = Icons.Rounded.Layers,
                title = stringResource(R.string.bubble_dialogue_visible_title),
                summary = stringResource(R.string.bubble_dialogue_visible_summary),
                entries =
                    listOf(
                        stringResource(R.string.bubble_dialogue_visible_1),
                        stringResource(R.string.bubble_dialogue_visible_2),
                    ),
                selectedIndex = (v.dialogueVisibleRows - 1).coerceIn(0, 1),
                enabled = enabled,
                onSelect = { index ->
                    onSettingChange(BubbleSettingChange(BubbleSettingKey.DIALOGUE_VISIBLE, number = index + 1))
                },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.Speed,
                title = stringResource(R.string.bubble_dialogue_auto_scroll_title),
                summary = stringResource(R.string.bubble_dialogue_auto_scroll_summary),
                checked = v.dialogueAutoScroll,
                enabled = enabled,
                onCheckedChange = { onSettingChange(BubbleSettingChange(BubbleSettingKey.DIALOGUE_AUTO_SCROLL, flag = it)) },
            )
        }
        item {
            val intervalOptions = BubbleV4Settings.DIALOGUE_SCROLL_INTERVALS
            SettingPick(
                icon = Icons.Rounded.Timer,
                title = stringResource(R.string.bubble_dialogue_scroll_ms_title),
                summary = stringResource(R.string.bubble_dialogue_scroll_ms_summary),
                entries = intervalOptions.map { ms -> res.getString(R.string.bubble_value_seconds, ms / 1000) },
                selectedIndex = intervalOptions.indexOf(v.dialogueScrollIntervalMs).coerceAtLeast(0),
                enabled = enabled && v.dialogueAutoScroll,
                onSelect = { index ->
                    intervalOptions.getOrNull(index)?.let {
                        onSettingChange(BubbleSettingChange(BubbleSettingKey.DIALOGUE_SCROLL_MS, number = it))
                    }
                },
            )
        }
        item {
            SettingSlider(
                icon = Icons.Rounded.OpenInFull,
                title = stringResource(R.string.bubble_dialogue_width_title),
                summary = stringResource(R.string.bubble_dialogue_width_summary),
                value = v.dialogueWidthDp,
                range = BubbleV4Settings.MIN_DIALOGUE_WIDTH_DP..BubbleV4Settings.MAX_DIALOGUE_WIDTH_DP,
                enabled = enabled,
                valueLabel = { res.getString(R.string.bubble_value_dp, it) },
                onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.DIALOGUE_WIDTH, number = it)) },
            )
        }
        item {
            SettingSlider(
                icon = Icons.Rounded.Dashboard,
                title = stringResource(R.string.bubble_full_height_title),
                summary = stringResource(R.string.bubble_full_height_summary),
                value = v.fullHeightPercent,
                range = BubbleV4Settings.MIN_FULL_HEIGHT_PERCENT..BubbleV4Settings.MAX_FULL_HEIGHT_PERCENT,
                enabled = enabled,
                valueLabel = { res.getString(R.string.bubble_value_percent, it) },
                onCommit = { onSettingChange(BubbleSettingChange(BubbleSettingKey.FULL_HEIGHT, number = it)) },
            )
        }
        item {
            SettingPick(
                icon = Icons.Rounded.FormatSize,
                title = stringResource(R.string.bubble_full_lines_title),
                summary = stringResource(R.string.bubble_full_lines_summary),
                entries =
                    listOf(
                        stringResource(R.string.bubble_full_lines_2),
                        stringResource(R.string.bubble_full_lines_3),
                        stringResource(R.string.bubble_full_lines_full),
                    ),
                selectedIndex = indexOf(v.fullLines, BubbleV4Settings.FULL_LINE_OPTIONS),
                enabled = enabled,
                onSelect = { index ->
                    BubbleV4Settings.FULL_LINE_OPTIONS.getOrNull(index)?.let {
                        onSettingChange(BubbleSettingChange(BubbleSettingKey.FULL_LINES, text = it))
                    }
                },
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.TouchApp,
                title = stringResource(R.string.bubble_scrim_close_title),
                summary = stringResource(R.string.bubble_scrim_close_summary),
                checked = v.scrimClose,
                enabled = enabled,
                onCheckedChange = { onSettingChange(BubbleSettingChange(BubbleSettingKey.SCRIM_CLOSE, flag = it)) },
            )
        }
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

/** 消息态自动收起只允许关闭或 5–30 秒，避免滑出 1–4 秒被归一弹回引起跳变。 */
private val PANEL_AUTO_COLLAPSE_OPTIONS = listOf(0, 5, 10, 15, 20, 30)

private fun panelAutoLabel(res: android.content.res.Resources, seconds: Int): String =
    if (seconds <= 0) {
        res.getString(R.string.bubble_value_off)
    } else {
        res.getString(R.string.bubble_value_seconds, seconds)
    }