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
 * 扇形页里的颜色选择器：选中圈颜色 + HSV 取色盘。
 */

@Composable
internal fun SelectionColorPreference(
    selectedArgb: Int,
    enabled: Boolean,
    onColorChange: (Int) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var isDragging by remember { mutableStateOf(false) }
    // 松手提交后、远端配置确认前保持预览色，避免色块闪回旧值再跳新值。
    var pendingArgb by remember { mutableStateOf<Int?>(null) }
    val baseArgb =
        if (selectedArgb == ModulePreferences.SELECTION_RING_COLOR_SYSTEM) {
            0xFF0A84FF.toInt()
        } else {
            selectedArgb
        }
    var draftHue by remember { mutableFloatStateOf(0f) }
    var draftSaturation by remember { mutableFloatStateOf(0f) }
    var draftValue by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(baseArgb) {
        if (!isDragging && pendingArgb == null) {
            val hsv = FloatArray(3)
            AndroidColor.colorToHSV(baseArgb, hsv)
            draftHue = hsv[0]
            draftSaturation = hsv[1]
            draftValue = hsv[2]
        }
    }
    // 远端确认后解除 pending，色块自然切换到 selectedArgb（数值相同，无跳变）。
    LaunchedEffect(selectedArgb) {
        if (pendingArgb != null && selectedArgb == pendingArgb) {
            pendingArgb = null
        }
    }
    val draftArgb =
        AndroidColor.HSVToColor(floatArrayOf(draftHue, draftSaturation, draftValue))
    // 拖动中 / 待确认期间用本地预览色，否则用远端配置色（跟随系统时显示渐变蓝）。
    val showingSystemStyle =
        selectedArgb == ModulePreferences.SELECTION_RING_COLOR_SYSTEM &&
            !isDragging &&
            pendingArgb == null
    val showingPreview = isDragging || pendingArgb != null
    val swatchColorArgb = if (showingPreview) draftArgb else selectedArgb
    BasicComponent(
        title = stringResource(R.string.selection_ring_color_title),
        summary = stringResource(R.string.selection_ring_color_summary),
        startAction = { PreferenceIcon(Icons.Rounded.ColorLens, enabled) },
        endActions = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showingSystemStyle) {
                    Text(
                        text = stringResource(R.string.selection_ring_color_system),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .then(
                                if (showingSystemStyle) {
                                    Modifier.background(
                                        Brush.linearGradient(
                                            listOf(Color(0xFF0A84FF), Color(0xFF6FD0FF)),
                                        ),
                                    )
                                } else {
                                    Modifier.background(Color(swatchColorArgb))
                                },
                            )
                            .border(1.dp, Color(0x33000000), CircleShape)
                            .clickable(enabled = enabled) { expanded = !expanded },
                )
            }
        },
    )
    if (expanded) {
        HsvColorPicker(
            hue = draftHue,
            saturation = draftSaturation,
            value = draftValue,
            enabled = enabled,
            onHueChange = { h ->
                draftHue = h
                isDragging = true
            },
            onSvChange = { s, v ->
                draftSaturation = s
                draftValue = v
                isDragging = true
            },
            onDragEnd = {
                isDragging = false
                val argb =
                    AndroidColor.HSVToColor(floatArrayOf(draftHue, draftSaturation, draftValue))
                pendingArgb = argb
                onColorChange(argb)
            },
        )
        BasicComponent(
            title = stringResource(R.string.selection_ring_color_system),
            summary = stringResource(R.string.selection_ring_color_system_summary),
            startAction = {
                Box(
                    modifier =
                        Modifier
                            .padding(end = 6.dp)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF0A84FF), Color(0xFF6FD0FF)),
                                ),
                            )
                            .clickable(enabled = enabled) {
                                pendingArgb = null
                                isDragging = false
                                onColorChange(ModulePreferences.SELECTION_RING_COLOR_SYSTEM)
                                expanded = false
                            },
                )
            },
            endActions = {
                if (selectedArgb == ModulePreferences.SELECTION_RING_COLOR_SYSTEM) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.primary,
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
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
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
                    radius = 8f,
                    center = Offset(indicatorX, indicatorY),
                    style = Stroke(width = 2.5f),
                )
                drawCircle(
                    color = Color.Black.copy(alpha = 0.5f),
                    radius = 8f,
                    center = Offset(indicatorX, indicatorY),
                    style = Stroke(width = 1f),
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
                    radius = 7f,
                    center = Offset(indicatorX, size.height / 2f),
                    style = Stroke(width = 2.5f),
                )
                drawCircle(
                    color = Color.Black.copy(alpha = 0.5f),
                    radius = 7f,
                    center = Offset(indicatorX, size.height / 2f),
                    style = Stroke(width = 1f),
                )
            }
        }
    }
}

/**
 * @author bomo 触发热区形状选择器；条目顺序即 [TriggerShape.entries] 顺序。
 */
