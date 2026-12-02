/*
 * FlymeFreeform — 通知域：气泡本体（P3-C5）。
 *
 * 一颗自绘圆：应用图标 + 未读角标。手指按住拖动换位置，松手吸附到就近左右边缘；
 * 横着快速甩出去等于「划掉」，轻点等于打开那条通知。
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
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import kotlin.math.hypot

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
    }

    private val density = resources.displayMetrics.density
    private val bubbleSize = BUBBLE_DP * density
    private val inset = INSET_DP * density
    private val badgeRadius = BADGE_RADIUS_DP * density

    private val bubbleRect = RectF()
    private val iconRect = RectF()
    private val clipPath = Path()
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SURFACE_COLOR }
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

    private var payload: BubblePayload? = null
    private var badgeCount: Int = 0
    private var dimmed: Boolean = false

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false
    private var downAtMs = 0L

    /** 窗口整体尺寸：气泡 + 四周留白（阴影与角标都画在留白里）。 */
    val windowSize: Int get() = (bubbleSize + inset * 2f).toInt()

    fun bind(payload: BubblePayload, badgeCount: Int) {
        this.payload = payload
        this.badgeCount = badgeCount
        invalidate()
    }

    fun updateBadge(count: Int) {
        if (badgeCount == count) return
        badgeCount = count
        invalidate()
    }

    /** 到点变暗：保留位置与可点性，只是不再抢注意力。 */
    fun setDimmed(value: Boolean) {
        if (dimmed == value) return
        dimmed = value
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = windowSize
        setMeasuredDimension(size, size)
    }

    override fun onDraw(canvas: Canvas) {
        val size = windowSize.toFloat()
        bubbleRect.set(inset, inset, size - inset, size - inset)
        val alpha = if (dimmed) DIMMED_ALPHA else 1f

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
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                val threwAway =
                    abs(dx) > bubbleSize * SWIPE_AWAY_RATIO && abs(dx) > abs(dy)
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

        /** 深色底 + 一层冷白描边：深浅壁纸下都能看出边界，且不依赖系统主题。 */
        private const val SURFACE_COLOR = 0xF21C1C20.toInt()
        private const val RING_COLOR = 0x33FFFFFF
        private const val ACCENT_COLOR = 0xFF3B82F6.toInt()

        /** 窗口边长 = 气泡直径 + 四周留白；建窗口前就要知道，所以做成静态函数。 */
        fun windowSizePx(context: Context): Int {
            val d = context.resources.displayMetrics.density
            return ((BUBBLE_DP + INSET_DP * 2f) * d).toInt()
        }
    }
}
