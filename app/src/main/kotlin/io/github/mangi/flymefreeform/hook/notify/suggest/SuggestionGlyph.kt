/*
 * FlymeFreeform — 建议用的极简字形（P3-C7）。
 *
 * 手电筒和耳机这两类建议没有「来源应用」，取不到应用图标；直接画应用名首字在 58dp 的圆里
 * 认不出是干什么的。所以这里用 Path 画两个最不容易误读的形状：
 * 手电筒 = 灯身 + 光锥，音符 = 符头 + 符干 + 符尾。
 *
 * 只画纯白，颜色与尺寸都由 Drawable 的 bounds 决定，不感知主题。
 */

package io.github.mangi.flymefreeform.hook.notify.suggest

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

internal class SuggestionGlyph(
    private val glyph: Int,
) : Drawable() {

    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
    private val stroke =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val bounds: Rect = bounds
        if (bounds.isEmpty) return
        val size = minOf(bounds.width(), bounds.height()).toFloat()
        val scale = size / VIEWPORT
        val save = canvas.save()
        canvas.translate(bounds.left + (bounds.width() - size) / 2f, bounds.top + (bounds.height() - size) / 2f)
        canvas.scale(scale, scale)
        stroke.strokeWidth = 2.2f
        when (glyph) {
            GLYPH_TORCH -> drawTorch(canvas)
            GLYPH_MUSIC -> drawMusic(canvas)
            GLYPH_PHONE -> drawPhone(canvas)
            GLYPH_LINK -> drawLink(canvas)
            GLYPH_PARCEL -> drawParcel(canvas)
            GLYPH_PIN -> drawPin(canvas)
            else -> Unit
        }
        canvas.restoreToCount(save)
    }

    /** 灯身是一个圆角矩形，前方两条斜线加一段弧构成光锥。 */
    private fun drawTorch(canvas: Canvas) {
        canvas.drawRoundRect(4f, 10f, 12f, 15f, 1.6f, 1.6f, paint)
        canvas.drawRect(12f, 9f, 15f, 16f, paint)
        path.reset()
        path.moveTo(15.5f, 9f)
        path.lineTo(20f, 5.5f)
        path.moveTo(15.5f, 12.5f)
        path.lineTo(21f, 12.5f)
        path.moveTo(15.5f, 16f)
        path.lineTo(20f, 19.5f)
        canvas.drawPath(path, stroke)
    }

    /** 符头 + 符干 + 一条符尾。 */
    private fun drawMusic(canvas: Canvas) {
        canvas.drawOval(5f, 15f, 11f, 20f, paint)
        canvas.drawRect(9.6f, 6f, 11.4f, 17.5f, paint)
        path.reset()
        path.moveTo(11.4f, 6f)
        path.quadTo(17f, 7.5f, 16.4f, 12.5f)
        canvas.drawPath(path, stroke)
    }

    /** 话筒：斜置的柄 + 两端听筒弧。 */
    private fun drawPhone(canvas: Canvas) {
        path.reset()
        path.moveTo(6f, 5f)
        path.lineTo(9.5f, 8.5f)
        path.lineTo(7.8f, 11f)
        path.quadTo(11f, 15.5f, 13f, 16.2f)
        path.lineTo(15.5f, 14.5f)
        path.lineTo(19f, 18f)
        path.lineTo(16.6f, 19.6f)
        path.quadTo(8f, 18.4f, 4.4f, 9.4f)
        path.close()
        canvas.drawPath(path, paint)
    }

    /** 链接：两段圆角横条交叠成锁扣。 */
    private fun drawLink(canvas: Canvas) {
        stroke.strokeWidth = 2.4f
        canvas.drawRoundRect(8f, 5f, 19f, 12f, 3.5f, 3.5f, stroke)
        canvas.drawRoundRect(5f, 12f, 16f, 19f, 3.5f, 3.5f, stroke)
    }

    /** 包裹：箱体 + 中间一道封条。 */
    private fun drawParcel(canvas: Canvas) {
        canvas.drawRoundRect(4.5f, 7f, 19.5f, 19f, 1.6f, 1.6f, stroke)
        path.reset()
        path.moveTo(4.5f, 11f)
        path.lineTo(19.5f, 11f)
        path.moveTo(12f, 11f)
        path.lineTo(12f, 19f)
        canvas.drawPath(path, stroke)
    }

    /** 定位针：空心圆 + 两条收拢到底点的边 + 中心实心点（不依赖 PorterDuff 挖洞）。 */
    private fun drawPin(canvas: Canvas) {
        canvas.drawCircle(12f, 9f, 5.4f, stroke)
        path.reset()
        path.moveTo(7.6f, 12.4f)
        path.lineTo(12f, 20f)
        path.lineTo(16.4f, 12.4f)
        canvas.drawPath(path, stroke)
        canvas.drawCircle(12f, 9f, 2.1f, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        stroke.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        stroke.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        const val GLYPH_TORCH = 1
        const val GLYPH_MUSIC = 2
        const val GLYPH_PHONE = 3
        const val GLYPH_LINK = 4
        const val GLYPH_PARCEL = 5
        const val GLYPH_PIN = 6

        /** 所有坐标按 24×24 设计，绘制时整体缩放到 bounds。 */
        private const val VIEWPORT = 24f
    }
}
