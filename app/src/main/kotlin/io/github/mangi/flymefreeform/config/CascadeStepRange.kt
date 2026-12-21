package io.github.mangi.flymefreeform.config

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * @author bomo P4-E2 叠放错开幅度的可调量程。
 *
 * ## 为什么量程要跟着屏幕和小窗数量变
 *
 * 小窗几乎占满屏高（本机可见高 517dp / 屏高 792dp，density 640dpi=4.0），纵向能拿来错开的
 * 余量只有 140dp。这个余量是「屏幕」和「小窗数量」的函数：
 *
 * ```
 * 每档步长上限 = 可错开余量 / (数量 - 1)
 * ```
 *
 * 2 扇时有富余，10 扇时只剩十几 dp —— 所以固定值一定有一头不对，必须按数量分档。
 *
 * ## 单位：dp
 *
 * 全程用 dp 计算，两边单位一致才不会出现「设置页写 62dp、钩子里当成 62px」这种错位：
 * - 设置页直接用 `Resources.getSystem().displayMetrics.heightPixels / density` 估屏高；
 * - 钩子里有真实测量值（可见高、首窗顶边、可用底边），先除 density 再进同一个函数。
 *
 * 设置页拿不到「这扇小窗到底多大」，所以用本机实测比例推（[WINDOW_VISIBLE_RATIO] 等，
 * 都是 1440×3168 上量出来的，ColorOS 小窗比例固定）；钩子侧会用真实值再夹一次，
 * 因此设置页只是显示口径，最终不会越界。
 */
internal object CascadeStepRange {

    /** 单步下限：24dp，再小就看不出是两扇窗。 */
    const val MIN_STEP_DP = 24

    /** 推荐值：可见高的 12%（本机 62dp / 248px，即 p4.12 验过的那个幅度）。 */
    const val RECOMMEND_RATIO = 0.12f

    /** 硬上限：可见高的 25%，再大就只剩一条边露出来。 */
    const val MAX_RATIO = 0.25f

    /** 小窗可见高 / 屏高（1440×3168 参考机 2069/3168）。 */
    const val WINDOW_VISIBLE_RATIO = 0.653f

    /** 小窗可见宽 / 屏宽（参考机 1164/1440 ≈ 0.808）。 */
    const val WINDOW_WIDTH_RATIO = 0.808f

    /** 小窗可见宽高比：两代 ColorOS 小屏实测都约 0.5627。 */
    const val WINDOW_ASPECT_RATIO = 0.5627f

    /** 首扇小窗顶边 / 屏高（本机 366/3168）。 */
    const val WINDOW_TOP_RATIO = 0.1155f

    /** 可用底边 / 屏高（本机 2992/3168）。 */
    const val BOTTOM_RATIO = 0.9445f

    /** 可调量程（dp）。 */
    data class Range(val min: Int, val max: Int, val recommended: Int) {
        val span: Int get() = max - min
    }

    /**
     * 按真实几何算量程（钩子侧用）。
     *
     * @param visibleHeightDp 小窗**看得见**的高度
     * @param topBaseDp 第一扇小窗的顶边（系统的自然落点）
     * @param topMaxDp 允许的最低顶边（`可用底边 - 可见高`）
     * @param windowCount 同时最多小窗数
     */
    fun of(visibleHeightDp: Int, topBaseDp: Int, topMaxDp: Int, windowCount: Int): Range {
        val room = (topMaxDp - topBaseDp).coerceAtLeast(0)
        val perCount = if (windowCount >= 2) room / (windowCount - 1) else room
        val hardMax = maxOf(MIN_STEP_DP, (visibleHeightDp * MAX_RATIO).roundToInt())
        val max = perCount.coerceIn(MIN_STEP_DP, hardMax)
        val recommended =
            (visibleHeightDp * RECOMMEND_RATIO).roundToInt().coerceIn(MIN_STEP_DP, max)
        return Range(MIN_STEP_DP, max, recommended)
    }

    /** 按屏高、屏宽估算；有屏宽时用「宽度比例 ÷ 固定窗宽高比」推可见高，适配不同分辨率。 */
    fun estimate(displayHeightDp: Int, windowCount: Int, displayWidthDp: Int = 0): Range {
        if (displayHeightDp <= 0) return Range(MIN_STEP_DP, MIN_STEP_DP, MIN_STEP_DP)
        val visible = visibleHeightDp(displayHeightDp, displayWidthDp)
        val topBase = (displayHeightDp * WINDOW_TOP_RATIO).roundToInt()
        val topMax = (displayHeightDp * BOTTOM_RATIO).roundToInt() - visible
        return of(visible, topBase, topMax, windowCount)
    }

    /** 没有屏宽时退回参考机高度比；有屏宽时按实际宽度和固定宽高比换算。 */
    private fun visibleHeightDp(displayHeightDp: Int, displayWidthDp: Int): Int =
        if (displayWidthDp > 0) {
            (displayWidthDp * WINDOW_WIDTH_RATIO / WINDOW_ASPECT_RATIO).roundToInt()
        } else {
            (displayHeightDp * WINDOW_VISIBLE_RATIO).roundToInt()
        }

    /**
     * 屏高对应的「推荐同时开几个」：让推荐步长还放得下的最大数量。
     *
     * 本机余量 140dp、推荐步长 62dp → `140/62+1 = 3`，即 2～3 扇都能用最舒服的幅度；
     * 从第 4 扇起量程被余量压下来，推荐值只能跟着变小。
     */
    fun recommendedCount(displayHeightDp: Int, displayWidthDp: Int = 0): Int {
        if (displayHeightDp <= 0) return 2
        val visible = visibleHeightDp(displayHeightDp, displayWidthDp)
        val topBase = (displayHeightDp * WINDOW_TOP_RATIO).roundToInt()
        val topMax = (displayHeightDp * BOTTOM_RATIO).roundToInt() - visible
        val room = (topMax - topBase).coerceAtLeast(0)
        val base = maxOf(MIN_STEP_DP, (visible * RECOMMEND_RATIO).roundToInt())
        return (room / base + 1).coerceIn(2, 12)
    }

    /** 吸附半径：量程的 3%，至少 1dp。 */    fun snapTolerance(range: Range): Int = maxOf(1, range.span / 33)

    /**
     * 用户设置值 → 实际步长。
     *
     * `0` 表示「跟随推荐」；超出量程夹取；离推荐点足够近就吸附过去，
     * 这样拖动时中间那个推荐点会有一点点「粘」，不至于手一抖就错过。
     */
    fun resolve(stepDp: Int, range: Range): Int {
        if (stepDp <= 0) return range.recommended
        val clamped = stepDp.coerceIn(range.min, range.max)
        return if (abs(clamped - range.recommended) <= snapTolerance(range)) {
            range.recommended
        } else {
            clamped
        }
    }
}
