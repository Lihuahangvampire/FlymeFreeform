package io.github.mangi.flymefreeform.window

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.mangi.flymefreeform.config.MoreButtonStyle
import io.github.suqi8.coui.kmp.squircle.addSquircleRect
import kotlin.math.roundToInt

/*
 * @author bomo 「更多」槽的唯一绘制入口。
 *
 * 扇形浮层（system_server）与设置页的自定义预览（App 进程）都调 [drawMoreSlot]，
 * 保证「预览里看到什么，呼出来就是什么」，不出现两套画法各画一版。
 */

/** 只换图标：COUI 宫格图标占槽径的比例。 */
private const val ICON_ONLY_FRACTION = 0.52f
private const val ICON_TEXT_ICON_FRACTION = 0.44f
private const val ICON_TEXT_ICON_OFFSET = -0.145f
private const val ICON_TEXT_LABEL_OFFSET = 0.245f
private const val ICON_TEXT_LABEL_WIDTH = 0.62f
private const val TEXT_ONLY_LABEL_WIDTH = 0.72f
private const val LEGACY_GRID_COMPACT_FRACTION = 0.72f

/** 底板不透明度（与扇形其余图标的板子一致）。 */
internal const val MORE_PLATE_ALPHA = 235f / 255f

/**
 * @author bomo 「更多」槽的绘制素材：把每帧都要用到的画笔、文字与自定义图打包成一个不可变对象，
 * 避免在 `DrawScope` 里反复构造 VectorPainter / TextLayoutResult（那会在每帧都做一次布局）。
 */
internal class MoreSlotVisuals(
    val style: MoreButtonStyle,
    val labelLayout: TextLayoutResult?,
    val iconPainter: Painter,
    val labelColor: Color,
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
 * @author bomo 在 ([centerX], [centerY]) 处画一个直径 [diameter] 的「更多」槽。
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
        MoreButtonStyle.Icon -> {
            drawPlate(visuals, centerX, centerY, diameter, alpha)
            drawGlyph(visuals, centerX, centerY, diameter * ICON_ONLY_FRACTION, diameter, alpha)
        }
        MoreButtonStyle.IconText -> {
            drawPlate(visuals, centerX, centerY, diameter, alpha)
            drawGlyph(
                visuals = visuals,
                centerX = centerX,
                centerY = centerY,
                side = diameter * ICON_TEXT_ICON_FRACTION,
                slotDiameter = diameter,
                alpha = alpha,
                verticalFraction = ICON_TEXT_ICON_OFFSET,
            )
            drawLabel(
                visuals = visuals,
                centerX = centerX,
                centerY = centerY + diameter * ICON_TEXT_LABEL_OFFSET,
                targetWidth = diameter * ICON_TEXT_LABEL_WIDTH,
                alpha = alpha,
            )
        }
        MoreButtonStyle.Text -> {
            drawPlate(visuals, centerX, centerY, diameter, alpha)
            drawLabel(
                visuals = visuals,
                centerX = centerX,
                centerY = centerY,
                targetWidth = diameter * TEXT_ONLY_LABEL_WIDTH,
                alpha = alpha,
            )
        }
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

/** COUI 宫格图标：用主题色染色的矢量图标。 */
private fun DrawScope.drawGlyph(
    visuals: MoreSlotVisuals,
    centerX: Float,
    centerY: Float,
    side: Float,
    slotDiameter: Float,
    alpha: Float,
    verticalFraction: Float = 0f,
) {
    if (side <= 0f) return
    translate(
        left = centerX - side / 2f,
        top = centerY - side / 2f + slotDiameter * verticalFraction,
    ) {
        with(visuals.iconPainter) {
            draw(
                size = Size(side, side),
                alpha = alpha,
                colorFilter = ColorFilter.tint(visuals.labelColor),
            )
        }
    }
}

/** 「更多」文字：12sp 量一次，按目标宽度等比缩放绘制。 */
private fun DrawScope.drawLabel(
    visuals: MoreSlotVisuals,
    centerX: Float,
    centerY: Float,
    targetWidth: Float,
    alpha: Float,
) {
    val layout = visuals.labelLayout ?: return
    if (layout.size.width <= 0 || targetWidth <= 0f) return
    val factor = targetWidth / layout.size.width
    withTransform({ scale(factor, factor, pivot = Offset(centerX, centerY)) }) {
        drawText(
            textLayoutResult = layout,
            topLeft = Offset(centerX - layout.size.width / 2f, centerY - layout.size.height / 2f),
            alpha = alpha,
        )
    }
}

/** 自定义素材：按缩放铺进 squircle 裁剪区，保持原图比例（不拉伸）。 */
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
    slotPath.rewind()
    slotPath.addSquircleRect(
        width = diameter,
        height = diameter,
        cornerRadius = diameter / 2f * (visuals.customCornerPercent / 100f),
        squircleEnabled = visuals.squircleEnabled,
    )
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
 * @author bomo 「更多」的原始外观：2×2 宫格（三格圆角空心方块 + 一格放大镜）。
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
 * 所以「更多」这一条文案按系统语言就地取舍，中文「更多」/ 英文「More」。
 */
internal fun moreSlotLabel(context: Context): String {
    val language =
        context.resources.configuration.locales[0]
            ?.language ?: "zh"
    return if (language.startsWith("zh")) "更多" else "More"
}

/**
 * @author bomo 自定义素材解码：Base64 → PNG → ImageBitmap。
 * 任何一步失败都返回 null，调用方回退到「更多」槽的默认绘制，绝不让浮层因为素材坏掉而空窗。
 */
internal fun decodeMoreCustomImage(base64: String): ImageBitmap? {
    if (base64.isEmpty()) return null
    return runCatching {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}
