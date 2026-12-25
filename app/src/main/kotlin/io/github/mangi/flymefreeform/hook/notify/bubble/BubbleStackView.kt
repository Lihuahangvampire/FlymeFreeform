/*
 * FlymeFreeform — 气泡 v4：消息气泡态（每来源一个独立方糖磁贴，垂直成组）。
 *
 * 一个紧凑的悬浮窗口只覆盖气泡列本身，窗口外的触摸照常落到下面的应用。
 * 手势：点气泡 → 对话消息态；长按 → 全量消息态；向下甩单个气泡 → 该来源收为贴边；
 * 上下拖整组 → 移动 stackY（松手后由 Controller 记住位置并做安全区/避让）。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.mangi.flymefreeform.config.BubbleV4Settings
import kotlin.math.abs
import kotlin.math.hypot

@SuppressLint("ViewConstructor")
internal class BubbleStackView(
    context: Context,
    private val host: Host,
) : View(context) {

    interface Host {
        fun onGroupDragStart()

        fun onGroupDragBy(dy: Float)

        fun onGroupDragEnd()

        fun onGroupDragCancel()

        fun onBubbleTap(key: String)

        fun onBubbleLongPress(key: String)

        fun onBubbleFlingDown(key: String)
    }

    private val painter = BubblePainter(context)
    private val pad = painter.stackPad()
    private val box = RectF()
    private val tagBox = RectF()

    private var sources: List<BubbleSource> = emptyList()
    private var cfg: BubbleV4Settings = BubbleV4Settings()
    private var geometry: StackGeometry = StackGeometry(0f, 0f, emptyList())
    private var downKey: String? = null
    private var pressedIndex = -1

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawY = 0f
    private var downAtMs = 0L
    private var dragging = false
    private var longPressFired = false

    private val longPressRunnable =
        Runnable {
            if (!dragging && !longPressFired && downKey != null) {
                longPressFired = true
                pressedIndex = -1
                invalidate()
                host.onBubbleLongPress(downKey!!)
            }
        }

    fun setData(newSources: List<BubbleSource>, newCfg: BubbleV4Settings) {
        sources = newSources
        cfg = newCfg
        geometry = painter.stackGeometry(cfg, sources.size)
        if (pressedIndex >= sources.size) pressedIndex = -1
        requestLayout()
        invalidate()
    }

    fun windowWidthPx(): Int = (geometry.contentWidth + pad * 2f).toInt().coerceAtLeast(1)

    fun windowHeightPx(): Int = (geometry.contentHeight + pad * 2f).toInt().coerceAtLeast(1)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(windowWidthPx(), windowHeightPx())
    }

    private fun hitBubble(x: Float, y: Float): Int {
        for (index in sources.indices) {
            val item = geometry.boxes.getOrNull(index) ?: continue
            box.set(item.tile)
            box.offset(pad, pad)
            if (box.contains(x, y)) return index
            val tag = item.tag
            if (tag != null) {
                tagBox.set(tag)
                tagBox.offset(pad, pad)
                if (tagBox.contains(x, y)) return index
            }
        }
        return -1
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (sources.isEmpty()) return
        for (index in sources.indices) {
            val item = geometry.boxes.getOrNull(index) ?: continue
            val tile = BubblePainter.offset(item.tile, pad, pad, box)
            val tag = item.tag?.let { BubblePainter.offset(it, pad, pad, tagBox) }
            painter.drawBubbleItem(
                canvas = canvas,
                tile = tile,
                tag = tag,
                contentWidth = geometry.contentWidth,
                source = sources[index],
                cfg = cfg,
                opts = BubbleDrawOptions(onLeft = cfg.dockOnLeft, pressed = pressedIndex == index),
            )
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawY = downRawY
                downAtMs = System.currentTimeMillis()
                dragging = false
                longPressFired = false
                val index = hitBubble(event.x, event.y)
                downKey = sources.getOrNull(index)?.key
                pressedIndex = index
                isPressed = true
                removeCallbacks(longPressRunnable)
                if (downKey != null) postDelayed(longPressRunnable, LONG_PRESS_MS)
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!dragging && hypot(dx, dy) > touchSlop) {
                    dragging = true
                    pressedIndex = -1
                    removeCallbacks(longPressRunnable)
                    host.onGroupDragStart()
                    invalidate()
                }
                if (dragging) {
                    host.onGroupDragBy(event.rawY - lastRawY)
                }
                lastRawY = event.rawY
                return true
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                isPressed = false
                pressedIndex = -1
                invalidate()
                val duration = (System.currentTimeMillis() - downAtMs).coerceAtLeast(1L)
                val totalDx = event.rawX - downRawX
                val totalDy = event.rawY - downRawY
                when {
                    longPressFired -> Unit
                    dragging -> {
                        val key = downKey
                        val fastFlingDown =
                            key != null &&
                                totalDy > painter.dp(44f) &&
                                totalDy > abs(totalDx) * 0.8f &&
                                duration < 480L
                        if (fastFlingDown) {
                            host.onBubbleFlingDown(key!!)
                        } else {
                            host.onGroupDragEnd()
                        }
                    }
                    else -> {
                        val key = downKey
                        if (key != null) {
                            val upIndex = hitBubble(event.x, event.y)
                            if (sources.getOrNull(upIndex)?.key == key) host.onBubbleTap(key)
                        }
                    }
                }
                downKey = null
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                isPressed = false
                pressedIndex = -1
                downKey = null
                if (dragging) host.onGroupDragCancel()
                dragging = false
                longPressFired = false
                invalidate()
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
        const val LONG_PRESS_MS = 420L
    }
}