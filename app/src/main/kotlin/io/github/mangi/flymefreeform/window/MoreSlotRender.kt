package io.github.mangi.flymefreeform.window

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.mangi.flymefreeform.config.MoreButtonStyle
import io.github.suqi8.coui.kmp.squircle.addSquircleRect
import kotlin.math.roundToInt

/*
 * @author bomo 「全部」（原「更多」）槽的唯一绘制入口。
 *
 * 扇形浮层（system_server）与设置页的预览（App 进程）都调 [drawMoreSlot]，
 * 保证「预览里看到什么，呼出来就是什么」，不出现两套画法各画一版。
 *
 * 三档内置（枚举属性贴着参考图的配色与几何，属于「素材」而不是主题色）：
 * 白圆底板 + 一圈渐变的环 + 环内三个渐变小圆点（省略号）。
 * 内置一多一层柔光，内置二纯色硬边，内置三换蓝／青配色。
 */

/** 环的外径占槽径的比例（参考图里环离底板边缘留了一点白边）。 */
private const val RING_DIAMETER_FRACTION = 0.905f

/** 环的描边粗细占槽径的比例。 */
private const val RING_STROKE_FRACTION = 0.064f

/** 环内三个圆点的直径与相邻点间距（都按槽径算）。 */
private const val DOT_DIAMETER_FRACTION = 0.129f
private const val DOT_GAP_FRACTION = 0.194f

/** 内置一柔光：由内向外叠 5 圈逐步变淡的描边，近似参考图的外发光。 */
private const val GLOW_LAYERS = 5
private const val GLOW_BASE_ALPHA = 0.14f
private const val GLOW_STEP_FRACTION = 0.028f
private const val DOT_GLOW_SCALE = 2.1f
private const val DOT_GLOW_ALPHA = 0.5f

private const val LEGACY_GRID_COMPACT_FRACTION = 0.72f

/** 底板不透明度（与扇形其余图标的板子一致）。 */
internal const val MORE_PLATE_ALPHA = 235f / 255f

// ---------------------------------------------------------------------------
// 三套内置配色（取自参考图，刻意不跟主题走：这三档本身就是一张「素材」）
// ---------------------------------------------------------------------------

/** 内置一／二的环配色：右洋红 → 下靛蓝 → 左紫 → 上橙 → 回洋红。 */
private val RING_WARM =
    listOf(
        0.00f to Color(0xFFE9408E),
        0.14f to Color(0xFFED5B7F),
        0.30f to Color(0xFF7432A0),
        0.48f to Color(0xFF452C93),
        0.64f to Color(0xFF7A33A1),
        0.80f to Color(0xFFD84479),
        0.90f to Color(0xFFF79C3A),
        1.00f to Color(0xFFE9408E),
    )

/** 内置三的环配色：右青 → 下蓝 → 左深蓝 → 上中蓝 → 回青。 */
private val RING_COOL =
    listOf(
        0.00f to Color(0xFF33B7AE),
        0.20f to Color(0xFF2AA4B5),
        0.36f to Color(0xFF1C6EA8),
        0.50f to Color(0xFF17497F),
        0.70f to Color(0xFF1C5E9C),
        0.86f to Color(0xFF2A83BD),
        1.00f to Color(0xFF33B7AE),
    )

/** 三个圆点各取一段纵向渐变（上浅下深，和参考图一致）。 */
private val DOTS_WARM =
    listOf(
        Color(0xFF6A3A9A) to Color(0xFF2F3E92),
        Color(0xFFEE4E9B) to Color(0xFFD63A80),
        Color(0xFFF7B24C) to Color(0xFFF2764B),
    )

private val DOTS_COOL =
    listOf(
        Color(0xFF1B5C96) to Color(0xFF17497F),
        Color(0xFF2B8BBE) to Color(0xFF1E76B0),
        Color(0xFF46C2B8) to Color(0xFF2AA9A6),
    )

/**
 * @author bomo 「全部」槽的绘制素材：把每帧都要用到的画笔、颜色与自定义图打包成一个不可变对象。
 */
internal class MoreSlotVisuals(
    val style: MoreButtonStyle,
    val plateColor: Color,
    val custom: ImageBitmap?,
    val customScalePercent: Int,
    val customCornerPercent: Int,
    val customAlphaPercent: Int,
    val squircleEnabled: Boolean,
)

/** 绘制复用的一块 path；DrawScope 调用是单线程的，滚动复用不会串场。 */
private val slotPath = Path()

/**
 * @author bomo 在 ([centerX], [centerY]) 处画一个直径 [diameter] 的「全部」槽。
 * 四档共用同一套几何，只有内容不同；[alpha] 是整条扇形的入场/退场透明度。
 */
internal fun DrawScope.drawMoreSlot(
    visuals: MoreSlotVisuals,
    centerX: Float,
    centerY: Float,
    diameter: Float,
    alpha: Float,
) {
    when (visuals.style) {
        MoreButtonStyle.Custom ->
            if (visuals.custom != null) {
                drawCustomSlot(visuals, centerX, centerY, diameter, alpha)
            } else {
                // @author bomo 没导入素材时这一档仍画原来的白圆 + 四宫格，保证随时可用。
                drawLegacySlot(centerX, centerY, diameter, alpha)
            }
        MoreButtonStyle.BuiltIn1 ->
            drawBuiltInSlot(visuals, centerX, centerY, diameter, alpha, cool = false, glow = true)
        MoreButtonStyle.BuiltIn2 ->
            drawBuiltInSlot(visuals, centerX, centerY, diameter, alpha, cool = false, glow = false)
        MoreButtonStyle.BuiltIn3 ->
            drawBuiltInSlot(visuals, centerX, centerY, diameter, alpha, cool = true, glow = false)
    }
}

/** squircle 底板：颜色取 COUITheme（调用方给），圆角按满圆（d/2）走超椭圆。 */
private fun DrawScope.drawPlate(
    visuals: MoreSlotVisuals,
    centerX: Float,
    centerY: Float,
    diameter: Float,
    alpha: Float,
) {
    slotPath.rewind()
    slotPath.addSquircleRect(
        width = diameter,
        height = diameter,
        cornerRadius = diameter / 2f,
        squircleEnabled = visuals.squircleEnabled,
    )
    translate(left = centerX - diameter / 2f, top = centerY - diameter / 2f) {
        drawPath(path = slotPath, color = visuals.plateColor, alpha = alpha * MORE_PLATE_ALPHA)
    }
}

/**
 * @author bomo 三档内置的共用画法：白底板 + 渐变环 + 环内三个渐变圆点。
 * [glow] 为真时先叠几圈低透明度描边做柔光（内置一），[cool] 为真时换蓝／青配色（内置三）。
 */
private fun DrawScope.drawBuiltInSlot(
    visuals: MoreSlotVisuals,
    centerX: Float,
    centerY: Float,
    diameter: Float,
    alpha: Float,
    cool: Boolean,
    glow: Boolean,
) {
    drawPlate(visuals, centerX, centerY, diameter, alpha)
    val center = Offset(centerX, centerY)
    val ringRadius = diameter * RING_DIAMETER_FRACTION / 2f
    val stroke = diameter * RING_STROKE_FRACTION
    val brush = Brush.sweepGradient(*(if (cool) RING_COOL else RING_WARM).toTypedArray(), center = center)
    if (glow) {
        for (layer in 1..GLOW_LAYERS) {
            drawCircle(
                brush = brush,
                radius = ringRadius,
                center = center,
                alpha = alpha * GLOW_BASE_ALPHA * (1f - layer.toFloat() / (GLOW_LAYERS + 1)),
                style = Stroke(width = stroke + diameter * GLOW_STEP_FRACTION * layer),
            )
        }
    }
    drawCircle(brush = brush, radius = ringRadius, center = center, alpha = alpha, style = Stroke(width = stroke))
    drawSlotDots(centerX, centerY, diameter, alpha, if (cool) DOTS_COOL else DOTS_WARM, glow)
}

/** 环内三个圆点：横向等距排布，每个点自带一段纵向渐变。 */
private fun DrawScope.drawSlotDots(
    centerX: Float,
    centerY: Float,
    diameter: Float,
    alpha: Float,
    dots: List<Pair<Color, Color>>,
    glow: Boolean,
) {
    val radius = diameter * DOT_DIAMETER_FRACTION / 2f
    val gap = diameter * DOT_GAP_FRACTION
    dots.forEachIndexed { index, (top, bottom) ->
        val center = Offset(centerX + (index - 1) * gap, centerY)
        if (glow) {
            drawCircle(
                brush =
                    Brush.radialGradient(
                        colors = listOf(top.copy(alpha = DOT_GLOW_ALPHA), Color.Transparent),
                        center = center,
                        radius = radius * DOT_GLOW_SCALE,
                    ),
                radius = radius * DOT_GLOW_SCALE,
                center = center,
                alpha = alpha,
            )
        }
        drawCircle(
            brush =
                Brush.linearGradient(
                    colors = listOf(top, bottom),
                    start = Offset(center.x, center.y - radius),
                    end = Offset(center.x, center.y + radius),
                ),
            radius = radius,
            center = center,
            alpha = alpha,
        )
    }
}

/**
 * @author bomo 自定义素材：按缩放铺进裁剪区，保持原图比例（不拉伸）。
 *
 * 圆角百分比 100 = **纯圆**（直接按椭圆裁剪，不再走超椭圆），0 = 直角，中间线性过渡。
 * 100% 的圆角半径仍是槽径的一半，也就是改动前「跟随 ColorOS 超椭圆」那一档的尺寸。
 */
private fun DrawScope.drawCustomSlot(
    visuals: MoreSlotVisuals,
    centerX: Float,
    centerY: Float,
    diameter: Float,
    alpha: Float,
) {
    val image = visuals.custom ?: return
    val box = diameter * (visuals.customScalePercent / 100f)
    val imageWidth = image.width.toFloat()
    val imageHeight = image.height.toFloat()
    if (imageWidth <= 0f || imageHeight <= 0f) return
    val factor = box / maxOf(imageWidth, imageHeight)
    val drawWidth = imageWidth * factor
    val drawHeight = imageHeight * factor
    val cornerPercent = visuals.customCornerPercent.coerceIn(0, 100)
    slotPath.rewind()
    if (cornerPercent >= 100) {
        slotPath.addOval(Rect(0f, 0f, diameter, diameter))
    } else {
        slotPath.addSquircleRect(
            width = diameter,
            height = diameter,
            cornerRadius = diameter / 2f * (cornerPercent / 100f),
            squircleEnabled = visuals.squircleEnabled,
        )
    }
    translate(left = centerX - diameter / 2f, top = centerY - diameter / 2f) {
        clipPath(slotPath) {
            drawImage(
                image = image,
                dstOffset =
                    IntOffset(
                        ((diameter - drawWidth) / 2f).roundToInt(),
                        ((diameter - drawHeight) / 2f).roundToInt(),
                    ),
                dstSize = IntSize(drawWidth.roundToInt(), drawHeight.roundToInt()),
                alpha = alpha * (visuals.customAlphaPercent / 100f),
                filterQuality = FilterQuality.High,
            )
        }
    }
}

/**
 * @author bomo 「全部」的原始外观：2×2 宫格（三格圆角空心方块 + 一格放大镜）。
 * 现在作为「自定义」档在未导入素材时的兜底，颜色仍写死（这是这张参考图本身的配色，
 * 不随主题走，属于素材的一部分）。
 */
private fun DrawScope.drawLegacySlot(
    centerX: Float,
    centerY: Float,
    diameter: Float,
    alpha: Float,
) {
    drawCircle(
        color = Color.White,
        radius = diameter / 2f,
        center = Offset(centerX, centerY),
        alpha = alpha * MORE_PLATE_ALPHA,
    )
    val lineColor = Color(0xFF37373C)
    val unit = diameter / 2f
    for (row in 0..1) {
        for (col in 0..1) {
            val cxCol = centerX + (col - 0.5f) * unit * LEGACY_GRID_COMPACT_FRACTION
            val cyRow = centerY + (row - 0.5f) * unit * LEGACY_GRID_COMPACT_FRACTION
            if (row == 1 && col == 1) {
                drawMagnifierGlyph(cxCol, cyRow, unit, lineColor, alpha)
            } else {
                drawSquareGlyph(cxCol, cyRow, unit, lineColor, alpha)
            }
        }
    }
}

/** 圆角空心方块（宫格图标）：边长为格子的 46%，圆角为边长的 24%，描边加粗为格子的 11%。 */
private fun DrawScope.drawSquareGlyph(
    cx: Float,
    cy: Float,
    unit: Float,
    color: Color,
    alpha: Float,
) {
    val side = unit * 0.46f
    drawRoundRect(
        color = color,
        topLeft = Offset(cx - side / 2f, cy - side / 2f),
        size = Size(side, side),
        cornerRadius = CornerRadius(side * 0.24f),
        alpha = alpha,
        style = Stroke(width = unit * 0.11f),
    )
}

/** 放大镜：镜片偏左上、手柄向右下 45°，描边与方块同粗。 */
private fun DrawScope.drawMagnifierGlyph(
    cx: Float,
    cy: Float,
    unit: Float,
    color: Color,
    alpha: Float,
) {
    val lensR = unit * 0.19f
    val lensCenter = Offset(cx - unit * 0.10f, cy - unit * 0.10f)
    drawCircle(
        color = color,
        radius = lensR,
        center = lensCenter,
        alpha = alpha,
        style = Stroke(width = unit * 0.11f),
    )
    val handleStart = Offset(lensCenter.x + lensR * 0.72f, lensCenter.y + lensR * 0.72f)
    val handleEnd = Offset(cx + unit * 0.20f, cy + unit * 0.20f)
    drawLine(
        color = color,
        start = handleStart,
        end = handleEnd,
        strokeWidth = unit * 0.12f,
        alpha = alpha,
    )
}

/**
 * @author bomo 浮层里没有模块的 `res/values`（跑在 system_server 的 Context 上），
 * 所以这一格的本地化文案按系统语言就地取舍，中文「全部」/ 英文「All」。
 * 三档内置都不带文字，这里保留给「以后要写字的档位」用。
 */
internal fun moreSlotLabel(context: Context): String {
    val language =
        context.resources.configuration.locales[0]
            ?.language ?: "zh"
    return if (language.startsWith("zh")) "全部" else "All"
}

/**
 * @author bomo 自定义素材解码：Base64 → PNG → ImageBitmap。
 * 任何一步失败都返回 null，调用方回退到白圆 + 四宫格绘制，绝不让浮层因为素材坏掉而空窗。
 */
internal fun decodeMoreCustomImage(base64: String): ImageBitmap? {
    if (base64.isEmpty()) return null
    return runCatching {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}
