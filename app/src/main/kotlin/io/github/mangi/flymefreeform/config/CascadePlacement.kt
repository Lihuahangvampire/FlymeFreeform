package io.github.mangi.flymefreeform.config

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * @author bomo 小窗叠放自动错开（P4-E）。
 *
 * ## 为什么需要
 * ColorOS 的布局策略只处理**横向**让位：数量上限调到 3 个以上时，新小窗的顶边常常落在
 * 和已有小窗一模一样的高度上，看起来就是「全叠在一处」。这里在系统算完位置之后补一次
 * **纵向**错开 —— 只挪 top，宽高与缩放一个像素都不动。
 *
 * ## 规则
 * ```
 * step = 窗口可见高度的 12%（夹在 60~240 px）
 * 先往下试：最多 12 步，每步挪一个 step
 *     有「横向和本窗重叠」的小窗，其 top 与当前 top 差 < step/2 → 继续挪
 *     否则停下
 * 往下已到 topMax 还没躲开 → 改成往上试同样规则（ColorOS 17 的小窗本身就接近满高，
 *     往往只剩上面那点余量可用）
 * 上下都没位置（顶到状态栏 / 底部放不下）→ 整体放弃，保持原样
 * ```
 *
 * ## 边界
 * 纯计算、不碰 `android.graphics.Rect`（单测里没有 framework 实现），由调用方把矩形
 * 转成 [Span]。返回 `null` 一律表示「不要动」，这与「算出同样的 top」是两回事。
 */
internal object CascadePlacement {

    /** 每次错开占窗口可见高度的比例。 */
    const val STEP_RATIO = 0.12f

    /** 单步像素下限 / 上限：太小像没挪，太大一屏放不下几个。 */
    const val STEP_MIN_PX = 60
    const val STEP_MAX_PX = 240

    /** 最多试几次：再多就说明屏上已经挤满了，继续挪只会把自己挪出屏幕。 */
    const val MAX_TRIES = 12

    /** 参与判定的矩形（设备像素；`right` / `bottom` 不含）。 */
    internal data class Span(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /**
     * 算出应该挪到哪个 top。
     *
     * @param top 系统算出来的顶边
     * @param visibleHeight 小窗**看得见**的高度（布局高度 × scale）
     * @param visibleWidth 小窗**看得见**的宽度（同上）
     * @param others 现有小窗的矩形（布局坐标系，和 [top] 同一坐标系）
     * @param topMin 允许的最高位置（通常是 `max(窗口区 top, 状态栏 bottom)`）
     * @param topMax 允许的最低位置（`bottom - visibleHeight`，底部放得下的极限）
     * @return 新 top；不需要挪或挪不动时返回 `null`
     */
    fun cascadedTop(
        top: Int,
        visibleHeight: Int,
        visibleWidth: Int,
        left: Int,
        others: List<Span>,
        topMin: Int,
        topMax: Int,
        stepPx: Int = step(visibleHeight),
    ): Int? {
        if (visibleHeight <= 0 || visibleWidth <= 0) return null
        if (topMax < topMin) return null
        val step = stepPx.coerceAtLeast(STEP_MIN_PX)
        val right = left + visibleWidth
        // 只跟「横向确实重叠」的小窗比纵向：左右分开摆的两个窗在同一高度完全正常。
        val overlapping =
            others.filter { other ->
                other.right > other.left &&
                    other.bottom > other.top &&
                    left < other.right &&
                    right > other.left
            }
        if (overlapping.isEmpty()) return null
        // 余量不足一个步长就按余量走（ColorOS 17 的小窗本身接近满高，往往只剩一两百像素）。
        val next =
            stepFor(step, topMax - top)
                ?.let { searchDirection(top, it, topMin, topMax, overlapping) }
                ?: stepFor(step, top - topMin)
                    ?.let { searchDirection(top, -it, topMin, topMax, overlapping) }
                ?: return null
        return next.takeIf { it != top }
    }

    /** 这个方向能走多长：余量不够最小步长就不走。 */
    private fun stepFor(base: Int, room: Int): Int? =
        if (room < STEP_MIN_PX) null else minOf(base, room)

    /**
     * 沿一个方向逐级找第一个不冲突的 top；越界或试满 [MAX_TRIES] 就返回 null。
     *
     * 容差跟着**实际步长**走：余量只有 100 px 时，「错开 100」已经在视觉上分开了，
     * 不该再拿 240 px 步长的半个容差（120）把它判成没分开。
     */
    private fun searchDirection(
        origin: Int,
        step: Int,
        topMin: Int,
        topMax: Int,
        overlapping: List<Span>,
    ): Int? {
        val tolerance = max(1, abs(step) / 2)
        var candidate = origin
        var tries = 0
        while (tries < MAX_TRIES) {
            if (overlapping.none { abs(it.top - candidate) < tolerance }) {
                return candidate.takeIf { it != origin }
            }
            candidate += step
            if (candidate > topMax || candidate < topMin) return null
            tries++
        }
        return null
    }

    /** 单步像素：按比例算完再夹到上下限。 */
    fun step(visibleHeight: Int): Int =
        (visibleHeight * STEP_RATIO).roundToInt().coerceIn(STEP_MIN_PX, STEP_MAX_PX)

    /**
     * 错开是否应当生效：**小窗大类总闸开着**、且用户把上限设成了 2 个以上。
     *
     * 没有单独开关是刻意的：错开只对「同时存在多个小窗」有意义，上限是 0（跟随系统）
     * 或 1（一次只一个小窗）时它本来就不该介入；想关掉错开，把上限调回 1 即可。
     */
    fun isActive(categoryEnabled: Boolean, maxWindows: Int): Boolean =
        categoryEnabled && maxWindows >= 2
}
