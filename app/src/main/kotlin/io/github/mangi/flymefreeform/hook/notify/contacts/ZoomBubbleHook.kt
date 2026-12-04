package io.github.mangi.flymefreeform.hook.notify.contacts

import android.view.View
import android.view.WindowManager
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import android.util.Log

/**
 * 抓「小窗被最小化成侧边小气泡」这件事。
 *
 * 这条路为什么不走系统 API：`IOplusActivityTaskManager.getFlexibleMinimizedTaskId()` 在 C17 上
 * 真机一直返回 -1（小气泡还在屏幕上时也一样），`getMinimizedBounds()` 返回 null，
 * `FlexibleController` 则一个回调都不发 —— 平台侧没有可用的信号。
 *
 * 但小气泡本身是 SystemUI 自己加的一个窗口：`dumpsys window` 里能看到
 * `OplusOSZoomFloatHandleView#<taskId>`。所以直接 hook `WindowManagerGlobal.addView/removeView`，
 * 看到这个标题就知道「某个任务被最小化成了气泡」，拿标题里的 taskId 和条子的 taskId 对比即可。
 */
internal class ZoomBubbleHook(
    private val module: XposedModule,
    private val controller: ContactBarController,
) {
    fun install(classLoader: ClassLoader) {
        var count = 0
        TARGETS.forEach { name ->
            val clazz = runCatching { classLoader.loadClass(name) }.getOrNull() ?: return@forEach
            clazz.declaredMethods
                .filter { it.name == "addView" || it.name == "removeView" }
                .forEach { method ->
                    runCatching {
                        module.hook(method)
                            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                            .setId("flymefreeform.zoombubble." + method.name + "." + method.parameterTypes.size)
                            .intercept { chain ->
                                val result = chain.proceed()
                                runCatching { after(method.name, chain.args) }
                                result
                            }
                        count++
                    }.onFailure {
                        if (failures < 3) {
                            failures++
                            module.log(Log.WARN, TAG, "ZOOM_BUBBLE_HOOK_FAILED_" + method.name, it)
                        }
                    }
                }
        }
        module.log(Log.INFO, TAG, "ZOOM_BUBBLE_HOOKED_n$count", null)
    }

    private var failures = 0

    private fun after(name: String, args: List<Any?>) {
        val view = args.firstOrNull() as? View ?: return
        val params = args.getOrNull(1) as? WindowManager.LayoutParams
        val title = params?.title?.toString().orEmpty()
        val className = view.javaClass.name
        if (!title.contains(PREFIX) && !className.contains("ZoomFloat")) return
        val taskId = TASK_ID.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -1
        module.log(Log.INFO, TAG, "ZOOM_BUBBLE_" + name + "_t" + taskId + "_" + title, null)
        if (taskId < 0) return
        controller.onZoomBubble(taskId, name == "addView")
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val PREFIX = "OplusOSZoomFloatHandleView"
        val TASK_ID = Regex("#(\\d+)")
        val TARGETS =
            listOf(
                "android.view.WindowManagerGlobal",
                "android.view.WindowManagerImpl",
            )
    }
}
