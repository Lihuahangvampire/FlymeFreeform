package io.github.mangi.flymefreeform.config

/**
 * @author bomo 迷你浮窗（框架 mini 窗）的停靠排布。
 *
 * 原厂在「多窗」机型上走 `getDefaultMulitMiniRect`，只有右上角一个位置 + 重叠时 25px 微移，
 * 于是几扇窗会叠在一起；而单窗机型走的 `getDefaultMiniRect` 才是「从右往左、排满换行」。
 * 我们统一按后者的语义算，位置算完仍交回原厂动画与状态机（见 hook/zoom/MiniDockHook）。
 *
 * 纯函数、不碰 `android.graphics.Rect`，方便单测（unit test 里 Rect 是未实现的桩）。
 */
internal object MiniDockLayout {

    /** 与 android.graphics.Rect 同构的矩形，坐标一律是**可见坐标**（已乘 scale）。 */
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top

        /** 两框是否相交（留 gap 间距）。 */
        fun intersectsGap(other: Box, gap: Int): Boolean =
            left < other.right + gap &&
                right > other.left - gap &&
                top < other.bottom + gap &&
                bottom > other.top - gap
    }

    data class Metrics(
        val screenWidth: Int,
        val screenHeight: Int,
        /** 左右安全边距（原厂 `getLeftRightLimitInMini`）。 */
        val sideLimit: Int,
        /** 顶部安全边距（原厂 `getTopBottomLimitInMini`）。 */
        val topLimit: Int,
        /** 相邻迷你浮窗的间距。 */
        val gapPx: Int,
    )

    /**
     * 这扇窗是否**已经**停在迷你态（判据：当前可见宽等于原厂迷你宽）。
     *
     * 用来区分两种调用：「系统在给一扇已经在屏上的浮窗重算落点」与「这扇刚被收起来、要找空位」。
     * 前者必须原地不动 —— 否则它会把自己算进占位、把自己挤到下一格，
     * 用户看到的就是旧浮窗被整体挪走（2026-12-17 现场）。
     */
    fun isAlreadyDocked(visibleWidth: Int, miniWidth: Int): Boolean =
        miniWidth > 0 && kotlin.math.abs(visibleWidth - miniWidth) <= maxOf(4, miniWidth / 20)

    /**
     * 给一扇窗找落点：**从右上角开始，同一行从右往左排，排满换下一行**。
     *
     * @param anchor 该窗当前的 bounds（尺寸原样保留，只改左上角）
     * @param visibleWidth / visibleHeight 缩放后的可见尺寸，用来占格
     * @param occupied 已经停靠好的迷你浮窗（可见坐标）
     */
    fun dock(
        anchor: Box,
        visibleWidth: Int,
        visibleHeight: Int,
        occupied: List<Box>,
        metrics: Metrics,
    ): Box {
        val w = visibleWidth.coerceAtLeast(1)
        val h = visibleHeight.coerceAtLeast(1)
        val gap = metrics.gapPx.coerceAtLeast(0)
        val right = (metrics.screenWidth - metrics.sideLimit - w).coerceAtLeast(metrics.sideLimit)
        val bottomLimit = (metrics.screenHeight - metrics.sideLimit - h).coerceAtLeast(metrics.topLimit)
        val live = occupied.filter { it.width > 0 && it.height > 0 }

        var y = metrics.topLimit
        while (y <= bottomLimit) {
            var x = right
            while (x >= metrics.sideLimit) {
                val candidate = Box(x, y, x + w, y + h)
                if (live.none { it.intersectsGap(candidate, gap) }) {
                    return Box(x, y, x + anchor.width, y + anchor.height)
                }
                x -= (w + gap)
            }
            y += (h + gap)
        }
        // 一位难求（迷你窗太多/太大）：叠回右上角，交给原厂的分层去处理。
        return Box(right, metrics.topLimit, right + anchor.width, metrics.topLimit + anchor.height)
    }
}
