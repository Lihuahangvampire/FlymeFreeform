package io.github.mangi.flymefreeform.window

import androidx.compose.animation.core.Animatable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.mangi.flymefreeform.gesture.CornerSide
import io.github.mangi.flymefreeform.gesture.RadialLayout
import kotlin.math.roundToInt

/*
 * @author bomo 扇形条目的唯一绘制入口。
 *
 * 真机浮层（[CornerRadialOverlayView]）与设置页预览（`ui/FanPreview.kt`）都调
 * [drawRadialMenuItems]，参数取自同一批几何 / 动效函数，所以：
 * - 预览里图标位置、放大、选中圈、内圈立体感、入场旋转与真机是同一段代码；
 * - 后续改浮层的条目表现（例如换选中圈画法）预览自动跟着变，不会再各画一版。
 *
 * 调用方负责：算好 [metrics] / [layout]（屏幕或画布同一单位）、入场 [motion]，
 * 以及把布局下标映射回应用下标（[targetAt]，null = 末端「全部」槽）。
 */

/**
 * @param itemRings 每个布局下标的选中圈进度（浮层用逐项 [Animatable]，预览同样逐项）。
 * @param selectedIndex 当前选中布局下标；-1 / null 表示无选中。
 * @param targetAt 布局下标 → `radialApps` 下标；返回 null 表示「全部」槽。
 * @param outerCount 外圈应用数（用于区分内圈条目与立体感档位）。
 * @param spinEnabled 悬停滚轮是否启用（内圈 ≥2 且在悬停态）。
 * @param hoverPulse 进入悬停的呼吸脉动（0..amplitude）。
 * @param depthScaleAt 内圈档位 → 立体感缩放（无立体感时恒 1）。
 * @param imageAt 应用下标 → 图标。
 */
internal fun DrawScope.drawRadialMenuItems(
    metrics: RadialVisualMetrics,
    layout: RadialLayout,
    motion: RadialEntryVisuals,
    contentAlpha: Float,
    contentScale: Float,
    itemRings: List<Animatable<Float, *>>,
    selectedIndex: Int,
    selectionRingWidthScale: Float,
    selectionRingColor: Color,
    moreSlot: MoreSlotVisuals,
    outerCount: Int,
    targetAt: (Int) -> Int?,
    spinEnabled: Boolean,
    hoverPulse: Float,
    depthScaleAt: (Int) -> Float,
    imageAt: (Int) -> ImageBitmap?,
) {
    val direction = if (layout.side == CornerSide.Left) 1f else -1f
    val overshoot =
        direction * RadialEntryMotion.HORIZONTAL_OVERSHOOT_DP * metrics.pixelsPerBaseDp * motion.horizontalOvershoot
    layout.itemCenters.forEachIndexed { index, destination ->
        val centerX = layout.origin.x + (destination.x - layout.origin.x) * motion.radialProgress + overshoot
        val centerY = layout.origin.y + (destination.y - layout.origin.y) * motion.radialProgress
        val scale = motion.iconScale * contentScale
        val ringProgress = itemRings.getOrNull(index)?.value ?: 0f
        // @author bomo 选中项图标随选中圈同步放大：同一个 ringProgress（130ms 选中动画）驱动。
        val iconEnlarge =
            if (selectedIndex == index) {
                1f + (CornerRadialOverlayView.SELECTION_RING_ENLARGE_SCALE - 1f) * ringProgress
            } else {
                1f
            }
        val target = targetAt(index)
        val isInnerItem = target != null && target >= outerCount
        // @author bomo 悬停滚轮：进入提示呼吸脉动 + 可选立体感（窗口正面项放大）。
        val spinScale =
            if (isInnerItem && spinEnabled) {
                (1f + hoverPulse) * depthScaleAt(index - outerCount - 1)
            } else {
                1f
            }
        val diameter =
            (if (isInnerItem) metrics.innerIconDiameter else metrics.iconDiameter) *
                scale * iconEnlarge * spinScale
        rotate(motion.rotationDegrees, pivot = Offset(centerX, centerY)) {
            if (target == null) {
                drawMoreSlot(moreSlot, centerX, centerY, diameter, contentAlpha)
            } else {
                imageAt(target)?.let { image ->
                    drawRadialSystemImage(image, centerX, centerY, diameter, contentAlpha)
                }
            }
            // @author bomo 描边宽度 = 默认基准（图标直径 6.8%）× 设置「选中圈厚度」缩放 × 选中动画。
            val strokeWidth =
                metrics.selectionRingMaxWidth * selectionRingWidthScale * scale * ringProgress
            if (strokeWidth > 0f) {
                // @author bomo 选中圈内缘贴图标当前外径（随放大动画同步），描边完全落在图标外侧。
                val iconRadius = diameter / 2f
                val restRadius = iconRadius / iconEnlarge
                val innerEdge = restRadius + (iconRadius - restRadius) * ringProgress
                val ringOuter = innerEdge + strokeWidth / 2f
                drawCircle(
                    color = selectionRingColor,
                    radius = ringOuter,
                    center = Offset(centerX, centerY),
                    alpha = RadialEntryMotion.SELECTION_RING_ALPHA * contentAlpha,
                    style = Stroke(width = strokeWidth),
                )
            }
        }
    }
}

/** 应用图标：等比铺满、圆形裁切，与浮层原实现逐行一致。 */
internal fun DrawScope.drawRadialSystemImage(
    image: ImageBitmap,
    centerX: Float,
    centerY: Float,
    size: Float,
    alpha: Float,
) {
    if (image.width <= 0 || image.height <= 0 || size <= 0f) return
    val aspectRatio = image.width.toFloat() / image.height
    val drawWidth = if (aspectRatio >= 1f) size else size * aspectRatio
    val drawHeight = if (aspectRatio >= 1f) size / aspectRatio else size
    val destinationSize =
        IntSize(drawWidth.roundToInt().coerceAtLeast(1), drawHeight.roundToInt().coerceAtLeast(1))
    val clipPathShape = Path()
    clipPathShape.addOval(
        Rect(centerX - size / 2f, centerY - size / 2f, centerX + size / 2f, centerY + size / 2f),
    )
    clipPath(clipPathShape) {
        drawImage(
            image = image,
            dstOffset =
                IntOffset(
                    (centerX - destinationSize.width / 2f).roundToInt(),
                    (centerY - destinationSize.height / 2f).roundToInt(),
                ),
            dstSize = destinationSize,
            alpha = alpha,
            filterQuality = FilterQuality.High,
        )
    }
}
