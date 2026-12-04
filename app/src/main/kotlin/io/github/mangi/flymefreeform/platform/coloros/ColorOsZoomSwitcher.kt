/*
 * FlymeFreeform — 「前台全屏 → 小窗」就地切换（0.3.1）。
 *
 * 走 ColorOS 自己的 `FlexibleWindowManagerService#switchFocusedTaskToZoom(Task)`：
 * 它把**已经在前台的那条全屏任务**直接改成小窗形态 —— 同一个窗口、同一个 Surface 变形，
 * 不启动 Activity、不建新任务、没有 OPEN 转场，所以点下去几乎立刻可见。
 * 这和 [ColorOsFreeformLauncher] 走的 `startZoomWindow`（一次全新启动）是两条完全不同的路。
 *
 * 之前试错过的两条（都写在 `docs/p4j-foreground-convert.md`）：
 * - `startFlexibleWindowForRecentTasks(taskId)`：返回 true，但 task 被挪到屏幕外、焦点掉桌面；
 * - `startZoomWindow(Intent, ...)`：真机上返回 -1，ROM 不接受外部传进来的 Intent。
 *
 * 只在「目标包的全屏任务此刻就是焦点任务」时动手 —— 这个系统方法的语义就是切*聚焦*任务，
 * 对着可见小窗/迷你窗/后台任务调会撞窗口状态机。判不出、没服务、正在播切换动画一律返回 false，
 * 调用方照常走原来的启动路径。
 *
 * 本文件只做反射，不持 ATMS 全局锁（原厂这条路径同样不持锁）。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.platform.coloros

import android.content.Context
import android.hardware.display.DisplayManager
import android.util.DisplayMetrics
import android.util.Log
import io.github.mangi.flymefreeform.hook.OemReflect

internal class ColorOsZoomSwitcher(
    private val controller: Any,
    private val context: Context,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {

    /**
     * 把该包此刻处于焦点上的全屏任务就地改成小窗。
     *
     * @return true = 已经交给系统切换（之后由系统动画兜住）；false = 不该动或切不了，调用方走原路径。
     */
    fun switchFocusedFullscreenToZoom(packageName: String): Boolean {
        val service =
            OemReflect.readField(controller, SERVICE_FIELD)
                ?: run {
                    logger(Log.WARN, "ZOOM_SWITCH_SERVICE_MISSING $packageName", null)
                    return false
                }
        if (isAnimatingSwitchToZoom(service)) {
            logger(Log.INFO, "ZOOM_SWITCH_ANIMATING $packageName", null)
            return false
        }
        val task =
            focusedFullscreenTaskOf(packageName)
                ?: run {
                    logger(Log.INFO, "ZOOM_SWITCH_NO_TASK $packageName", null)
                    return false
                }
        val switched =
            runCatching {
                val method =
                    service.javaClass.methods.firstOrNull {
                        it.name == "switchFocusedTaskToZoom" && it.parameterCount == 1
                    } ?: return@runCatching false
                method.isAccessible = true
                method.invoke(service, task)
                true
            }.getOrElse {
                logger(Log.WARN, "ZOOM_SWITCH_FAILED $packageName", it)
                false
            }
        if (switched) {
            logger(Log.INFO, "ZOOM_SWITCH_STARTED $packageName", null)
        }
        return switched
    }

    /**
     * 一个应用被扇形点中时，按它此刻的窗口形态决定怎么动（与 `Free` 4.1.8 同一套分流）：
     *
     * - 焦点全屏 → `switchFocusedTaskToZoom`，就地变普通小窗；
     * - 可见普通小窗 → `switchState(task, 2, ...)`，收成迷你窗（等价「小窗横条上快速上滑」）；
     * - 迷你窗 / 贴边悬挂（2 / 8）→ `switchState(task, 1, "onSingleTapConfirmed")`，恢复成小窗。
     *
     * @return true = 已经动了窗口形态，调用方不必再启动。
     */
    fun cycleWindowForm(packageName: String): Boolean {
        if (switchFocusedFullscreenToZoom(packageName)) return true
        val tasks = tasksOfFocusedDisplay() ?: return false
        val mine = tasks.filter { packageOfTask(it) == packageName }
        if (mine.isEmpty()) return false
        // 迷你窗同样「可见」，所以必须先判迷你/贴边，再判可见小窗。
        val restorable =
            mine.filter { task ->
                val state = flexibleZoomStateOf(task)
                state == STATE_MINI || state == STATE_READY
            }
        if (restorable.isNotEmpty()) {
            val restored = restorable.count { switchTaskState(it, STATE_ORDINARY, REASON_RESTORE) }
            if (restored > 0) {
                logger(Log.INFO, "ZOOM_SWITCH_RESTORED $packageName", null)
                return true
            }
        }
        val visibleOrdinary =
            mine.firstOrNull { task ->
                flexibleZoomStateOf(task) == STATE_ORDINARY && isTaskVisible(task)
            }
        if (visibleOrdinary != null && switchTaskState(visibleOrdinary, STATE_MINI, REASON_MINI)) {
            logger(Log.INFO, "ZOOM_SWITCH_MINI $packageName", null)
            return true
        }
        return false
    }

    /**
     * 在系统全局锁内调 `switchState(task, state, reason)`。
     *
     * 系统自己是从小窗标题栏/横条的点击回调里、持锁状态下调这个方法；
     * 不持锁直接调会撞上窗口状态机，表现为切换被丢弃或状态错乱。
     */
    private fun switchTaskState(task: Any, state: Int, reason: String): Boolean =
        runCatching {
            val method =
                controller.javaClass.methods.firstOrNull {
                    it.name == "switchState" && it.parameterCount == 3
                } ?: return@runCatching false
            method.isAccessible = true
            val lock =
                (OemReflect.readField(controller, "mAtms")
                    ?.let { OemReflect.callNoArg(it, "getGlobalLock") })
            val action = Runnable {
                runCatching { method.invoke(controller, task, state, reason) }
                    .onFailure { logger(Log.WARN, "ZOOM_SWITCH_STATE_FAILED", it) }
            }
            if (lock != null) synchronized(lock) { action.run() } else action.run()
            true
        }.getOrElse {
            logger(Log.WARN, "ZOOM_SWITCH_STATE_UNAVAILABLE", it)
            false
        }

    // ------------------------------------------------------------------ 任务树

    /** 该包此刻「焦点 + 可见 + 铺满整屏」的那条任务；不满足任一条件返回 null。 */
    private fun focusedFullscreenTaskOf(packageName: String): Any? {
        val tasks = tasksOfFocusedDisplay() ?: return null
        return tasks.firstOrNull { task ->
            if (packageOfTask(task) != packageName) return@firstOrNull false
            if (!isTaskFocused(task) || !isTaskVisible(task)) return@firstOrNull false
            when (flexibleZoomStateOf(task)) {
                // 从没进过小窗的普通全屏任务。
                STATE_FULLSCREEN -> !isFlexibleScenario(task) && fillsScreen(task)
                // 进过小窗、之后最大化或重新全屏拉起的任务：ROM 不会把这个字段清回 0。
                STATE_ORDINARY -> fillsScreen(task)
                else -> false
            }
        }
    }

    /**
     * 焦点显示屏下的全部任务。层级约 8 层（ROOT → Display → DisplayArea → TaskDisplayArea → Task），
     * 只沿 DisplayArea / DisplayContent / RootWindowContainer 下钻，跳过窗口节点。
     */
    private fun tasksOfFocusedDisplay(): List<Any>? =
        runCatching {
            val atms = OemReflect.readField(controller, "mAtms") ?: return@runCatching null
            val root = OemReflect.readField(atms, "mRootWindowContainer") ?: return@runCatching null
            val display =
                OemReflect.callNoArg(root, "getTopFocusedDisplayContent")
                    ?: return@runCatching null
            val collected = ArrayList<Any>(8)
            collectTasks(display, collected, 0)
            collected
        }.getOrNull()

    private fun collectTasks(container: Any, out: MutableList<Any>, depth: Int) {
        if (depth > MAX_TASK_WALK_DEPTH) return
        val self = OemReflect.callNoArg(container, "asTask")
        if (self != null) {
            out.add(self)
            return
        }
        val typeName = container.javaClass.name
        val containerLike =
            typeName.contains("DisplayArea") ||
                typeName.contains("DisplayContent") ||
                typeName.contains("RootWindowContainer")
        if (!containerLike) return
        val count = OemReflect.callNoArg(container, "getChildCount") as? Int ?: 0
        if (count <= 0) return
        for (index in 0 until count) {
            val child = OemReflect.callOne(container, "getChildAt", index) ?: continue
            collectTasks(child, out, depth + 1)
        }
    }

    /**
     * 任务所属包：先看 baseIntent 的组件，再 realActivity，最后退回栈顶/根 Activity 的 packageName。
     * 被收成浮标的任务前两者可能为空，只认 baseIntent 会整体失配。
     */
    private fun packageOfTask(task: Any): String? {
        (OemReflect.callNoArg(task, "getBaseIntent") as? android.content.Intent)
            ?.component
            ?.packageName
            ?.let { return it }
        (OemReflect.callNoArg(task, "getRealActivity") as? android.content.ComponentName)
            ?.packageName
            ?.let { return it }
        listOf("topRunningActivity", "getRootActivity", "getTopNonFinishingActivity").forEach { name ->
            val activity = OemReflect.callNoArg(task, name) ?: return@forEach
            (OemReflect.readField(activity, "packageName") as? String)?.let { return it }
        }
        return null
    }

    private fun isTaskFocused(task: Any): Boolean =
        OemReflect.callNoArg(task, "isFocused") as? Boolean ?: false

    private fun isTaskVisible(task: Any): Boolean =
        OemReflect.callNoArg(task, "isVisible") as? Boolean ?: false

    /** `Task.getWrapper().getExtImpl().getFlexibleZoomState()`：0 全屏 / 1 普通小窗 / 2 迷你窗 / 8 贴边。 */
    private fun flexibleZoomStateOf(task: Any): Int =
        runCatching {
            val wrapper = OemReflect.callNoArg(task, "getWrapper") ?: return@runCatching STATE_UNREADABLE
            val ext = OemReflect.callNoArg(wrapper, "getExtImpl") ?: return@runCatching STATE_UNREADABLE
            (OemReflect.callNoArg(ext, "getFlexibleZoomState") as? Int) ?: STATE_UNREADABLE
        }.getOrDefault(STATE_UNREADABLE)

    /** 系统自己判「这个任务已经在小窗场景里」；拿不到按「不在」处理。 */
    private fun isFlexibleScenario(task: Any): Boolean =
        runCatching {
            val method =
                controller.javaClass.methods.firstOrNull {
                    it.name == "isTaskInFlexibleScenario" && it.parameterCount == 1
                } ?: return@runCatching false
            method.isAccessible = true
            method.invoke(controller, task) as? Boolean ?: false
        }.getOrDefault(false)

    /** bounds 是否铺满整屏（留 10% 余量兼容状态栏/导航条）。 */
    private fun fillsScreen(task: Any): Boolean {
        val bounds = OemReflect.callNoArg(task, "getBounds") as? android.graphics.Rect ?: return false
        val screen = screenSizePx() ?: return false
        return bounds.width() >= screen.width() * FULLSCREEN_SIZE_RATIO &&
            bounds.height() >= screen.height() * FULLSCREEN_SIZE_RATIO
    }

    private fun screenSizePx(): android.graphics.Rect? =
        runCatching {
            val display =
                context.getSystemService(DisplayManager::class.java)
                    ?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            display?.getRealMetrics(metrics)
            if (metrics.widthPixels <= 0 || metrics.heightPixels <= 0) {
                null
            } else {
                android.graphics.Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
            }
        }.getOrNull()

    /** 系统正在播同一次切换动画时不插队：插了会被它自己判成状态冲突而丢弃。 */
    private fun isAnimatingSwitchToZoom(service: Any): Boolean =
        OemReflect.callNoArg(service, "isAnimatingSwitchToZoom") as? Boolean ?: false

    private companion object {
        const val SERVICE_FIELD = "mFlexibleWindowManagerService"
        const val MAX_TASK_WALK_DEPTH = 12
        const val FULLSCREEN_SIZE_RATIO = 0.9f
        const val STATE_FULLSCREEN = 0
        const val STATE_ORDINARY = 1
        const val STATE_MINI = 2
        const val STATE_READY = 8
        const val STATE_UNREADABLE = -1

        /** `switchState` 的原因串；原厂自己用的是 `onSingleTapConfirmed` / 长按上滑。 */
        const val REASON_MINI = "flymeFanMini"
        const val REASON_RESTORE = "onSingleTapConfirmed"
    }
}
