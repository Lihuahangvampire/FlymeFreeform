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

        /** 所有坐标按 24×24 设计，绘制时整体缩放到 bounds。 */
        private const val VIEWPORT = 24f
    }
}
