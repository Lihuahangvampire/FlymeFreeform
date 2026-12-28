/*
 * FlymeFreeform — 气泡 v4：贴边态·收起把手（常态只显示一个窄把手）。
 *
 * 多个贴边来源合并成一个把手：点按 → 由 Controller 展开成全屏舞台里的重叠图标组；
 * 向内滑（阈值 32dp）→ 全部贴边来源展开为独立气泡；上下拖 → 移动 dockAnchor。
 * 窗口只包住把手本身，屏幕其他区域的触摸不受影响。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.mangi.flymefreeform.config.BubbleV4Settings
import kotlin.math.abs
import kotlin.math.hypot

@SuppressLint("ViewConstructor")
internal class BubbleDockView(
    context: Context,
    private val host: Host,
) : View(context) {

    interface Host {
        fun onDockTap()

        fun onDockExpandAll()

        fun onDockDragStart()

        fun onDockDragBy(dy: Float)

        fun onDockDragEnd()

        fun onDockDragCancel()
    }

    private val painter = BubblePainter(context)
    private val handleRect = RectF()

    private var sources: List<BubbleSource> = emptyList()
    private var cfg: BubbleV4Settings = BubbleV4Settings()
    private var breatheStart = -1L

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawY = 0f
    private var downAtMs = 0L
    private var decided = false
    private var draggingAnchor = false
    private var draggingInward = false
    private var longPressFired = false

    fun setData(newSources: List<BubbleSource>, newCfg: BubbleV4Settings) {
        val sizeChanged = cfg.dockHandleStyle != newCfg.dockHandleStyle ||
            cfg.dockHandleHeightDp != newCfg.dockHandleHeightDp ||
            cfg.dockHandleWidthDp != newCfg.dockHandleWidthDp ||
            cfg.iconHandleSizeDp != newCfg.iconHandleSizeDp ||
            cfg.iconHandlePeekPercent != newCfg.iconHandlePeekPercent ||
            cfg.barWidthDp != newCfg.barWidthDp ||
            cfg.barHeightDp != newCfg.barHeightDp
        sources = newSources
        cfg = newCfg
        if (sizeChanged) requestLayout()
        invalidate()
    }

    fun startBreathe(startAtMs: Long = SystemClock.uptimeMillis()) {
        if (!cfg.motion || !cfg.dockBreathe) return
        breatheStart = startAtMs
        invalidate()
    }

    fun clearBreathe() {
        breatheStart = -1L
        invalidate()
    }

    fun windowWidthPx(): Int = painter.dockWindowSize(cfg).first

    fun windowHeightPx(): Int = painter.dockWindowSize(cfg).second

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(windowWidthPx(), windowHeightPx())
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (android.os.Build.VERSION.SDK_INT >= 29 && width > 0 && height > 0) {
            setSystemGestureExclusionRects(listOf(android.graphics.Rect(0, 0, width, height)))
        }
    }

    private fun breatheT(): Float {
        if (breatheStart < 0L || !cfg.motion || !cfg.dockBreathe) return -1f
        val t = (SystemClock.uptimeMillis() - breatheStart) / BREATHE_TOTAL_MS
        return if (t >= 1f) -1f else t.coerceAtLeast(0f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (sources.isEmpty()) return
        painter.dockHandleRectInWindow(cfg, cfg.dockOnLeft, handleRect)
        val t = breatheT()
        painter.drawDockHandle(canvas, handleRect, sources, cfg, cfg.dockOnLeft, t)
        if (t >= 0f) postInvalidateOnAnimation()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val onLeft = cfg.dockOnLeft
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawY = downRawY
                downAtMs = SystemClock.uptimeMillis()
                decided = false
                draggingAnchor = false
                draggingInward = false
                longPressFired = false
                isPressed = true
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!decided && hypot(dx, dy) > touchSlop) {
                    decided = true
                    if (abs(dy) > abs(dx) * 1.1f) {
                        draggingAnchor = true
                        host.onDockDragStart()
                    } else {
                        val inward = if (onLeft) dx else -dx
                        draggingInward = inward > 0f
                    }
                }
                if (draggingAnchor) {
                    host.onDockDragBy(event.rawY - lastRawY)
                    lastRawY = event.rawY
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                isPressed = false
                val dx = event.rawX - downRawX
                val inward = if (onLeft) dx else -dx
                val elapsed = SystemClock.uptimeMillis() - downAtMs
                when {
                    longPressFired -> Unit
                    draggingAnchor -> host.onDockDragEnd()
                    draggingInward && inward >= painter.dp(32f) -> host.onDockExpandAll()
                    decided -> Unit
                    elapsed < TAP_MAX_MS -> host.onDockTap()
                }
                decided = false
                draggingAnchor = false
                draggingInward = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                if (draggingAnchor) host.onDockDragCancel()
                decided = false
                draggingAnchor = false
                draggingInward = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private companion object {
        const val TAP_MAX_MS = 420L
        const val BREATHE_TOTAL_MS = 900f
    }
}