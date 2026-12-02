package io.github.mangi.flymefreeform.platform.coloros

import android.graphics.Rect
import android.os.Handler
import android.util.Log
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.zoom.ColorOsFlexibleWindowState

/**
 * @author bomo 焦点应用在「全屏 ↔ 普通小窗」之间就地切换（侧滑扩展的动作之一）。
 *
 * ## 为什么不用重启 Activity
 *
 * 系统小窗服务本身就有两条就地切换的入口，扇形菜单点应用走的也是这套：
 * `switchFocusedTaskToZoom(Task)` 全屏 → 小窗、`moveFocusedTaskToFullscreen(Task)` 小窗 → 全屏。
 * 两者都不重建任务，应用内的页面栈、播放进度、输入内容全都保留。
 *
 * ## 只处理「全屏 ↔ 普通小窗」
 *
 * - 迷你窗（2）、贴边悬挂（8）、分屏（9）不在这条链路上：迷你窗不在焦点上，点一下才会变回小窗；
 * - 悬浮（3）、手动缩放（4）也不动，它们没有对应的全屏切换语义。
 *
 * 这里要动的是 WMS 里的 Task，所以只能跑在 system_server。
 */
internal class ColorOsWindowFormSwitch(
    private val controller: Any,
    private val handler: Handler,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {

    /**
     * 切换焦点窗口形态。
     *
     * @param attempt 第几次尝试。触发时系统可能还在收返回手势的转场，这一帧切不动就稍后再试，
     *   最多 [RETRY_MAX] 次 —— 重试不做就要求手指「滑够后再等一下」，手感很差。
     */
    fun toggle(attempt: Int = 0) {
        val focused = tasksOfFocusedDisplay()?.firstOrNull { isFocused(it) && isVisible(it) }
        if (focused == null) {
            logger(Log.WARN, "SIDE_SWIPE_FORM_NO_FOCUSED_TASK", null)
            return
        }
        when (val state = ColorOsFlexibleWindowState.zoomStateOf(focused)) {
            STATE_FULLSCREEN -> switchToZoom(focused, attempt)
            STATE_ZOOM -> {
                if (fillsScreen(focused)) switchToZoom(focused, attempt) else moveToFullscreen(focused, attempt)
            }
            else -> logger(Log.INFO, "SIDE_SWIPE_FORM_SKIP_STATE_$state", null)
        }
    }

    private fun switchToZoom(task: Any, attempt: Int) {
        if (animatingSwitch()) return
        if (invokeService("switchFocusedTaskToZoom", task)) {
            logger(Log.INFO, "SIDE_SWIPE_FORM_TO_ZOOM_OK", null)
        } else {
            retry(attempt) { toggle(attempt + 1) }
        }
    }

    private fun moveToFullscreen(task: Any, attempt: Int) {
        if (animatingSwitch()) return
        if (invokeService("moveFocusedTaskToFullscreen", task)) {
            logger(Log.INFO, "SIDE_SWIPE_FORM_TO_FULLSCREEN_OK", null)
        } else {
            retry(attempt) { toggle(attempt + 1) }
        }
    }

    private fun retry(attempt: Int, block: () -> Unit) {
        if (attempt >= RETRY_MAX) {
            logger(Log.WARN, "SIDE_SWIPE_FORM_GIVE_UP_$attempt", null)
            return
        }
        logger(Log.INFO, "SIDE_SWIPE_FORM_RETRY_$attempt", null)
        handler.postDelayed(block, RETRY_DELAY_MS)
    }

    /** 系统正在跑「全屏 ↔ 小窗」的转场：这一帧调用会被吞掉，直接重试。 */
    private fun animatingSwitch(): Boolean =
        runCatching {
            OemReflect.callNoArg(service(), "isAnimatingSwitchToZoom") as? Boolean
        }.getOrNull() == true

    private fun service(): Any? = OemReflect.readField(controller, "mFlexibleWindowManagerService")

    /**
     * 调系统小窗服务的切换入口。
     *
     * 返回值按 `Boolean` 原样用：这两个方法对「任务不满足前提」会返回 false，
     * 那就是重试的信号；方法本身是 void 的版本则视为调用成功。
     */
    private fun invokeService(method: String, task: Any): Boolean =
        runCatching {
            val target = service() ?: return false
            val call = OemReflect.method(target, method, 1) ?: return false
            call.isAccessible = true
            call.invoke(target, task) as? Boolean ?: true
        }.getOrElse {
            logger(Log.WARN, "SIDE_SWIPE_FORM_${method}_FAILED", it as? Throwable)
            false
        }

    /** 全屏判据：贴着屏幕、占满大半个屏。普通小窗本身也可能 `zoomState == 1`，所以补这一层。 */
    private fun fillsScreen(task: Any): Boolean {
        val bounds = taskBounds(task) ?: return false
        return bounds.width() >= screenWidth * FULLSCREEN_SIZE_RATIO &&
            bounds.height() >= screenHeight * FULLSCREEN_SIZE_RATIO
    }

    private fun taskBounds(task: Any): Rect? =
        runCatching { OemReflect.callNoArg(task, "getBounds") as? Rect }.getOrNull()

    private fun isFocused(task: Any): Boolean =
        runCatching { OemReflect.callNoArg(task, "isFocused") as? Boolean }.getOrNull() == true

    private fun isVisible(task: Any): Boolean =
        runCatching { OemReflect.callNoArg(task, "isVisible") as? Boolean }.getOrNull() == true

    /** 焦点显示内容下的全部任务；取不到返回 null。 */
    private fun tasksOfFocusedDisplay(): List<Any>? =
        runCatching {
            val atms = OemReflect.readField(controller, "mAtms") ?: return null
            val root = OemReflect.readField(atms, "mRootWindowContainer") ?: return null
            val display =
                OemReflect.method(root, "getTopFocusedDisplayContent", 0)?.let {
                    it.isAccessible = true
                    it.invoke(root)
                } ?: return null
            val collected = ArrayList<Any>(8)
            collectTasks(display, collected, 0)
            collected
        }.getOrNull()

    /**
     * 容器树里收集 Task。实际层级约 8 层（ROOT → Display → DisplayArea → TaskDisplayArea → Task），
     * 只沿 DisplayArea / DisplayContent 下钻，遇到任务节点就收下并停止。
     */
    private fun collectTasks(container: Any, out: MutableList<Any>, depth: Int) {
        if (depth > MAX_TASK_WALK_DEPTH) return
        if (OemReflect.callNoArg(container, "asTask") != null) {
            out += container
            return
        }
        val name = container.javaClass.name
        if (!name.contains("DisplayArea") && !name.contains("DisplayContent")) return
        val count = (OemReflect.callNoArg(container, "getChildCount") as? Int) ?: 0
        if (count <= 0) return
        val childAt = OemReflect.method(container, "getChildAt", 1) ?: return
        for (index in 0 until count) {
            val child = runCatching { childAt.invoke(container, index) }.getOrNull() ?: continue
            collectTasks(child, out, depth + 1)
        }
    }

    /** 屏幕尺寸取显示内容自己的 bounds，避免多屏 / 折叠态下用错尺寸。 */
    private val screenWidth: Float by lazy { displayBounds()?.width()?.toFloat() ?: 0f }

    private val screenHeight: Float by lazy { displayBounds()?.height()?.toFloat() ?: 0f }

    private fun displayBounds(): Rect? =
        runCatching {
            val atms = OemReflect.readField(controller, "mAtms") ?: return null
            val root = OemReflect.readField(atms, "mRootWindowContainer") ?: return null
            val display =
                OemReflect.method(root, "getTopFocusedDisplayContent", 0)?.let {
                    it.isAccessible = true
                    it.invoke(root)
                } ?: return null
            OemReflect.callNoArg(display, "getBounds") as? Rect
        }.getOrNull()

    private companion object {
        const val STATE_FULLSCREEN = 0
        const val STATE_ZOOM = 1
        const val RETRY_MAX = 2
        const val RETRY_DELAY_MS = 160L
        const val MAX_TASK_WALK_DEPTH = 16
        const val FULLSCREEN_SIZE_RATIO = 0.9f
    }
}
