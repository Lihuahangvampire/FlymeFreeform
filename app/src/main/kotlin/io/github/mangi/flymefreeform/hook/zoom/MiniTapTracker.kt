package io.github.mangi.flymefreeform.hook.zoom

import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent

/**
 * 「迷你窗被点了一下」的识别器。
 *
 * 为什么需要它：迷你窗恢复成小窗时 `zoomRect` 全程不动，抬手到终态 862ms；
 * 抬手这一刻是唯一比终态早得多、又确定「用户点了迷你窗」的信号，SystemUI 侧的气泡
 * 靠它提前起补间。长按（迷你窗菜单）与拖动都不算。
 *
 * 单独成类是为了让 [MiniWindowMute] 只管静音链路：这段识别与静音开关完全无关。
 */
internal class MiniTapTracker(
    private val isWanted: () -> Boolean,
    private val hitTest: (Float, Float) -> Any?,
    private val boundsOf: (Any) -> Rect?,
    private val rectText: (Rect?) -> String,
    private val log: (priority: Int, code: String, throwable: Throwable?) -> Unit,
    private val slopPx: Float,
    private val maxTapMs: Long,
) {
    /** 抬手时回调，带那块迷你窗的可见矩形。 */
    var onMiniTap: ((Rect) -> Unit)? = null

    private var tapRect: Rect? = null
    private var tapDownX = 0f
    private var tapDownY = 0f
    private var tapDragged = false
    private var tapDownAt = 0L

    fun onEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                tapRect = null
                tapDragged = false
                if (onMiniTap == null || !isWanted()) return
                tapDownX = event.x
                tapDownY = event.y
                tapDownAt = SystemClock.uptimeMillis()
                // 静音那条路也会打一次同样的日志，这里 quiet 一下别重复。
                val task = hitTest(event.x, event.y)
                tapRect = task?.let { boundsOf(it) }
                tapRect?.let { log(Log.INFO, "MINI_TAP_ARMED_r" + rectText(it), null) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (tapRect == null || tapDragged) return
                val dx = event.x - tapDownX
                val dy = event.y - tapDownY
                if (dx * dx + dy * dy > slopPx * slopPx) tapDragged = true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val rect = tapRect
                tapRect = null
                if (rect == null || tapDragged) return
                if (event.actionMasked != MotionEvent.ACTION_UP) return
                tapDragged = false
                // 长按是迷你窗自己的菜单，不算「点开恢复」。
                if (SystemClock.uptimeMillis() - tapDownAt > maxTapMs) return
                runCatching { onMiniTap?.invoke(rect) }
                    .onFailure { log(Log.WARN, "MINI_TAP_DISPATCH_FAILED", it) }
            }
        }
    }
}
