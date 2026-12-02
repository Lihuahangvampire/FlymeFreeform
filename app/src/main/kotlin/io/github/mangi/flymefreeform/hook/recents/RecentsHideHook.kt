package io.github.mangi.flymefreeform.hook.recents

import android.os.Bundle
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @author bomo 多任务界面隐藏迷你窗卡片（系统域，行为参考 oupao-window `RecentsHide`，自行实现）。
 *
 * ## 为什么挂在桌面进程
 *
 * 多任务列表是桌面（Quickstep）自己拼的，每条记录最后都要过一遍它的过滤器
 * `filterTaskInfo(int, int, GroupedTaskInfo, List<String>)`（返回 true = 这条不要）。
 * 这一步只发生在桌面进程，system_server 侧看不到，所以钩子必须装在 `com.android.launcher`。
 *
 * ## 类名与判据都不能写死
 *
 * - 过滤器类：ColorOS 16 是没混淆的 `com.oplus.quickstep.data.OplusRecentTasksFilter`，
 *   ColorOS 17 被 R8 混淆成单字母（`ko.a` / `jn7` / `tm7`，逐版本不同）。
 *   所以按「候选类名 + 方法形状」两条一起解析：签名 `(int,int,GroupedTaskInfo,List)->boolean`，
 *   不看方法名。
 * - 任务取值：`GroupedTaskInfo` 的取值方法在 C16 是 `getTaskInfo1/2`，C17 是 `e/f`、`c/d`。
 *   这里只用「无参 + 返回 TaskInfo」找，名字列表仅作优先匹配。
 * - 分屏组：先看有没有无参方法/字段返回 `SplitBounds`，再看 int 字段 `r == 4`（17.5.5 的 mixed 组）。
 *   任一条成立就不碰 —— 分屏原厂另有逻辑，混进来会把用户的左右分屏组也吃掉。
 *
 * ## 只藏迷你窗
 *
 * 判定只看 `TaskInfo.mOplusExtraBundle.key_flexible_task_state` 的 2/5/8，见 [RecentsHidePolicy]。
 * 不用 `windowingMode == 5`、也不用「视觉框小于实际框」兜底：正常小窗在这两条上都成立，
 * 用了就会把正常小窗一起藏起来（oupao 那边正是踩过这个坑）。
 */
internal class RecentsHideHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private var taskInfo1: Method? = null
    private var taskInfo2: Method? = null
    private var splitMethod: Method? = null
    private var splitField: Field? = null
    private var groupTypeField: Field? = null
    private val installed = AtomicBoolean(false)

    /** 只在第一次命中时打一行日志，避免多任务每刷一次列表就写一条。 */
    private val firstHitLogged = AtomicBoolean(false)

    fun install(classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return
        val groupClass = findClass(
            classLoader,
            "com.android.wm.shell.shared.GroupedTaskInfo",
            "com.android.wm.shell.util.GroupedRecentTaskInfo",
        )
        if (groupClass == null) {
            module.log(Log.WARN, TAG, "RECENTS_HIDE_NO_GROUP_INFO", null)
            return
        }
        resolveGroupReaders(groupClass)
        val filter = resolveFilter(classLoader)
        if (filter == null) {
            module.log(Log.WARN, TAG, "RECENTS_HIDE_NO_FILTER", null)
            return
        }
        filter.isAccessible = true
        runCatching {
            module
                .hook(filter)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.recents.hide_mini")
                .intercept { chain ->
                    if (shouldHide(chain.getArg(0), chain.getArg(2))) {
                        true
                    } else {
                        chain.proceed()
                    }
                }
        }.onFailure {
            module.log(Log.WARN, TAG, "RECENTS_HIDE_HOOK_FAILED", it as? Throwable)
        }
        module.log(Log.INFO, TAG, "RECENTS_HIDE_INSTALLED")
    }

    /**
     * 判定一条记录。`null` 一律返回 false，保持原厂行为 —— 这是「看不见的过滤器」，
     * 任何拿不准都宁可多显示一条，也不能把用户的应用从列表里弄丢。
     */
    private fun shouldHide(header: Any?, grouped: Any?): Boolean {
        val settings = configuration.snapshot
        if (!settings.recentsHideMiniActive) return false
        if (grouped == null) return false
        if (isSplitGroup(grouped)) return false
        // 分屏组的主任务在 taskInfo1 里；非分屏时 taskInfo2 为 null，正好也用 taskInfo1。
        val task = readTask(grouped) ?: return false
        val state = miniState(task) ?: return false
        val hit = RecentsHidePolicy.shouldHide(true, false, state)
        if (hit && firstHitLogged.compareAndSet(false, true)) {
            module.log(Log.INFO, TAG, "RECENTS_HIDE_FIRST_HIT_STATE_$state")
        }
        return hit
    }

    private fun readTask(grouped: Any): Any? {
        val second = taskInfo2?.let { runCatching { it.invoke(grouped) }.getOrNull() }
        if (second != null) return null
        return taskInfo1?.let { runCatching { it.invoke(grouped) }.getOrNull() }
    }

    private fun isSplitGroup(grouped: Any): Boolean {
        if (splitMethod?.let { runCatching { it.invoke(grouped) }.getOrNull() } != null) return true
        if (splitField?.let { runCatching { it.get(grouped) }.getOrNull() } != null) return true
        val groupType = groupTypeField?.let { runCatching { it.getInt(grouped) }.getOrNull() }
        return groupType == SPLIT_GROUP_TYPE
    }

    private fun miniState(task: Any): Int? = runCatching {
        val extras = OemBundle.read(task, EXTRAS_FIELD) ?: return null
        extras.getInt(RecentsHidePolicy.STATE_KEY, RecentsHidePolicy.STATE_UNKNOWN)
    }.getOrNull()

    private fun resolveGroupReaders(groupClass: Class<*>) {
        taskInfo1 = firstNoArgReturning(groupClass, TASK_INFO, "getTaskInfo1", "e", "c")
        taskInfo2 = firstNoArgReturning(groupClass, TASK_INFO, "getTaskInfo2", "f", "d")
        splitMethod = firstNoArgReturning(groupClass, SPLIT_BOUNDS)
        splitField = firstFieldOfType(groupClass, SPLIT_BOUNDS)
        groupTypeField = findField(groupClass, "r")
    }

    /** 沿继承链找「无参、返回类型名以 typeHint 结尾」，名字候选只用于优先匹配。 */
    private fun firstNoArgReturning(type: Class<*>, typeHint: String, vararg names: String): Method? {
        val found = mutableListOf<Method>()
        var cursor: Class<*>? = type
        while (cursor != null && cursor != Any::class.java) {
            runCatching { cursor!!.declaredMethods }
                .getOrDefault(emptyArray())
                .filter { it.parameterCount == 0 && it.returnType.name.endsWith(typeHint) }
                .forEach { found += it }
            cursor = cursor.superclass
        }
        val picked = names.firstNotNullOfOrNull { name -> found.firstOrNull { it.name == name } }
            ?: found.firstOrNull()
        return picked?.also { runCatching { it.isAccessible = true } }
    }

    private fun firstFieldOfType(type: Class<*>, typeHint: String): Field? {
        var cursor: Class<*>? = type
        while (cursor != null && cursor != Any::class.java) {
            runCatching { cursor!!.declaredFields }
                .getOrDefault(emptyArray())
                .firstOrNull { it.type.name.endsWith(typeHint) }
                ?.let { field ->
                    runCatching { field.isAccessible = true }
                    return field
                }
            cursor = cursor.superclass
        }
        return null
    }

    private fun findField(type: Class<*>, name: String): Field? {
        var cursor: Class<*>? = type
        while (cursor != null && cursor != Any::class.java) {
            runCatching { cursor!!.getDeclaredField(name) }.getOrNull()?.let { field ->
                runCatching { field.isAccessible = true }
                return field
            }
            cursor = cursor.superclass
        }
        return null
    }

    /**
     * 找过滤器方法：`(int, int, GroupedTaskInfo, List) -> boolean`。
     * 候选类名逐版本不同，所以「类名命中」只是第一步，最终按签名确认。
     */
    private fun resolveFilter(classLoader: ClassLoader): Method? {
        for (name in FILTER_CLASSES) {
            val type = findClass(classLoader, name) ?: continue
            var cursor: Class<*>? = type
            while (cursor != null && cursor != Any::class.java) {
                val match = runCatching { cursor!!.declaredMethods }
                    .getOrDefault(emptyArray())
                    .firstOrNull { method ->
                        method.returnType == java.lang.Boolean.TYPE &&
                            method.parameterCount == 4 &&
                            method.parameterTypes[0] == Integer.TYPE &&
                            method.parameterTypes[1] == Integer.TYPE &&
                            List::class.java.isAssignableFrom(method.parameterTypes[3])
                    }
                if (match != null) {
                    module.log(Log.INFO, TAG, "RECENTS_HIDE_FILTER_$name")
                    return match
                }
                cursor = cursor.superclass
            }
        }
        return null
    }

    private fun findClass(classLoader: ClassLoader, vararg names: String): Class<*>? {
        for (name in names) {
            runCatching { classLoader.loadClass(name) }.getOrNull()?.let { return it }
        }
        return null
    }

    /** `TaskInfo.mOplusExtraBundle` 是 OPLUS 私有 Bundle，字段名各版本一致。 */
    private object OemBundle {
        fun read(task: Any, field: String): Bundle? = runCatching {
            var cursor: Class<*>? = task.javaClass
            while (cursor != null && cursor != Any::class.java) {
                cursor!!.getDeclaredField(field).let { candidate ->
                    candidate.isAccessible = true
                    return candidate.get(task) as? Bundle
                }
            }
            null
        }.getOrNull()
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val TASK_INFO = "TaskInfo"
        const val SPLIT_BOUNDS = "SplitBounds"
        const val EXTRAS_FIELD = "mOplusExtraBundle"
        const val SPLIT_GROUP_TYPE = 4

        /**
         * 过滤器候选类名。ColorOS 16 未混淆；ColorOS 17 起被 R8 改名，
         * 已知出现过的三个：`ko.a`（17.3）、`jn7`、`tm7`（17.5.5）。
         */
        val FILTER_CLASSES = arrayOf(
            "com.oplus.quickstep.data.OplusRecentTasksFilter",
            "tm7",
            "jn7",
            "ko.a",
        )
    }
}
