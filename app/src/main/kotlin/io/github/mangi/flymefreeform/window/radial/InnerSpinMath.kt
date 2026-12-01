package io.github.mangi.flymefreeform.window.radial

import kotlin.math.abs
import kotlin.math.round

/**
 * @author bomo 内圈悬停滚轮的纯几何 / 动画数学。
 *
 * 这一层刻意做成 **无状态**：不读 View 字段、不碰 Compose、不发动画，
 * 所有输入都走显式参数。目的是把「角度怎么算」和「状态怎么变」拆开——
 * 现在 [io.github.mangi.flymefreeform.window.CornerRadialOverlayView] 里的
 * `innerSpinStepDegrees` / `innerSpinWindowPosition` / `snapEasing` 等方法
 * 全部委托到这里，公式与之前逐位一致（顺序、取模方式、浮点常量都没动），
 * 这样后续把 `innerSpinVelocity` 那一堆状态整体搬成 `InnerSpinState` 时，
 * 几何部分已经是可单测的纯函数，不会跟着状态一起漂。
 */
internal object InnerSpinMath {
    /**
     * 滚轮档位角距（deg）：内圈多于可视窗口时用固定角距循环；
     * 不多于窗口时按实际数量均分整段弧。
     */
    fun stepDegrees(
        count: Int,
        maxSlots: Int,
        fixedStepDegrees: Float,
        spanDegrees: Float,
    ): Float =
        when {
            count > maxSlots -> fixedStepDegrees
            count > 0 -> spanDegrees / count
            else -> spanDegrees
        }

    /**
     * 应用 [k] 在滚轮窗口内的位置（度，落在 `[0, span)`）；窗口外返回 null。
     *
     * 首尾相接成环：`((k + 0.5) * step + offset) mod (N * step)`，
     * 滑动 offset 时一侧滑出、另一侧补齐，实现无缝循环。
     */
    fun windowPosition(
        k: Int,
        count: Int,
        angleOffset: Float,
        stepDegrees: Float,
        spanDegrees: Float,
    ): Float? {
        if (count <= 0) return null
        val ringLength = count * stepDegrees
        val raw = (k + 0.5f) * stepDegrees + angleOffset
        val wrapped = ((raw % ringLength) + ringLength) % ringLength
        return wrapped.takeIf { it < spanDegrees }
    }

    /** 窗口内位置 [position]（度）→ 实际显示角度（度，含左右侧基准）。 */
    fun displayAngle(
        position: Float,
        leftSide: Boolean,
        safeDegrees: Float,
    ): Float =
        if (leftSide) {
            -safeDegrees - position
        } else {
            -180f + safeDegrees + position
        }

    /** 把偏移规范化到 `[-ring/2, ring/2]`，避免长时间转动累积误差。 */
    fun normalizeOffset(
        offset: Float,
        count: Int,
        stepDegrees: Float,
    ): Float {
        if (count <= 0) return offset
        val ringLength = count * stepDegrees
        var normalized = ((offset % ringLength) + ringLength) % ringLength
        if (normalized > ringLength / 2f) normalized -= ringLength
        return normalized
    }

    /** 吸附短弹簧缓动（easeOutBack：快速到位 + 轻微回弹）。 */
    fun snapEasing(t: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val x = t - 1f
        return 1f + c3 * x * x * x + c1 * x * x
    }

    /** 立体感缩放：窗口正面（中间档位）放大，两端缩小。 */
    fun depthScale(
        ordinal: Int,
        count: Int,
        amplitude: Float,
    ): Float {
        if (count <= 1) return 1f
        val center = (count - 1) / 2f
        val distance = abs(ordinal - center) / center.coerceAtLeast(1f)
        return 1f + amplitude * (1f - distance)
    }

    /** 单帧阻尼：角速度乘以阻尼系数。 */
    fun decayedVelocity(
        velocity: Float,
        dampingPercent: Int,
    ): Float = velocity * (dampingPercent / 100f)

    /** 惯性停止后要吸附到的最近档位角。 */
    fun snapTarget(
        offset: Float,
        stepDegrees: Float,
    ): Float = round(offset / stepDegrees) * stepDegrees
}
