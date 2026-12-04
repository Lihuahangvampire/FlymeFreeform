/*
 * FlymeFreeform — 平行小窗（P4-F）的启动流程。
 *
 * 从 `ColorOsFreeformCoordinator` 里单独拿出来：那边是 system_server 的长期所有者，
 * 已经顶着行数门禁的基线；而这条流程自带「判定 → 另起 task 启动 → 700ms 后顶回原全屏 task」三段，
 * 混在大类里既读不清也不好单独回滚。
 *
 * 失败一律返回 false 交给调用方走原来的「原地缩成小窗」：
 * 这条路径的任何一步拿不到事实，结果都应该是「和没开这个开关一样」，而不是「什么也不发生」。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.platform.coloros

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.util.Log

internal class ParallelZoomLauncher(
    context: Context,
    private val handler: Handler,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {
    private val planner = ParallelZoomPlanner(context)
    private val launcher = ColorOsFreeformLauncher(context)
    private val bridge = OplusTaskBridge(logger)

    /**
     * 「应用已经停在全屏主界面，再点它」—— 设计上应该是原地缩成小窗。
     *
     * 走 ColorOS 自己的 `startFlexibleWindowForRecentTasks(taskId)`（最近任务「浮窗」按钮同一条路），
     * 因为普通 launch 对已在前台的 singleTask 应用只是「回到前台」，系统不会顺手改窗口形态。
     *
     * @return true = 已经交给系统转窗口，调用方不必再普通启动。
     */
    fun tryConvertForeground(component: ComponentName): Boolean {
        val taskId =
            runCatching { planner.planConvert(component.packageName, component.className) }
                .getOrNull() ?: return false
        if (!bridge.toFlexible(taskId)) return false
        logger(Log.INFO, "ZOOM_CONVERT_STARTED task=$taskId ${component.packageName}", null)
        return true
    }

    /**
     * @return true = 已按「保留全屏 + 另开小窗」启动；false = 调用方继续按普通开窗处理。
     */
    fun tryLaunch(
        component: ComponentName,
        enabled: Boolean,
    ): Boolean {
        val keepTask =
            runCatching {
                planner.plan(
                    packageName = component.packageName,
                    entryClass = component.className,
                    enabled = enabled,
                )
            }.getOrNull() ?: return false
        return when (val result = launcher.launchParallel(component)) {
            FreeformLaunchResult.Started -> {
                logger(Log.INFO, "PARALLEL_ZOOM_STARTED ${component.className} keep_task=$keepTask", null)
                // 小窗是浮窗：把原来那个全屏 task 顶回前台，它不会盖住小窗。
                handler.postDelayed(
                    { runCatching { planner.bringToFront(keepTask) } },
                    REFOCUS_DELAY_MS,
                )
                true
            }
            is FreeformLaunchResult.Failed -> {
                logger(Log.WARN, result.diagnosticCode, result.cause)
                false
            }
            else -> {
                logger(Log.WARN, "PARALLEL_ZOOM_NOT_STARTED", null)
                false
            }
        }
    }

    private companion object {
        /**
         * 小窗建好到「顶回原全屏 task」之间的等待。
         * 700ms 取自 Oupao 的同名实现（`SplitGuard.armFromCurrent`）—— 太早拉会把还没建完的
         * 小窗一起顶走，太晚则是肉眼可见的「先黑一下再回来」。
         */
        const val REFOCUS_DELAY_MS = 700L
    }
}
