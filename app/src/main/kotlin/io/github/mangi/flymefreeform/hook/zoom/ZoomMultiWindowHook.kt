package io.github.mangi.flymefreeform.hook.zoom

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.util.concurrent.atomic.AtomicInteger

/**
 * 小窗多开：掐掉 ColorOS 16「新窗入栈时把其它小窗全部退场」的那一步。
 *
 * ## 反编译结论（`oplus-services.jar`，本机 C16 拉包 jadx 可得）
 *
 * `OplusZoomWindowManagerService#enterZoomWindow(...)` 在把新 task 挂进 zoom root task 之后
 * 必调一次 `moveAllZoomTaskToBack(rootTask)`：
 *
 * ```
 * task.reparent(rootTask, Integer.MAX_VALUE);
 * moveAllZoomTaskToBack(rootTask);          // ← 逐个 exitZoomWindow(reason=6)
 * ```
 *
 * 也就是说「只能有一个小窗」不是数量 getter 在卡，而是这条「剩下的一律退场」的清理。
 * 柔性任务（windowingMode 100，例如 Via 浏览器）不走这条，所以只有它能与别的小窗并存。
 *
 * ## 只改哪里
 *
 * 只钩 `moveAllZoomTaskToBack(Task)`，条件满足时直接返回；其它入口（用户主动关窗、
 * 退到桌面、锁屏）走的是 `exitZoomWindow`，一概不动，避免把正常退场也堵掉。
 *
 * ## 生效条件
 *
 * 小窗总闸开 **且**「同时最多小窗数 ≥ 2」。选「跟随系统 / 1 个」时保持原厂单窗行为。
 */
internal class ZoomMultiWindowHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private val reported = AtomicInteger()

    fun install(classLoader: ClassLoader) {
        val service = runCatching { classLoader.loadClass(SERVICE_CLASS) }.getOrNull()
        if (service == null) {
            module.log(Log.WARN, TAG, "ZOOM_MULTI_NO_CLASS", null)
            return
        }
        val target = service.declaredMethods.firstOrNull { method ->
            method.name == MOVE_METHOD && method.parameterCount == 1
        } ?: run {
            module.log(Log.WARN, TAG, "ZOOM_MULTI_NO_METHOD", null)
            return
        }
        runCatching {
            target.isAccessible = true
            module
                .hook(target)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.zoom.multi.move_all_back")
                .intercept { chain ->
                    if (!multiEnabled()) return@intercept chain.proceed()
                    // 只有「新窗入栈」这条带 rootTask 的调用要放过；`hideZoomWindow` 走的是
                    // `moveAllZoomTaskToBack(null)`，那是退到桌面/锁屏时收全部小窗，必须原样执行。
                    if (chain.args.firstOrNull() == null) return@intercept chain.proceed()
                    if (reported.getAndIncrement() == 0) {
                        module.log(Log.INFO, TAG, "ZOOM_MULTI_SUPPRESSED_MOVE_ALL_BACK", null)
                    }
                    null
                }
            module.log(Log.INFO, TAG, "ZOOM_MULTI_INSTALLED_1", null)
        }.onFailure { module.log(Log.WARN, TAG, "ZOOM_MULTI_HOOK_FAILED", it) }
    }

    private fun multiEnabled(): Boolean {
        val settings = configuration.snapshot
        return settings.categoryZoomEnabled && settings.zoomMaxWindows >= 2
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val SERVICE_CLASS = "com.android.server.wm.OplusZoomWindowManagerService"
        const val MOVE_METHOD = "moveAllZoomTaskToBack"
    }
}
