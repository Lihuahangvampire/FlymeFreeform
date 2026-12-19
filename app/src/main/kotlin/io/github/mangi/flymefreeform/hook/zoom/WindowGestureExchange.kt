package io.github.mangi.flymefreeform.hook.zoom

import java.lang.reflect.InvocationTargetException

/**
 * @author bomo 「交换应用」动作（2026-12-20）。
 *
 * ## 系统里本来的两个入口
 *
 * 反编译 `oplus-services.jar` 可见，ColorOS 把「当前浮窗 ↔ 它下面那个全屏应用」互换位置这件事
 * 只挂在一个方法上：`FlexibleTaskController#handleFlexibleExChange(Task task, String source)`。
 * 两个调用点：
 *
 * - `FlexibleTaskController` 的 `notifyFlexibleTaskEvent` → `case 2004` → `handleFlexibleExChange(task, "fromMenu")`
 *   （浮窗标题栏三点菜单里的「交换应用」）；
 * - `FlexibleTaskCaptionView` 第 317 行 → `handleFlexibleExChange(mTask, "fromMiniDoubleTap")`
 *   （迷你浮窗双击）。
 *
 * 也就是说系统原生已经把「双击迷你浮窗」绑成了交换应用，不是隐藏玩法。
 *
 * ## 它内部做了什么
 *
 * 1. `getFullTaskUnderFlexibleTask(task)` 取浮窗下面那个全屏任务，再逐条判：桌面 / 锁屏 /
 *    画布 / 同包 / 已有交换在跑 / 5 秒超时保护 —— 任一条命中就 `showFlexibleWindowToast` 并返回；
 * 2. `fullTask.setFullTaskChangingToMini(true)` + `task.setChangedFlexibleTask(true)`；
 * 3. 多窗时先 `switchStateAll(2, "DelayForExchange")` 把其它浮窗收迷你，再让当前浮窗走
 *    `ExitFlexibleTaskToFullStrategy` 变全屏；
 * 4. transition 结束时 `FlexibleTaskTransitionController#finishTransition` 判
 *    `getExChangeEnable() && transition.mType == 6 && getFullChangeToMiniTask() != null`
 *    → `changeFullToMiniWindow(exchangeTask)` → `startFullToMiniAnim` 播 350ms `FlexibleExChange`
 *    弹簧动画（Scale 0.3→1 + Alpha），把那个全屏应用收成迷你浮窗。
 *
 * ## 我们怎么接
 *
 * 不自己拼动画、不碰 bounds：只投 `notifyFlexibleTaskEvent(taskId, 2004, null)`，
 * 让系统把上面整条链路走完。所有「现在不能交换」的判断与 toast 都由原厂逻辑给出，
 * 模块这边不会出现「窗口动了一半卡住」的中间态。
 */
internal object WindowGestureExchange {
    /** `notifyFlexibleTaskEvent` 的「交换应用」事件码（反编译 `case 2004`）。 */
    private const val EVENT_EXCHANGE = 2004

    /**
     * 对 [task] 发起交换；`task` 为 null（小白条这类拿不到具体落点的通道）时取最上层浮窗。
     *
     * @param controller `FlexibleTaskController` 实例（`mFlexibleTaskController` 字段）。
     * @param task 手势落点所在的浮窗 Task。
     * @param onDiagnostic 诊断日志回调，接模块现有 `onDiagnostic`。
     */
    fun swap(
        controller: Any?,
        task: Any?,
        onDiagnostic: (String) -> Unit,
    ) {
        if (controller == null) {
            onDiagnostic("EXCHANGE_NO_CONTROLLER")
            return
        }
        val target = task ?: topFlexibleTask(controller)
        if (target == null) {
            onDiagnostic("EXCHANGE_NO_TASK")
            return
        }
        val id = taskIdOf(target)
        if (id <= 0) {
            onDiagnostic("EXCHANGE_NO_ID")
            return
        }
        val notify =
            runCatching {
                controller.javaClass
                    .getMethod(
                        "notifyFlexibleTaskEvent",
                        Int::class.javaPrimitiveType!!,
                        Int::class.javaPrimitiveType!!,
                        android.os.Bundle::class.java,
                    ).apply { isAccessible = true }
            }.getOrNull()
        if (notify == null) {
            onDiagnostic("EXCHANGE_NO_METHOD")
            return
        }
        runCatching { notify.invoke(controller, id, EVENT_EXCHANGE, null) }
            .onSuccess { onDiagnostic("EXCHANGE_DONE") }
            .onFailure { failure ->
                val root = (failure as? InvocationTargetException)?.targetException ?: failure
                onDiagnostic("EXCHANGE_FAIL_" + root.javaClass.simpleName)
            }
    }

    /** `FlexibleTaskController#getTopZoomTask()`：当前最上层的普通浮窗。 */
    private fun topFlexibleTask(controller: Any): Any? =
        runCatching {
            controller.javaClass
                .getDeclaredMethod("getTopZoomTask")
                .apply { isAccessible = true }
                .invoke(controller)
        }.getOrNull()

    /** 取 Task 的 id；字段与方法两条路都试，取不到返回 -1。 */
    private fun taskIdOf(task: Any): Int =
        runCatching {
            task.javaClass
                .getDeclaredField("mTaskId")
                .apply { isAccessible = true }
                .getInt(task)
        }.recoverCatching {
            val info = task.javaClass.methods.first { it.name == "getTaskInfo" }.invoke(task)
            info.javaClass.getField("taskId").getInt(info)
        }.getOrDefault(-1)
}
