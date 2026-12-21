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
 * step = 用户设定的错开幅度（p4.13 起可调，默认可见高度的 12%，夹在 60~240 px）
 * 锚点 = 横向和本窗重叠的那些窗里最靠下的 top
 * 从锚点往下放一整档（锚点 + step）
 *     该位置与任何已占用的 top 相差不足一整档 → 继续往下，直到差够一整档
 * 往下放到 topMax 还不行 → 改成从锚点往上同样规则（ColorOS 17 的小窗本身就接近满高，
 *     往往只剩上面那点余量可用）
 * 上下都没位置（顶到状态栏 / 底部放不下）→ 整体放弃，保持原样
 * ```
 *
 * ## 为什么锚点是邻居而不是系统给的 top（p4.14 真机教训）
 * `avoidOverlappingAreas` 传进来的 `others` 里**只有一个窗**——就是系统要避让的那一个邻居，
 * 而系统给本窗的 `top` 恰好是「邻居 top + 96px」（原厂自己的级联间距）。若拿 `top` 当起点
 * 再补一整档，每扇窗都会多偏 96px，链式累积成 462→646→923→1019，最后一扇越界后又往上
 * 找空位，直接叠回到第二扇身上。锚在邻居 top 上才是每扇都整整齐齐差一档。
 *
 * ## 边界
 * 纯计算、不碰 `android.graphics.Rect`（单测里没有 framework 实现），由调用方把矩形
 * 转成 [Span]。返回 `null` 一律表示「不要动」，这与「算出同样的 top」是两回事。
 */
internal object CascadePlacement {

    /** 每次错开占窗口可见高度的比例。 */
    const val STEP_RATIO = 0.12f

    /** 参考密度（640dpi=4x）与单步下限 / 上限：按 dp 定义，运行时再乘当前显示密度。 */
    const val REFERENCE_DENSITY = 4f
    const val STEP_MIN_DP = 15f
    const val STEP_MAX_DP = 60f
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
        density: Float = REFERENCE_DENSITY,
        stepPx: Int = step(visibleHeight, density),
    ): Int? {
        if (visibleHeight <= 0 || visibleWidth <= 0) return null
        if (topMax < topMin) return null
        val safeDensity = density.takeIf { it.isFinite() && it > 0f } ?: REFERENCE_DENSITY
        val minPx = (STEP_MIN_DP * safeDensity).roundToInt().coerceAtLeast(1)
        val step = stepPx.coerceAtLeast(minPx)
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
        // 链式锚点：只跟邻居里最靠下的那个比，天然每扇都比上一扇低一整档。
        val anchor = overlapping.maxOf { it.top }
        // 余量不足一个步长就按余量走（ColorOS 17 的小窗本身接近满高，往往只剩一两百像素）。
        val next =
            stepFor(step, topMax - anchor, minPx)
                ?.let { searchDirection(anchor, it, topMin, topMax, overlapping) }
                ?: stepFor(step, anchor - topMin, minPx)
                    ?.let { searchDirection(anchor, -it, topMin, topMax, overlapping) }
                ?: return null
        return next.takeIf { it != top }
    }

    /** 这个方向能走多长：余量不够最小步长就不走。 */
    private fun stepFor(base: Int, room: Int, minPx: Int): Int? =
        if (room < minPx) null else minOf(base, room)

    /**
     * 从锚点出发，沿一个方向找第一个和其它窗至少差一整档的 top；
     * 越界或试满 [MAX_TRIES] 就返回 null。
     *
     * 容差 = 一个完整步长（不是半个）。原因：原厂自己就会把新窗往下让 96px，
     * 若容差取 `step/2`，当目标步长 184px 时 `96 < 92` 不成立，会把「原厂那 96px」
     * 误判成「已经错开了」，于是这扇窗一动不动 —— p4.13 真机四扇只差 96px 就是这个坑。
     * 取整步长后，凡是「间距不足一档」的都算冲突，继续往下挪到整档。
     *
     * 第一个候选是 `anchor + step`（不是锚点本身）：锚点那扇窗一定占着，跳过去才走一步。
     */
    private fun searchDirection(
        anchor: Int,
        step: Int,
        topMin: Int,
        topMax: Int,
        overlapping: List<Span>,
    ): Int? {
        val tolerance = max(1, abs(step))
        var candidate = anchor + step
        var tries = 0
        while (tries < MAX_TRIES) {
            if (candidate in topMin..topMax &&
                overlapping.none { abs(it.top - candidate) < tolerance }
            ) {
                return candidate.takeIf { it != anchor }
            }
            candidate += step
            if (candidate > topMax || candidate < topMin) return null
            tries++
        }
        return null
    }

    /** 单步像素：按比例算完，再夹到按当前 density 折算的 15dp~60dp。 */
    fun step(visibleHeight: Int, density: Float = REFERENCE_DENSITY): Int {
        val safeDensity = density.takeIf { it.isFinite() && it > 0f } ?: REFERENCE_DENSITY
        val minPx = (STEP_MIN_DP * safeDensity).roundToInt().coerceAtLeast(1)
        val maxPx = (STEP_MAX_DP * safeDensity).roundToInt().coerceAtLeast(minPx)
        return (visibleHeight * STEP_RATIO).roundToInt().coerceIn(minPx, maxPx)
    }

    /**
     * 错开是否应当生效：**小窗大类总闸开着**、且用户把上限设成了 2 个以上。
     *
     * 没有单独开关是刻意的：错开只对「同时存在多个小窗」有意义，上限是 0（跟随系统）
     * 或 1（一次只一个小窗）时它本来就不该介入；想关掉错开，把上限调回 1 即可。
     */
    fun isActive(categoryEnabled: Boolean, maxWindows: Int): Boolean =
        categoryEnabled && maxWindows >= 2
}
