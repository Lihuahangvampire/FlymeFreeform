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
 * @author bomo 设置页里的「卡片」：从 ControlScreen.kt 整体搬出。
 *
 * 只做物理搬迁（私有成员函数 → 同包 internal 函数），逻辑一行未改。
 * 留在这里的只有：入口 Scaffold + 底栏、扇形页主体（SettingsCard）、
 * 颜色选择器与热区预览（它们和 SettingsCard 的临时状态强耦合）。
 */

@Composable
internal fun CategoryMasterCard(
    state: FrameworkConnectionState,
    onCategoryEnabledChange: (ModuleCategory, Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        BasicComponent(
            title = stringResource(R.string.category_master_title),
            summary = stringResource(R.string.category_master_summary),
            startAction = { PreferenceIcon(Icons.Rounded.Category, state.canChangeSettings) },
        )
        SwitchPreference(
            checked = state.settings.categoryRadialEnabled,
            onCheckedChange = { onCategoryEnabledChange(ModuleCategory.Radial, it) },
            title = stringResource(R.string.category_radial_title),
            summary = stringResource(R.string.category_radial_summary),
            enabled = state.canChangeSettings,
            startAction = { PreferenceIcon(Icons.Rounded.Apps, state.canChangeSettings) },
        )
        SwitchPreference(
            checked = state.settings.categoryZoomEnabled,
            onCheckedChange = { onCategoryEnabledChange(ModuleCategory.Zoom, it) },
            title = stringResource(R.string.category_zoom_title),
            summary = stringResource(R.string.category_zoom_summary),
            enabled = state.canChangeSettings,
            startAction = { PreferenceIcon(Icons.Rounded.Layers, state.canChangeSettings) },
        )
        // @author bomo 通知大类暂时不露入口：模块里目前没有任何通知域子功能，
        // 露一个永远为空的开关只是噪音。配置键与枚举都保留着，
        // P3-B（通知域）落地时把开关加回这里即可，不需要动配置层。
        SwitchPreference(
            checked = state.settings.categorySystemEnabled,
            onCheckedChange = { onCategoryEnabledChange(ModuleCategory.System, it) },
            title = stringResource(R.string.category_system_title),
            summary = stringResource(R.string.category_system_summary),
            enabled = state.canChangeSettings,
            startAction = { PreferenceIcon(Icons.Rounded.TouchApp, state.canChangeSettings) },
        )
    }
}

@Composable
internal fun EnvironmentCard(
    state: FrameworkConnectionState,
    onPauseInLandscapeChange: (Boolean) -> Unit,
    onPauseInGameModeChange: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        SwitchPreference(
            checked = state.settings.pauseInLandscape,
            onCheckedChange = onPauseInLandscapeChange,
            title = stringResource(R.string.pause_in_landscape_title),
            summary = stringResource(R.string.pause_in_landscape_summary),
            enabled = state.canChangeSettings,
            startAction = { PreferenceIcon(Icons.Rounded.ScreenRotation, state.canChangeSettings) },
        )
        SwitchPreference(
            checked = state.settings.pauseInGameMode,
            onCheckedChange = onPauseInGameModeChange,
            title = stringResource(R.string.pause_in_game_mode_title),
            summary = stringResource(R.string.pause_in_game_mode_summary),
            enabled = state.canChangeSettings,
            startAction = { PreferenceIcon(Icons.Rounded.SportsEsports, state.canChangeSettings) },
        )
    }
}

/**
 * @author bomo 扇形应用策略：外圈固定应用未满（少于 6 个）时，用最近使用的应用补齐空缺。
 * 开关写入远端配置，侧边栏进程下次构建目录即生效，无需重启。
 */
@Composable
internal fun RadialAppsPolicyCard(
    state: FrameworkConnectionState,
    onFillOuterWithRecentChange: (Boolean) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        SwitchPreference(
            checked = state.settings.fillOuterWithRecent,
            onCheckedChange = onFillOuterWithRecentChange,
            title = stringResource(R.string.fill_outer_with_recent_title),
            summary = stringResource(R.string.fill_outer_with_recent_summary),
            enabled = state.canChangeSettings,
            startAction = { PreferenceIcon(Icons.Rounded.History, state.canChangeSettings) },
        )
    }
}

/**
 * @author bomo 扇形悬停滚动：呼出后超时未选择进入悬停（外圈静止、内圈滚轮循环），
 * 松手惯性按阻尼系数衰减并吸附档位，可选转动立体感。
 */
@Composable
internal fun RadialHoverCard(
    state: FrameworkConnectionState,
    onHoverTimeoutChange: (Int) -> Unit,
    onInnerSpinDampingChange: (Int) -> Unit,
    onInnerSpinDepthEffectChange: (Boolean) -> Unit,
    onHoverDismissTimeoutChange: (Int) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        HoverTimeoutSlider(
            confirmedValue = state.settings.hoverTimeoutMs,
            isUpdating = state.isUpdating,
            enabled = state.canChangeSettings,
            onCommit = onHoverTimeoutChange,
        )
        HoverDismissSlider(
            confirmedValue = state.settings.hoverDismissTimeoutMs,
            isUpdating = state.isUpdating,
            enabled = state.canChangeSettings,
            onCommit = onHoverDismissTimeoutChange,
        )
        DampingSlider(
            confirmedValue = state.settings.innerSpinDampingPercent,
            isUpdating = state.isUpdating,
            enabled = state.canChangeSettings,
            onCommit = onInnerSpinDampingChange,
        )
        SwitchPreference(
            checked = state.settings.innerSpinDepthEffect,
            onCheckedChange = onInnerSpinDepthEffectChange,
            title = stringResource(R.string.inner_spin_depth_title),
            summary = stringResource(R.string.inner_spin_depth_summary),
            enabled = state.canChangeSettings,
            startAction = { PreferenceIcon(Icons.Rounded.Layers, state.canChangeSettings) },
        )
    }
}

/** @author bomo 悬停超时滑条：0 = 禁用自动悬停，0.25~2 秒（步进 0.25s）。 */
@Composable
internal fun HoverTimeoutSlider(
    confirmedValue: Int,
    isUpdating: Boolean,
    enabled: Boolean,
    onCommit: (Int) -> Unit,
) {
    var draftValue by rememberSaveable { mutableFloatStateOf(confirmedValue.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    LaunchedEffect(confirmedValue, isUpdating, enabled) {
        if (!isDragging && !isUpdating) draftValue = confirmedValue.toFloat()
    }
    SliderPreference(
        value = draftValue,
        onValueChange = { value ->
            isDragging = true
            draftValue = ModulePreferences.coerceHoverTimeoutMs(value.roundToInt()).toFloat()
        },
        title = stringResource(R.string.hover_timeout_title),
        summary = stringResource(R.string.hover_timeout_summary),
        valueText =
            if (draftValue.roundToInt() <= 0) {
                stringResource(R.string.hover_timeout_disabled)
            } else {
                stringResource(
                    R.string.hover_timeout_seconds,
                    formatHoverSeconds(draftValue.roundToInt()),
                )
            },
        enabled = enabled,
        startAction = { PreferenceIcon(Icons.Rounded.Timer, enabled) },
        valueRange = 0f..ModulePreferences.MAX_HOVER_TIMEOUT_MS.toFloat(),
        steps =
            ModulePreferences.MAX_HOVER_TIMEOUT_MS /
                ModulePreferences.HOVER_TIMEOUT_STEP_MS - 1,
        onValueChangeFinished = {
            isDragging = false
            val committed = ModulePreferences.coerceHoverTimeoutMs(draftValue.roundToInt())
            draftValue = committed.toFloat()
            if (committed != confirmedValue) onCommit(committed)
        },
    )
}

/** @author bomo 把 250ms 步进的悬停超时毫秒值格式化为「0.25/0.5/0.75/1/1.25…」秒文案。 */
internal fun formatHoverSeconds(ms: Int): String {
    val quarters = ms / ModulePreferences.HOVER_TIMEOUT_STEP_MS
    val whole = quarters / 4
    return when (quarters % 4) {
        0 -> "$whole"
        1 -> "$whole.25"
        2 -> "$whole.5"
        else -> "$whole.75"
    }
}

/** @author bomo 悬停消失超时滑条：0 = 不自动消失，1~10 秒（步进 1s）。 */
@Composable
internal fun HoverDismissSlider(
    confirmedValue: Int,
    isUpdating: Boolean,
    enabled: Boolean,
    onCommit: (Int) -> Unit,
) {
    var draftValue by rememberSaveable { mutableFloatStateOf(confirmedValue.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    LaunchedEffect(confirmedValue, isUpdating, enabled) {
        if (!isDragging && !isUpdating) draftValue = confirmedValue.toFloat()
    }
    SliderPreference(
        value = draftValue,
        onValueChange = { value ->
            isDragging = true
            draftValue = ModulePreferences.coerceHoverDismissTimeoutMs(value.roundToInt()).toFloat()
        },
        title = stringResource(R.string.hover_dismiss_timeout_title),
        summary = stringResource(R.string.hover_dismiss_timeout_summary),
        valueText =
            if (draftValue.roundToInt() <= 0) {
                stringResource(R.string.hover_dismiss_timeout_disabled)
            } else {
                stringResource(R.string.hover_dismiss_timeout_seconds, draftValue.roundToInt() / 1000)
            },
        enabled = enabled,
        startAction = { PreferenceIcon(Icons.Rounded.HourglassEmpty, enabled) },
        valueRange = 0f..ModulePreferences.MAX_HOVER_DISMISS_TIMEOUT_MS.toFloat(),
        steps =
            ModulePreferences.MAX_HOVER_DISMISS_TIMEOUT_MS /
                ModulePreferences.HOVER_DISMISS_TIMEOUT_STEP_MS - 1,
        onValueChangeFinished = {
            isDragging = false
            val committed =
                ModulePreferences.coerceHoverDismissTimeoutMs(draftValue.roundToInt())
            draftValue = committed.toFloat()
            if (committed != confirmedValue) onCommit(committed)
        },
    )
}

/** @author bomo 内圈惯性转动阻尼系数滑条（85~98，值越小停得越快）。 */
@Composable
internal fun DampingSlider(
    confirmedValue: Int,
    isUpdating: Boolean,
    enabled: Boolean,
    onCommit: (Int) -> Unit,
) {
    var draftValue by rememberSaveable { mutableFloatStateOf(confirmedValue.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }
    LaunchedEffect(confirmedValue, isUpdating, enabled) {
        if (!isDragging && !isUpdating) draftValue = confirmedValue.toFloat()
    }
    SliderPreference(
        value = draftValue,
        onValueChange = { value ->
            isDragging = true
            draftValue = ModulePreferences.coerceInnerSpinDampingPercent(value.roundToInt()).toFloat()
        },
        title = stringResource(R.string.inner_spin_damping_title),
        summary = stringResource(R.string.inner_spin_damping_summary),
        valueText = stringResource(R.string.percent_value, draftValue.roundToInt()),
        enabled = enabled,
        startAction = { PreferenceIcon(Icons.Rounded.Speed, enabled) },
        valueRange =
            ModulePreferences.MIN_INNER_SPIN_DAMPING_PERCENT.toFloat()..
                ModulePreferences.MAX_INNER_SPIN_DAMPING_PERCENT.toFloat(),
        steps =
            ModulePreferences.MAX_INNER_SPIN_DAMPING_PERCENT -
                ModulePreferences.MIN_INNER_SPIN_DAMPING_PERCENT - 1,
        onValueChangeFinished = {
            isDragging = false
            val committed =
                ModulePreferences.coerceInnerSpinDampingPercent(draftValue.roundToInt())
            draftValue = committed.toFloat()
            if (committed != confirmedValue) onCommit(committed)
        },
    )
}

@Composable
internal fun WindowInteractionCard(
    state: FrameworkConnectionState,
    onOutsideTapCloseModeChange: (OutsideTapCloseMode) -> Unit,
    onHandleSwipeUpToMiniEnabledChange: (Boolean) -> Unit,
) {
    val modes = OutsideTapCloseMode.entries
    val items =
        listOf(
            DropdownItem(text = stringResource(R.string.outside_tap_mode_disabled)),
            DropdownItem(text = stringResource(R.string.outside_tap_mode_single)),
            DropdownItem(text = stringResource(R.string.outside_tap_mode_double)),
        )
    Card(modifier = Modifier.fillMaxWidth()) {
        OverlaySpinnerPreference(
            items = items,
            selectedIndex = modes.indexOf(state.settings.outsideTapCloseMode),
            title = stringResource(R.string.outside_tap_close_title),
            summary = stringResource(R.string.outside_tap_close_summary),
            enabled = state.canChangeSettings,
            startAction = { PreferenceIcon(Icons.Rounded.TouchApp, state.canChangeSettings) },
            onSelectedIndexChange = { index ->
                modes.getOrNull(index)?.let(onOutsideTapCloseModeChange)
            },
        )
        SwitchPreference(
            checked = state.settings.handleSwipeUpToMiniEnabled,
            onCheckedChange = onHandleSwipeUpToMiniEnabledChange,
            title = stringResource(R.string.handle_swipe_up_to_mini_title),
            summary = stringResource(R.string.handle_swipe_up_to_mini_summary),
            enabled = state.canChangeSettings,
            startAction = { PreferenceIcon(Icons.Rounded.SwipeUp, state.canChangeSettings) },
        )
    }
}

@Composable
internal fun RuntimeCard(state: FrameworkConnectionState, onRequestScopes: () -> Unit) {
    val presentation = frameworkPresentation(state)
    Card(modifier = Modifier.fillMaxWidth()) {
        BasicComponent(
            title = stringResource(R.string.framework_service_title),
            summary = presentation.summary,
            endActions = {
                Text(
                    text = presentation.label,
                    color = MiuixTheme.colorScheme.onSurface,
                    style = MiuixTheme.textStyles.body2,
                )
            },
            startAction = { PreferenceIcon(Icons.Rounded.ElectricalServices) },
        )
        if (state.status == FrameworkConnectionStatus.Connected && state.missingScopes.isNotEmpty()) {
            ArrowPreference(
                title = stringResource(R.string.scope_title),
                summary =
                    if (state.isRequestingScope) stringResource(R.string.scope_requesting)
                    else if (state.issue == FrameworkConnectionIssue.ScopeRequestFailed) {
                        stringResource(R.string.scope_request_failed)
                    } else {
                        stringResource(R.string.scope_missing, state.missingScopes.joinToString(" · "))
                    },
                onClick = onRequestScopes,
                enabled = state.canRequestScope,
                startAction = { PreferenceIcon(Icons.Rounded.AccountTree, state.canRequestScope) },
            )
        } else {
            BasicComponent(
                title = stringResource(R.string.scope_title),
                summary =
                    if (state.status == FrameworkConnectionStatus.Connected) {
                        stringResource(R.string.scope_complete)
                    } else {
                        stringResource(R.string.scope_waiting)
                    },
                startAction = { PreferenceIcon(Icons.Rounded.AccountTree) },
            )
        }
        BasicComponent(
            title = stringResource(R.string.implementation_state_title),
            summary = stringResource(R.string.implementation_state_summary),
            endActions = {
                Text(
                    text = stringResource(R.string.implementation_state_value),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    style = MiuixTheme.textStyles.body2,
                )
            },
            startAction = { PreferenceIcon(Icons.Rounded.Dashboard) },
        )
    }
}

/**
 * @author bomo 自绘「更多」面板自定义几何独立卡片（位置 / 长宽 / 圆角）。
 * 五条滑条共用一次提交：任一条变更时带上其余项当前值，保证设置不互相覆盖。
 */
@Composable
internal fun MorePanelCustomCard(
    state: FrameworkConnectionState,
    onMorePanelGeometryChange: (widthPercent: Int, heightPercent: Int, cornerRadiusDp: Int, offsetXDp: Int, offsetYDp: Int) -> Unit,
) {
    fun commitMorePanelGeometry(
        width: Int = state.settings.morePanelWidthPercent,
        height: Int = state.settings.morePanelHeightPercent,
        corner: Int = state.settings.morePanelCornerRadiusDp,
        offsetX: Int = state.settings.morePanelOffsetXDp,
        offsetY: Int = state.settings.morePanelOffsetYDp,
    ) {
        onMorePanelGeometryChange(width, height, corner, offsetX, offsetY)
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.more_panel_custom_card_title),
            color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.6f),
            style = MiuixTheme.textStyles.body2,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        )
        RemotePercentSliderPreference(
            icon = Icons.Rounded.Dashboard,
            confirmedValue = state.settings.morePanelWidthPercent,
            isUpdating = state.isUpdating,
            enabled = state.canChangeSettings,
            title = stringResource(R.string.more_panel_width_title),
            summary = stringResource(R.string.more_panel_width_summary),
            valueRange =
                ModulePreferences.MIN_MORE_PANEL_WIDTH_PERCENT.toFloat()..
                    ModulePreferences.MAX_MORE_PANEL_WIDTH_PERCENT.toFloat(),
            coerceValue = ModulePreferences::coerceMorePanelWidthPercent,
            onCommit = { commitMorePanelGeometry(width = it) },
        )
        RemotePercentSliderPreference(
            icon = Icons.Rounded.Dashboard,
            confirmedValue = state.settings.morePanelHeightPercent,
            isUpdating = state.isUpdating,
            enabled = state.canChangeSettings,
            title = stringResource(R.string.more_panel_height_title),
            summary = stringResource(R.string.more_panel_height_summary),
            valueRange =
                ModulePreferences.MIN_MORE_PANEL_HEIGHT_PERCENT.toFloat()..
                    ModulePreferences.MAX_MORE_PANEL_HEIGHT_PERCENT.toFloat(),
            coerceValue = ModulePreferences::coerceMorePanelHeightPercent,
            onCommit = { commitMorePanelGeometry(height = it) },
        )
        RemoteDpSliderPreference(
            icon = Icons.Rounded.Straighten,
            confirmedValue = state.settings.morePanelCornerRadiusDp,
            isUpdating = state.isUpdating,
            enabled = state.canChangeSettings,
            title = stringResource(R.string.more_panel_corner_title),
            summary = stringResource(R.string.more_panel_corner_summary),
            onPreviewChange = {},
            onCommit = { commitMorePanelGeometry(corner = it) },
            coerce = ModulePreferences::coerceMorePanelCornerRadiusDp,
            minDp = ModulePreferences.MIN_MORE_PANEL_CORNER_RADIUS_DP,
            maxDp = ModulePreferences.MAX_MORE_PANEL_CORNER_RADIUS_DP,
        )
        RemoteDpSliderPreference(
            icon = Icons.Rounded.SwapHoriz,
            confirmedValue = state.settings.morePanelOffsetXDp,
            isUpdating = state.isUpdating,
            enabled = state.canChangeSettings,
            title = stringResource(R.string.more_panel_offset_x_title),
            summary = stringResource(R.string.more_panel_offset_x_summary),
            onPreviewChange = {},
            onCommit = { commitMorePanelGeometry(offsetX = it) },
            coerce = ModulePreferences::coerceMorePanelOffsetXDp,
            minDp = ModulePreferences.MIN_MORE_PANEL_OFFSET_X_DP,
            maxDp = ModulePreferences.MAX_MORE_PANEL_OFFSET_X_DP,
        )
        RemoteDpSliderPreference(
            icon = Icons.Rounded.SwapVert,
            confirmedValue = state.settings.morePanelOffsetYDp,
            isUpdating = state.isUpdating,
            enabled = state.canChangeSettings,
            title = stringResource(R.string.more_panel_offset_y_title),
            summary = stringResource(R.string.more_panel_offset_y_summary),
            onPreviewChange = {},
            onCommit = { commitMorePanelGeometry(offsetY = it) },
            coerce = ModulePreferences::coerceMorePanelOffsetYDp,
            minDp = ModulePreferences.MIN_MORE_PANEL_OFFSET_Y_DP,
            maxDp = ModulePreferences.MAX_MORE_PANEL_OFFSET_Y_DP,
        )
    }
}

@Composable
internal fun AboutCard() {
    Card(modifier = Modifier.fillMaxWidth()) {
        BasicComponent(
            title = stringResource(R.string.implementation_principle_title),
            summary = stringResource(R.string.implementation_principle_summary),
            startAction = { PreferenceIcon(Icons.Rounded.Code) },
        )
        BasicComponent(
            title = stringResource(R.string.independent_project_title),
            summary = stringResource(R.string.independent_project_summary),
            startAction = { PreferenceIcon(Icons.Rounded.Info) },
        )
    }
}

