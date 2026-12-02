package io.github.mangi.flymefreeform.hook.back

import io.github.mangi.flymefreeform.config.ModulePreferences
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

/**
 * @author bomo 侧滑扩展的判定：方向 → 动作、以及「算不算竖直」这两件事，纯数值、可单测。
 *
 * ## 为什么下拉要卡角度、上滑不卡
 *
 * 下拉是顺着手指自然回落，方向一斜就会累计纵向位移，把「更多」面板误触出来；
 * 上滑要先克服手腕内旋，本来就不容易触发，不需要再限制。
 *
 * ## 门槛为什么按「跟踪窗口」定
 *
 * 返回手势的 DOWN 落在边缘内滑之后，此时手指已经内滑了一段，剩下的位移看着比物理行程更「竖」。
 * 真机日志里一次斜划的整段角度是 29°、最近一段 17~19°，一路蹭到阈值才触发；收到 20°/15° 才挡得住。
 *
 * 等价条件：`|dx| <= |dy| * tan(20°)`，所以这里只做一次 atan2 比较，不维护预计算表。
 */
internal object SideSwipeMath {

    /** 整段位移允许的最大偏角（相对竖直方向）。 */
    const val MAX_DEGREES_FROM_VERTICAL = 20f

    /** 最近一小段走向允许的最大偏角，比整段更严 —— 防止「斜起手、后段转正」把角度洗白。 */
    const val MAX_RECENT_DEGREES_FROM_VERTICAL = 15f

    /**
     * 上滑方向的阈值系数：100dp 实际按 40dp 触发。
     *
     * 实测上滑时前面约 140px 行程模块收不到（DOWN 落在内滑之后），不折算就会显得「上滑特别费劲」。
     * 这只是补偿，不改变判定逻辑。
     */
    const val UPWARD_FACTOR = 0.4f

    private val MAX_RADIANS = MAX_DEGREES_FROM_VERTICAL * (PI.toFloat() / 180f)
    private val MAX_RECENT_RADIANS = MAX_RECENT_DEGREES_FROM_VERTICAL * (PI.toFloat() / 180f)

    /** 方向 → 动作。`deltaY` 为负是上滑，为正为下拉；两边都没过阈值返回 null。 */
    fun actionFor(mode: Int, deltaY: Float, thresholdPx: Float): SideSwipeAction? {
        val up = thresholdPx * UPWARD_FACTOR
        val formUp = mode == ModulePreferences.SIDE_SWIPE_MODE_FORM_UP
        return when {
            deltaY <= -up -> if (formUp) SideSwipeAction.ToggleForm else SideSwipeAction.OpenPanel
            deltaY >= thresholdPx -> if (formUp) SideSwipeAction.OpenPanel else SideSwipeAction.ToggleForm
            else -> null
        }
    }

    /** 整段位移是否仍算竖直方向；dy 为 0（纯横滑）一律不算。 */
    fun isVertical(dx: Float, dy: Float): Boolean = within(dx, dy, MAX_RADIANS)

    /** 最近一小段的走向是否仍算竖直方向。 */
    fun isRecentVertical(dx: Float, dy: Float): Boolean = within(dx, dy, MAX_RECENT_RADIANS)

    /**
     * 下拉动作是否允许放行。
     *
     * @param recentDy 最近一段的纵向位移；为 0 表示还没有可信的走向采样 —— 直接拒绝。
     *   原先「没采样就跳过这一关」的写法会让一次快速斜划在第一个越阈值的 MOVE 上过闸。
     */
    fun allowDownward(totalDx: Float, totalDy: Float, recentDx: Float, recentDy: Float): Boolean {
        if (recentDy == 0f) return false
        return isVertical(totalDx, totalDy) && isRecentVertical(recentDx, recentDy)
    }

    /** 位移与竖直方向的夹角（度），诊断用。 */
    fun degreesFromVertical(dx: Float, dy: Float): Int {
        if (abs(dy) <= 0f && abs(dx) <= 0f) return 0
        return Math.toDegrees(atan2(abs(dx), abs(dy)).toDouble()).toInt()
    }

    private fun within(dx: Float, dy: Float, limit: Float): Boolean {
        if (abs(dy) <= 0f) return false
        return atan2(abs(dx), abs(dy)) <= limit
    }
}
