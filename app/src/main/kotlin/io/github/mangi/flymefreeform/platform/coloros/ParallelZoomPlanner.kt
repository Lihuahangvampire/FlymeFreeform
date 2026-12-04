/*
 * FlymeFreeform — 平行小窗（P4-F）的 system_server 侧事实采集。
 *
 * 判定本身是纯函数（[ParallelZoom.decide]）；这里只做三件必须碰系统的事：
 * 1. 从 `ActivityTaskManager.getTasks()` 里找出该应用**此刻最靠前**的那个 task，
 *    读它的栈顶 Activity 与 taskId；
 * 2. 拿该应用的启动 Activity 类名（`getLaunchIntentForPackage`，比扇形条目更可信）；
 * 3. 小窗建好之后把原来那个全屏 task 顶回前台（小窗是浮窗，仍在它上面）。
 *
 * 为什么不 hook `ActivityRecord#makeFinishingLocked` 做「返回兜底」：
 * 那是 Oupao 为了修「二级页返回掉到桌面」而挂的，属于另一条链路的副作用；
 * 本模块只做默认关的实验项，先不把返回链也接管过来。限制写在 `docs/p4f-parallel-zoom.md`。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.platform.coloros

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import io.github.mangi.flymefreeform.config.ParallelZoom
import io.github.mangi.flymefreeform.hook.OemReflect

@SuppressLint("PrivateApi")
internal class ParallelZoomPlanner(
    private val context: Context,
) {
    /**
     * @return 需要「保留全屏 + 另开小窗」时返回原全屏 task 的 id；否则 null（按普通开窗处理）。
     */
    fun plan(
        packageName: String,
        entryClass: String?,
        enabled: Boolean,
    ): Int? {
        if (!enabled) return null
        val task = currentTaskOf(packageName) ?: return null
        val decision =
            ParallelZoom.decide(
                enabled = true,
                packageName = packageName,
                launcherClass = launcherClassOf(packageName) ?: entryClass,
                task = task,
            )
        return if (decision == ParallelZoom.Decision.Parallel) task.taskId else null
    }

    /**
     * 「原地缩成小窗」用：用户就停在该应用主界面、且那条 task 还是全屏时，返回它的 taskId。
     *
     * 只在 `windowingMode == 1` 时给值 —— 已经是自由窗口/迷你窗的 task 再转一次，
     * 原厂那边会当成 toggle，可能把用户手里的小窗收回全屏。
     */
    fun planConvert(
        packageName: String,
        entryClass: String?,
    ): Int? {
        val task = currentTaskOf(packageName) ?: return null
        val launcher = launcherClassOf(packageName) ?: entryClass
        if (!ParallelZoom.onMainPage(task, launcher)) return null
        if (task.windowingMode != ParallelZoom.WINDOWING_MODE_FULLSCREEN) return null
        return task.taskId
    }

    /** 把指定 task 顶到前台；失败只是「二级页被小窗压住」，不影响小窗本身。 */    fun bringToFront(taskId: Int): Boolean =
        runCatching {
            if (taskId <= 0) return@runCatching false
            val service = activityTaskManager() ?: return@runCatching false
            val method =
                service.javaClass.methods.firstOrNull {
                    it.name == "moveTaskToFront" && it.parameterCount >= 2
                } ?: return@runCatching false
            method.isAccessible = true
            val args =
                arrayOfNulls<Any?>(method.parameterCount).also {
                    it[0] = taskId
                    it[1] = 0
                }
            method.invoke(service, *args)
            true
        }.getOrDefault(false)

    // ------------------------------------------------------------------ 事实

    /**
     * 该应用此刻最靠前的 task（`getTasks` 已按最近使用排序）。
     *
     * 小窗本身也是一个 task，所以「应用已经开着小窗」时这里拿到的就是小窗 ——
     * 它的栈顶正好是启动 Activity，判定自然回落到「普通开窗」，不会叠出第二个。
     */
    private fun currentTaskOf(packageName: String): ParallelZoom.FullscreenTask? =
        runCatching {
            val service = activityTaskManager() ?: return@runCatching null
            val tasks = tasksOf(service) ?: return@runCatching null
            for (entry in tasks) {
                val task = entry ?: continue
                val top = OemReflect.readField(task, "topActivity") as? ComponentName
                if (top == null || top.packageName != packageName) continue
                val taskId = (OemReflect.readField(task, "taskId") as? Number)?.toInt() ?: continue
                return@runCatching ParallelZoom.FullscreenTask(
                    packageName = packageName,
                    taskId = taskId,
                    topClass = top.className,
                    windowingMode =
                        (OemReflect.readField(task, "windowingMode") as? Number)?.toInt()
                            ?: ParallelZoom.WINDOWING_MODE_UNKNOWN,
                )
            }
            null
        }.getOrNull()

    /**
     * `IActivityTaskManager#getTasks` 的形态各版本不同（1 参 / 4 参 / 5 参），
     * 按参数个数从少到多试，参数按类型填默认值 —— 只为拿到那份任务列表。
     */
    private fun tasksOf(service: Any): List<*>? {
        val candidates =
            service.javaClass.methods
                .filter { it.name == "getTasks" && it.parameterCount in 1..5 }
                .sortedBy { it.parameterCount }
        for (method in candidates) {
            val result =
                runCatching {
                    method.isAccessible = true
                    method.invoke(service, *argsFor(method.parameterTypes))
                }.getOrNull() as? List<*>
            if (result != null) return result
        }
        return null
    }

    private fun argsFor(types: Array<Class<*>>): Array<Any?> =
        Array(types.size) { index ->
            when {
                types[index] == Int::class.javaPrimitiveType && index == 0 -> MAX_TASKS
                types[index] == Int::class.javaPrimitiveType -> 0
                types[index] == Boolean::class.javaPrimitiveType -> false
                else -> null
            }
        }

    private fun launcherClassOf(packageName: String): String? =
        runCatching {
            context.packageManager.getLaunchIntentForPackage(packageName)?.component?.className
        }.getOrNull()

    private fun activityTaskManager(): Any? =
        runCatching {
            val cls = Class.forName("android.app.ActivityTaskManager")
            val getService = cls.getMethod("getService").apply { isAccessible = true }
            getService.invoke(null)
        }.getOrNull()

    private companion object {
        /** 任务列表取多少条：够覆盖最近几十个任务，又不至于每次开窗都扫一大圈。 */
        const val MAX_TASKS = 30
    }
}
