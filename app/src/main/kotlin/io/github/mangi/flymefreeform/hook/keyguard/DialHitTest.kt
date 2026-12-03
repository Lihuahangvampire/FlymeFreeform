/*
 * 锁屏数字键盘的命中几何（纯计算，可以单测）。
 *
 * 单独成文件的理由和 `CascadePlacement` 一样：这段判定错一点，表现就是「滑动输入时灵时不灵」，
 * 而在真机上摸不出到底是几何算错还是事件没收到。把它抽成纯函数，单测直接钉住。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.hook.keyguard

import io.github.mangi.flymefreeform.config.ModulePreferences
import kotlin.math.abs
import kotlin.math.min

internal object DialHitTest {

    /**
     * `x/y`（相对键左上角）是否落在**换格命中区**：键中心、直径为键宽 2/3 的圆内。
     *
     * 起滑位置不受此限制（整块数字键都能起滑），只有「滑到下一个键」时才要求进中心圈，
     * 否则手指擦到邻键边缘就会直接输入，手感是「范围太大」。
     *
     * 拿不到尺寸（0）时返回 true：退回「命中即换格」，宁可灵敏也别整个失效。
     */
    fun inCenterZone(
        width: Int,
        height: Int,
        x: Float,
        y: Float,
        diameterScale: Float = ModulePreferences.KEYGUARD_HIT_DIAMETER_SCALE,
    ): Boolean {
        if (width <= 0 || height <= 0) return true
        val radius = min(width, height) * diameterScale / 2f
        val dx = x - width / 2f
        val dy = y - height / 2f
        return dx * dx + dy * dy <= radius * radius
    }

    /**
     * 手指几乎没动（长按时的细微抖动）就算 true。
     *
     * 原厂按压光效会让按键缩放、屏幕矩形跟着变；这时若还按像素做命中，手指没动也会「滑到
     * 别的键」，表现成「长按一直连续输入」。
     */
    fun isJitter(downRawX: Float, downRawY: Float, rawX: Float, rawY: Float, slop: Float): Boolean {
        val dx = rawX - downRawX
        val dy = rawY - downRawY
        return dx * dx + dy * dy < slop * slop
    }

    /** 两点横纵差是否都在一格之内（用来判断别处反射出来的圆心可不可信）。 */
    fun isGeometrySane(dx: Float, dy: Float, cellSize: Int): Boolean =
        cellSize > 0 && abs(dx) <= cellSize * 1.01f && abs(dy) <= cellSize * 1.01f
}
