package io.github.mangi.flymefreeform.hook.zoom

import android.os.SystemClock
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Method

/**
 * ColorOS 游戏内「点击游戏画面自动收起小窗」（Quick Fold In Game）防重复触发。
 *
 * 小窗收成贴边浮标（exitTo=5）后，FlexibleTaskController 仍把任务留在 mFlexibleTasks 里
 * （state 仍是 1），而系统每次点击游戏页面都会再从 mFlexibleTasks 挑出「迷你/默认小窗」
 * 走一遍 ExitFlexibleTaskToFloatStrategy，于是已经变成浮标的任务又被收起一次——表现就是
 * 贴边浮标抽搐：先闪出小窗动画前半段，再缩回浮标。
 *
 * 修复只在系统自己的「这个任务是否还需要被收起」判定上补一个否定条件：
 * 任务已经在 FloatHandleController 的浮标列表里时，isNeedHideMultiFlexibleTask 返回 false。
 * 正常小窗首次被点游戏收起、多浮窗里真正还没收起的窗口，仍全部走系统原逻辑。
 */
internal class QuickFoldGuardHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private var lastSkipLogAt = 0L

    fun install(classLoader: ClassLoader) {
        val controllerClass =
            runCatching { classLoader.loadClass(CONTROLLER_CLASS) }.getOrNull()
        if (controllerClass == null) {
            module.log(Log.WARN, TAG, "QUICK_FOLD_GUARD_CONTROLLER_MISSING", null)
            return
        }
        val floatHandleClass =
            runCatching { classLoader.loadClass(FLOAT_HANDLE_CLASS) }.getOrNull()
        if (floatHandleClass == null) {
            module.log(Log.WARN, TAG, "QUICK_FOLD_GUARD_FLOAT_HANDLE_MISSING", null)
            return
        }
        val getInstance =
            OemReflect.method(floatHandleClass, "getInstance", 0)
                ?: run {
                    module.log(Log.WARN, TAG, "QUICK_FOLD_GUARD_GET_INSTANCE_MISSING", null)
                    return
                }
        val isInFloatingList =
            OemReflect.method(floatHandleClass, "isInFloatingList", 1)
                ?: run {
                    module.log(Log.WARN, TAG, "QUICK_FOLD_GUARD_IS_FLOATING_MISSING", null)
                    return
                }
        // ColorOS 17：独立成方法，直接改它的返回值最精准。
        val predicate = findMethodByName(controllerClass, "isNeedHideMultiFlexibleTask")
        if (predicate != null) {
            hookPredicate(predicate, getInstance, isInFloatingList)
            return
        }
        // ColorOS 16：这段判定内联在 hideMultiFlexibleTaskIfNeed 的匿名 Consumer 里。
        // 有就挂，没有就只留日志，保持系统原行为。
        val legacyLambda =
            controllerClass.declaredMethods.firstOrNull {
                it.name.startsWith("lambda\$hideMultiFlexibleTaskIfNeed\$") &&
                    it.parameterCount == 1 &&
                    it.returnType == Void.TYPE
            }
        if (legacyLambda != null) {
            hookLegacyLambda(legacyLambda, getInstance, isInFloatingList)
        } else {
            module.log(Log.WARN, TAG, "QUICK_FOLD_GUARD_TARGET_MISSING", null)
        }
    }

    private fun findMethodByName(controllerClass: Class<*>, name: String): Method? =
        controllerClass.declaredMethods.firstOrNull {
            it.name == name &&
                it.parameterCount == 1 &&
                it.returnType == Boolean::class.javaPrimitiveType
        }?.also { runCatching { it.isAccessible = true } }

    private fun hookPredicate(
        method: Method,
        getInstance: Method,
        isInFloatingList: Method,
    ) {
        runCatching {
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.system.quick_fold_guard")
                .intercept { chain ->
                    val task = chain.getArg(0)
                    if (shouldSkip(task, getInstance, isInFloatingList)) {
                        logSkip(task)
                        false
                    } else {
                        chain.proceed()
                    }
                }
        }.onSuccess {
            module.log(Log.INFO, TAG, "QUICK_FOLD_GUARD_INSTALLED_predicate", null)
        }.onFailure {
            module.log(Log.WARN, TAG, "QUICK_FOLD_GUARD_HOOK_FAILED_predicate", it)
        }
    }

    private fun hookLegacyLambda(
        method: Method,
        getInstance: Method,
        isInFloatingList: Method,
    ) {
        runCatching {
            method.isAccessible = true
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.system.quick_fold_guard_legacy")
                .intercept { chain ->
                    val task = chain.getArg(0)
                    if (shouldSkip(task, getInstance, isInFloatingList)) {
                        logSkip(task)
                        null
                    } else {
                        chain.proceed()
                    }
                }
        }.onSuccess {
            module.log(Log.INFO, TAG, "QUICK_FOLD_GUARD_INSTALLED_lambda", null)
        }.onFailure {
            module.log(Log.WARN, TAG, "QUICK_FOLD_GUARD_HOOK_FAILED_lambda", it)
        }
    }

    private fun shouldSkip(task: Any?, getInstance: Method, isInFloatingList: Method): Boolean {
        val active = configuration.isAvailable && configuration.snapshot.enabled
        val taskId = OemReflect.readInt(task, "mTaskId", -1)
        return QuickFoldGuardPolicy.shouldSkipHide(active, taskId) { id ->
            val handle = runCatching { getInstance.invoke(null) }.getOrNull()
            if (handle == null) {
                false
            } else {
                runCatching { isInFloatingList.invoke(handle, id) as? Boolean ?: false }
                    .getOrDefault(false)
            }
        }
    }

    private fun logSkip(task: Any?) {
        val now = SystemClock.uptimeMillis()
        if (now - lastSkipLogAt < SKIP_LOG_INTERVAL_MS) return
        lastSkipLogAt = now
        val taskId = OemReflect.readInt(task, "mTaskId", -1)
        module.log(Log.INFO, TAG, "QUICK_FOLD_GUARD_SKIP_FLOATING_task_$taskId", null)
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val CONTROLLER_CLASS = "com.android.server.wm.FlexibleTaskController"
        const val FLOAT_HANDLE_CLASS = "com.android.server.wm.FloatHandleController"
        const val SKIP_LOG_INTERVAL_MS = 1000L
    }
}

/** 只做纯判断，方便单测锁定「哪些情况允许拦、哪些必须放行」。 */
internal object QuickFoldGuardPolicy {
    fun shouldSkipHide(
        active: Boolean,
        taskId: Int,
        inFloatingList: (Int) -> Boolean,
    ): Boolean = active && taskId > 0 && inFloatingList(taskId)
}