/*
 * FlymeFreeform — 通知域：气泡通知的绘制与触摸（多条展开版）。
 *
 * 形态：
 *  - 纯气泡：52dp 圆形容器，应用图标 + 未读角标；
 *  - 展开态：286dp 宽的圆角胶囊，默认最多展示 maxExpanded 条通知，超出的在底部提示排队，
 *    每行可单独点击打开 / 点右侧 × 仅移出气泡，打开或移出后排队项自动补位；
 *  - 贴边态：22×52dp 的半圆条，点一下恢复展开；到点变暗为整体半透明。
 *
 * 所有尺寸都按 density 换算；文字用 sp 换算，跟随系统字体缩放，跨分辨率不写死 px。
 * 交互语义与 `bubble-contactbar-proposal.html` 原型一致：
 *  - 轻点某一行打开对应通知；点行尾 × 只移出气泡，保留系统通知；
 *  - 横向甩出移出队首；长按超过 420ms 不触发打开；拖动后松手吸附到最近左右边缘。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

@SuppressLint("ViewConstructor")
internal class BubbleOverlayView(
    context: Context,
    private val host: Host,
) : View(context) {

    interface Host {
        /**
         * 手指拖动中：相对上一次位置的增量。
         *
         * 传增量而不是绝对坐标 —— View 的 `left/top` 是窗口内坐标（恒为 0），
         * 拿它当基准会让气泡只跟最后一段位移，拖到一半就"丢"了之前的距离。
         */
        fun onDragBy(dx: Int, dy: Int)

        /** 手指抬起：贴到就近边缘，并记住这个位置。 */
        fun onDragSettled()

        /** 轻点第 [index] 行（纯气泡/贴边时为 0）：打开对应通知。 */
        fun onTap(index: Int)

        /** 点第 [index] 行右侧的 ×：只从气泡移出，保留系统通知。 */
        fun onDismiss(index: Int)

        /** 甩出去：划掉队首（不撤销通知，只是不再挡屏幕）。 */
        fun onSwipeAway()

        /** 贴边收起状态下被点：回到展开/气泡形态。 */
        fun onUndock()
    }

    /** 一行展示项：内容 + 该应用在整个队列里的总数（>1 才画角标）。 */
    data class Row(val payload: BubblePayload, val badgeCount: Int)

    private data class RowVisual(
        val meta: String,
        val titleSingle: String,
        val titleMulti: String,
        val bodyMulti: String,
        val bodyLayout: StaticLayout?,
    )

    private val density = resources.displayMetrics.density
    private val scaledDensity = density * resources.configuration.fontScale

    private fun dp(value: Float): Float = value * density
    private fun sp(value: Float): Float = value * scaledDensity

    private val bubbleSize = dp(BUBBLE_DP)
    private val dockWidth = dp(DOCK_WIDTH_DP)
    private val expandedWidth = dp(EXPANDED_WIDTH_DP)
    private val padV = dp(EXPANDED_PAD_V_DP)
    private val rowPadH = dp(ROW_PAD_H_DP)
    private val rowContentPad = dp(ROW_CONTENT_PAD_DP)
    private val singleRowHeight = dp(SINGLE_ROW_HEIGHT_DP)
    private val multiRowHeight = dp(MULTI_ROW_HEIGHT_DP)
    private val footerHeight = dp(FOOTER_HEIGHT_DP)
    private val iconSingle = dp(ICON_SINGLE_DP)
    private val iconMulti = dp(ICON_MULTI_DP)
    private val iconDock = dp(ICON_DOCK_DP)
    private val dismissSize = dp(DISMISS_SIZE_DP)
    private val dismissTouch = dp(DISMISS_TOUCH_DP)
    private val rowCorner = dp(16f)
    private val expandedCorner = dp(26f)

    private val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val surfaceColor = if (night) 0xF21C1C22.toInt() else 0xF2F7F7FA.toInt()
    private val ringColor = if (night) 0x33FFFFFF else 0x1F000000
    private val primaryColor = if (night) Color.WHITE else 0xFF1C1C1E.toInt()
    private val secondaryColor = if (night) 0xB3FFFFFF.toInt() else 0x99000000.toInt()
    private val bodyColor = if (night) 0xD9FFFFFF.toInt() else 0xCC1C1C1E.toInt()
    private val dividerColor = if (night) 0x1FFFFFFF else 0x14000000
    private val pressedColor = if (night) 0x14FFFFFF else 0x0F000000
    private val dismissBgColor = if (night) 0x24FFFFFF else 0x12000000
    private val iconFallbackColor = if (night) 0xFF34343D.toInt() else 0xFFE5E5EC.toInt()
    private val accentColor = 0xFFFF3B30.toInt()

    private val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = surfaceColor }
    private val ringPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1f)
            color = ringColor
        }
    private val pressedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = pressedColor }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dividerColor; strokeWidth = max(1f, dp(0.75f)) }
    private val dismissBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dismissBgColor }
    private val dismissCrossPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1.5f)
            strokeCap = Paint.Cap.ROUND
            color = secondaryColor
        }
    private val iconFallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = iconFallbackColor }
    private val fallbackTextPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (night) 0xCCFFFFFF.toInt() else 0xCC1C1C1E.toInt()
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
    private val badgeTextPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
    private val metaPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryColor
            textSize = sp(10.5f)
        }
    private val titleSinglePaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryColor
            textSize = sp(14.5f)
            isFakeBoldText = true
        }
    private val bodySinglePaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bodyColor
            textSize = sp(12f)
        }
    private val titleMultiPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryColor
            textSize = sp(13f)
            isFakeBoldText = true
        }
    private val bodyMultiPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bodyColor
            textSize = sp(11.5f)
        }
    private val footerPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryColor
            textSize = sp(10.5f)
            textAlign = Paint.Align.CENTER
        }

    private val clipPath = Path()
    private val dockPath = Path()
    private val tmpRect = RectF()
    private val tmpIconRect = RectF()
    private val tmpDismissRect = RectF()
    private val bubbleRect = RectF()

    private val rows = mutableListOf<Row>()
    private val visuals = mutableListOf<RowVisual>()
    private var queuedCount = 0
    private var previewEnabled = false
    private var dimmed = false
    private var docked = false
    private var dockOnRight = true
    private var pressedRow = -1

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false
    private var downAtMs = 0L
    private var downRow = -1
    private var downDismiss = false

    // ---------------------------------------------------------------- 尺寸与状态

    private fun isExpanded(): Boolean = previewEnabled && !docked && rows.isNotEmpty()

    /** 当前展示行高：单条给正文两行空间，多条收紧为 56dp 保证信息密度。 */
    private fun rowHeight(): Float = if (rows.size <= 1) singleRowHeight else multiRowHeight

    /** 窗口整体宽度。 */
    fun widthPx(): Int =
        when {
            docked -> dockWidth.toInt()
            isExpanded() -> expandedWidth.toInt()
            else -> bubbleSize.toInt()
        }

    /** 窗口整体高度。 */
    fun heightPx(): Int {
        if (docked || !isExpanded()) return bubbleSize.toInt()
        val rowHeight = rowHeight()
        var height = padV * 2f + rowHeight * rows.size
        if (queuedCount > 0) height += footerHeight
        return height.toInt()
    }

    fun setPreviewEnabled(enabled: Boolean) {
        if (previewEnabled == enabled) return
        previewEnabled = enabled
        pressedRow = -1
        rebuildVisuals()
        requestLayout()
        invalidate()
    }

    fun setDocked(value: Boolean, onRight: Boolean) {
        if (docked == value && dockOnRight == onRight) return
        docked = value
        dockOnRight = onRight
        pressedRow = -1
        requestLayout()
        invalidate()
    }

    fun isDocked(): Boolean = docked

    fun setDimmed(value: Boolean) {
        if (dimmed == value) return
        dimmed = value
        invalidate()
    }

    /** 由 Controller 把「展开前 N 条 + 剩余排队数」一次灌进来；数据不变时跳过重绘。 */
    fun setRows(newRows: List<Row>, newQueued: Int) {
        val queued = newQueued.coerceAtLeast(0)
        if (rows == newRows && queuedCount == queued) return
        rows.clear()
        rows.addAll(newRows)
        queuedCount = queued
        pressedRow = -1
        downRow = -1
        rebuildVisuals()
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(widthPx(), heightPx())
    }

    // ---------------------------------------------------------------- 几何辅助

    private fun rowBounds(index: Int, out: RectF) {
        val top = padV + index * rowHeight()
        out.set(rowPadH, top, expandedWidth - rowPadH, top + rowHeight())
    }

    private fun iconBounds(row: RectF, single: Boolean, out: RectF) {
        val size = if (single) iconSingle else iconMulti
        val left = row.left + rowContentPad
        out.set(left, row.centerY() - size / 2f, left + size, row.centerY() + size / 2f)
    }

    private fun dismissBounds(row: RectF, out: RectF) {
        val cx = row.right - dp(5f) - dismissSize / 2f
        val cy = row.centerY()
        out.set(cx - dismissSize / 2f, cy - dismissSize / 2f, cx + dismissSize / 2f, cy + dismissSize / 2f)
    }

    private fun textWidth(row: RectF, single: Boolean): Float {
        iconBounds(row, single, tmpIconRect)
        dismissBounds(row, tmpDismissRect)
        return (tmpDismissRect.left - dp(4f) - (tmpIconRect.right + dp(8f))).coerceAtLeast(1f)
    }

    private fun hitRow(x: Float, y: Float): Int {
        if (!isExpanded()) return -1
        for (i in rows.indices) {
            rowBounds(i, tmpRect)
            if (x >= tmpRect.left && x <= tmpRect.right && y >= tmpRect.top && y <= tmpRect.bottom) return i
        }
        return -1
    }

    private fun hitDismiss(index: Int, x: Float, y: Float): Boolean {
        if (index !in rows.indices) return false
        rowBounds(index, tmpRect)
        dismissBounds(tmpRect, tmpDismissRect)
        val cx = tmpDismissRect.centerX()
        val cy = tmpDismissRect.centerY()
        val half = dismissTouch / 2f
        return x >= cx - half && x <= cx + half && y >= cy - half && y <= cy + half
    }

    /** 预排版：只在数据/形态变化时重建，onDraw 不分配文字测量对象。 */
    private fun rebuildVisuals() {
        visuals.clear()
        if (rows.isEmpty()) return
        val single = rows.size <= 1
        val row = RectF()
        rowBounds(0, row)
        val width = textWidth(row, single)
        rows.forEach { item ->
            val payload = item.payload
            val meta =
                if (payload.time.isNotEmpty()) {
                    "${payload.appName} · ${payload.time}"
                } else {
                    payload.appName
                }
            val bodyLayout =
                if (single && payload.body.isNotEmpty()) {
                    StaticLayout.Builder
                        .obtain(payload.body, 0, payload.body.length, bodySinglePaint, width.toInt())
                        .setMaxLines(2)
                        .setEllipsize(TextUtils.TruncateAt.END)
                        .setIncludePad(false)
                        .build()
                } else {
                    null
                }
            visuals +=
                RowVisual(
                    meta = meta,
                    titleSingle = if (single) ellipsize(payload.title, titleSinglePaint, width) else "",
                    titleMulti = if (!single) ellipsize(payload.title.ifEmpty { payload.appName }, titleMultiPaint, width) else "",
                    bodyMulti = if (!single) ellipsize(payload.body, bodyMultiPaint, width) else "",
                    bodyLayout = bodyLayout,
                )
        }
    }

    private fun ellipsize(text: String, paint: TextPaint, maxWidth: Float): String {
        if (text.isEmpty()) return ""
        if (paint.measureText(text) <= maxWidth) return text
        return TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString()
    }

    // ---------------------------------------------------------------- 绘制

    override fun onDraw(canvas: Canvas) {
        // 变暗统一用图层 alpha，图标、文字、角标一起收，避免某个画笔漏乘 alpha 看起来突兀。
        val alpha = if (dimmed) DIMMED_ALPHA else 1f
        val save = canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * alpha).toInt())
        when {
            docked -> drawDocked(canvas)
            isExpanded() -> drawExpanded(canvas)
            else -> drawBubble(canvas)
        }
        canvas.restoreToCount(save)
    }

    private fun drawBubble(canvas: Canvas) {
        val w = bubbleSize
        bubbleRect.set(0f, 0f, w, w)
        canvas.drawOval(bubbleRect, surfacePaint)
        canvas.drawOval(bubbleRect, ringPaint)

        val iconSize = dp(ICON_BUBBLE_DP)
        tmpIconRect.set((w - iconSize) / 2f, (w - iconSize) / 2f, (w + iconSize) / 2f, (w + iconSize) / 2f)
        val head = rows.firstOrNull()
        if (head != null) {
            drawIcon(canvas, head.payload, tmpIconRect, dp(11f))
            if (head.badgeCount > 1) {
                drawBadge(canvas, head.badgeCount, w - dp(11f), dp(11f), dp(8.5f), sp(9.5f))
            }
        }
    }

    private fun drawExpanded(canvas: Canvas) {
        val w = widthPx().toFloat()
        val h = heightPx().toFloat()
        canvas.drawRoundRect(0f, 0f, w, h, expandedCorner, expandedCorner, surfacePaint)
        // 描边内缩半个线宽，避免圆角边缘被窗口裁掉一半。
        val inset = ringPaint.strokeWidth / 2f
        tmpRect.set(inset, inset, w - inset, h - inset)
        canvas.drawRoundRect(tmpRect, expandedCorner - inset, expandedCorner - inset, ringPaint)

        val single = rows.size <= 1
        val row = RectF()
        for (i in rows.indices) {
            rowBounds(i, row)
            if (pressedRow == i) {
                canvas.drawRoundRect(row, rowCorner, rowCorner, pressedPaint)
            }
            drawRow(canvas, i, row, single)
            if (i < rows.lastIndex) {
                val y = row.bottom
                canvas.drawLine(dp(12f), y, w - dp(12f), y, dividerPaint)
            }
        }
        if (queuedCount > 0) {
            val footerTop = padV + rowHeight() * rows.size
            val baseline = footerTop + footerHeight / 2f - (footerPaint.descent() + footerPaint.ascent()) / 2f
            canvas.drawText("还有 $queuedCount 条排队 · 打开或移出后自动补位", w / 2f, baseline, footerPaint)
        }
    }

    private fun drawRow(canvas: Canvas, index: Int, row: RectF, single: Boolean) {
        val item = rows[index]
        val visual = visuals.getOrNull(index) ?: return
        val textLeft = row.left + rowContentPad + (if (single) iconSingle else iconMulti) + dp(8f)
        val dismissRect = RectF()
        dismissBounds(row, dismissRect)

        iconBounds(row, single, tmpIconRect)
        drawIcon(canvas, item.payload, tmpIconRect, dp(if (single) 11f else 9f))
        if (item.badgeCount > 1) {
            drawBadge(
                canvas,
                item.badgeCount,
                tmpIconRect.right - dp(2f),
                tmpIconRect.top + dp(2f),
                dp(7.5f),
                sp(8.5f),
            )
        }

        // 行尾 ×：只移出气泡；点击热区在触摸判定里放大到 30dp，避免小按钮难中。
        canvas.drawCircle(dismissRect.centerX(), dismissRect.centerY(), dismissSize / 2f, dismissBgPaint)
        val crossHalf = dp(3.6f)
        canvas.drawLine(
            dismissRect.centerX() - crossHalf,
            dismissRect.centerY() - crossHalf,
            dismissRect.centerX() + crossHalf,
            dismissRect.centerY() + crossHalf,
            dismissCrossPaint,
        )
        canvas.drawLine(
            dismissRect.centerX() - crossHalf,
            dismissRect.centerY() + crossHalf,
            dismissRect.centerX() + crossHalf,
            dismissRect.centerY() - crossHalf,
            dismissCrossPaint,
        )

        if (single) {
            drawSingleRowText(canvas, row, textLeft, visual)
        } else {
            drawMultiRowText(canvas, row, textLeft, visual)
        }
    }

    private fun drawSingleRowText(canvas: Canvas, row: RectF, textLeft: Float, visual: RowVisual) {
        val metaH = metaPaint.descent() - metaPaint.ascent()
        val hasTitle = visual.titleSingle.isNotEmpty()
        val titleH = if (hasTitle) titleSinglePaint.descent() - titleSinglePaint.ascent() else 0f
        val bodyLayout = visual.bodyLayout
        val bodyH = (bodyLayout?.height ?: 0).toFloat()
        val gap1 = if (hasTitle) dp(2f) else 0f
        val gap2 = if (bodyH > 0f) dp(2f) else 0f
        val total = metaH + gap1 + titleH + gap2 + bodyH
        var top = row.centerY() - total / 2f

        val metaText = ellipsize(visual.meta, metaPaint, textLeft.let { row.right - dp(34f) - it })
        canvas.drawText(metaText, textLeft, top - metaPaint.ascent(), metaPaint)
        top += metaH + gap1
        if (hasTitle) {
            canvas.drawText(visual.titleSingle, textLeft, top - titleSinglePaint.ascent(), titleSinglePaint)
            top += titleH + gap2
        }
        if (bodyLayout != null) {
            val save = canvas.save()
            canvas.translate(textLeft, top)
            bodyLayout.draw(canvas)
            canvas.restoreToCount(save)
        }
    }

    private fun drawMultiRowText(canvas: Canvas, row: RectF, textLeft: Float, visual: RowVisual) {
        val metaH = metaPaint.descent() - metaPaint.ascent()
        val titleH = titleMultiPaint.descent() - titleMultiPaint.ascent()
        val bodyH = bodyMultiPaint.descent() - bodyMultiPaint.ascent()
        val gap = dp(1.5f)
        val total = metaH + titleH + bodyH + gap * 2f
        var top = row.centerY() - total / 2f
        canvas.drawText(visual.meta, textLeft, top - metaPaint.ascent(), metaPaint)
        top += metaH + gap
        canvas.drawText(visual.titleMulti, textLeft, top - titleMultiPaint.ascent(), titleMultiPaint)
        top += titleH + gap
        canvas.drawText(visual.bodyMulti, textLeft, top - bodyMultiPaint.ascent(), bodyMultiPaint)
    }

    private fun drawIcon(canvas: Canvas, payload: BubblePayload, rect: RectF, radius: Float) {
        val icon = payload.icon
        if (icon != null) {
            clipPath.reset()
            clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)
            val save = canvas.save()
            canvas.clipPath(clipPath)
            icon.setBounds(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
            icon.draw(canvas)
            canvas.restoreToCount(save)
            return
        }
        canvas.drawRoundRect(rect, radius, radius, iconFallbackPaint)
        val letter = payload.appName.trim().firstOrNull()?.toString() ?: "•"
        fallbackTextPaint.textSize = rect.height() * 0.42f
        val baseline = rect.centerY() - (fallbackTextPaint.ascent() + fallbackTextPaint.descent()) / 2f
        canvas.drawText(letter, rect.centerX(), baseline, fallbackTextPaint)
    }

    private fun drawBadge(canvas: Canvas, count: Int, cx: Float, cy: Float, radius: Float, textSize: Float) {
        canvas.drawCircle(cx, cy, radius, badgePaint)
        badgeTextPaint.textSize = textSize
        val text = if (count > 99) "99+" else count.toString()
        val baseline = cy - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
        canvas.drawText(text, cx, baseline, badgeTextPaint)
    }

    /** 贴边态：22×52dp 的竖条，贴屏幕外侧的两角保持直角，内侧两角圆角。 */
    private fun drawDocked(canvas: Canvas) {
        val w = widthPx().toFloat()
        val h = heightPx().toFloat()
        val radius = dp(13f)
        val radii =
            if (dockOnRight) {
                // 窗口在屏幕右边：内侧是左边，圆左角，右角贴屏保持直角。
                floatArrayOf(radius, radius, 0f, 0f, 0f, 0f, radius, radius)
            } else {
                floatArrayOf(0f, 0f, radius, radius, radius, radius, 0f, 0f)
            }
        tmpRect.set(0f, 0f, w, h)
        dockPath.reset()
        dockPath.addRoundRect(tmpRect, radii, Path.Direction.CW)
        canvas.drawPath(dockPath, surfacePaint)
        canvas.drawPath(dockPath, ringPaint)

        val iconSize = iconDock
        tmpIconRect.set((w - iconSize) / 2f, (h - iconSize) / 2f, (w + iconSize) / 2f, (h + iconSize) / 2f)
        val head = rows.firstOrNull()
        if (head != null) {
            drawIcon(canvas, head.payload, tmpIconRect, dp(5f))
            if (head.badgeCount > 1) {
                canvas.drawCircle(w - dp(7f), dp(8f), dp(4f), badgePaint)
            }
        }
    }

    // ---------------------------------------------------------------- 触摸

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = downRawX
                lastRawY = downRawY
                dragging = false
                downAtMs = System.currentTimeMillis()
                downRow = if (docked) -1 else hitRow(event.x, event.y)
                downDismiss = downRow >= 0 && hitDismiss(downRow, event.x, event.y)
                pressedRow = if (!docked && downRow >= 0 && !downDismiss) downRow else -1
                isPressed = true
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                // 贴边形态不参与拖动：只有 22dp 宽，拖动几乎没有目标区域，点一下就是恢复。
                if (docked) return true
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && hypot(dx, dy) > touchSlop) {
                    dragging = true
                    pressedRow = -1
                    invalidate()
                }
                if (dragging) {
                    host.onDragBy(
                        (event.rawX - lastRawX).toInt(),
                        (event.rawY - lastRawY).toInt(),
                    )
                }
                lastRawX = event.rawX
                lastRawY = event.rawY
                return true
            }

            MotionEvent.ACTION_UP -> {
                isPressed = false
                pressedRow = -1
                invalidate()
                if (docked) {
                    host.onUndock()
                    return true
                }
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                val threwAway = abs(dx) > bubbleSize * SWIPE_AWAY_RATIO && abs(dx) > abs(dy)
                when {
                    threwAway -> host.onSwipeAway()
                    dragging -> host.onDragSettled()
                    // 按住不放超过长按阈值不算点：用户多半在犹豫或准备拖。
                    System.currentTimeMillis() - downAtMs < TAP_MAX_MS -> {
                        val upRow = hitRow(event.x, event.y)
                        when {
                            isExpanded() && downRow >= 0 -> {
                                if (downDismiss) {
                                    if (upRow == downRow && hitDismiss(downRow, event.x, event.y)) {
                                        host.onDismiss(downRow)
                                    }
                                } else if (upRow == downRow) {
                                    host.onTap(downRow)
                                }
                            }
                            // 点展开胶囊的空白区：打开队首（与原型一致，不吞掉这次点击）。
                            isExpanded() -> host.onTap(0)
                            else -> host.onTap(0)
                        }
                    }
                    else -> host.onDragSettled()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                pressedRow = -1
                downRow = -1
                downDismiss = false
                invalidate()
                if (dragging) host.onDragSettled()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    companion object {
        private const val BUBBLE_DP = 52f
        private const val ICON_BUBBLE_DP = 36f
        private const val DOCK_WIDTH_DP = 22f
        private const val ICON_DOCK_DP = 18f
        private const val EXPANDED_WIDTH_DP = 286f
        private const val EXPANDED_PAD_V_DP = 8f
        private const val ROW_PAD_H_DP = 4f
        private const val ROW_CONTENT_PAD_DP = 5f
        private const val SINGLE_ROW_HEIGHT_DP = 68f
        private const val MULTI_ROW_HEIGHT_DP = 56f
        private const val FOOTER_HEIGHT_DP = 24f
        private const val ICON_SINGLE_DP = 36f
        private const val ICON_MULTI_DP = 32f
        private const val DISMISS_SIZE_DP = 22f
        private const val DISMISS_TOUCH_DP = 30f
        private const val SWIPE_AWAY_RATIO = 1.6f
        private const val TAP_MAX_MS = 420L
        private const val DIMMED_ALPHA = 0.55f

        /** 纯气泡/贴边态的基准尺寸（px），Controller 的定位与吸附都以它为准。 */
        fun bubbleSizePx(context: Context): Int {
            val d = context.resources.displayMetrics.density
            return (BUBBLE_DP * d).toInt()
        }
    }
}