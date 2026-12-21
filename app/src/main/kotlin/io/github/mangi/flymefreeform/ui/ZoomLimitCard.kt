package io.github.mangi.flymefreeform.ui

import android.content.res.Resources
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.CascadeStepRange
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.framework.FrameworkConnectionState
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiPick
import io.github.mangi.flymefreeform.ui.coui.CouiSlider
import io.github.mangi.flymefreeform.ui.coui.CouiSwitch
import kotlin.math.roundToInt

/**
 * @author bomo P3-A1 小窗数量上限 + P4-E2 叠放错开幅度（移植自 Free 的 `FlexibleWindowLimitHook`）。
 *
 * “跟随系统”= 本模块完全不干预数量，只保留准入豁免的子功能；两者独立开关，
 * 因为用户常常只想放开原厂黑名单，并不想改系统的小窗个数。
 *
 * 错开幅度为什么跟数量绑在一起：小窗几乎占满屏高，能拿来错开的纵向余量只有
 * 「可用底边 − 首窗顶边」这么多，数量越多每档能分的越少，所以量程与推荐值都按数量分档
 * （见 [CascadeStepRange]）；数量 < 2 或跟随系统时这一项置灰不隐藏。
 */
@Composable
internal fun ZoomLimitCard(
    state: FrameworkConnectionState,
    onZoomMaxWindowsChange: (Int) -> Unit,
    onCascadeStepDpChange: (Int) -> Unit,
    onZoomAllowAnyAppChange: (Boolean) -> Unit,
) {
    val counts = (ModulePreferences.MIN_ZOOM_MAX_WINDOWS..ModulePreferences.MAX_ZOOM_MAX_WINDOWS).toList()
    // @author bomo P4-E2 错开幅度按「屏幕 + 数量」分档：屏高取系统真实值，
    // 小窗几何用本机实测比例估（本机 792dp → 可见 517dp、余量 140dp）。
    val density = LocalDensity.current.density
    val metrics = Resources.getSystem().displayMetrics
    val displayWidthDp =
        remember(density) { (metrics.widthPixels / density).roundToInt() }
    val displayHeightDp =
        remember(density) {
            (metrics.heightPixels / density).roundToInt()
        }
    val recommendedCount = CascadeStepRange.recommendedCount(displayHeightDp, displayWidthDp)
    val maxWindows = state.settings.zoomMaxWindows
    val stepRange =
        remember(displayHeightDp, displayWidthDp, maxWindows) {
            CascadeStepRange.estimate(displayHeightDp, maxWindows.coerceAtLeast(2), displayWidthDp)
        }
    val confirmedStep = CascadeStepRange.resolve(state.settings.cascadeStepDp, stepRange)
    var draftStep by rememberSaveable { mutableIntStateOf(confirmedStep) }
    var isDraggingStep by remember { mutableStateOf(false) }
    LaunchedEffect(confirmedStep, stepRange, isDraggingStep) {
        if (!isDraggingStep) draftStep = confirmedStep
    }
    CouiCardGroup(title = stringResource(R.string.category_zoom_limit_title)) {
        item {
            CouiPick(
                icon = Icons.Rounded.Layers,
                title = stringResource(R.string.zoom_limit_title),
                summary =
                    stringResource(
                        R.string.zoom_limit_summary,
                        displayHeightDp,
                        recommendedCount,
                        CascadeStepRange.estimate(displayHeightDp, recommendedCount, displayWidthDp).recommended,
                    ),
                entries =
                    counts.map { count ->
                        if (count == 0) {
                            stringResource(R.string.zoom_limit_follow_system)
                        } else {
                            stringResource(R.string.zoom_limit_count, count)
                        }
                    },
                selectedIndex =
                    counts.indexOf(state.settings.zoomMaxWindows).coerceAtLeast(0),
                enabled = state.canChangeSettings,
                onSelectedIndexChange = { index ->
                    counts.getOrNull(index)?.let(onZoomMaxWindowsChange)
                },
            )
        }
        item {
            // @author bomo 错开幅度：无级调节，滑轨上只标一个推荐点（吸附半径量程 3%）。
            val stepEnabled = state.canChangeSettings && maxWindows >= 2
            CouiSlider(
                icon = Icons.Rounded.VerticalAlignBottom,
                title = stringResource(R.string.zoom_cascade_step_title),
                summary =
                    if (stepEnabled) {
                        stringResource(
                            R.string.zoom_cascade_step_summary,
                            draftStep,
                            (draftStep * density).roundToInt(),
                            stepRange.recommended,
                        )
                    } else {
                        stringResource(R.string.zoom_cascade_step_inactive)
                    },
                valueText = stringResource(R.string.zoom_cascade_step_value, draftStep),
                value = draftStep.toFloat(),
                valueRange = stepRange.min.toFloat()..stepRange.max.toFloat(),
                steps = 0,
                enabled = stepEnabled,
                onValueChange = { value ->
                    isDraggingStep = true
                    draftStep = CascadeStepRange.resolve(value.roundToInt(), stepRange)
                },
                onValueChangeFinished = {
                    isDraggingStep = false
                    val committed = CascadeStepRange.resolve(draftStep, stepRange)
                    draftStep = committed
                    if (committed != confirmedStep) onCascadeStepDpChange(committed)
                },
                keyPoints = listOf(stepRange.recommended.toFloat()),
            )
        }
        item {
            CouiSwitch(
                icon = Icons.Rounded.TouchApp,
                title = stringResource(R.string.zoom_allow_any_app_title),
                summary = stringResource(R.string.zoom_allow_any_app_summary),
                checked = state.settings.zoomAllowAnyApp,
                onCheckedChange = onZoomAllowAnyAppChange,
                enabled = state.canChangeSettings,
            )
        }
    }
}
