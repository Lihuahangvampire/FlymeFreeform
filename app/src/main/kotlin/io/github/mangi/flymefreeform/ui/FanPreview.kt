package io.github.mangi.flymefreeform.ui

import android.content.ComponentName
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.mangi.flymefreeform.R
import io.github.mangi.flymefreeform.config.ModulePreferences
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.MoreButtonStyle
import io.github.mangi.flymefreeform.gesture.CornerSide
import io.github.mangi.flymefreeform.gesture.GesturePoint
import io.github.mangi.flymefreeform.gesture.RadialGeometry
import io.github.mangi.flymefreeform.ui.coui.CouiCardGroup
import io.github.mangi.flymefreeform.window.MoreSlotVisuals
import io.github.mangi.flymefreeform.window.OverlaySafeInsets
import io.github.mangi.flymefreeform.window.RadialEntryMotion
import io.github.mangi.flymefreeform.window.RadialIconGeometry
import io.github.mangi.flymefreeform.window.drawMoreSlot
import io.github.suqi8.coui.kmp.basic.TabRowWithContour
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.squircle.isSquircleEnabled
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * @author bomo 扇形菜单模拟器（2026-12-12 用户口径：要的是「模拟操作这部手机」的效果）：
 *
 * 不是静态示意图，而是把浮层那套行为搬进设置页：
 * 1. 触发热区按设置画在角落（`cornerTriggerRangeDp`），按住往里滑才呼出；
 * 2. 呼出动画直接采样真机用的 [RadialEntryMotion]（rotation / radialProgress / iconScale / alpha），
 *    380ms 展开 + 回弹，与真机同一套曲线；
 * 3. 呼出后移动手指按最近图标判定悬停，松手落在条目上即「启动」，落在空白则留在展开态；
 * 4. 停手到「悬停超时」进入悬停态（0 = 立即），此时左右拖动转内圈、按阻尼设定做惯性衰减；
 * 5. 「悬停消失超时」到点自动收起；点条目 → 启动并收起；
 * 6. 所有几何按真机屏幕像素算（RadialIconGeometry / RadialGeometry），再等比缩印，
 *    所以半径、图标直径、条目间距、末端「全部」位置与真机一致；参数改了模拟器同步变。
 *
 * 唯一与真机不同的是底色（主题反相），否则深色下深底板看不见。
 */

/** 模拟器画布边长；钉在顶部时只裁高度，缩印比例不变。 */
private val SimCanvasSide = 300.dp

/** 钉顶时的高度（露出扇形所在的那半屏）。 */
private val SimPinnedHeight = 236.dp

/** 模拟器五态。 */
private enum class SimPhase { Closed, Arming, Open, Hover, Closing }

@Composable
internal fun FanSimulatorGroup(
    settings: ModuleSettingsSnapshot,
    style: MoreButtonStyle,
    customImage: ImageBitmap?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    // @author bomo 预览占着页面顶部，手指从预览（热区之外）拖也要能滚列表；
    // 这里只把「不属于模拟器」的纵向拖动交回设置页，避免父级手势把模拟器的拖动抢走。
    onScrollBy: (Float) -> Unit = {},
) {
    var sideIndex by rememberSaveable { mutableIntStateOf(0) }
    val side = if (sideIndex == 0) CornerSide.Left else CornerSide.Right
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val outerComponents = remember(settings.pinnedComponents) { settings.pinnedComponents.take(MAX_SIM_ICONS) }
    val outerIcons = rememberIcons(context, outerComponents)
    val innerIcons = rememberIcons(context, settings.innerPinnedComponents)
    val labels = rememberLabels(context, outerComponents)
    val screen = remember(context) { screenPixels(context) }
    val ringColor = remember(settings.selectionRingColorArgb) { resolveRingColor(settings.selectionRingColorArgb) }
    val visuals =
        MoreSlotVisuals(
            style = style,
            plateColor = COUITheme.colorScheme.backgroundWithCard,
            custom = customImage,
            customScalePercent = settings.moreCustomScalePercent,
            customCornerPercent = settings.moreCustomCornerPercent,
            customAlphaPercent = settings.moreCustomAlphaPercent,
            squircleEnabled = isSquircleEnabled(),
        )
    val backdrop = COUITheme.colorScheme.background.invertedForPreview()

    var phase by remember { mutableStateOf(SimPhase.Closed) }
    var hovered by remember { mutableStateOf<Int?>(null) }
    var launchedPackage by remember { mutableStateOf<String?>(null) }
    var hoverReset by remember { mutableIntStateOf(0) }
    val entry = remember { Animatable(0f) }
    // @author bomo 内圈转动角度用普通 state：手指拖动时直接写，松手后按阻尼手动衰减。
    var innerRotation by remember { mutableFloatStateOf(0f) }
    var spinVelocity by remember { mutableStateOf(0f) }
    var spinTick by remember { mutableIntStateOf(0) }
    // 进入悬停的那一下不算「转内圈」，否则呼出瞬间内圈就飞了。
    var spinArmed by remember { mutableStateOf(false) }
    val ringProgress by
        animateFloatAsState(
            targetValue = if (hovered != null) 1f else 0f,
            animationSpec = tween(RadialEntryMotion.SELECTION_DURATION_MILLIS.toInt()),
            label = "selectionRing",
        )
    val hotDp = settings.cornerTriggerRangeDp.coerceIn(24, 120).dp

    // 展开 / 收起：直接采真机的 380ms 曲线。
    LaunchedEffect(phase) {
        when (phase) {
            SimPhase.Arming, SimPhase.Open, SimPhase.Hover ->
                entry.animateTo(1f, tween(RadialEntryMotion.DURATION_MILLIS.toInt()))
            SimPhase.Closing -> {
                entry.animateTo(0f, tween(160))
                hovered = null
                phase = SimPhase.Closed
            }
            SimPhase.Closed -> Unit
        }
    }
    // 悬停超时：展开后停手多久进悬停态（0 = 立即）。
    LaunchedEffect(phase, hoverReset) {
        if (phase == SimPhase.Open) {
            delay(settings.hoverTimeoutMs.toLong())
            if (phase == SimPhase.Open) {
                phase = SimPhase.Hover
                spinArmed = false
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }
        }
    }
    // 悬停消失超时：悬停态停手多久收起（0 = 不自动收起）。
    LaunchedEffect(phase, hoverReset) {
        val dismiss = settings.hoverDismissTimeoutMs
        if (phase == SimPhase.Hover && dismiss > 0) {
            delay(dismiss.toLong())
            if (phase == SimPhase.Hover) phase = SimPhase.Closing
        }
    }
    // 惯性：松手后内圈继续转，按「内圈惯性阻尼」衰减（百分比越大停得越快）。
    LaunchedEffect(spinTick) {
        if (spinTick == 0) return@LaunchedEffect
        var velocity = spinVelocity
        // 每帧 16ms：速度按阻尼折算到「每秒保留比例」，绝对值衰减到阈值以下即停。
        val dampingPercent = settings.innerSpinDampingPercent.coerceIn(0, 100)
        val retentionPerSecond = (1f - dampingPercent / 100f * 0.85f).coerceIn(0.12f, 0.99f)
        val perFrame = retentionPerSecond.pow(1f / 62f)
        while (abs(velocity) > 6f) {
            innerRotation += velocity * 0.016f
            velocity *= perFrame
            delay(16)
        }
        spinVelocity = 0f
    }

    CouiCardGroup(
        title = if (compact) null else stringResource(R.string.module_io_fan_sim_title),
        modifier = modifier,
    ) {
        item {
            Column(
                modifier =
                    if (compact) {
                        Modifier.background(COUITheme.colorScheme.backgroundWithCard)
                    } else {
                        Modifier
                    },
            ) {
                TabRowWithContour(
                    listOf(
                        stringResource(R.string.module_io_more_fan_preview_left),
                        stringResource(R.string.module_io_more_fan_preview_right),
                    ),
                    sideIndex,
                    { index ->
                        sideIndex = index
                        phase = SimPhase.Closed
                        hovered = null
                        launchedPackage = null
                    },
                )
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(
                        modifier =
                            Modifier
                                .width(SimCanvasSide)
                                .height(if (compact) SimPinnedHeight else SimCanvasSide)
                                // 与真机浮层一致：画到画布外的一律裁掉。
                                .clipToBounds()
                                .pointerInput(
                                    side,
                                    settings.cornerTriggerRangeDp,
                                    settings.radialRadiusPercent,
                                    settings.hoverTimeoutMs,
                                    settings.hoverDismissTimeoutMs,
                                    outerComponents,
                                    settings.innerPinnedComponents,
                                ) {
                                    val geometry =
                                        SimGeometry(
                                            settings = settings,
                                            side = side,
                                            screen = screen,
                                            canvasWidth = size.width.toFloat(),
                                            canvasHeight = size.height.toFloat(),
                                        )
                                    // 热区半径按真机屏算，再缩印进画布，与扇形同一比例。
                                    val hotPx = hotDp.toPx() * geometry.scale
                                    awaitEachGesture {
                                        val pivot = geometry.pivot
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val startPos = down.position
                                        val inHot = (startPos - pivot).getDistance() <= hotPx
                                        // 扇形没开、手指又不在热区：这一下是滚列表，不是模拟器。
                                        if (phase == SimPhase.Closed && !inHot) {
                                            down.consume()
                                            var last = startPos
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val change =
                                                    event.changes.firstOrNull { it.id == down.id } ?: break
                                                change.consume()
                                                onScrollBy(last.y - change.position.y)
                                                last = change.position
                                                if (!change.pressed) break
                                            }
                                            return@awaitEachGesture
                                        }
                                        val tapTarget = geometry.hitSlot(startPos)
                                        if (phase == SimPhase.Closed) {
                                            phase = SimPhase.Arming
                                            hovered = null
                                            launchedPackage = null
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        } else {
                                            hovered = tapTarget ?: hovered
                                        }
                                        down.consume()
                                        var lastPos = startPos
                                        var spin = 0f
                                        var travelled = 0f
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change =
                                                event.changes.firstOrNull { it.id == down.id } ?: break
                                            val pos = change.position
                                            change.consume()
                                            when (phase) {
                                                SimPhase.Arming -> {
                                                    if ((pos - pivot).getDistance() >= hotPx * 0.9f) {
                                                        phase = SimPhase.Open
                                                        hoverReset++
                                                    }
                                                }
                                                SimPhase.Open -> {
                                                    hovered = geometry.hitSlot(pos)
                                                    hoverReset++
                                                }
                                                SimPhase.Hover -> {
                                                    val dx = if (spinArmed) pos.x - lastPos.x else 0f
                                                    spinArmed = true
                                                    // 悬停态里手指停到某个图标上，也要出选中圈，松手即启动。
                                                    hovered = geometry.hitSlot(pos)
                                                    innerRotation += dx * 0.55f
                                                    spin = dx * 22f
                                                    hoverReset++
                                                }
                                                else -> Unit
                                            }
                                            lastPos = pos
                                            travelled = maxOf(travelled, (pos - startPos).getDistance())
                                            if (!change.pressed) break
                                        }
                                        spinVelocity = spin
                                        spinTick++
                                        when (phase) {
                                            SimPhase.Arming -> phase = SimPhase.Closing
                                            SimPhase.Open, SimPhase.Hover -> {
                                                val hit = geometry.hitSlot(lastPos)
                                                val tappedBlank = hit == null && travelled <= hotPx * 0.25f
                                                when {
                                                    hit != null -> {
                                                        launchedPackage = outerComponents.getOrNull(hit)?.packageName
                                                        phase = SimPhase.Closing
                                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    }
                                                    // 真机：点空白处收起。
                                                    tappedBlank -> phase = SimPhase.Closing
                                                }
                                            }
                                            else -> Unit
                                        }
                                    }
                                },
                    ) {
                        drawRect(color = backdrop, alpha = 0.55f)
                        val geometry = SimGeometry(settings, side, screen, size.width, size.height)
                        val metrics = geometry.metrics
                        val outerCount = geometry.outerCount
                        // 触发热区：按设置画在角落，虚线描边（真机不可见，这里必须看得见）。
                        val hotPx = hotDp.toPx() * geometry.scale
                        val pivot = geometry.pivot
                        val hotRect = Rect(pivot.x - hotPx, pivot.y - hotPx, pivot.x + hotPx, pivot.y + hotPx)
                        val hotPath =
                            Path().apply {
                                moveTo(pivot.x, pivot.y)
                                arcTo(hotRect, if (side == CornerSide.Left) 270f else 180f, 90f, false)
                                close()
                            }
                        val armed = phase != SimPhase.Closed
                        drawPath(hotPath, color = Color.White.copy(alpha = if (armed) 0.12f else 0.05f))
                        drawPath(
                            hotPath,
                            color = Color.White.copy(alpha = 0.32f),
                            style =
                                Stroke(
                                    width = 1.2.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                                ),
                        )
                        if (entry.value <= 0.001f) return@Canvas
                        val motion = RadialEntryMotion.sample(entry.value)
                        rotate(motion.rotationDegrees, pivot = pivot) {
                            // 内圈：悬停态才高亮，并额外跟随内圈转动角。
                            rotate(if (phase == SimPhase.Hover) innerRotation else 0f, pivot = pivot) {
                                val innerScale = if (phase == SimPhase.Hover) 1.14f else 1f + 0.06f * ringProgress
                                geometry.innerCenters.forEachIndexed { index, center ->
                                    innerIcons.getOrNull(index)?.let { icon ->
                                        val c = scaleAround(pivot, center, motion.radialProgress)
                                        drawRoundIcon(
                                            icon = icon,
                                            centerX = c.x,
                                            centerY = c.y,
                                            size =
                                                metrics.innerIconDiameter * geometry.scale * motion.iconScale *
                                                    innerScale,
                                            alpha = motion.contentAlpha * if (phase == SimPhase.Hover) 1f else 0.86f,
                                        )
                                    }
                                }
                            }
                            val ringStroke =
                                metrics.selectionRingMaxWidth *
                                    (settings.selectionRingWidthPercent / 100f) *
                                    geometry.scale
                            geometry.outerCenters.forEachIndexed { index, center ->
                                val c = scaleAround(pivot, center, motion.radialProgress)
                                val diameter = metrics.iconDiameter * geometry.scale * motion.iconScale
                                val isSelected = hovered == index && entry.value > 0.6f
                                val itemScale = if (isSelected) 1f + 0.06f * ringProgress else 1f
                                if (index == outerCount - 1) {
                                    drawMoreSlot(
                                        visuals = visuals,
                                        centerX = c.x,
                                        centerY = c.y,
                                        diameter = diameter * itemScale,
                                        alpha = motion.contentAlpha,
                                    )
                                } else {
                                    val icon = outerIcons.getOrNull(index)
                                    if (icon != null) {
                                        drawRoundIcon(
                                            icon = icon,
                                            centerX = c.x,
                                            centerY = c.y,
                                            size = diameter * itemScale,
                                            alpha = motion.contentAlpha,
                                        )
                                    } else {
                                        drawCircle(
                                            color = visuals.plateColor,
                                            radius = diameter / 2f,
                                            center = c,
                                            alpha = motion.contentAlpha * 0.92f,
                                        )
                                    }
                                }
                                if (isSelected && ringStroke > 0f) {
                                    drawCircle(
                                        color = ringColor,
                                        radius = (diameter * itemScale) / 2f + ringStroke / 2f,
                                        center = c,
                                        alpha = RadialEntryMotion.SELECTION_RING_ALPHA * motion.contentAlpha,
                                        style = Stroke(width = ringStroke),
                                    )
                                }
                            }
                        }
                    }
                }
                val hintRes =
                    when (phase) {
                        SimPhase.Closed ->
                            if (side == CornerSide.Left) {
                                R.string.module_io_fan_sim_hint_idle_left
                            } else {
                                R.string.module_io_fan_sim_hint_idle_right
                            }
                        SimPhase.Arming -> R.string.module_io_fan_sim_hint_arming
                        SimPhase.Open -> R.string.module_io_fan_sim_hint_select
                        SimPhase.Hover -> R.string.module_io_fan_sim_hint_hover
                        else -> R.string.module_io_fan_sim_hint_dismiss
                    }
                Text(
                    text =
                        launchedPackage?.let {
                            stringResource(R.string.module_io_fan_sim_hint_launch, labels[it] ?: it)
                        } ?: stringResource(hintRes),
                    style = COUITheme.textStyles.bodyS,
                    color = COUITheme.colorScheme.labelSecondary,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp, start = 16.dp, end = 16.dp),
                )
            }
        }
    }
}

/**
 * @author bomo 模拟器的几何：与浮层同源（屏幕像素 + density 算 fit），再等比缩印到画布，
 * 画和命中判定共用一份，保证「看到的」就是「摸到的」。
 */
private class SimGeometry(
    settings: ModuleSettingsSnapshot,
    side: CornerSide,
    private val screen: ScreenPixels,
    canvasWidth: Float,
    canvasHeight: Float,
) {
    val scale: Float = canvasWidth / screen.width
    private val canvasWidth = canvasWidth
    private val canvasHeight = canvasHeight
    private val side = side
    val outerCount = settings.pinnedComponents.take(MAX_SIM_ICONS).size + 1
    private val innerCount = settings.innerPinnedComponents.take(MAX_SIM_ICONS).size
    val metrics =
        RadialIconGeometry.fit(
            width = screen.width,
            height = screen.height,
            density = screen.density,
            safeInsets = OverlaySafeInsets(),
            itemCount = outerCount,
            innerCount = innerCount,
            radiusScale = settings.radialRadiusPercent / 100f,
        )
    val pivot: Offset = Offset(if (side == CornerSide.Left) 0f else canvasWidth, canvasHeight)
    val outerCenters: List<Offset> =
        toCanvas(
            RadialGeometry
                .layout(
                    side = side,
                    width = screen.width,
                    height = screen.height,
                    radius = metrics.radius,
                    itemCount = outerCount,
                ).itemCenters,
        )
    val innerCenters: List<Offset> =
        toCanvas(
            RadialGeometry
                .layoutInner(
                    side = side,
                    width = screen.width,
                    height = screen.height,
                    radiusInner = metrics.innerRadius,
                    itemCount = innerCount,
                ).itemCenters,
        )
    private val hitRadius: Float = metrics.iconDiameter * scale * 0.85f

    private fun toCanvas(points: List<GesturePoint>): List<Offset> =
        points.map { p ->
            val x = if (side == CornerSide.Left) p.x * scale else canvasWidth - (screen.width - p.x) * scale
            val y = canvasHeight - (screen.height - p.y) * scale
            Offset(x, y)
        }

    /** 最近的外圈条目（含末端「全部」= outerCount-1）；不在任何图标附近返回 null。 */
    fun hitSlot(position: Offset): Int? {
        var best: Int? = null
        var bestDistance = Float.MAX_VALUE
        outerCenters.forEachIndexed { index, center ->
            val distance = hypot(position.x - center.x, position.y - center.y)
            if (distance <= hitRadius && distance < bestDistance) {
                bestDistance = distance
                best = index
            }
        }
        return best
    }
}

/** 围绕屏幕角落做 radialProgress 缩放（真机展开时图标从角落放射出去）。 */
private fun scaleAround(
    pivot: Offset,
    point: Offset,
    progress: Float,
): Offset = Offset(pivot.x + (point.x - pivot.x) * progress, pivot.y + (point.y - pivot.y) * progress)

/**
 * @author bomo 选中圈颜色：与浮层 resolveSelectionRingColor 同口径——具体 ARGB 直接用，
 * 跟随系统时取 ColorOS 动态取色 system_accent1_500，取不到回退常亮蓝。
 */
private fun resolveRingColor(argb: Int): Color {
    if (argb != ModulePreferences.SELECTION_RING_COLOR_SYSTEM) return Color(argb)
    val resources = Resources.getSystem()
    val accentId = resources.getIdentifier("system_accent1_500", "color", "android")
    if (accentId != 0) {
        runCatching { return Color(resources.getColor(accentId, null)) }
    }
    return Color(0xFF3B82F6)
}

/** 图标按组件名缓存；包被卸载或读取失败时给 null，模拟器用底板圆占位，不会整块空掉。 */
@Composable
private fun rememberIcons(
    context: Context,
    components: List<ComponentName>,
): List<ImageBitmap?> = remember(components) { components.take(MAX_SIM_ICONS).map { loadAppIcon(context, it) } }

/** 应用名：用户启动某条后，提示里显示真实名字。 */
@Composable
private fun rememberLabels(
    context: Context,
    components: List<ComponentName>,
): Map<String, String> =
    remember(components) {
        components
            .take(MAX_SIM_ICONS)
            .mapNotNull { component ->
                runCatching {
                    val label =
                        context.packageManager
                            .getApplicationLabel(
                                context.packageManager.getApplicationInfo(component.packageName, 0),
                            ).toString()
                    component.packageName to label
                }.getOrNull()
            }.toMap()
    }

private const val MAX_SIM_ICONS = 9

/** 真机屏幕的像素尺寸与 density（几何算法与浮层同源，必须是同一口径）。 */
private data class ScreenPixels(
    val width: Float,
    val height: Float,
    val density: Float,
)

private fun screenPixels(context: Context): ScreenPixels {
    val dm = context.resources.displayMetrics
    return ScreenPixels(
        width = dm.widthPixels.toFloat(),
        height = dm.heightPixels.toFloat(),
        density = dm.density.coerceAtLeast(1f),
    )
}

/** 与应用图标同口径：等比铺满、圆形裁切（对应浮层里的 drawSystemImage）。 */
private fun DrawScope.drawRoundIcon(
    icon: ImageBitmap,
    centerX: Float,
    centerY: Float,
    size: Float,
    alpha: Float = 1f,
) {
    if (icon.width <= 0 || icon.height <= 0 || size <= 0f) return
    val aspectRatio = icon.width.toFloat() / icon.height
    val drawWidth = if (aspectRatio >= 1f) size else size * aspectRatio
    val drawHeight = if (aspectRatio >= 1f) size / aspectRatio else size
    val destinationSize =
        IntSize(drawWidth.roundToInt().coerceAtLeast(1), drawHeight.roundToInt().coerceAtLeast(1))
    val clip = Path()
    clip.addOval(Rect(centerX - size / 2f, centerY - size / 2f, centerX + size / 2f, centerY + size / 2f))
    clipPath(clip) {
        drawImage(
            image = icon,
            dstOffset =
                IntOffset(
                    (centerX - destinationSize.width / 2f).roundToInt(),
                    (centerY - destinationSize.height / 2f).roundToInt(),
                ),
            dstSize = destinationSize,
            filterQuality = FilterQuality.High,
            alpha = alpha,
        )
    }
}

/** 逐通道反相（保留 alpha）：模拟器底色用它跟主题反着来。 */
internal fun Color.invertedForPreview(): Color = Color(1f - red, 1f - green, 1f - blue, alpha)

/**
 * 应用图标：走 PackageManager 取启动图标吃到 96px 的位图上。
 * 任何一步失败都返回 null，模拟器用底板圆占位，不会因为某个包被卸载而空掉画面。
 */
private fun loadAppIcon(
    context: Context,
    component: ComponentName,
): ImageBitmap? =
    runCatching {
        val drawable = context.packageManager.getActivityIcon(component)
        val side = ICON_BITMAP_SIDE
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        drawable.setBounds(0, 0, side, side)
        drawable.draw(canvas)
        bitmap.asImageBitmap()
    }.getOrNull()

private const val ICON_BITMAP_SIDE = 96
