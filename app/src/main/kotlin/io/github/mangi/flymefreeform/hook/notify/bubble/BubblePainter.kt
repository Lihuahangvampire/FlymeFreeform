/*
 * FlymeFreeform — 气泡 v4 的共享绘制与几何。
 *
 * 气泡列、贴边把手、全屏舞台（重叠图标组 / 对话 / 全量面板）都用同一套尺寸与画法：
 *  - 尺寸全部走 dp/sp，按窗口实际 density 换算，跨分辨率/字体缩放自适应；
 *  - 视觉沿用 `bubble-v4-proposal.html`：白色磨砂方糖、系统灰把手、重叠图标组；
 *  - 不持有 View/窗口状态，只按传入的设置和矩形绘制，便于单测几何与在两处复用。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.text.TextUtils
import io.github.mangi.flymefreeform.config.BubbleV4Settings
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** 单个气泡的绘制选项。 */
internal data class BubbleDrawOptions(
    val onLeft: Boolean = false,
    val isSource: Boolean = false,
    val dimmed: Boolean = false,
    val pressed: Boolean = false,
    /** 0..1 的呼吸/脉冲进度；<0 表示无动效。 */
    val breatheT: Float = -1f,
)

internal data class BubbleBox(
    val tile: RectF,
    val tag: RectF?,
)

internal data class StackGeometry(
    val contentWidth: Float,
    val contentHeight: Float,
    val boxes: List<BubbleBox>,
)

internal class BubblePainter(context: Context) {
    val density: Float = context.resources.displayMetrics.density
    val scaledDensity: Float = density * context.resources.configuration.fontScale
    val night: Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES

    fun dp(value: Float): Float = value * density

    fun sp(value: Float): Float = value * scaledDensity

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
    private val textPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_PRIMARY
            isFakeBoldText = true
        }
    private val badgeTextPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    private val path = Path()
    private val tmpRect = RectF()
    private val bounds = RectF()

    private val colorCache = HashMap<String, Int>()
    private val palette =
        intArrayOf(
            0xFF22C55E.toInt(),
            0xFF3B82F6.toInt(),
            0xFFF43F5E.toInt(),
            0xFFF59E0B.toInt(),
            0xFF8B5CF6.toInt(),
            0xFF14B8A6.toInt(),
            0xFFEC4899.toInt(),
            0xFF6366F1.toInt(),
        )

    // ---------------------------------------------------------------- 几何

    /** 窗口统一外扩：给角标（-5dp）和柔和阴影留位置。 */
    fun stackPad(): Float = dp(10f)

    fun bubbleTileWidth(cfg: BubbleV4Settings): Float {
        val size = dp(cfg.bubbleSizeDp.toFloat())
        return if (cfg.bubbleShape == BubbleV4Settings.SHAPE_PILL) size * 1.55f else size
    }

    fun bubbleTileHeight(cfg: BubbleV4Settings): Float {
        val size = dp(cfg.bubbleSizeDp.toFloat())
        return if (cfg.bubbleShape == BubbleV4Settings.SHAPE_PILL) size * 0.84f else size
    }

    fun hasNameTag(cfg: BubbleV4Settings): Boolean =
        cfg.bubbleNameLayout == BubbleV4Settings.NAME_TAG && cfg.bubbleShape != BubbleV4Settings.SHAPE_PILL

    fun stackContentWidth(cfg: BubbleV4Settings): Float {
        val tileW = bubbleTileWidth(cfg)
        return if (hasNameTag(cfg)) max(tileW, dp(cfg.bubbleSizeDp + 18f)) else tileW
    }

    fun stackGeometry(cfg: BubbleV4Settings, count: Int): StackGeometry {
        if (count <= 0) return StackGeometry(0f, 0f, emptyList())
        val contentW = stackContentWidth(cfg)
        val tileW = bubbleTileWidth(cfg)
        val tileH = bubbleTileHeight(cfg)
        val gap = dp(cfg.bubbleGapDp.toFloat())
        val tagH = if (hasNameTag(cfg)) dp(18f) else 0f
        val blockH = tileH + tagH
        val boxes = ArrayList<BubbleBox>(count)
        var y = 0f
        val left = (contentW - tileW) / 2f
        repeat(count) {
            val tile = RectF(left, y, left + tileW, y + tileH)
            val tag =
                if (tagH > 0f) {
                    RectF(0f, y + tileH + dp(4f), contentW, y + tileH + dp(4f) + dp(17f))
                } else {
                    null
                }
            boxes += BubbleBox(tile, tag)
            y += blockH + if (it < count - 1) gap else 0f
        }
        return StackGeometry(contentW, y, boxes)
    }

    /** 把手的可见包围盒：图标把手只算露出屏幕的那一条，胶囊/细条算完整视觉尺寸。 */
    fun dockHandleSize(cfg: BubbleV4Settings): Pair<Float, Float> =
        when (cfg.dockHandleStyle) {
            BubbleV4Settings.DOCK_STYLE_ICON -> {
                val size = dp(cfg.iconHandleSizeDp.toFloat())
                (size * cfg.iconHandlePeekPercent / 100f) to size
            }
            BubbleV4Settings.DOCK_STYLE_BAR ->
                dp(cfg.barWidthDp.toFloat()) to dp(cfg.barHeightDp.toFloat())
            else ->
                dp(cfg.dockHandleWidthDp.toFloat()) to dp(cfg.dockHandleHeightDp.toFloat())
        }

    /** 把手内侧柔和阴影留白。 */
    fun dockEdgePad(): Float = dp(10f)

    fun dockVerticalPad(): Float = dp(8f)

    fun iconPeekWidth(cfg: BubbleV4Settings): Float {
        val size = dp(cfg.iconHandleSizeDp.toFloat())
        return size * cfg.iconHandlePeekPercent / 100f
    }

    fun dockWindowSize(cfg: BubbleV4Settings): Pair<Int, Int> {
        val vPad = dockVerticalPad()
        if (cfg.dockHandleStyle == BubbleV4Settings.DOCK_STYLE_ICON) {
            val size = dp(cfg.iconHandleSizeDp.toFloat())
            val peek = iconPeekWidth(cfg)
            // 露出部分 + 内侧叠影（两层各偏移 11%/22%）+ 阴影；主图标在该窗口边缘继续向外被裁掉。
            val w = peek + size * 0.24f + dp(8f)
            val h = size + size * 0.14f + vPad * 2f
            return w.toInt() to h.toInt()
        }
        val (w, h) = dockHandleSize(cfg)
        return (w + dockEdgePad()).toInt() to (h + vPad * 2f).toInt()
    }

    fun dockHandleRectInWindow(cfg: BubbleV4Settings, onLeft: Boolean, out: RectF): RectF {
        val winW = dockWindowSize(cfg).first.toFloat()
        val vPad = dockVerticalPad()
        return when (cfg.dockHandleStyle) {
            BubbleV4Settings.DOCK_STYLE_ICON -> {
                val size = dp(cfg.iconHandleSizeDp.toFloat())
                val peek = iconPeekWidth(cfg)
                if (onLeft) {
                    out.set(peek - size, vPad, peek, vPad + size)
                } else {
                    out.set(winW - peek, vPad, winW - peek + size, vPad + size)
                }
                out
            }
            else -> {
                val (w, h) = dockHandleSize(cfg)
                if (onLeft) {
                    out.set(0f, vPad, w, vPad + h)
                } else {
                    out.set(winW - w, vPad, winW, vPad + h)
                }
                out
            }
        }
    }

    fun dockGroupCells(cfg: BubbleV4Settings, sourceCount: Int): Int {
        if (sourceCount <= 0) return 0
        return if (sourceCount <= 4) sourceCount else 4
    }

    fun dockGroupSize(cfg: BubbleV4Settings, sourceCount: Int): Pair<Float, Float> {
        val cells = dockGroupCells(cfg, sourceCount)
        if (cells <= 0) return 0f to 0f
        val icon = dp(cfg.dockIconSizeDp.toFloat())
        val spacing = dp(cfg.dockIconSpacingDp.toFloat())
        val w = icon + dp(14f)
        val h = dp(16f) + cells * icon + (cells - 1) * spacing
        return w to h
    }

    fun dockGroupCellRects(cfg: BubbleV4Settings, groupRect: RectF, sourceCount: Int): List<RectF> {
        val cells = dockGroupCells(cfg, sourceCount)
        if (cells <= 0) return emptyList()
        val icon = dp(cfg.dockIconSizeDp.toFloat())
        val spacing = dp(cfg.dockIconSpacingDp.toFloat())
        val left = groupRect.left + dp(7f)
        val top = groupRect.top + dp(8f)
        return List(cells) { index ->
            val y = top + index * (icon + spacing)
            RectF(left, y, left + icon, y + icon)
        }
    }

    // ---------------------------------------------------------------- 颜色

    fun appColor(source: BubbleSource): Int =
        colorCache.getOrPut(source.key) {
            sampleIconColor(source.icon) ?: palette[abs(source.key.hashCode()) % palette.size]
        }

    fun tintColor(source: BubbleSource): Int = blend(appColor(source), 0xFFFDFDFF.toInt(), 0.82f)

    fun dockAccent(cfg: BubbleV4Settings, latest: BubbleSource): Int =
        when (cfg.dockColor) {
            BubbleV4Settings.DOCK_COLOR_APP -> appColor(latest)
            BubbleV4Settings.DOCK_COLOR_DARK -> 0xFF3A3A42.toInt()
            else -> 0xFFCACACA.toInt()
        }

    private fun sampleIconColor(icon: Drawable?): Int? {
        if (icon == null) return null
        return runCatching {
            val size = 16
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            icon.setBounds(0, 0, size, size)
            icon.draw(canvas)
            val pixels = IntArray(size * size)
            bitmap.getPixels(pixels, 0, size, 0, 0, size, size)
            bitmap.recycle()
            var sumR = 0f
            var sumG = 0f
            var sumB = 0f
            var weight = 0f
            pixels.forEach { color ->
                val a = Color.alpha(color)
                if (a < 200) return@forEach
                val r = Color.red(color)
                val g = Color.green(color)
                val b = Color.blue(color)
                val maxC = max(r, max(g, b))
                val minC = min(r, min(g, b))
                if (minC > 238) return@forEach
                if (maxC < 28) return@forEach
                val sat = (maxC - minC) / 255f
                val w = 0.25f + sat
                sumR += r * w
                sumG += g * w
                sumB += b * w
                weight += w
            }
            if (weight <= 0f) return@runCatching null
            val r = (sumR / weight).toInt().coerceIn(0, 255)
            val g = (sumG / weight).toInt().coerceIn(0, 255)
            val b = (sumB / weight).toInt().coerceIn(0, 255)
            // 太浅的颜色压暗一点，白色小圆点/强调线才看得见。
            if ((r + g + b) / 3 > 200) {
                Color.rgb((r * 0.72f).toInt(), (g * 0.72f).toInt(), (b * 0.72f).toInt())
            } else {
                Color.rgb(r, g, b)
            }
        }.getOrNull()
    }

    fun blend(from: Int, to: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val r = (Color.red(from) * (1 - t) + Color.red(to) * t).toInt()
        val g = (Color.green(from) * (1 - t) + Color.green(to) * t).toInt()
        val b = (Color.blue(from) * (1 - t) + Color.blue(to) * t).toInt()
        return Color.argb(255, r, g, b)
    }

    // ---------------------------------------------------------------- 气泡

    fun drawBubbleItem(
        canvas: Canvas,
        tile: RectF,
        tag: RectF?,
        contentWidth: Float,
        source: BubbleSource,
        cfg: BubbleV4Settings,
        opts: BubbleDrawOptions = BubbleDrawOptions(),
    ) {
        val baseAlpha = (cfg.bubbleOpacity / 100f) * (if (opts.dimmed) 0.42f else 1f)
        val layerAlpha = (255 * baseAlpha).toInt().coerceIn(0, 255)
        canvas.saveLayerAlpha(
            tile.left - dp(14f),
            tile.top - dp(14f),
            max(tile.right, tag?.right ?: tile.right) + dp(14f),
            (tag?.bottom ?: tile.bottom) + dp(14f),
            layerAlpha,
        )
        drawTileShadow(canvas, tile, cfg)
        drawTileBackground(canvas, tile, source, cfg)
        if (!opts.dimmed) drawTileHighlight(canvas, tile, cfg, opts.isSource)
        drawTileContent(canvas, tile, source, cfg, opts)
        if (tag != null && hasNameTag(cfg)) drawNameTag(canvas, tag, contentWidth, source.appName)
        if (cfg.showBubbleBadge && !opts.dimmed) drawBubbleBadge(canvas, tile, contentWidth, source.count, cfg, opts.onLeft)
        canvas.restore()
    }

    private fun tilePath(rect: RectF, cfg: BubbleV4Settings): Path {
        path.reset()
        when (cfg.bubbleShape) {
            BubbleV4Settings.SHAPE_CIRCLE -> path.addOval(rect, Path.Direction.CW)
            BubbleV4Settings.SHAPE_PILL ->
                path.addRoundRect(rect, rect.height() / 2f, rect.height() / 2f, Path.Direction.CW)
            else -> {
                val r = rect.width() * 0.31f
                path.addRoundRect(rect, r, r, Path.Direction.CW)
            }
        }
        return path
    }

    private fun drawTileShadow(canvas: Canvas, tile: RectF, cfg: BubbleV4Settings) {
        val layers =
            arrayOf(
                Triple(dp(6f), dp(1.5f), 0x140F121C),
                Triple(dp(3f), dp(0.5f), 0x1A0F121C),
                Triple(dp(1f), 0f, 0x120F121C),
            )
        layers.forEach { (dy, spread, color) ->
            tmpRect.set(tile.left - spread, tile.top + dy - spread, tile.right + spread, tile.bottom + dy + spread)
            fillPaint.color = color
            fillPaint.style = Paint.Style.FILL
            canvas.drawPath(tilePath(tmpRect, cfg), fillPaint)
        }
    }

    private fun drawTileBackground(canvas: Canvas, tile: RectF, source: BubbleSource, cfg: BubbleV4Settings) {
        fillPaint.style = Paint.Style.FILL
        fillPaint.shader = null
        when (cfg.bubbleSurface) {
            BubbleV4Settings.SURFACE_SOLID -> fillPaint.color = 0xFFFFFFFF.toInt()
            BubbleV4Settings.SURFACE_TINT -> {
                val tint = tintColor(source)
                fillPaint.shader =
                    LinearGradient(
                        tile.left,
                        tile.top,
                        tile.right,
                        tile.bottom,
                        tint,
                        0xF7FDFDFF.toInt(),
                        Shader.TileMode.CLAMP,
                    )
            }
            else -> fillPaint.color = 0xF2FDFDFF.toInt()
        }
        canvas.drawPath(tilePath(tile, cfg), fillPaint)
        fillPaint.shader = null
        strokePaint.color = 0xEBFFFFFF.toInt()
        strokePaint.strokeWidth = dp(1f)
        canvas.drawPath(tilePath(tile, cfg), strokePaint)
    }

    private fun drawTileHighlight(canvas: Canvas, tile: RectF, cfg: BubbleV4Settings, isSource: Boolean) {
        if (!isSource) return
        strokePaint.color = 0xF5FFFFFF.toInt()
        strokePaint.strokeWidth = dp(2.5f)
        tmpRect.set(tile.left - dp(1.25f), tile.top - dp(1.25f), tile.right + dp(1.25f), tile.bottom + dp(1.25f))
        canvas.drawPath(tilePath(tmpRect, cfg), strokePaint)
        strokePaint.color = 0x99007BFF.toInt()
        strokePaint.strokeWidth = dp(3f)
        tmpRect.set(tile.left - dp(3.5f), tile.top - dp(3.5f), tile.right + dp(3.5f), tile.bottom + dp(3.5f))
        canvas.drawPath(tilePath(tmpRect, cfg), strokePaint)
    }

    private fun drawTileContent(
        canvas: Canvas,
        tile: RectF,
        source: BubbleSource,
        cfg: BubbleV4Settings,
        opts: BubbleDrawOptions,
    ) {
        val payload = source.latest.payload
        if (cfg.bubbleShape == BubbleV4Settings.SHAPE_PILL) {
            val iconSize = dp(30f)
            val iconLeft = tile.left + dp(8f)
            val iconTop = tile.centerY() - iconSize / 2f
            tmpRect.set(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
            drawAppIcon(canvas, tmpRect, payload, source.appName, dp(9f), iconSize * 0.46f)
            val nameLeft = tmpRect.right + dp(7f)
            val nameMax = (tile.right - dp(10f) - nameLeft).coerceAtLeast(dp(8f))
            textPaint.textSize = sp(11f)
            textPaint.color = COLOR_TEXT_PRIMARY
            val name = ellipsize(source.appName, textPaint, nameMax)
            val baseline = tile.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(name, nameLeft, baseline, textPaint)
            return
        }
        val iconSize = tile.width() * 0.5f
        val showInsideName = !hasNameTag(cfg)
        val nameH = if (showInsideName) sp(9.5f) * 1.15f else 0f
        val gap = if (showInsideName) dp(2f) else 0f
        val total = iconSize + gap + nameH
        val top = tile.centerY() - total / 2f
        val iconLeft = tile.centerX() - iconSize / 2f
        tmpRect.set(iconLeft, top, iconLeft + iconSize, top + iconSize)
        drawAppIcon(canvas, tmpRect, payload, source.appName, tile.width() * 0.16f, iconSize * 0.45f)
        if (showInsideName) {
            textPaint.textSize = sp(9.5f)
            textPaint.color = COLOR_TEXT_PRIMARY
            textPaint.textAlign = Paint.Align.CENTER
            val name = ellipsize(source.appName, textPaint, tile.width() - dp(8f))
            val baseline = top + iconSize + gap - textPaint.ascent()
            canvas.drawText(name, tile.centerX(), baseline, textPaint)
            textPaint.textAlign = Paint.Align.LEFT
        }
    }

    private fun drawNameTag(canvas: Canvas, tag: RectF, contentWidth: Float, appName: String) {
        textPaint.textSize = sp(9.5f)
        textPaint.color = 0xFF2A2A33.toInt()
        val textW = textPaint.measureText(appName)
        val chipW = min(contentWidth, max(dp(26f), textW + dp(14f)))
        val cx = tag.centerX()
        val chip = RectF(cx - chipW / 2f, tag.top, cx + chipW / 2f, tag.bottom)
        fillPaint.shader = null
        fillPaint.color = 0x180F121C
        canvas.drawRoundRect(RectF(chip.left, chip.top + dp(3f), chip.right, chip.bottom + dp(3f)), chip.height() / 2f, chip.height() / 2f, fillPaint)
        fillPaint.color = 0xF5FAFAFC.toInt()
        canvas.drawRoundRect(chip, chip.height() / 2f, chip.height() / 2f, fillPaint)
        strokePaint.color = 0xE6FFFFFF.toInt()
        strokePaint.strokeWidth = dp(1f)
        canvas.drawRoundRect(chip, chip.height() / 2f, chip.height() / 2f, strokePaint)
        textPaint.textAlign = Paint.Align.CENTER
        val name = ellipsize(appName, textPaint, chip.width() - dp(10f))
        val baseline = chip.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(name, cx, baseline, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
    }

    private fun drawBubbleBadge(
        canvas: Canvas,
        tile: RectF,
        contentWidth: Float,
        count: Int,
        cfg: BubbleV4Settings,
        onLeft: Boolean,
    ) {
        val cx = if (onLeft) tile.left + dp(4f) else tile.right - dp(4f)
        val cy = if (cfg.badgeOnTop) tile.top + dp(4f) else tile.bottom - dp(4f)
        drawCountBadge(canvas, count, cx, cy, dp(18f), sp(10.5f), maxText = 99)
    }

    fun drawCountBadge(
        canvas: Canvas,
        count: Int,
        cx: Float,
        cy: Float,
        height: Float,
        textSize: Float,
        maxText: Int = 99,
    ) {
        val text = if (count > maxText) "${maxText}+" else count.toString()
        badgeTextPaint.textSize = textSize
        val tw = badgeTextPaint.measureText(text)
        val w = max(height, tw + dp(8f))
        val rect = RectF(cx - w / 2f, cy - height / 2f, cx + w / 2f, cy + height / 2f)
        val outline = dp(1.5f)
        fillPaint.shader = null
        fillPaint.color = 0xF5FFFFFF.toInt()
        canvas.drawRoundRect(RectF(rect.left - outline, rect.top - outline, rect.right + outline, rect.bottom + outline), height / 2f + outline, height / 2f + outline, fillPaint)
        fillPaint.color = COLOR_ACCENT_RED
        canvas.drawRoundRect(rect, height / 2f, height / 2f, fillPaint)
        val baseline = cy - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
        canvas.drawText(text, cx, baseline, badgeTextPaint)
    }

    fun drawAppIcon(
        canvas: Canvas,
        rect: RectF,
        payload: BubblePayload?,
        appName: String,
        radius: Float,
        fallbackTextSize: Float,
    ) {
        val icon = payload?.icon
        if (icon != null) {
            path.reset()
            path.addRoundRect(rect, radius, radius, Path.Direction.CW)
            val save = canvas.save()
            canvas.clipPath(path)
            icon.setBounds(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
            runCatching { icon.draw(canvas) }
            canvas.restoreToCount(save)
            return
        }
        fillPaint.shader = null
        fillPaint.color = if (night) 0xFF34343D.toInt() else 0xFF3B82F6.toInt()
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        badgeTextPaint.textSize = fallbackTextSize
        val letter = appName.trim().firstOrNull()?.toString() ?: "•"
        val baseline = rect.centerY() - (badgeTextPaint.ascent() + badgeTextPaint.descent()) / 2f
        canvas.drawText(letter, rect.centerX(), baseline, badgeTextPaint)
    }

    private fun ellipsize(text: String, paint: TextPaint, maxWidth: Float): String {
        if (text.isEmpty() || paint.measureText(text) <= maxWidth) return text
        return TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString()
    }

    // ---------------------------------------------------------------- 贴边把手

    /** 呼吸进度：0..1 覆盖 3 个 300ms 周期；返回当前周期内的 0..1..0 正弦峰值。 */
    fun breathePulse(t: Float): Float {
        if (t < 0f || t >= 1f) return 0f
        val cycle = (t * 3f) % 1f
        return sin(Math.PI * cycle).toFloat().coerceIn(0f, 1f)
    }

    fun drawDockHandle(
        canvas: Canvas,
        handle: RectF,
        sources: List<BubbleSource>,
        cfg: BubbleV4Settings,
        onLeft: Boolean,
        breatheT: Float = -1f,
    ) {
        if (sources.isEmpty()) return
        val layerAlpha = (255 * cfg.handleOpacity() / 100f).toInt().coerceIn(0, 255)
        canvas.saveLayerAlpha(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat(), layerAlpha)
        val pulse = if (cfg.motion) breathePulse(breatheT) else 0f
        val inward = if (onLeft) 1f else -1f
        val save = canvas.save()
        if (pulse > 0f) canvas.translate(inward * dp(10f) * pulse, 0f)
        val latest = sources.first()
        val total = totalDockCount(sources)
        when (cfg.dockHandleStyle) {
            BubbleV4Settings.DOCK_STYLE_ICON -> drawIconHandle(canvas, handle, sources, cfg, onLeft, total)
            BubbleV4Settings.DOCK_STYLE_BAR -> drawBarHandle(canvas, handle, latest, cfg, onLeft)
            else -> drawCapsuleHandle(canvas, handle, sources, dockAccent(cfg, latest), cfg, onLeft, total)
        }
        canvas.restoreToCount(save)
        canvas.restore()
    }

    private fun drawCapsuleHandle(
        canvas: Canvas,
        handle: RectF,
        sources: List<BubbleSource>,
        accent: Int,
        cfg: BubbleV4Settings,
        onLeft: Boolean,
        total: Int,
    ) {
        val radii =
            if (onLeft) {
                floatArrayOf(0f, 0f, dp(16f), dp(16f), dp(16f), dp(16f), 0f, 0f)
            } else {
                floatArrayOf(dp(16f), dp(16f), 0f, 0f, 0f, 0f, dp(16f), dp(16f))
            }
        // 柔和阴影只留在屏幕内侧，不往屏幕外溢。
        fillPaint.shader = null
        fillPaint.color = 0x240F121C
        tmpRect.set(
            if (onLeft) handle.left else handle.left - dp(2f),
            handle.top + dp(3f),
            if (onLeft) handle.right + dp(2f) else handle.right,
            handle.bottom + dp(3f),
        )
        canvas.drawRoundRect(tmpRect, dp(16f), dp(16f), fillPaint)
        fillPaint.color = 0xF2F8F8FC.toInt()
        path.reset()
        path.addRoundRect(handle, radii, Path.Direction.CW)
        canvas.drawPath(path, fillPaint)
        strokePaint.color = 0xD9FFFFFF.toInt()
        strokePaint.strokeWidth = dp(1f)
        canvas.drawPath(path, strokePaint)

        // 内侧强调线（靠屏幕内侧的那条细线）。
        val lineW = dp(2.5f)
        val lineLeft = if (onLeft) handle.right - lineW else handle.left
        val lineRect = RectF(lineLeft, handle.top + dp(12f), lineLeft + lineW, handle.bottom - dp(12f))
        fillPaint.shader = null
        fillPaint.color = withAlpha(accent, (0.85f * 255).toInt())
        val lineRadii =
            if (onLeft) floatArrayOf(dp(2f), dp(2f), 0f, 0f, 0f, 0f, dp(2f), dp(2f))
            else floatArrayOf(0f, 0f, dp(2f), dp(2f), dp(2f), dp(2f), 0f, 0f)
        path.reset()
        path.addRoundRect(lineRect, lineRadii, Path.Direction.CW)
        canvas.drawPath(path, fillPaint)

        val gripW = dp(4f)
        val gripH = dp(24f)
        val dots = if (sources.size > 1) sources.take(2) else emptyList()
        val dotSize = dp(5f)
        val dotsH = if (dots.isEmpty()) 0f else dots.size * dotSize + (dots.size - 1) * dp(2f)
        val totalH = gripH + if (dots.isEmpty()) 0f else dp(4f) + dotsH
        var y = handle.centerY() - totalH / 2f
        fillPaint.color = 0xE0FFFFFF.toInt()
        val grip = RectF(handle.centerX() - gripW / 2f, y, handle.centerX() + gripW / 2f, y + gripH)
        canvas.drawRoundRect(grip, gripW / 2f, gripW / 2f, fillPaint)
        y += gripH
        if (dots.isNotEmpty()) {
            y += dp(4f)
            dots.forEach { src ->
                val cx = handle.centerX()
                val cy = y + dotSize / 2f
                fillPaint.color = 0xF2FFFFFF.toInt()
                canvas.drawCircle(cx, cy, dotSize / 2f + dp(1f), fillPaint)
                fillPaint.color = appColor(src)
                canvas.drawCircle(cx, cy, dotSize / 2f, fillPaint)
                y += dotSize + dp(2f)
            }
        }
        if (cfg.dockBadge && total > 0) {
            val cx = if (onLeft) handle.right - dp(4f) else handle.left + dp(4f)
            drawCountBadge(canvas, total, cx, handle.top + dp(4f), dp(18f), sp(10.5f), maxText = 99)
        }
    }

    private fun drawBarHandle(
        canvas: Canvas,
        handle: RectF,
        latest: BubbleSource,
        cfg: BubbleV4Settings,
        onLeft: Boolean,
    ) {
        val color =
            when (cfg.barColor) {
                BubbleV4Settings.BAR_COLOR_WHITE -> 0xFFFFFFFF.toInt()
                BubbleV4Settings.BAR_COLOR_APP -> appColor(latest)
                else -> 0xFF9A9AA6.toInt()
            }
        val barW = dp(cfg.barWidthDp.toFloat()).coerceAtMost(handle.width())
        val cx = if (onLeft) handle.left + barW / 2f else handle.right - barW / 2f
        val bar = RectF(cx - barW / 2f, handle.top, cx + barW / 2f, handle.bottom)
        fillPaint.shader = null
        fillPaint.color = withAlpha(COLOR_SHADOW, 0x30)
        canvas.drawRoundRect(RectF(bar.left, bar.top + dp(2f), bar.right, bar.bottom + dp(2f)), barW / 2f, barW / 2f, fillPaint)
        fillPaint.color = color
        canvas.drawRoundRect(bar, barW / 2f, barW / 2f, fillPaint)
    }

    /** 图标把手：大图标只露 peek（默认 1/3），其余被屏幕边缘裁掉；多应用时背后叠两层深色底板。 */
    private fun drawIconHandle(
        canvas: Canvas,
        handle: RectF,
        sources: List<BubbleSource>,
        cfg: BubbleV4Settings,
        onLeft: Boolean,
        total: Int,
    ) {
        val size = handle.width()
        val latest = sources.first()
        val inward = if (onLeft) 1f else -1f
        val radius = size * 0.27f
        // 背后叠影：第 2 个应用 / 第 3+ 个应用依次往屏幕内侧、向下偏移。
        if (sources.size > 2) drawIconLayer(canvas, handle, inward * size * 0.22f, size * 0.14f, radius, 0x52141C28)
        if (sources.size > 1) drawIconLayer(canvas, handle, inward * size * 0.11f, size * 0.07f, radius, 0x73141C28)
        // 主图标阴影 + 白色底板 + 铺满的应用图标。
        fillPaint.shader = null
        fillPaint.color = 0x330F121C
        tmpRect.set(handle.left + dp(2f), handle.top + dp(4f), handle.right + dp(2f), handle.bottom + dp(4f))
        canvas.drawRoundRect(tmpRect, radius, radius, fillPaint)
        fillPaint.color = 0xFFFFFFFF.toInt()
        canvas.drawRoundRect(handle, radius, radius, fillPaint)
        strokePaint.color = 0xEBFFFFFF.toInt()
        strokePaint.strokeWidth = dp(1.2f)
        canvas.drawRoundRect(handle, radius, radius, strokePaint)
        val inset = dp(2f)
        tmpRect.set(handle.left + inset, handle.top + inset, handle.right - inset, handle.bottom - inset)
        drawAppIcon(canvas, tmpRect, latest.latest.payload, latest.appName, radius - inset, size * 0.44f)
        if (cfg.dockBadge && total > 0) {
            val cx = if (onLeft) handle.right - dp(5f) else handle.left + dp(5f)
            drawCountBadge(canvas, total, cx, handle.top + dp(5f), dp(19f), sp(10.5f), maxText = 99)
        }
    }

    private fun drawIconLayer(
        canvas: Canvas,
        main: RectF,
        dx: Float,
        dy: Float,
        radius: Float,
        color: Int,
    ) {
        val layer = RectF(main.left + dx, main.top + dy, main.right + dx, main.bottom + dy)
        fillPaint.shader = null
        fillPaint.color = color
        canvas.drawRoundRect(layer, radius, radius, fillPaint)
        strokePaint.color = 0x40FFFFFF
        strokePaint.strokeWidth = dp(1f)
        canvas.drawRoundRect(layer, radius, radius, strokePaint)
    }

    // ---------------------------------------------------------------- 重叠图标组

    fun drawDockGroup(
        canvas: Canvas,
        rect: RectF,
        docked: List<BubbleSource>,
        cfg: BubbleV4Settings,
        onLeft: Boolean,
        breatheKey: String? = null,
        breatheT: Float = -1f,
        pressedKey: String? = null,
    ) {
        if (docked.isEmpty()) return
        val slice = sliceDockGroup(docked)
        val layerAlpha = (255 * cfg.handleOpacity() / 100f).toInt().coerceIn(0, 255)
        canvas.saveLayerAlpha(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat(), layerAlpha)
        val radii =
            if (onLeft) {
                floatArrayOf(0f, 0f, dp(24f), dp(24f), dp(24f), dp(24f), 0f, 0f)
            } else {
                floatArrayOf(dp(24f), dp(24f), 0f, 0f, 0f, 0f, dp(24f), dp(24f))
            }
        fillPaint.shader = null
        fillPaint.color = 0x2A0F121C
        tmpRect.set(rect.left, rect.top + dp(8f), rect.right, rect.bottom + dp(8f))
        canvas.drawRoundRect(tmpRect, dp(24f), dp(24f), fillPaint)
        fillPaint.color = 0xF3FBFBFE.toInt()
        path.reset()
        path.addRoundRect(rect, radii, Path.Direction.CW)
        canvas.drawPath(path, fillPaint)
        strokePaint.color = 0xEBFFFFFF.toInt()
        strokePaint.strokeWidth = dp(1f)
        canvas.drawPath(path, strokePaint)

        val cellRects = dockGroupCellRects(cfg, rect, docked.size)
        val pulse = if (cfg.motion) breathePulse(breatheT) else 0f
        val inward = if (onLeft) 1f else -1f
        // 反着画：索引 0（最新）最后画，叠在最上层。
        for (index in cellRects.lastIndex downTo 0) {
            val cell = cellRects[index]
            val isMore = index >= slice.visible.size
            canvas.save()
            if (!isMore) {
                val src = slice.visible[index]
                val isBreathe = breatheKey != null && breatheKey == src.key && pulse > 0f
                val isPressed = pressedKey != null && pressedKey == src.key
                if (isBreathe) canvas.translate(inward * dp(10f) * pulse, 0f)
                drawDockCell(canvas, cell, src, cfg, onLeft, index == 0, isBreathe, isPressed)
            } else {
                drawDockMoreCell(canvas, cell, slice.overflow, cfg, onLeft)
            }
            canvas.restore()
        }
        canvas.restore()
    }

    fun drawDockCell(
        canvas: Canvas,
        cell: RectF,
        source: BubbleSource,
        cfg: BubbleV4Settings,
        onLeft: Boolean,
        latest: Boolean,
        breathing: Boolean,
        pressed: Boolean,
    ) {
        val radius = cell.width() * 0.30f
        fillPaint.shader = null
        fillPaint.color = 0x330F121C
        tmpRect.set(cell.left, cell.top + dp(4f), cell.right, cell.bottom + dp(4f))
        canvas.drawRoundRect(tmpRect, radius, radius, fillPaint)
        fillPaint.color = 0xFFFFFFFF.toInt()
        canvas.drawRoundRect(cell, radius, radius, fillPaint)
        strokePaint.strokeWidth = dp(1.5f)
        strokePaint.color = 0xFAFFFFFF.toInt()
        canvas.drawRoundRect(cell, radius, radius, strokePaint)
        if (breathing) {
            strokePaint.color = 0x59007BFF
            strokePaint.strokeWidth = dp(4f)
            tmpRect.set(cell.left - dp(1f), cell.top - dp(1f), cell.right + dp(1f), cell.bottom + dp(1f))
            canvas.drawRoundRect(tmpRect, radius + dp(1f), radius + dp(1f), strokePaint)
        } else if (pressed || latest) {
            strokePaint.color = if (pressed) 0x99007BFF.toInt() else 0x40007BFF
            strokePaint.strokeWidth = if (pressed) dp(3f) else dp(1.5f)
            tmpRect.set(cell.left - dp(1f), cell.top - dp(1f), cell.right + dp(1f), cell.bottom + dp(1f))
            canvas.drawRoundRect(tmpRect, radius + dp(1f), radius + dp(1f), strokePaint)
        }
        val iconSize = cell.width() * 0.72f
        val left = cell.centerX() - iconSize / 2f
        val top = cell.centerY() - iconSize / 2f
        tmpRect.set(left, top, left + iconSize, top + iconSize)
        drawAppIcon(canvas, tmpRect, source.latest.payload, source.appName, iconSize * 0.27f, iconSize * 0.46f)
        if (cfg.dockBadge && source.count > 1) {
            val cx = if (onLeft) cell.left + dp(4f) else cell.right - dp(4f)
            val cy = cell.top + dp(4f)
            drawCountBadge(canvas, source.count, cx, cy, dp(17f), sp(10f), maxText = 9)
        }
    }

    fun drawDockMoreCell(canvas: Canvas, cell: RectF, overflow: Int, cfg: BubbleV4Settings, onLeft: Boolean) {
        val radius = cell.width() * 0.30f
        fillPaint.shader = null
        fillPaint.color = 0x330F121C
        tmpRect.set(cell.left, cell.top + dp(4f), cell.right, cell.bottom + dp(4f))
        canvas.drawRoundRect(tmpRect, radius, radius, fillPaint)
        fillPaint.color = 0xEB1B1B20.toInt()
        canvas.drawRoundRect(cell, radius, radius, fillPaint)
        strokePaint.strokeWidth = dp(1.5f)
        strokePaint.color = 0x24FFFFFF
        canvas.drawRoundRect(cell, radius, radius, strokePaint)
        badgeTextPaint.textSize = sp(11f)
        val text = "＋$overflow"
        val baseline = cell.centerY() - (badgeTextPaint.ascent() + badgeTextPaint.descent()) / 2f
        canvas.drawText(text, cell.centerX(), baseline, badgeTextPaint)
    }

    fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    companion object {
        const val COLOR_TEXT_PRIMARY = 0xFF1C1C22.toInt()
        const val COLOR_SHADOW = 0xFF0F121C.toInt()
        const val COLOR_ACCENT_RED = 0xFFFF3B30.toInt()
        const val COLOR_ACCENT_BLUE = 0xFF007BFF.toInt()
        const val COLOR_ACCENT_BLUE_SOFT = 0xFF0071E3.toInt()

        /** 把 RectF 按屏幕坐标偏移，返回同一个临时对象（仅供绘制期间使用）。 */
        fun offset(rect: RectF, dx: Float, dy: Float, out: RectF = RectF()): RectF {
            out.set(rect.left + dx, rect.top + dy, rect.right + dx, rect.bottom + dy)
            return out
        }

        fun distance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
            val dx = x1 - x2
            val dy = y1 - y2
            return sqrt(dx * dx + dy * dy)
        }
    }
}