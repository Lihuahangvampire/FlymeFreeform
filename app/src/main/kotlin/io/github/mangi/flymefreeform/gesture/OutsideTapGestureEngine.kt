package io.github.mangi.flymefreeform.gesture

/** 一次短点击命中的手势位。 */
internal enum class TapKind { None, Single, Double, Long }

/**
 * 与 Android/Hook 解耦的窗外短点击分类器。
 *
 * @author bomo 2026-12-19 改为「手势位」模型：`finish` 不再返回「要不要做动作」的布尔，
 * 而是返回命中了单击位还是双击位，具体做什么由调用方查配置决定。
 *
 * 双击位配了动作时（[singleDeferred]），单击不能当场判定 —— 否则双击的第一下就把小窗关掉、
 * 第二下再收到一次收起。此时第一击返回 [TapKind.None] 并把这次点击存进邮箱，
 * 调用方排一个 `doubleTapTimeout` 的定时器，到点调 [consumePendingSingle] 取走；
 * 若期间来了第二击，[finish] 返回 [TapKind.Double] 并清空邮箱，定时器取到 null 即作废。
 */
internal class OutsideTapGestureEngine {
    private var enabled = false
    private var singleDeferred = false
    private var activeTap: ActiveTap? = null
    private var previousTap: CompletedTap? = null
    private var pendingTask: Any? = null

    /**
     * @param nextEnabled 「窗外」是否还是有效手势位（至少一个位置配了动作）。
     * @param nextDeferred 双击位是否配了动作 —— 决定单击要不要延迟确认。
     */
    fun updateMode(nextEnabled: Boolean, nextDeferred: Boolean) {
        if (enabled == nextEnabled && singleDeferred == nextDeferred) return
        enabled = nextEnabled
        singleDeferred = nextDeferred
        reset()
    }

    fun begin(
        task: Any,
        pointerId: Int,
        x: Float,
        y: Float,
        eventTime: Long,
        captured: Boolean,
    ) {
        activeTap = null
        if (!enabled || !captured) {
            previousTap = null
            pendingTask = null
            return
        }
        if (previousTap?.task !== task) previousTap = null
        activeTap = ActiveTap(task, pointerId, x, y, eventTime)
    }

    fun move(
        task: Any,
        pointerId: Int,
        pointerCount: Int,
        x: Float,
        y: Float,
        touchSlop: Float,
    ) {
        val active = activeTap ?: return
        if (active.task !== task || active.pointerId != pointerId || pointerCount != 1) {
            interrupt()
            return
        }
        val dx = x - active.downX
        val dy = y - active.downY
        if (dx * dx + dy * dy > touchSlop * touchSlop) interrupt()
    }

    fun finish(
        task: Any,
        pointerId: Int,
        x: Float,
        y: Float,
        eventTime: Long,
        longPressTimeout: Long,
        touchSlop: Float,
        doubleTapTimeout: Long,
        doubleTapSlop: Float,
    ): TapKind {
        val active = activeTap
        activeTap = null
        if (
            active == null ||
                active.task !== task ||
                active.pointerId != pointerId ||
                eventTime < active.downTime ||
                eventTime - active.downTime > longPressTimeout
        ) {
            previousTap = null
            pendingTask = null
            return TapKind.None
        }
        val dx = x - active.downX
        val dy = y - active.downY
        if (dx * dx + dy * dy > touchSlop * touchSlop) {
            previousTap = null
            pendingTask = null
            return TapKind.None
        }
        if (!enabled) return TapKind.None
        val previous = previousTap
        val isSecondTap =
            previous != null &&
                previous.task === task &&
                eventTime >= previous.eventTime &&
                eventTime - previous.eventTime <= doubleTapTimeout &&
                distanceSquared(previous.x, previous.y, x, y) <= doubleTapSlop * doubleTapSlop
        if (isSecondTap) {
            previousTap = null
            pendingTask = null
            return TapKind.Double
        }
        previousTap = CompletedTap(task, x, y, eventTime)
        if (!singleDeferred) {
            // 双击位没配动作：不必等第二击，单击当场判定。
            previousTap = null
            return TapKind.Single
        }
        // 双击位有动作：把这次点击挂起，等 doubleTapTimeout 到期由调用方取走。
        pendingTask = task
        return TapKind.None
    }

    /**
     * 是否有挂起等待双击超时的单击。
     * 调用方据此决定要不要排延迟定时器（没挂起就说明是双击的第二下或已被打断）。
     */
    fun hasPendingSingle(): Boolean = pendingTask != null

    /**
     * 取走挂起的单击（仅供延迟定时器调用）。
     * 返回 null 表示这次点击已被第二击吃掉、被滑动打断，或根本没有挂起的点击。
     */
    fun consumePendingSingle(): Any? {
        val task = pendingTask
        pendingTask = null
        previousTap = null
        return task
    }

    fun interrupt() {
        activeTap = null
        previousTap = null
        pendingTask = null
    }

    fun reset() {
        activeTap = null
        previousTap = null
        pendingTask = null
    }

    private fun distanceSquared(x1: Float, y1: Float, x2: Float, y2: Float): Double {
        val dx = (x2 - x1).toDouble()
        val dy = (y2 - y1).toDouble()
        return dx * dx + dy * dy
    }

    private data class ActiveTap(
        val task: Any,
        val pointerId: Int,
        val downX: Float,
        val downY: Float,
        val downTime: Long,
    )

    private data class CompletedTap(
        val task: Any,
        val x: Float,
        val y: Float,
        val eventTime: Long,
    )
}
