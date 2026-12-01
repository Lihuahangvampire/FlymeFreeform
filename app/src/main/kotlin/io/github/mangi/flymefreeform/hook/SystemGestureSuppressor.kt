package io.github.mangi.flymefreeform.hook

import android.util.Log
import android.view.MotionEvent
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule

/**
 * @author bomo 让「从角落斜滑」不再被系统手势接走。
 *
 * 背景（ColorOS 17 实测）：角落斜滑时扇形照常呼出，但系统同时把整屏缩成最近任务/回到桌面。
 * 原因是系统手势的入口 `com.android.server.wm.SystemGesturesPointerEventListener` 是 WMS 自己的
 * 指针监听器 —— 它既不受 `pilferPointers()` 影响（抢的只是我们那条 monitor 通道的投递），
 * 也不吃 `updateInvalidRegion()` 挖出来的那块洞，于是两条链路并行跑。
 *
 * 做法：在它的 `onPointerEvent` 入口，把「落在角落热区里的那次按下」这整条流吞掉。
 * 它拿不到 DOWN 就记不下起点，后续 MOVE/UP 不会触发任何系统手势；扇形走的是模块自己的
 * gesture monitor，不经过这里，所以不受影响。
 *
 * 取舍（必须写清楚，避免以后被当成 bug 修）：
 * - 热区内「纯垂直上滑回桌面」让给模块，系统不再响应。热区大小由用户设置控制，可缩小。
 * - 第二根手指按下后仍继续吞，直到整条流结束（半吞会让监听器出现「没有 DOWN 的 POINTER_DOWN」）。
 * - 热区判定不在本类内部算，统一问 [CornerSuppressionProbe]（协调器绑定），避免口径漂移。
 */
internal class SystemGestureSuppressor(
    private val module: XposedModule,
) {
    @Volatile
    private var suppressing = false

    fun install(classLoader: ClassLoader) {
        val target =
            runCatching { classLoader.loadClass(CLASS_NAME) }.getOrNull()
                ?: run {
                    module.log(Log.WARN, TAG, "SYSTEM_GESTURE_SUPPRESS_TARGET_MISSING", null)
                    return
                }
        val method =
            target.declaredMethods.firstOrNull { candidate ->
                candidate.name == "onPointerEvent" &&
                    candidate.parameterCount == 1 &&
                    candidate.parameterTypes[0] == MotionEvent::class.java
            } ?: run {
                module.log(Log.WARN, TAG, "SYSTEM_GESTURE_SUPPRESS_METHOD_MISSING", null)
                return
            }
        method.isAccessible = true
        module
            .hook(method)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .setId("flymefreeform.system.gesture_suppress")
            .intercept { chain ->
                val event = chain.getArg(0) as? MotionEvent ?: return@intercept chain.proceed()
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        suppressing = isSingleFinger(event) && CornerSuppressionProbe.isInCorner(event.x, event.y)
                        if (suppressing) {
                            module.log(Log.INFO, TAG, "CORNER_POINTER_SUPPRESSED", null)
                            return@intercept null
                        }
                    }
                    MotionEvent.ACTION_MOVE -> if (suppressing) return@intercept null
                    MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP ->
                        if (suppressing) return@intercept null
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        if (suppressing) {
                            suppressing = false
                            return@intercept null
                        }
                    else -> Unit
                }
                chain.proceed()
            }
        module.log(Log.INFO, TAG, "SYSTEM_GESTURE_SUPPRESS_INSTALLED", null)
    }

    /** 只抑制单指触摸；鼠标、手写笔、多指一律原样放行。 */
    private fun isSingleFinger(event: MotionEvent): Boolean =
        event.pointerCount == 1 && event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER

    private companion object {
        const val TAG = "FlymeFreeform"

        /** Android 12 起该类固定在 wm 包；ColorOS 17 沿用此名。 */
        const val CLASS_NAME = "com.android.server.wm.SystemGesturesPointerEventListener"
    }
}
