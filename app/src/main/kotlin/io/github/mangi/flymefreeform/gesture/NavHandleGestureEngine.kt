package io.github.mangi.flymefreeform.gesture

import android.view.ViewConfiguration

/**
 * @author bomo 小白条（底部手势横条）上的「单击 / 双击」识别（2026-12-19）。
 *
 * ## 为什么单独一个引擎
 *
 * 窗外点击那套 [OutsideTapGestureEngine] 判的是「点在小窗外面」，位置是它判断的核心；
 * 小白条这里只判「这一下按在横条上算不算一次点击」，位置只用来否决（滑动了就不是点击）。
 * 输入量、否决条件、双击语义都不同，硬塞进一个状态机会让两边都难读。
 *
 * ## 判据
 *
 * - 位移超过 [slopPx]（系统 `ViewConfiguration` 的触摸阈值）→ 这一下是滑动，整条丢弃；
 * - 按住超过 [longPressMs] → 视为长按，丢弃；
 * - 两次点击间隔不超过 [doubleTapMs] → 第二下判为 [TapKind.Double]，并吃掉先前那一击；
 * - 其余情况判 [TapKind.Single]，同时记下时刻，让紧跟着的第二下能合成双击。
 *
 * 「单击要不要先等一下」由调用方决定（配了双击动作才等），引擎只负责识别。
 */
internal class NavHandleGestureEngine(
    private val slopPx: Float = DEFAULT_SLOP_DP,
    private val longPressMs: Long = DEFAULT_LONG_PRESS_MS,
    private val doubleTapMs: Long = DEFAULT_DOUBLE_TAP_MS,
    /** 上滑要移动的竖向距离（px），由调用方按 dp 折算传入。 */
    private val swipeUpPx: Float = DEFAULT_SWIPE_UP_DP,
    /** 上滑允许的最长耗时，超过就当成慢速拖动（缩放）而不是甩。 */
    private val swipeUpMaxMs: Long = DEFAULT_SWIPE_UP_MAX_MS,
) {
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var tracking = false

    private var pendingSingleAt = 0L
    private var pendingSingle = false

    /** `ACTION_DOWN`：开始记录，并顺手清掉已经过期的挂起单击。 */
    fun begin(x: Float, y: Float, at: Long) {
        expirePending(at)
        downX = x
        downY = y
        downAt = at
        tracking = true
    }

    /** `ACTION_UP`：是点击就给出判定，否则返回 null。 */
    fun finish(x: Float, y: Float, at: Long): TapKind? {
        if (!tracking) return null
        tracking = false
        expirePending(at)
        val dx = x - downX
        val dy = y - downY
        if (dx * dx + dy * dy > slopPx * slopPx) return null
        // @author bomo 2026-12-19：按住超过阈值不再一律丢弃，改为交回 Long，
        // 让「浮窗底部长按」这个系统本来没有的位置能被占用（系统该区域只认滑动）。
        if (at - downAt > longPressMs) {
            pendingSingle = false
            pendingSingleAt = 0L
            return TapKind.Long
        }
        if (pendingSingle && at - pendingSingleAt <= doubleTapMs) {
            pendingSingle = false
            pendingSingleAt = 0L
            return TapKind.Double
        }
        pendingSingle = true
        pendingSingleAt = at
        return TapKind.Single
    }

    /** 手势被打断（多指、取消）：只清当前这一下，不动已经挂起的那一击。 */
    fun interrupt() {
        tracking = false
    }

    /**
     * @author bomo 浮窗底部上滑判定（2026-12-19）。
     *
     * 只在 `ACTION_UP` 问一次（系统那套也一样：MOVE 里只做缩放跟随，结论全在 UP 出）。
     * 判据取「上移够远 + 以竖为主 + 够快」，和系统那三条（角度 35~145°、
     * `|yVel| > 可视高×0.6`、Δy > 75dp）同一个思路，但阈值放宽，避免「滑了没反应」。
     *
     * 不清状态：判定成功后由调用方 `interrupt()`，这样同一次 UP 还能接着走点击判定。
     */
    fun isSwipeUp(x: Float, y: Float, at: Long): Boolean {
        if (!tracking) return false
        val dy = y - downY
        val dx = x - downX
        if (dy > -swipeUpPx) return false
        if (kotlin.math.abs(dy) <= kotlin.math.abs(dx) * 1.4f) return false
        return at - downAt <= swipeUpMaxMs
    }

    /**
     * 到点检查：挂起的单击还没被第二击吃掉，就交出去执行。
     *
     * 只有「双击位配了动作」的调用方才需要问这一句 —— 那种情况下单击不能当场执行，
     * 否则双击的第一下会先触发一次单击动作。
     */
    fun consumePendingSingle(at: Long): Boolean {
        if (!pendingSingle) return false
        if (at - pendingSingleAt < doubleTapMs) return false
        pendingSingle = false
        pendingSingleAt = 0L
        return true
    }

    fun hasPendingSingle(): Boolean = pendingSingle

    fun reset() {
        tracking = false
        pendingSingle = false
        pendingSingleAt = 0L
    }

    private fun expirePending(at: Long) {
        if (pendingSingle && at - pendingSingleAt > doubleTapMs) {
            pendingSingle = false
            pendingSingleAt = 0L
        }
    }

    companion object {
        /** 触摸阈值兜底：取不到 ViewConfiguration 时按 8dp 折算（约 24px @3x）。 */
        const val DEFAULT_SLOP_DP = 8f

        /** 按住多久算长按（竖屏手势导航下按住横条本来就会进多任务预览）。 */
        const val DEFAULT_LONG_PRESS_MS = 450L

        /** 与系统 `ViewConfiguration.getDoubleTapTimeout()` 一致。 */
        const val DEFAULT_DOUBLE_TAP_MS = 300L

        /** 上滑最小竖向位移：系统要 75dp，这里收到 40dp，换来「轻轻一甩也认」。 */
        const val DEFAULT_SWIPE_UP_DP = 40f

        /** 上滑最长耗时：超过这个时长当作慢速拖动缩放，不判上滑。 */
        const val DEFAULT_SWIPE_UP_MAX_MS = 600L

        fun slopOf(configuration: ViewConfiguration): Float =
            configuration.scaledTouchSlop.toFloat()

        fun doubleTapOf(configuration: ViewConfiguration): Long =
            ViewConfiguration.getDoubleTapTimeout().toLong()
    }
}
