package io.github.mangi.flymefreeform.hook.zoom

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.OemReflect

/**
 * @author bomo 长按静音的回收事件源（`WindowMuteEvents` 的两个投递方）。
 *
 * 静音靠事件回收，不轮询；系统里「窗口没了」有两条独立路径，都得接：
 *
 * 1. `Task#removeImmediately / removeIfPossible`：任务被划掉、被杀、被系统清理时直接从
 *    任务栈消失，不走浮动退场。漏了这条就会留成永久静音。
 * 2. `FlexibleTaskController#exitFlexibleTaskWindowInnerLocked(strategy)`：所有浮动退场
 *    （回后台、被替换关闭、收成贴边浮标）都经过这里。退场当时分不出是「关掉」还是
 *    「收成浮标」，所以只投一个「退场了」事件，由订阅方延迟复核浮标列表——ColorOS 17
 *    收贴边交来的策略类并不是浮动策略类，靠类名判方向会把贴边误判成关闭。
 *
 * 两个钩子都只读参数、不改返回值：关掉开关时行为与不装完全一致。
 */
internal class WindowMuteHookInstaller(
    private val module: XposedModule,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {
    fun install(classLoader: ClassLoader) {
        val taskClass = runCatching { classLoader.loadClass(TASK_CLASS) }.getOrNull()
        if (taskClass == null) {
            logger(Log.WARN, "WINDOW_MUTE_TASK_UNAVAILABLE", null)
            return
        }
        var removal = 0
        for ((name, arity) in REMOVE_METHODS) {
            val method = OemReflect.method(taskClass, name, arity) ?: continue
            if (installRemoval(method)) removal++
        }
        if (removal == 0) {
            logger(Log.WARN, "WINDOW_MUTE_REMOVAL_UNAVAILABLE", null)
        }
        val exitInstalled = runCatching {
            val controllerClass = classLoader.loadClass(FLEXIBLE_TASK_CONTROLLER_CLASS)
            val method = OemReflect.method(controllerClass, "exitFlexibleTaskWindowInnerLocked", 1)
                ?: return@runCatching false
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.system.window_mute_exit")
                .intercept { chain ->
                    val strategy = runCatching { chain.getArg(0) }.getOrNull()
                    val taskId =
                        runCatching { OemReflect.taskIdOf(OemReflect.readField(strategy, "mTask")) }
                            .getOrDefault(-1)
                    val result = chain.proceed()
                    WindowMuteEvents.windowExited(taskId)
                    result
                }
            true
        }.getOrDefault(false)
        logger(
            Log.INFO,
            "WINDOW_MUTE_HOOKS_INSTALLED_rm$removal" + "_exit" + (if (exitInstalled) 1 else 0),
            null,
        )
    }

    private fun installRemoval(method: java.lang.reflect.Method): Boolean =
        runCatching {
            method.isAccessible = true
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.system.window_mute_removal_" + method.name + "_" + method.parameterCount)
                .intercept { chain ->
                    val result = chain.proceed()
                    WindowMuteEvents.windowClosed(
                        runCatching { OemReflect.taskIdOf(chain.thisObject) }.getOrDefault(-1),
                    )
                    result
                }
            true
        }.getOrElse { exception ->
            logger(Log.WARN, "WINDOW_MUTE_REMOVAL_HOOK_FAILED_" + method.name, exception)
            false
        }

    private companion object {
        const val TASK_CLASS = "com.android.server.wm.Task"
        const val FLEXIBLE_TASK_CONTROLLER_CLASS = "com.android.server.wm.FlexibleTaskController"

        /** 任务的移除入口；不同版本参数个数不同，都试一遍。 */
        val REMOVE_METHODS =
            listOf(
                "removeImmediately" to 0,
                "removeImmediately" to 1,
                "removeIfPossible" to 0,
            )
    }
}
