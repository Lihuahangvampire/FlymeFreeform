package io.github.mangi.flymefreeform.ui

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.ui.coui.CouiInfo
import io.github.mangi.flymefreeform.ui.coui.CouiSection
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.theme.COUITheme

/*
 * @author bomo 扇形页里的颜色选择器（P2 起走 COUI）：选中圈颜色行 + 展开后的 HSV 取色盘。
 */

/**
 * @author bomo 选中圈颜色的界面状态：卡片里的色块行要跟着拖动实时变色，取色盘画在卡片外，
 * 所以状态提到这一层，由 [RadialSettingsCard] 一处创建、行与色盘两处消费。
 */
@Stable
internal class SelectionColorState {
    var expanded by mutableStateOf(false)
    var isDragging by mutableStateOf(false)
    // 松手提交后、远端配置确认前保持预览色，避免色块闪回旧值再跳新值。
    var pendingArgb by mutableStateOf<Int?>(null)
    var draftHue by mutableFloatStateOf(0f)
    var draftSaturation by mutableFloatStateOf(0f)
    var draftValue by mutableFloatStateOf(0f)
}

@Composable
internal fun rememberSelectionColorState(selectedArgb: Int): SelectionColorState {
    val state = remember { SelectionColorState() }
    val baseArgb =
        if (selectedArgb == ModulePreferences.SELECTION_RING_COLOR_SYSTEM) {
            0xFF0A84FF.toInt()
        } else {
            selectedArgb
        }
    LaunchedEffect(baseArgb) {
        if (!state.isDragging && state.pendingArgb == null) {
            val hsv = FloatArray(3)
            AndroidColor.colorToHSV(baseArgb, hsv)
            state.draftHue = hsv[0]
            state.draftSaturation = hsv[1]
            state.draftValue = hsv[2]
        }
    }
    // 远端确认后解除 pending，色块自然切换到 selectedArgb（数值相同，无跳变）。
    LaunchedEffect(selectedArgb) {
        if (state.pendingArgb != null && selectedArgb == state.pendingArgb) {
            state.pendingArgb = null
        }
    }
    return state
}

/** 拖出来的预览色，没有拖动时为空。 */
private fun SelectionColorState.draftArgb(): Int =
    AndroidColor.HSVToColor(floatArrayOf(draftHue, draftSaturation, draftValue))

/**
 * 选中圈颜色行（放进主卡，紧跟在选中圈厚度后面）：图标 + 标题 + 右侧色块，点一下展开 / 收起取色盘。
 * 展开区不在这张卡里，由 [SelectionColorPicker] 单独成卡画在主卡下方。
 */
@Composable
internal fun SelectionColorRow(
    state: SelectionColorState,
    selectedArgb: Int,
    enabled: Boolean,
) {
    // 拖动中 / 待确认期间用本地预览色，否则用远端配置色（跟随系统时显示渐变蓝）。
    val showingSystemStyle =
        selectedArgb == ModulePreferences.SELECTION_RING_COLOR_SYSTEM &&
            !state.isDragging &&
            state.pendingArgb == null
    val showingPreview = state.isDragging || state.pendingArgb != null
    val swatchColorArgb = if (showingPreview) state.draftArgb() else selectedArgb
    CouiInfo(
        icon = Icons.Rounded.ColorLens,
        title = stringResource(R.string.selection_ring_color_title),
        summary = stringResource(R.string.selection_ring_color_summary),
        enabled = enabled,
        endActions = {
            SwatchEndRow(
                showingSystemStyle = showingSystemStyle,
                argb = swatchColorArgb,
                label =
                    if (showingSystemStyle) {
                        stringResource(R.string.selection_ring_color_system)
                    } else {
                        null
                    },
                enabled = enabled,
                onClick = { state.expanded = !state.expanded },
            )
        },
    )
}

/**
 * 选中圈取色盘：饱和度 / 亮度平面 + 色相条，拖动即实时预览、松手写入远端配置；
 * 下面一行「跟随系统」恢复动态取系统强调色。单独成卡，只在展开时出现。
 */
@Composable
internal fun SelectionColorPicker(
    state: SelectionColorState,
    selectedArgb: Int,
    enabled: Boolean,
    onColorChange: (Int) -> Unit,
) {
    CouiSection(title = stringResource(R.string.category_ring_color_title)) {
        HsvColorPicker(
            hue = state.draftHue,
            saturation = state.draftSaturation,
            value = state.draftValue,
            enabled = enabled,
            onHueChange = { h ->
                state.draftHue = h
                state.isDragging = true
            },
            onSvChange = { s, v ->
                state.draftSaturation = s
                state.draftValue = v
                state.isDragging = true
            },
            onDragEnd = {
                state.isDragging = false
                val argb = state.draftArgb()
                state.pendingArgb = argb
                onColorChange(argb)
            },
        )
        BasicComponent(
            title = stringResource(R.string.selection_ring_color_system),
            summary = stringResource(R.string.selection_ring_color_system_summary),
            enabled = enabled,
            onClick = {
                state.pendingArgb = null
                state.isDragging = false
                onColorChange(ModulePreferences.SELECTION_RING_COLOR_SYSTEM)
                state.expanded = false
            },
            startAction = {
                Box(
                    modifier =
                        Modifier
                            .padding(end = 10.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF0A84FF), Color(0xFF6FD0FF)),
                                ),
                            ),
                )
            },
            endActions = {
                if (selectedArgb == ModulePreferences.SELECTION_RING_COLOR_SYSTEM) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = COUITheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            },
        )
    }
}

/** @author bomo HSV 色相条渐变端点（红→黄→绿→青→蓝→品红→红）。 */
private val HUE_GRADIENT_COLORS =
    listOf(
        Color(0xFFFF0000),
        Color(0xFFFFFF00),
        Color(0xFF00FF00),
        Color(0xFF00FFFF),
        Color(0xFF0000FF),
        Color(0xFFFF00FF),
        Color(0xFFFF0000),
    )

/**
 * @author bomo 自由选色器：上部饱和度 / 亮度平面（x = 饱和度，y = 亮度），
 * 下部色相条；拖动 / 点按更新，松手经 [onDragEnd] 提交。
 */
@Composable
internal fun HsvColorPicker(
    hue: Float,
    saturation: Float,
    value: Float,
    enabled: Boolean,
    onHueChange: (Float) -> Unit,
    onSvChange: (Float, Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    val density = LocalDensity.current
    val indicatorRadius = with(density) { 8.dp.toPx() }
    val strokeWidth = with(density) { 2.5f.dp.toPx() }
    val hairline = with(density) { 1f.dp.toPx() }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(150.dp)
                    .clip(RoundedCornerShape(10.dp)),
        ) {
            val planeWidth = constraints.maxWidth.toFloat()
            val planeHeight = constraints.maxHeight.toFloat()
            Canvas(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .pointerInput(enabled) {
                            if (!enabled) return@pointerInput
                            detectDragGestures(
                                onDragStart = { offset ->
                                    onSvChange(
                                        (offset.x / planeWidth).coerceIn(0f, 1f),
                                        (1f - offset.y / planeHeight).coerceIn(0f, 1f),
                                    )
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    onSvChange(
                                        (change.position.x / planeWidth).coerceIn(0f, 1f),
                                        (1f - change.position.y / planeHeight).coerceIn(0f, 1f),
                                    )
                                },
                                onDragEnd = { onDragEnd() },
                                onDragCancel = { onDragEnd() },
                            )
                        },
            ) {
                val hueColor =
                    Color(AndroidColor.HSVToColor(floatArrayOf(hue.coerceIn(0f, 360f), 1f, 1f)))
                drawRect(
                    brush =
                        Brush.linearGradient(
                            listOf(Color.White, hueColor),
                            start = Offset.Zero,
                            end = Offset(planeWidth, 0f),
                        ),
                )
                drawRect(
                    brush =
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black),
                            startY = 0f,
                            endY = planeHeight,
                        ),
                )
                val indicatorX = saturation.coerceIn(0f, 1f) * planeWidth
                val indicatorY = (1f - value.coerceIn(0f, 1f)) * planeHeight
                drawCircle(
                    color = Color.White,
                    radius = indicatorRadius,
                    center = Offset(indicatorX, indicatorY),
                    style = Stroke(width = strokeWidth),
                )
                drawCircle(
                    color = Color.Black.copy(alpha = 0.5f),
                    radius = indicatorRadius,
                    center = Offset(indicatorX, indicatorY),
                    style = Stroke(width = hairline),
                )
            }
        }
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(6.dp)),
        ) {
            val barWidth = constraints.maxWidth.toFloat()
            Canvas(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .pointerInput(enabled) {
                            if (!enabled) return@pointerInput
                            detectDragGestures(
                                onDragStart = { offset ->
                                    onHueChange((offset.x / barWidth * 360f).coerceIn(0f, 360f))
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    onHueChange((change.position.x / barWidth * 360f).coerceIn(0f, 360f))
                                },
                                onDragEnd = { onDragEnd() },
                                onDragCancel = { onDragEnd() },
                            )
                        },
            ) {
                drawRect(brush = Brush.horizontalGradient(HUE_GRADIENT_COLORS))
                val indicatorX = (hue.coerceIn(0f, 360f) / 360f) * barWidth
                drawCircle(
                    color = Color.White,
                    radius = indicatorRadius - hairline,
                    center = Offset(indicatorX, size.height / 2f),
                    style = Stroke(width = strokeWidth),
                )
                drawCircle(
                    color = Color.Black.copy(alpha = 0.5f),
                    radius = indicatorRadius - hairline,
                    center = Offset(indicatorX, size.height / 2f),
                    style = Stroke(width = hairline),
                )
            }
        }
    }
}
