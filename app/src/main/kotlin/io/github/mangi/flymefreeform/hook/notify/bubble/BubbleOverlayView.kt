/*
 * FlymeFreeform — 通知域：气泡本体（P3-C5 / P3-C6）。
 *
 * 一颗自绘圆：应用图标 + 未读角标；开着「显示内容」时，气泡内侧再挂一块内容卡。
 * 手指按住拖动换位置，松手吸附到就近左右边缘；横着快速甩出去等于「划掉」；轻点等于打开那条通知。
 *
 * 到点三态里的「贴边收起」也在这里：窗口收成一条 14dp 的半圆，点一下回到完整气泡。
 *
 * 不做 Free 那套 1751 行的动效：气泡是「少一次下拉」的快捷入口，尺寸小、停留短，
 * 弹性回弹与模糊背景在这个尺寸上看不出差别，却要背一整套插值器和动画状态机。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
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

        /** 轻点：打开通知。 */
        fun onTap()

        /** 甩出去：划掉这颗气泡（不撤销通知，只是不再挡屏幕）。 */
        fun onSwipeAway()

        /** 贴边收起状态下被点：回到完整气泡。 */
        fun onUndock()
    }

    private val density = resources.displayMetrics.density
    private val bubbleDiameter = BUBBLE_DP * density
    private val inset = INSET_DP * density
    private val badgeRadius = BADGE_RADIUS_DP * density
    private val cardWidth = CARD_WIDTH_DP * density
    private val cardGap = CARD_GAP_DP * density
    private val cardRadius = CARD_RADIUS_DP * density
    private val cardPadding = CARD_PADDING_DP * density
    private val dockPeek = DOCK_PEEK_DP * density

    private val bubbleRect = RectF()
    private val iconRect = RectF()
    private val cardRect = RectF()
    private val clipPath = Path()
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SURFACE_COLOR }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SURFACE_COLOR }
    private val ringPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.2f * density
            color = RING_COLOR
        }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT_COLOR }
    private val badgeTextPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 10f * density
            isFakeBoldText = true
        }
    private val appTextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SECONDARY_COLOR
            textSize = 11f * density
        }
    private val titleTextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 14.5f * density
            isFakeBoldText = true
        }
    private val bodyTextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BODY_COLOR
            textSize = 13f * density
        }

    private var payload: BubblePayload? = null
    private var badgeCount: Int = 0
    private var dimmed: Boolean = false

    /** 内容卡是否显示（跟随设置）；气泡本体行为不变。 */
    private var previewEnabled: Boolean = false

    /** 贴边收起形态与贴在哪一侧（true = 右边）。 */
    private var docked: Boolean = false
    private var dockOnRight: Boolean = true

    private var titleLayout: StaticLayout? = null
    private var bodyLayout: StaticLayout? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false
    private var downAtMs = 0L

    // ---------------------------------------------------------------- 尺寸

    /** 窗口整体宽度：气泡 + 可选内容卡。 */
    fun widthPx(): Int {
        val bubbleBox = bubbleDiameter + inset * 2f
        return if (docked) {
            (dockPeek + inset * 2f).toInt()
        } else if (previewEnabled) {
            (bubbleBox + cardGap + cardWidth).toInt()
        } else {
            bubbleBox.toInt()
        }
    }

    fun heightPx(): Int {
        val bubbleBox = bubbleDiameter + inset * 2f
        return if (docked || !previewEnabled) {
            bubbleBox.toInt()
        } else {
            max(bubbleBox, cardHeight()).toInt()
        }
    }

    /** 卡片在气泡左侧还是右侧：气泡贴在右半边时卡片朝左，反之朝右。 */
    fun cardOnLeft(): Boolean = previewEnabled && !docked && dockOnRight

    fun setPreviewEnabled(enabled: Boolean) {
        if (previewEnabled == enabled) return
        previewEnabled = enabled
        rebuildLayouts()
        requestLayout()
        invalidate()
    }

    fun setDocked(value: Boolean, onRight: Boolean) {
        if (docked == value && dockOnRight == onRight) return
        docked = value
        dockOnRight = onRight
        requestLayout()
        invalidate()
    }

    fun isDocked(): Boolean = docked

    fun setDimmed(value: Boolean) {
        if (dimmed == value) return
        dimmed = value
        invalidate()
    }

    fun bind(payload: BubblePayload, badgeCount: Int) {
        this.payload = payload
        this.badgeCount = badgeCount
        rebuildLayouts()
        invalidate()
    }

    fun updateBadge(count: Int) {
        if (badgeCount == count) return
        badgeCount = count
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(widthPx(), heightPx())
    }

    // ---------------------------------------------------------------- 绘制

    override fun onDraw(canvas: Canvas) {
        val alpha = if (dimmed) DIMMED_ALPHA else 1f
        if (docked) {
            drawDocked(canvas, alpha)
            return
        }
        layoutRects()
        if (previewEnabled) drawCard(canvas, alpha)
        drawBubble(canvas, alpha)
    }

    private fun layoutRects() {
        val bubbleBox = bubbleDiameter + inset * 2f
        val left = if (cardOnLeft()) widthPx() - bubbleBox else 0f
        bubbleRect.set(left + inset, inset, left + bubbleBox - inset, bubbleBox - inset)
        if (previewEnabled) {
            val cardLeft = if (cardOnLeft()) 0f else bubbleBox + cardGap
            cardRect.set(cardLeft, 0f, cardLeft + cardWidth, cardHeight())
        }
    }

    private fun drawBubble(canvas: Canvas, alpha: Float) {
        bubblePaint.alpha = (Color.alpha(SURFACE_COLOR) * alpha).toInt()
        canvas.drawOval(bubbleRect, bubblePaint)

        val icon = payload?.icon
        if (icon != null) {
            val pad = bubbleRect.width() * ICON_INSET_RATIO
            iconRect.set(
                bubbleRect.left + pad,
                bubbleRect.top + pad,
                bubbleRect.right - pad,
                bubbleRect.bottom - pad,
            )
            clipPath.reset()
            clipPath.addOval(iconRect, Path.Direction.CW)
            val save = canvas.save()
            canvas.clipPath(clipPath)
            canvas.saveLayerAlpha(iconRect, (255 * alpha).toInt())
            icon.setBounds(
                iconRect.left.toInt(),
                iconRect.top.toInt(),
                iconRect.right.toInt(),
                iconRect.bottom.toInt(),
            )
            icon.draw(canvas)
            canvas.restoreToCount(save)
        }

        ringPaint.alpha = (Color.alpha(RING_COLOR) * alpha).toInt()
        canvas.drawOval(bubbleRect, ringPaint)

        if (badgeCount > 1) {
            val cx = bubbleRect.right - badgeRadius * 0.9f
            val cy = bubbleRect.top + badgeRadius * 0.9f
            badgePaint.alpha = (255 * alpha).toInt()
            canvas.drawCircle(cx, cy, badgeRadius, badgePaint)
            badgeTextPaint.alpha = (255 * alpha).toInt()
            val text = if (badgeCount > 9) "9+" else badgeCount.toString()
            val baseline = cy - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
            canvas.drawText(text, cx, baseline, badgeTextPaint)
        }
    }

    private fun drawCard(canvas: Canvas, alpha: Float) {
        cardPaint.alpha = (Color.alpha(SURFACE_COLOR) * alpha).toInt()
        canvas.drawRoundRect(cardRect, cardRadius, cardRadius, cardPaint)

        val x = cardRect.left + cardPadding
        var y = cardRect.top + cardPadding
        val target = payload ?: return

        if (target.appName.isNotEmpty()) {
            appTextPaint.alpha = (Color.alpha(SECONDARY_COLOR) * alpha).toInt()
            val baseline = y - appTextPaint.ascent()
            canvas.drawText(ellipsize(target.appName, appTextPaint, cardWidth - cardPadding * 2), x, baseline, appTextPaint)
            y += appTextPaint.descent() - appTextPaint.ascent() + 2f * density
        }

        titleLayout?.let { layout ->
            val save = canvas.save()
            canvas.translate(x, y)
            canvas.saveLayerAlpha(0f, 0f, layout.width.toFloat(), layout.height.toFloat(), (255 * alpha).toInt())
            layout.draw(canvas)
            canvas.restoreToCount(save)
            y += layout.height + 3f * density
        }

        bodyLayout?.let { layout ->
            val save = canvas.save()
            canvas.translate(x, y)
            canvas.saveLayerAlpha(0f, 0f, layout.width.toFloat(), layout.height.toFloat(), (255 * alpha).toInt())
            layout.draw(canvas)
            canvas.restoreToCount(save)
        }
    }

    /** 贴边形态：贴哪边就画哪半边的圆，露出 14dp。 */
    private fun drawDocked(canvas: Canvas, alpha: Float) {
        val peek = dockPeek + inset
        val top = inset
        val bottom = bubbleDiameter + inset
        bubblePaint.alpha = (Color.alpha(SURFACE_COLOR) * alpha).toInt()
        if (dockOnRight) {
            bubbleRect.set(widthPx() - peek, top, widthPx() - inset + bubbleDiameter, bottom)
        } else {
            bubbleRect.set(inset - bubbleDiameter, top, peek, bottom)
        }
        canvas.drawOval(bubbleRect, bubblePaint)
        ringPaint.alpha = (Color.alpha(RING_COLOR) * alpha).toInt()
        canvas.drawOval(bubbleRect, ringPaint)
    }

    private fun cardHeight(): Float {
        var height = cardPadding * 2f
        val target = payload
        if (target != null && target.appName.isNotEmpty()) {
            height += appTextPaint.descent() - appTextPaint.ascent() + 2f * density
        }
        height += (titleLayout?.height ?: 0).toFloat() + 3f * density
        height += (bodyLayout?.height ?: 0).toFloat()
        return max(height, CARD_MIN_HEIGHT_DP * density)
    }

    private fun rebuildLayouts() {
        val target = payload ?: return
        val textWidth = (cardWidth - cardPadding * 2f).toInt().coerceAtLeast(1)
        titleLayout =
            if (target.title.isEmpty()) {
                null
            } else {
                StaticLayout.Builder
                    .obtain(target.title, 0, target.title.length, titleTextPaint, textWidth)
                    .setMaxLines(2)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .build()
            }
        bodyLayout =
            if (target.body.isEmpty()) {
                null
            } else {
                StaticLayout.Builder
                    .obtain(target.body, 0, target.body.length, bodyTextPaint, textWidth)
                    .setMaxLines(3)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .build()
            }
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        return TextUtils.ellipsize(text, TextPaint(paint), maxWidth, TextUtils.TruncateAt.END).toString()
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
                isPressed = true
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                // 贴边形态不参与拖动：它只有 14dp，拖动几乎没有目标区域，点一下就是展开。
                if (docked) return true
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && hypot(dx, dy) > touchSlop) {
                    dragging = true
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
                if (docked) {
                    host.onUndock()
                    return true
                }
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                val threwAway = abs(dx) > bubbleDiameter * SWIPE_AWAY_RATIO && abs(dx) > abs(dy)
                when {
                    threwAway -> host.onSwipeAway()
                    dragging -> host.onDragSettled()
                    // 按住不放超过长按阈值不算点：用户多半在犹豫或准备拖。
                    System.currentTimeMillis() - downAtMs < TAP_MAX_MS -> host.onTap()
                    else -> host.onDragSettled()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                if (dragging) host.onDragSettled()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    companion object {
        private const val BUBBLE_DP = 58f
        private const val INSET_DP = 10f
        private const val BADGE_RADIUS_DP = 8.5f
        /** 图标占气泡直径的比例，留出一圈底色，图标边界更清楚。 */
        private const val ICON_INSET_RATIO = 0.075f
        private const val SWIPE_AWAY_RATIO = 1.6f
        private const val TAP_MAX_MS = 420L
        private const val DIMMED_ALPHA = 0.55f

        private const val CARD_WIDTH_DP = 232f
        private const val CARD_GAP_DP = 8f
        private const val CARD_RADIUS_DP = 16f
        private const val CARD_PADDING_DP = 12f
        private const val CARD_MIN_HEIGHT_DP = 72f

        /** 贴边后露出的宽度。太窄点不中，太宽又开始挡内容。 */
        private const val DOCK_PEEK_DP = 14f

        /** 深色底 + 一层冷白描边：深浅壁纸下都能看出边界，且不依赖系统主题。 */
        private const val SURFACE_COLOR = 0xF21C1C20.toInt()
        private const val RING_COLOR = 0x33FFFFFF
        private const val ACCENT_COLOR = 0xFF3B82F6.toInt()
        private const val SECONDARY_COLOR = 0x99FFFFFF.toInt()
        private const val BODY_COLOR = 0xCCFFFFFF.toInt()

        /** 窗口边长 = 气泡直径 + 四周留白；建窗口前就要知道，所以做成静态函数。 */
        fun windowSizePx(context: Context): Int {
            val d = context.resources.displayMetrics.density
            return ((BUBBLE_DP + INSET_DP * 2f) * d).toInt()
        }

        /** 完整窗口（气泡 + 内容卡）的宽度。 */
        fun windowWidthPx(context: Context, preview: Boolean): Int {
            val d = context.resources.displayMetrics.density
            val bubbleBox = BUBBLE_DP + INSET_DP * 2f
            return if (preview) {
                ((bubbleBox + CARD_GAP_DP + CARD_WIDTH_DP) * d).toInt()
            } else {
                (bubbleBox * d).toInt()
            }
        }
    }

    /** 窗口左边相对「气泡区左边」的偏移：卡片在左时要往左让出卡片的宽度。 */
    fun cardOffsetPx(): Int = if (cardOnLeft()) (cardGap + cardWidth).toInt() else 0
}
