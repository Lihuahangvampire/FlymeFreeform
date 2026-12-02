/*
 * 角区浮层的窗口参数。
 *
 * 从 `ColorOsFreeformCoordinator` 抽出来的纯构造：只依赖 WindowManager 常量，
 * 不读设置、不碰状态。放在 `window/` 下，和几何 / 动效那些文件同一层。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.window

import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager

/**
 * @param focusable 面板里带输入框（搜索 / 键盘）时必须为 true。
 *
 * 非聚焦窗带 ALT 时位于输入法上方；聚焦面板必须去掉 `FLAG_NOT_FOCUSABLE`
 * （该 flag 在可聚焦窗口上表示「不弹出 IME」），否则搜索框无法唤起系统输入法。
 */
internal fun cornerOverlayParams(focusable: Boolean): WindowManager.LayoutParams {
    val inputFlags =
        if (focusable) {
            0
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
    return WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
            inputFlags,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.FILL
        layoutInDisplayCutoutMode =
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        setFitInsetsTypes(0)
        title = "FlymeFreeformCornerOverlay"
    }
}
