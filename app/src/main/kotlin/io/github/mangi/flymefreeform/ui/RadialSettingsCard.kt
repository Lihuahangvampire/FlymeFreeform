package io.github.mangi.flymefreeform.ui

import android.graphics.Color as AndroidColor
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Adjust
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.ElectricalServices
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HourglassEmpty
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.SwipeLeft
import androidx.compose.material.icons.rounded.SwipeRight
import androidx.compose.material.icons.rounded.SwipeUp
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModuleCategory
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.OutsideTapCloseMode
import io.github.mangi.flymefreeform.config.TriggerShape
import io.github.mangi.flymefreeform.framework.FrameworkConnectionIssue
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.framework.FrameworkConnectionStatus
import io.github.mangi.flymefreeform.ui.component.TopBarBackdrop
import io.github.mangi.flymefreeform.ui.component.captureForTopBar
import io.github.mangi.flymefreeform.ui.component.rememberTopBarBackdrop
import io.github.mangi.flymefreeform.ui.component.topBarContainerColor
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlaySpinnerPreference
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlin.math.roundToInt

/*
 * 扇形页主体：从 ControlScreen.kt 搬出，只做物理搬迁。
 */

@Composable
internal fun SettingsCard(
    state: FrameworkConnectionState,
    onModuleEnabledChange: (Boolean) -> Unit,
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
    onNavigateToPinnedApps: () -> Unit,
) {
    // @author bomo 模块开关 summary 不响应 isUpdating：提交瞬间若切换文案
    // （如「正在写入框架配置」），行高变化会引发整个列表上下跳动。
    val moduleSummary =
        when {
            !state.canChangeSettings && state.status != FrameworkConnectionStatus.Connected ->
                stringResource(R.string.module_enabled_summary_waiting)
            state.missingScopes.isNotEmpty() -> stringResource(R.string.module_enabled_summary_scope)
            state.settings.enabled -> stringResource(R.string.module_enabled_summary_on)
            else -> stringResource(R.string.module_enabled_summary_off)
        }
    val appsSummary =
        when {
            !state.settings.pinsSaved -> stringResource(R.string.radial_apps_recent_summary)
            state.settings.pinnedComponents.isEmpty() -> stringResource(R.string.radial_apps_empty_summary)
            else -> stringResource(R.string.radial_apps_count_summary, state.settings.pinnedComponents.size)
        }
    Card(modifier = Modifier.fillMaxWidth()) {
        SwitchPreference(
            checked = state.settings.enabled,
            onCheckedChange = onModuleEnabledChange,
            title = stringResource(R.string.module_enabled_title),
            summary = moduleSummary,
            enabled = state.canChangeSettings,
            startAction = {
                PreferenceIcon(Icons.Rounded.PowerSettingsNew, state.canChangeSettings)
            },
        )
        SwitchPreference(
            checked = state.settings.leftCornerEnabled,
            onCheckedChange = onLeftCornerEnabledChange,
            title = stringResource(R.string.left_corner_title),
            summary = stringResource(R.string.left_corner_summary),
            enabled = state.canChangeSettings,
            startAction = { PreferenceIcon(Icons.Rounded.SwipeRight, state.canChangeSettings) },
        )
        SwitchPreference(
            checked = state.settings.rightCornerEnabled,
            onCheckedChange = onRightCornerEnabledChange,
            title = stringResource(R.string.right_corner_title),
            summary = stringResource(R.string.right_corner_summary),
            enabled = state.canChangeSettings,
            startAction = { PreferenceIcon(Icons.Rounded.SwipeLeft, state.canChangeSettings) },
        )
        TriggerShapePreference(
            shape = state.settings.triggerShape,
            enabled = state.canChangeSettings,
            onShapeChange = onTriggerShapeChange,
        )
        // @author bomo 只显示当前形状用得上的滑条（用户 2026-09-22 要求）：
        // 扇形 → 半径；三角形 → 横向 + 纵向。不做"都画出来再置灰"，
        // 避免用户以为灰色滑条调了会生效。
        if (state.settings.triggerShape == TriggerShape.Triangle) {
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
        } else {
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
        // @author bomo 面板缩放滑条：写入远端配置后，侧边栏进程在**下次打开面板**时读取，
        // 因此调整后无需重启/重装即可看到效果。
        RemotePercentSliderPreference(
            icon = Icons.Rounded.Dashboard,
            confirmedValue = state.settings.panelScalePercent,
            isUpdating = state.isUpdating,
            enabled = state.canChangeSettings,
            title = stringResource(R.string.panel_scale_title),
            summary = stringResource(R.string.panel_scale_summary),
            valueRange =
                ModulePreferences.MIN_PANEL_SCALE_PERCENT.toFloat()..
                    ModulePreferences.MAX_PANEL_SCALE_PERCENT.toFloat(),
            coerceValue = ModulePreferences::coercePanelScalePercent,
            onCommit = onPanelScaleChange,
        )
        // @author bomo 扇形半径滑条：两圈（外圈 + 内圈）同心缩放，写入远端配置后
        // 侧边栏进程在**下次呼出扇形**时读取，调整后无需重启/重装即可看到效果。
        RemotePercentSliderPreference(
            icon = Icons.Rounded.Straighten,
            confirmedValue = state.settings.radialRadiusPercent,
            isUpdating = state.isUpdating,
            enabled = state.canChangeSettings,
            title = stringResource(R.string.radial_radius_title),
            summary = stringResource(R.string.radial_radius_summary),
            valueRange =
                ModulePreferences.MIN_RADIAL_RADIUS_PERCENT.toFloat()..
                    ModulePreferences.MAX_RADIAL_RADIUS_PERCENT.toFloat(),
            coerceValue = ModulePreferences::coerceRadialRadiusPercent,
            onCommit = onRadialRadiusChange,
        )
        // @author bomo 选中圈厚度滑条：默认基准为图标直径 6.8%（约 3.25dp 观感），
        // 该滑条只缩放描边宽度，不改圈半径；写入远端配置后**下次呼出扇形**即生效。
        RemotePercentSliderPreference(
            icon = Icons.Rounded.TouchApp,
            confirmedValue = state.settings.selectionRingWidthPercent,
            isUpdating = state.isUpdating,
            enabled = state.canChangeSettings,
            title = stringResource(R.string.selection_ring_width_title),
            summary = stringResource(R.string.selection_ring_width_summary),
            valueRange =
                ModulePreferences.MIN_SELECTION_RING_WIDTH_PERCENT.toFloat()..
                    ModulePreferences.MAX_SELECTION_RING_WIDTH_PERCENT.toFloat(),
            coerceValue = ModulePreferences::coerceSelectionRingWidthPercent,
            onCommit = onSelectionRingWidthChange,
        )
        // @author bomo 选中圈颜色：色板首项「跟随系统」（系统强调蓝），其余为预设色。
        SelectionColorPreference(
            selectedArgb = state.settings.selectionRingColorArgb,
            enabled = state.canChangeSettings,
            onColorChange = onSelectionRingColorChange,
        )
        ArrowPreference(
            title = stringResource(R.string.radial_apps_title),
            summary = appsSummary,
            onClick = onNavigateToPinnedApps,
            enabled = state.canChangeSettings,
            startAction = { PreferenceIcon(Icons.Rounded.Apps, state.canChangeSettings) },
        )
    }
}

/**
 * @author bomo 扇形选中圈颜色选择：点击行右侧色块展开 HSV 颜色选择器
 * （色相条 + 饱和度 / 亮度平面），拖动即实时预览、松手写入远端配置；
 * 展开区内提供「跟随系统」选项恢复动态取系统强调蓝。
 */
