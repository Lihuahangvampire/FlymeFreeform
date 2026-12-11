package io.github.mangi.flymefreeform.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.SwipeLeft
import androidx.compose.material.icons.rounded.SwipeRight
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.MoreButtonStyle
import io.github.mangi.flymefreeform.config.TriggerShape
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiArrow
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPick
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme

/*
 * @author bomo 扇形（呼出菜单）页主体。P2 起整体走 COUI：
 * 一张卡装手势与几何，选中圈颜色单独成卡（展开色盘时不挤在行里）。
 * 模块总闸已上移到「通用」页，这里不再重复。
 */

@Composable
internal fun SettingsCard(
    state: FrameworkConnectionState,
    onLeftCornerEnabledChange: (Boolean) -> Unit,
    onRightCornerEnabledChange: (Boolean) -> Unit,
    onCornerTriggerRangeChange: (Int) -> Unit,
    /** @author bomo 触发热区形状变更。 */
    onTriggerShapeChange: (TriggerShape) -> Unit,
    /** @author bomo 三角形热区横向长度变更。 */
    onTriggerHorizontalDpChange: (Int) -> Unit,
    /** @author bomo 三角形热区纵向高度变更。 */
    onTriggerVerticalDpChange: (Int) -> Unit,
    onCornerRangePreviewChange: (TriggerRangePreview?) -> Unit,
    /** @author bomo 「全部」面板缩放百分比变更。 */
    onPanelScaleChange: (Int) -> Unit,
    /** @author bomo 扇形外圈 / 内圈半径缩放百分比变更。 */
    onRadialRadiusChange: (Int) -> Unit,
    /** @author bomo 扇形选中圈描边厚度缩放百分比变更。 */
    onSelectionRingWidthChange: (Int) -> Unit,
    /** @author bomo 扇形选中圈颜色（ARGB；跟随系统为 [ModulePreferences.SELECTION_RING_COLOR_SYSTEM]）变更。 */
    onSelectionRingColorChange: (Int) -> Unit,
    /** @author bomo 「更多」槽呈现方式（四档）变更。 */
    onMoreButtonStyleChange: (MoreButtonStyle) -> Unit,
    /** @author bomo 自定义「更多」素材（Base64 PNG；空串 = 清除）变更。 */
    onMoreCustomImageChange: (String) -> Unit,
    /** @author bomo 自定义素材缩放 / 圆角 / 不透明度（百分比）变更。 */
    onMoreCustomTuningChange: (Int, Int, Int) -> Unit,
    /** @author bomo 扇形预览是否固定在页面顶部变更。 */
    onMorePreviewPinChange: (Boolean) -> Unit,
    /** @author bomo 预览是否停在本卡内（固定到顶部时为 false）。 */
    showPreview: Boolean,
    onNavigateToPinnedApps: () -> Unit,
) {
    val appsSummary =
        when {
            !state.settings.pinsSaved -> stringResource(R.string.radial_apps_recent_summary)
            state.settings.pinnedComponents.isEmpty() -> stringResource(R.string.radial_apps_empty_summary)
            else -> stringResource(R.string.radial_apps_count_summary, state.settings.pinnedComponents.size)
        }
    // @author bomo 颜色行的色块与展开的取色盘要共享状态，所以在卡片这一层创建。
    val colorState = rememberSelectionColorState(state.settings.selectionRingColorArgb)
    CouiCardGroup(title = stringResource(R.string.category_trigger_title)) {
        item {
            CouiSwitch(
                icon = Icons.Rounded.SwipeRight,
                title = stringResource(R.string.left_corner_title),
                summary = stringResource(R.string.left_corner_summary),
                checked = state.settings.leftCornerEnabled,
                onCheckedChange = onLeftCornerEnabledChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.SwipeLeft,
                title = stringResource(R.string.right_corner_title),
                summary = stringResource(R.string.right_corner_summary),
                checked = state.settings.rightCornerEnabled,
                onCheckedChange = onRightCornerEnabledChange,
                enabled = state.canChangeSettings,
            )
        }
        item {
            CouiPick(
                icon = Icons.Rounded.Category,
                title = stringResource(R.string.trigger_shape_title),
                summary = stringResource(R.string.trigger_shape_summary),
                entries =
                    listOf(
                        stringResource(R.string.trigger_shape_sector),
                        stringResource(R.string.trigger_shape_triangle),
                    ),
                selectedIndex = TriggerShape.entries.indexOf(state.settings.triggerShape),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    TriggerShape.entries.getOrNull(index)?.let(onTriggerShapeChange)
                },
            )
        }
        // @author bomo 只显示当前形状用得上的滑条（用户 2026-09-22 要求）：
        // 扇形 → 半径；三角形 → 横向 + 纵向。不做"都画出来再置灰"，
        // 避免用户以为灰色滑条调了会生效。
        if (state.settings.triggerShape == TriggerShape.Triangle) {
            item {
                RemoteDpSliderPreference(
                    icon = Icons.Rounded.SwapHoriz,
                    confirmedValue = state.settings.triggerHorizontalDp,
                    isUpdating = state.isUpdating,
                    enabled = state.canChangeSettings,
                    title = stringResource(R.string.trigger_horizontal_title),
                    summary = stringResource(R.string.trigger_horizontal_summary),
                    onPreviewChange = { dp ->
                        onCornerRangePreviewChange(
                            dp?.let {
                                TriggerRangePreview(
                                    shape = TriggerShape.Triangle,
                                    rangeDp = state.settings.cornerTriggerRangeDp,
                                    horizontalDp = it,
                                    verticalDp = state.settings.triggerVerticalDp,
                                )
                            },
                        )
                    },
                    onCommit = onTriggerHorizontalDpChange,
                    coerce = { ModulePreferences.coerceTriggerExtentDp(it) },
                    minDp = ModulePreferences.MIN_TRIGGER_EXTENT_DP,
                    maxDp = ModulePreferences.MAX_TRIGGER_EXTENT_DP,
                )
            }
            item {
                RemoteDpSliderPreference(
                    icon = Icons.Rounded.SwapVert,
                    confirmedValue = state.settings.triggerVerticalDp,
                    isUpdating = state.isUpdating,
                    enabled = state.canChangeSettings,
                    title = stringResource(R.string.trigger_vertical_title),
                    summary = stringResource(R.string.trigger_vertical_summary),
                    onPreviewChange = { dp ->
                        onCornerRangePreviewChange(
                            dp?.let {
                                TriggerRangePreview(
                                    shape = TriggerShape.Triangle,
                                    rangeDp = state.settings.cornerTriggerRangeDp,
                                    horizontalDp = state.settings.triggerHorizontalDp,
                                    verticalDp = it,
                                )
                            },
                        )
                    },
                    onCommit = onTriggerVerticalDpChange,
                    coerce = { ModulePreferences.coerceTriggerExtentDp(it) },
                    minDp = ModulePreferences.MIN_TRIGGER_EXTENT_DP,
                    maxDp = ModulePreferences.MAX_TRIGGER_EXTENT_DP,
                )
            }
        } else {
            item {
                RemoteDpSliderPreference(
                    icon = Icons.Rounded.Straighten,
                    confirmedValue = state.settings.cornerTriggerRangeDp,
                    isUpdating = state.isUpdating,
                    enabled = state.canChangeSettings,
                    title = stringResource(R.string.corner_trigger_range_title),
                    summary = stringResource(R.string.corner_trigger_range_summary),
                    onPreviewChange = { dp ->
                        onCornerRangePreviewChange(
                            dp?.let {
                                TriggerRangePreview(
                                    shape = TriggerShape.Sector,
                                    rangeDp = it,
                                    horizontalDp = state.settings.triggerHorizontalDp,
                                    verticalDp = state.settings.triggerVerticalDp,
                                )
                            },
                        )
                    },
                    onCommit = onCornerTriggerRangeChange,
                )
            }
        }
    }
    // @author bomo 面板缩放滑条：写入远端配置后，侧边栏进程在**下次打开面板**时读取，
    // 因此调整后无需重启/重装即可看到效果。
    CouiCardGroup(title = stringResource(R.string.category_panel_scale_title)) {
        item {
            // 取值区间单独取出来，行里的 valueRange 才不用跨行写 `..`。
            val minPercent = ModulePreferences.MIN_PANEL_SCALE_PERCENT.toFloat()
            val maxPercent = ModulePreferences.MAX_PANEL_SCALE_PERCENT.toFloat()
            RemotePercentSliderPreference(
                icon = Icons.Rounded.Dashboard,
                confirmedValue = state.settings.panelScalePercent,
                isUpdating = state.isUpdating,
                enabled = state.canChangeSettings,
                title = stringResource(R.string.panel_scale_title),
                summary = stringResource(R.string.panel_scale_summary),
                valueRange = minPercent..maxPercent,
                coerceValue = ModulePreferences::coercePanelScalePercent,
                onCommit = onPanelScaleChange,
            )
        }
    }
    // @author bomo 扇形半径滑条：两圈（外圈 + 内圈）同心缩放，写入远端配置后
    // 侧边栏进程在**下次呼出扇形**时读取，调整后无需重启/重装即可看到效果。
    CouiCardGroup(title = stringResource(R.string.category_radial_visual_title)) {
        item {
            val minPercent = ModulePreferences.MIN_RADIAL_RADIUS_PERCENT.toFloat()
            val maxPercent = ModulePreferences.MAX_RADIAL_RADIUS_PERCENT.toFloat()
            RemotePercentSliderPreference(
                icon = Icons.Rounded.Straighten,
                confirmedValue = state.settings.radialRadiusPercent,
                isUpdating = state.isUpdating,
                enabled = state.canChangeSettings,
                title = stringResource(R.string.radial_radius_title),
                summary = stringResource(R.string.radial_radius_summary),
                valueRange = minPercent..maxPercent,
                coerceValue = ModulePreferences::coerceRadialRadiusPercent,
                onCommit = onRadialRadiusChange,
            )
        }
        // @author bomo 选中圈厚度滑条：默认基准为图标直径 6.8%（约 3.25dp 观感），
        // 该滑条只缩放描边宽度，不改圈半径；写入远端配置后**下次呼出扇形**即生效。
        item {
            val minPercent = ModulePreferences.MIN_SELECTION_RING_WIDTH_PERCENT.toFloat()
            val maxPercent = ModulePreferences.MAX_SELECTION_RING_WIDTH_PERCENT.toFloat()
            RemotePercentSliderPreference(
                icon = Icons.Rounded.TouchApp,
                confirmedValue = state.settings.selectionRingWidthPercent,
                isUpdating = state.isUpdating,
                enabled = state.canChangeSettings,
                title = stringResource(R.string.selection_ring_width_title),
                summary = stringResource(R.string.selection_ring_width_summary),
                valueRange = minPercent..maxPercent,
                coerceValue = ModulePreferences::coerceSelectionRingWidthPercent,
                onCommit = onSelectionRingWidthChange,
            )
        }
        // @author bomo 选中圈颜色紧接在厚度后面：这两个是同一个观感的两半，放在一起调；
        // 取色盘展开后单独成卡画在主卡下方，不把主卡撑长。
        item {
            SelectionColorRow(
                state = colorState,
                selectedArgb = state.settings.selectionRingColorArgb,
                enabled = state.canChangeSettings,
            )
        }
    }
    if (colorState.expanded) {
        SelectionColorPicker(
            state = colorState,
            selectedArgb = state.settings.selectionRingColorArgb,
            enabled = state.canChangeSettings,
            onColorChange = onSelectionRingColorChange,
        )
    }
    // @author bomo 「更多」槽：四档样式（默认只换图标），自定义档展开素材编辑与预览。
    MoreButtonCard(
        settings = state.settings,
        enabled = state.canChangeSettings,
        onStyleChange = onMoreButtonStyleChange,
        onImageChange = onMoreCustomImageChange,
        onTuningChange = onMoreCustomTuningChange,
        onPreviewPinChange = onMorePreviewPinChange,
        showPreview = showPreview,
    )
    // @author bomo 扇形应用是二级页入口，单独成卡，不跟上面的滑条混在一起。
    CouiCardGroup(title = stringResource(R.string.category_pinned_apps_title)) {
        item {
            CouiArrow(
                icon = Icons.Rounded.Apps,
                title = stringResource(R.string.radial_apps_title),
                summary = appsSummary,
                onClick = onNavigateToPinnedApps,
                enabled = state.canChangeSettings,
                // 已添加几个 / 是否沿用最近小窗是状态，保留在标题下。
                summaryPinned = true,
            )
        }
    }
}

/**
 * @author bomo 选中圈颜色色块：跟随系统时画「系统蓝 → 浅蓝」渐变，否则画当前 ARGB 纯色。
 * 抽出来给色块行和展开区里的「跟随系统」行共用。
 */
@Composable
internal fun RingColorSwatch(
    showingSystemStyle: Boolean,
    argb: Int,
    size: Int = 24,
) {
    Box(
        modifier =
            Modifier
                .size(size.dp)
                .clip(CircleShape)
                .then(
                    if (showingSystemStyle) {
                        Modifier.background(
                            Brush.linearGradient(listOf(Color(0xFF0A84FF), Color(0xFF6FD0FF))),
                        )
                    } else {
                        Modifier.background(Color(argb))
                    },
                ).border(1.dp, COUITheme.colorScheme.labelTertiary.copy(alpha = 0.2f), CircleShape),
    )
}

/** 行尾「色块 + 数值」的横向间距容器（供颜色行复用）。 */
@Composable
internal fun SwatchEndRow(
    showingSystemStyle: Boolean,
    argb: Int,
    label: String?,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (label != null) {
            Text(
                text = label,
                style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.labelSecondary,
            )
        }
        if (!enabled) {
            Spacer(modifier = Modifier.width(0.dp))
        }
        Box(modifier = Modifier.clip(CircleShape).clickable(enabled = enabled) { onClick() }) {
            RingColorSwatch(showingSystemStyle = showingSystemStyle, argb = argb)
        }
    }
}
