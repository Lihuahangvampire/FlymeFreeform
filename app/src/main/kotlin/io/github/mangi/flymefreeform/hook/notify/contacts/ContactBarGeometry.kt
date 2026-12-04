package io.github.mangi.flymefreeform.hook.notify.contacts

import android.graphics.Rect
import android.graphics.RectF

/**
 * 联系人条的刚性锚定几何：纯函数，不碰视图、不碰状态、不发异步。
 *
 * 单独拆出来是为了让 [ContactBarController] 只管生命周期与采样；这里的所有计算都只依赖入参，
 * 改起来可以单独推演（曾经的 `y=4437` 甩出屏、基准 scale 误判都出在「算」这一步）。
 */

/**
 * 刚性锚定基准：只在正常小窗稳态采样一次。
 *
 * `dx0 / dy0` 是条子在基准态相对小窗的像素偏移，运行时统一乘缩放比 s 还原，
 * 保证「气泡与小窗是一个刚体」。
 */
internal data class AnchorState(
    val taskId: Int,
    val displayW: Int,
    val displayH: Int,
    val w0: RectF,
    val dx0: Float,
    val dy0: Float,
)

/** 气泡的最终落位：left/top 是整数像素，subX/subY 是补足亚像素的 translation。 */
internal data class BarTransform(
    val left: Int,
    val top: Int,
    val scale: Float,
    val subX: Float = 0f,
    val subY: Float = 0f,
)

/** 屏幕安全区（px）。 */
internal data class SafeInsets(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
)

internal object ContactBarGeometry {

    /** 老版本几何：屏幕横向居中、距底 120dp，气泡分布完全不变。 */
    fun legacyTransform(
        displayW: Int,
        displayH: Int,
        barW: Float,
        barH: Float,
        insetPx: Int,
        bottomMarginPx: Int,
    ): BarTransform {
        val minX = insetPx
        val maxX = (displayW - barW.toInt() - minX).coerceAtLeast(minX)
        val left = ((displayW - barW) / 2f).toInt().coerceIn(minX, maxX).toFloat()
        val top = (displayH - barH - bottomMarginPx)
        return BarTransform(left.toInt(), top.toInt(), 1f, 0f, 0f)
    }

    /**
     * 刚体变换：位置与尺寸共用同一个 s，四向安全区兜底。
     *
     * `left` 用未缩放的 barW 折半，是因为 pivotX = barW/2；屏幕防裁剪判断用缩放后的半宽。
     */
    fun computeBubbleTransform(
        r: RectF,
        anchor: AnchorState,
        barW: Float,
        barH: Float,
        insets: SafeInsets,
        displayW: Int,
        displayH: Int,
        bottomMarginPx: Int,
        minScale: Float,
    ): BarTransform {
        if (anchor.w0.width() <= 0f || anchor.w0.height() <= 0f) {
            return BarTransform(
                left = ((displayW - barW) / 2f).toInt(),
                top = (displayH - barH - bottomMarginPx).toInt(),
                scale = 1f,
                subX = 0f,
                subY = 0f,
            )
        }
        val sx = r.width() / anchor.w0.width()
        val sy = r.height() / anchor.w0.height()
        val s = minOf(sx, sy).coerceIn(minScale, 1f)
        val rawCenterX = r.centerX() + anchor.dx0 * s
        val rawTop = r.bottom + anchor.dy0 * s
        val halfScaledW = barW * s * 0.5f
        val loX = insets.left + halfScaledW
        val hiX = (displayW - insets.right - halfScaledW).coerceAtLeast(loX)
        val centerX = rawCenterX.coerceIn(loX, hiX)
        val loY = insets.top.toFloat()
        val hiY = (displayH - insets.bottom - barH * s).coerceAtLeast(loY)
        val top = rawTop.coerceIn(loY, hiY)
        val leftF = centerX - barW * 0.5f
        val winX = kotlin.math.floor(leftF).toInt()
        val winY = kotlin.math.floor(top).toInt()
        return BarTransform(
            left = winX,
            top = winY,
            scale = s,
            subX = leftF - winX,
            subY = top - winY,
        )
    }

    /** 两个矩形是否几乎重合（补间用：容忍 1~2px 的取整差）。 */
    fun sameRect(a: Rect, b: Rect, tolerance: Int): Boolean =
        kotlin.math.abs(a.left - b.left) <= tolerance &&
            kotlin.math.abs(a.top - b.top) <= tolerance &&
            kotlin.math.abs(a.right - b.right) <= tolerance &&
            kotlin.math.abs(a.bottom - b.bottom) <= tolerance

    /** 补间用：两个变换之间按比例插值（subX/subY 也一起插，避免半像素抖动）。 */
    fun lerp(from: BarTransform, to: BarTransform, f: Float): BarTransform {
        val fromX = from.left + from.subX
        val fromY = from.top + from.subY
        val toX = to.left + to.subX
        val toY = to.top + to.subY
        val x = fromX + (toX - fromX) * f
        val y = fromY + (toY - fromY) * f
        val ix = kotlin.math.floor(x).toInt()
        val iy = kotlin.math.floor(y).toInt()
        return BarTransform(
            left = ix,
            top = iy,
            scale = from.scale + (to.scale - from.scale) * f,
            subX = x - ix,
            subY = y - iy,
        )
    }
}
