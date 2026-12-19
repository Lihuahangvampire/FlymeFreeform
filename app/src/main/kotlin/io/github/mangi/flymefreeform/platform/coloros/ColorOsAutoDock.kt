/*
 * FlymeFreeform — 小窗域：自动贴边的系统侧执行器（移植自 Free 4.1.5 的 ColorOsAutoDock）。
 *
 * 语义：名单里的应用**全屏**时**上滑返回桌面**，自动收成贴边浮标继续运行。
 * 已经是小窗 / 迷你 / 贴边的不接管（用户自己拖到边缘就能收）。
 *
 * 入口只有「桌面成为前台」这一次前台切换（由 AutoDockHook 判定）。这一刻应用任务还在
 * 任务树里、bounds 仍是全屏，可以据此算浮标锚点，也为失败兜底保留动画起点。
 *
 * 主路径：先 addFloatHandle(info, 1, true) 入列，再 exitFlexibleTask(task, true, 16, 1) 迁移任务。
 * 只做第一步的话，任务仍停在全屏态、只是多了一个图标，恢复后的尺寸与关闭行为都会异常。
 */

package io.github.mangi.flymefreeform.platform.coloros

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.zoom.ColorOsFlexibleWindowState

/** @author bomo 把「回桌面」变成「收成贴边浮标」。 */
internal class ColorOsAutoDock(
    private val controller: Any,
    private val logger: (code: String, throwable: Throwable?) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val reported = HashSet<String>()

    /** 正在收的任务：同一任务短时间内只接管一次，连按两次返回桌面不会收两遍。 */
    private var pendingTaskId = -1
    private var pendingAt = 0L

    /**
     * 直建浮标后要等系统把浮标视图真正挂上窗口，再切到展开态。
     *
     * `addFloatHandle` 建出来的浮标窗口初始 `alpha=0`、`skipClickFlag=1`，系统原生路径
     * 靠收窗动画结束时的 `switchToFullMode` 才显示；自动贴边跳过了动画，不补这一步
     * 就会得到一个看不见也点不到的浮标。
     */
    @Volatile
    private var revealTaskId = -1
    private var revealListenerHandle: Any? = null
    private var revealListener: Any? = null

    /** 安装时探一次直建浮标要用的类/方法是否都在，开机日志就能定位缺哪一项。 */
    fun logApiState() {
        val loader = controller.javaClass.classLoader
        val handle =
            runCatching {
                Class.forName(FLOAT_HANDLE_CONTROLLER, false, loader)
                    .getDeclaredMethod("getInstance")
                    .apply { isAccessible = true }
                    .invoke(null)
            }.getOrNull()
        val addReady =
            handle?.javaClass?.declaredMethods
                ?.any { it.name == "addFloatHandle" && it.parameterCount >= 2 } == true
        val exitReady = OemReflect.method(controller.javaClass, "exitFlexibleTask", 4) != null
        val builderReady = runCatching { Class.forName(FLEXIBLE_TASK_INFO_BUILDER, false, loader) }.isSuccess
        val infoReady = runCatching { Class.forName(FLOAT_HANDLE_INFO_CLASS, false, loader) }.isSuccess
        logger(
            "AUTO_DOCK_API_READY_h" + (if (handle != null) 1 else 0) +
                "_add" + (if (addReady) 1 else 0) +
                "_exit" + (if (exitReady) 1 else 0) +
                "_builder" + (if (builderReady) 1 else 0) +
                "_info" + (if (infoReady) 1 else 0),
            null,
        )
    }

    /** system_server 里的 Context：`ActivityTaskManagerService.mContext`，调试通道读配置要用。 */
    fun contextOrNull(): android.content.Context? =
        OemReflect.readField(controller, "mAtms")?.let {
            OemReflect.readField(it, "mContext") as? android.content.Context
        }

    /**
     * Debug：把焦点屏的窗口树打平成若干行，用来确认「任务枚举」这条链在本机 ROM 上走到哪一层。
     *
     * 只读、不改窗口状态；`AUTO_DOCK_NO_TASK_*` 时先跑它，比逐层猜字段名快得多。
     */
    fun dumpTree(): List<String> {
        val lines = ArrayList<String>(8)
        runCatching {
            val atms = OemReflect.readField(controller, "mAtms")
            if (atms == null) {
                lines.add("atms=null")
                return lines
            }
            val root = OemReflect.readField(atms, "mRootWindowContainer")
            if (root == null) {
                lines.add("root=null")
                return lines
            }
            val display = OemReflect.callNoArg(root, "getTopFocusedDisplayContent")
            if (display == null) {
                lines.add("display=null_root=${root.javaClass.name}")
                return lines
            }
            lines.add("root=${root.javaClass.name} display=${display.javaClass.name}")
            walkTree(display, lines, 0)
            lines.add("collect=" + (tasksOfFocusedDisplay()?.size ?: -1))
        }.onFailure { lines.add("thrown=${it.javaClass.simpleName}:${it.message}") }
        dumpFloatHandles(lines)
        return lines
    }

    /** 浮标清单：确认「收进去了」到底是收了、锚点合不合理、有没有真的画出来。 */
    private fun dumpFloatHandles(lines: MutableList<String>) {
        runCatching {
            val handle =
                Class.forName(FLOAT_HANDLE_CONTROLLER, false, controller.javaClass.classLoader)
                    .getDeclaredMethod("getInstance")
                    .apply { isAccessible = true }
                    .invoke(null)
            val list = OemReflect.readField(handle, "mFloatHandleInfoList") as? List<*>
            lines.add("handles=" + (list?.size ?: -1))
            list?.take(MAX_DUMP_NODES)?.forEachIndexed { index, info ->
                if (info == null) return@forEachIndexed
                val task = OemReflect.readField(info, "flexibleTaskInfo")
                lines.add(
                    "h$index pkg=${OemReflect.readField(info, "packageName")}" +
                        " mode=${OemReflect.readField(info, "mCurrentMode")}" +
                        " vis=${OemReflect.readField(info, "isFloatVisible")}" +
                        " anchor=${OemReflect.readField(info, "mCurIconViewAnchorTop")}" +
                        " task=${OemReflect.taskIdOf(task)}",
                )
            }
        }.onFailure { lines.add("handles_thrown=${it.javaClass.simpleName}") }
    }

    private fun walkTree(node: Any, out: MutableList<String>, depth: Int) {
        if (depth > MAX_TASK_WALK_DEPTH || out.size >= MAX_DUMP_NODES) return
        val task = OemReflect.callNoArg(node, "asTask")
        val childCount = OemReflect.callNoArg(node, "getChildCount") as? Int ?: 0
        val label = node.javaClass.name.substringAfterLast('.')
        val detail =
            if (task != null) " ->task#${OemReflect.taskIdOf(task)}_${packageOfTask(task)}" else ""
        out.add("  ".repeat(depth) + label + " c" + childCount + detail)
        if (task != null) return
        if (childCount <= 0) return
        val childAt = OemReflect.method(node.javaClass, "getChildAt", 1) ?: return
        childAt.isAccessible = true
        for (index in 0 until childCount) {
            val child = runCatching { childAt.invoke(node, index) }.getOrNull() ?: continue
            walkTree(child, out, depth + 1)
        }
    }

    /** 回到桌面后调用（主线程）：按包名找到那个应用的全屏任务并收成浮标。 */
    fun dockOnReturnHome(packageName: String) {
        val tasks = tasksOfFocusedDisplay()
        if (tasks == null) {
            logOnce("AUTO_DOCK_NO_TASKS")
            return
        }
        val mine = tasks.filter { packageOfTask(it) == packageName }
        if (mine.isEmpty()) {
            logOnce("AUTO_DOCK_NO_TASK_${packageName}_${describe(tasks)}")
            return
        }
        val task =
            mine.firstOrNull { !isFlexibleScenario(it) }
                ?: run {
                    logger("AUTO_DOCK_SKIP_WINDOW_$packageName", null)
                    null
                }
        if (task == null) return
        val taskId = OemReflect.taskIdOf(task)
        if (isPending(taskId)) {
            logger("AUTO_DOCK_PENDING_$packageName", null)
            return
        }
        markPending(taskId)
        // 此刻窗口仍是全屏，bounds 就是收窗动画的起点。
        val startBounds = boundsOf(task)
        dock(task, packageName, startBounds)
    }

    private fun dock(task: Any, packageName: String, startBounds: Rect?) {
        val state = ColorOsFlexibleWindowState.zoomStateOf(task)
        if (state == MINI_STATE || state == READY_STATE) {
            logger("AUTO_DOCK_ALREADY_${state}_$packageName", null)
            return
        }
        if (isFlexibleScenario(task)) {
            logger("AUTO_DOCK_SKIP_WINDOW_$packageName", null)
            return
        }
        logger("AUTO_DOCK_DOCKING_$packageName", null)
        if (directToFloat(task, packageName, startBounds)) {
            logger("AUTO_DOCKED_$packageName", null)
            return
        }
        logger("AUTO_DOCK_DIRECT_FAILED_$packageName", null)
        convert(task, packageName, startBounds, waited = 0L, invoked = 0)
    }

    /**
     * 兜底链路：先转成小窗再收浮标。每 [STEP_MS] 轮一次，转换入口按 [INVOKE_AT] 的节奏重试——
     * 回桌面转场期间系统会拒掉或吞掉这次转换，只调一次就会漏。
     */
    private fun convert(
        task: Any,
        packageName: String,
        startBounds: Rect?,
        waited: Long,
        invoked: Int,
    ) {
        val state = ColorOsFlexibleWindowState.zoomStateOf(task)
        if (state == ORDINARY_STATE || state == MINI_STATE || state == READY_STATE) {
            logger("AUTO_DOCK_ZOOMED_${packageName}_w$waited", null)
            exitToFloat(task, packageName)
            return
        }
        if (waited >= MAX_WAIT_MS || invoked >= MAX_INVOKES) {
            logger("AUTO_DOCK_ZOOM_TIMEOUT_${packageName}_z${state}_i$invoked", null)
            return
        }
        if (invoked < INVOKE_AT.size && waited >= INVOKE_AT[invoked]) {
            val focused = isTaskFocused(task) && isTaskVisible(task)
            val how = if (focused && invoked % 2 == 0) "switch" else "task"
            val accepted = if (how == "switch") switchFocusedToZoom(task) else fullscreenToZoom(task)
            logger(
                "AUTO_DOCK_CONVERT_${how}_" + (if (accepted) 1 else 0) + "_${packageName}" +
                    "_z${state}_w$waited",
                null,
            )
            handler.postDelayed(
                { convert(task, packageName, startBounds, waited + STEP_MS, invoked + 1) },
                STEP_MS,
            )
            return
        }
        handler.postDelayed(
            { convert(task, packageName, startBounds, waited + STEP_MS, invoked) },
            STEP_MS,
        )
    }

    /** 「全屏 → 小窗」：目标此刻仍是聚焦的全屏任务时，用系统自己的就地切换。 */
    private fun switchFocusedToZoom(task: Any): Boolean {
        val result =
            runCatching {
                val service = flexibleService() ?: return@runCatching "no_service"
                val method = OemReflect.method(service.javaClass, "switchFocusedTaskToZoom", 1)
                    ?: return@runCatching "no_method"
                method.isAccessible = true
                method.invoke(service, task)
                "ok"
            }
        result.exceptionOrNull()?.let { logger("AUTO_DOCK_SWITCH_ERROR", it) }
        return result.getOrNull() == "ok"
    }

    /** 「全屏 → 小窗」：按 Task 转，不要求焦点（已经回到桌面时走这条）。 */
    private fun fullscreenToZoom(task: Any): Boolean {
        val result =
            runCatching {
                val service = flexibleService() ?: return@runCatching "no_service"
                val method =
                    OemReflect.method(service.javaClass, "fullscreenToZoom", task.javaClass)
                        ?: OemReflect.method(service.javaClass, "fullscreenToZoom", 1)
                        ?: return@runCatching "no_method"
                method.isAccessible = true
                method.invoke(service, task)
                "ok"
            }
        result.exceptionOrNull()?.let { logger("AUTO_DOCK_ZOOM_ERROR", it) }
        val reason = result.getOrNull() as? String
        if (reason != "ok") {
            logOnce("AUTO_DOCK_ZOOM_REJECT_" + (reason ?: "exception"))
            return false
        }
        return true
    }

    private fun flexibleService(): Any? = OemReflect.readField(controller, "mFlexibleWindowManagerService")

    private fun exitToFloat(task: Any, packageName: String) {
        if (OemReflect.callOne(controller, "isFlexibleTaskAndHasCaption", task) != true) {
            logger("AUTO_DOCK_NO_CAPTION_$packageName", null)
        }
        val result = runCatching { submitFloatExit(task) }
        result.exceptionOrNull()?.let { logger("AUTO_DOCK_EXIT_ERROR", it) }
        logger(
            if (result.getOrDefault(false)) "AUTO_DOCKED_$packageName" else "AUTO_DOCK_FAILED_$packageName",
            null,
        )
    }

    private fun submitFloatExit(task: Any): Boolean {
        val loader = controller.javaClass.classLoader
        val strategyClass = Class.forName(EXIT_FLEXIBLE_TASK_TO_FLOAT_STRATEGY, false, loader)
        val taskClass = Class.forName(TASK_CLASS, false, loader)
        val constructor =
            strategyClass.declaredConstructors.firstOrNull { candidate ->
                candidate.parameterTypes.size == 3 &&
                    candidate.parameterTypes[0] == taskClass &&
                    candidate.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                    candidate.parameterTypes[2] == Rect::class.java
            } ?: return false
        constructor.isAccessible = true
        val bounds = boundsOf(task) ?: Rect()
        val strategy = constructor.newInstance(task, false, bounds)
        strategyClass.methods
            .firstOrNull { it.name == "setSourceFrom" && it.parameterTypes.size == 1 }
            ?.let { setter ->
                setter.isAccessible = true
                runCatching { setter.invoke(strategy, 1) }
            }
        // **不要** setNoAnimation(true)：那条分支在任务还没进浮动列表时走的是
        // resetFlexibleTaskToFullScreen，根本不会生成浮标。
        val baseClass = Class.forName(ABS_FLEXIBLE_TASK_EXIT_STRATEGY, false, loader)
        val inner = controller.javaClass.getMethod("exitFlexibleTaskWindowInnerLocked", baseClass)
        inner.isAccessible = true
        inner.invoke(controller, strategy)
        return true
    }

    /**
     * 直建浮标：跳过小窗形态，把全屏任务直接收成贴边浮标。
     *
     * 顺序不能颠倒 —— `exitFlexibleTask` 里有一句「不在浮标列表就 resetFlexibleTaskToFullScreen」，
     * 所以必须先 `addFloatHandle` 入列，再调 `exitFlexibleTask(task, true, 16, 1)` 迁移任务状态。
     *
     * FlexibleTaskInfo 的 launchBounds 故意留空：点浮标时系统走「按屏幕比例重算默认 bounds」
     * 的分支，得到一个普通小窗；填了 calcFlexibleInfo 的结果会得到迷你窗尺寸（点开极小窗）。
     */
    private fun directToFloat(task: Any, packageName: String, startBounds: Rect?): Boolean {
        val loader = controller.javaClass.classLoader
        val handle =
            runCatching {
                Class.forName(FLOAT_HANDLE_CONTROLLER, false, loader)
                    .getDeclaredMethod("getInstance")
                    .apply { isAccessible = true }
                    .invoke(null)
            }.getOrNull() ?: run {
                logOnce("AUTO_DOCK_DIRECT_NO_HANDLE")
                return false
            }
        val taskId = OemReflect.taskIdOf(task)
        if (taskId < 0) {
            logOnce("AUTO_DOCK_DIRECT_NO_TASK_ID")
            return false
        }
        if (OemReflect.callOne(handle, "isInFloatingList", taskId) == true) {
            logOnce("AUTO_DOCK_DIRECT_ALREADY_FLOATING")
            return true
        }
        val bounds = startBounds ?: boundsOf(task)
        // 浮标竖向锚点：全屏 bounds 的 top 是 0，直接传会落在最上角；取 60% 高度，落在右侧中部。
        val centerX = bounds?.centerX() ?: 0
        val anchorY = bounds?.let { (it.top + it.height() * BALL_ANCHOR_FRACTION).toInt() } ?: 0
        val info = buildFloatHandleInfo(handle, task, packageName, centerX, anchorY) ?: return false
        ensureRevealListener(handle)
        revealTaskId = taskId
        val added =
            runCatching {
                val add =
                    handle.javaClass.declaredMethods
                        .filter { method ->
                            method.name == "addFloatHandle" &&
                                (method.parameterCount == 2 || method.parameterCount == 3) &&
                                method.parameterTypes[0].isAssignableFrom(info.javaClass)
                        }
                        .maxByOrNull { it.parameterCount }
                        ?: return@runCatching false
                add.isAccessible = true
                // 第三参 needGrowthAnim 必须 true：传 false 会建出停在不可见状态的窗口。
                if (add.parameterCount == 3) {
                    add.invoke(handle, info, FLOAT_FLAG_ADD, true)
                } else {
                    add.invoke(handle, info, FLOAT_FLAG_ADD)
                }
                true
            }.getOrDefault(false)
        if (!added) {
            revealTaskId = -1
            logOnce("AUTO_DOCK_DIRECT_ADD_FAILED")
            return false
        }
        logger(
            "AUTO_DOCK_DIRECT_ADDED_task${taskId}_$packageName" +
                "_side" + OemReflect.readField(info, "side") +
                "_state" + OemReflect.callNoArg(info, "getFlexibleTaskState"),
            null,
        )
        val moved =
            runCatching {
                val exit = OemReflect.method(controller.javaClass, "exitFlexibleTask", 4)
                    ?: return@runCatching false
                exit.isAccessible = true
                exit.invoke(controller, task, true, FLOAT_EXIT_TO, FLOAT_SOURCE_FROM)
                true
            }.onFailure { logger("AUTO_DOCK_DIRECT_EXIT_ERROR", it) }
                .getOrDefault(false)
        if (!moved) {
            // 迁移失败分两种：任务还可见 → 撤掉浮标回退两步链路；已经不可见 → 浮标是用户回到
            // 这个应用的唯一入口，撤掉等于把应用弄丢，保留并算成功。
            if (isTaskVisible(task)) {
                revealTaskId = -1
                runCatching {
                    OemReflect.method(handle.javaClass, "removeFloatHandle", 4)
                        ?.apply { isAccessible = true }
                        ?.invoke(handle, taskId, task, false, 0)
                }
                logOnce("AUTO_DOCK_DIRECT_EXIT_FAILED_VISIBLE")
                return false
            }
            logger("AUTO_DOCK_DIRECT_EXIT_FAILED_HIDDEN_task$taskId", null)
            return true
        }
        logger("AUTO_DOCK_DIRECT_EXIT_OK_task$taskId", null)
        return true
    }

    /** 注册浮标视图挂载监听：视图一挂上窗口就把目标浮标切到展开态（显示且可点）。 */
    private fun ensureRevealListener(handle: Any) {
        if (revealListener != null && revealListenerHandle === handle) return
        val loader = handle.javaClass.classLoader
        val iface =
            runCatching {
                Class.forName(REVEAL_LISTENER_CLASS, false, loader)
            }.getOrNull()
        val register =
            OemReflect.method(handle.javaClass, "registerHandleViewStateChange", 1)
        if (iface == null || register == null) {
            logOnce("AUTO_DOCK_REVEAL_NO_LISTENER")
            return
        }
        val listener =
            runCatching {
                java.lang.reflect.Proxy.newProxyInstance(
                    loader,
                    arrayOf(iface),
                ) { _, method, args ->
                    if (method.name == "onFloatHandleViewAdded" && args != null && args.size >= 2) {
                        val addedInfo = args[1]
                        val addedTaskId =
                            (OemReflect.callNoArg(addedInfo, "getTaskId") as? Int)
                                ?: (OemReflect.readField(addedInfo, "taskId") as? Int)
                                ?: -1
                        if (addedTaskId >= 0 && addedTaskId == revealTaskId) {
                            revealTaskId = -1
                            val uiHandler =
                                OemReflect.readField(
                                    OemReflect.readField(controller, "mAtms"),
                                    "mUiHandler",
                                ) as? Handler
                            if (uiHandler != null) {
                                uiHandler.post { revealFloatHandle(handle, addedTaskId) }
                            } else {
                                revealFloatHandle(handle, addedTaskId)
                            }
                        }
                    }
                    null
                }
            }.getOrNull() ?: return
        val registered =
            runCatching {
                register.invoke(handle, listener)
                true
            }.getOrDefault(false)
        if (!registered) {
            logOnce("AUTO_DOCK_REVEAL_REGISTER_FAILED")
            return
        }
        revealListener = listener
        revealListenerHandle = handle
    }

    /** 把已挂载的浮标切到展开态：alpha=1、skipClickFlag=0，随后按系统节奏收起成贴边态。 */
    private fun revealFloatHandle(handle: Any, taskId: Int) {
        val switched =
            runCatching {
                val loader = handle.javaClass.classLoader
                val transactionClass =
                    Class.forName("android.view.SurfaceControl\$Transaction", false, loader)
                val transaction = transactionClass.getConstructor().newInstance()
                val switch =
                    OemReflect.method(handle.javaClass, "switchToFullMode", 4) ?: return@runCatching false
                switch.invoke(handle, taskId, true, transaction, null) as? Boolean ?: false
            }.getOrDefault(false)
        if (switched) {
            logger("AUTO_DOCK_HANDLE_SHOWN_task$taskId", null)
            return
        }
        val reset =
            runCatching {
                val manager = OemReflect.readField(handle, "mFloatManager") ?: return@runCatching false
                val resetMethod = OemReflect.method(manager.javaClass, "resetToFullMode", 1)
                    ?: return@runCatching false
                resetMethod.invoke(manager, true) as? Boolean ?: false
            }.getOrDefault(false)
        logger(
            if (reset) "AUTO_DOCK_HANDLE_SHOWN_task$taskId"
            else "AUTO_DOCK_HANDLE_SHOW_FAILED_task$taskId",
            null,
        )
    }

    /** 造一个只带「普通小窗」语义的 FloatHandleInfo；拿不到返回 null。 */
    private fun buildFloatHandleInfo(
        handle: Any,
        task: Any,
        packageName: String,
        centerX: Int,
        top: Int,
    ): Any? {
        val flexibleTaskInfo = buildBareFlexibleTaskInfo() ?: return null
        val create =
            handle.javaClass.declaredMethods
                .filter { method ->
                    method.name == "createFloatHandleInfo" &&
                        method.parameterCount == 4 &&
                        method.parameterTypes.last().isAssignableFrom(task.javaClass)
                }
                .onEach { runCatching { it.isAccessible = true } }
        if (create.isEmpty()) {
            logOnce("AUTO_DOCK_DIRECT_NO_CREATE_INFO")
            return null
        }
        for (method in create) {
            var intSeen = 0
            val filled =
                method.parameterTypes.map { type ->
                    when {
                        type.isAssignableFrom(task.javaClass) -> task
                        type == Int::class.javaPrimitiveType -> {
                            val value = if (intSeen == 0) centerX else top
                            intSeen++
                            value
                        }
                        type.isAssignableFrom(flexibleTaskInfo.javaClass) -> flexibleTaskInfo
                        else -> null
                    }
                }
            val info = runCatching { method.invoke(handle, *filled.toTypedArray()) }.getOrNull()
                ?: continue
            // createFloatHandleInfo 用 componentName 推包名，个别任务推不出来，补一次。
            runCatching {
                if (OemReflect.readField(info, "packageName") == null) {
                    val field =
                        info.javaClass.declaredFields.firstOrNull { it.name == "packageName" }
                            ?: return@runCatching
                    field.isAccessible = true
                    field.set(info, packageName)
                }
            }
            runCatching {
                OemReflect.method(info.javaClass, "setFlexibleTaskState", 1)
                    ?.apply { isAccessible = true }
                    ?.invoke(info, ORDINARY_STATE)
            }
            return info
        }
        return null
    }

    /**
     * 空的 FlexibleTaskInfo：launchBounds 留空（点浮标时系统自己算普通小窗 bounds），
     * flexibleState 标成普通小窗，resizeMode 1 = 可缩放。
     */
    private fun buildBareFlexibleTaskInfo(): Any? {
        val loader = controller.javaClass.classLoader
        val builderClass =
            runCatching { Class.forName(FLEXIBLE_TASK_INFO_BUILDER, false, loader) }.getOrNull()
                ?: return null
        val builder =
            runCatching {
                builderClass.declaredConstructors.firstOrNull { it.parameterCount == 1 }
                    ?.apply { isAccessible = true }
                    ?.newInstance(null)
            }.getOrNull() ?: return null
        runCatching {
            builderClass.getMethod("setLaunchBounds", Rect::class.java).invoke(builder, Rect())
            builderClass.getMethod("setScale", Float::class.javaPrimitiveType).invoke(builder, 1.0f)
            builderClass.getMethod("setResizeMode", Int::class.javaPrimitiveType).invoke(builder, 1)
            builderClass.getMethod("setFlexibleState", Int::class.javaPrimitiveType)
                .invoke(builder, ORDINARY_STATE)
            builderClass.getMethod("setCornerRadius", Int::class.javaPrimitiveType).invoke(builder, -1)
        }.onFailure { logger("AUTO_DOCK_DIRECT_INFO_BUILD_ERROR", it) }
        return runCatching { builderClass.getMethod("build").invoke(builder) }.getOrNull()
    }

    private fun isPending(taskId: Int): Boolean {
        if (taskId < 0) return false
        return taskId == pendingTaskId && SystemClock.uptimeMillis() - pendingAt < PENDING_WINDOW_MS
    }

    private fun markPending(taskId: Int) {
        pendingTaskId = taskId
        pendingAt = SystemClock.uptimeMillis()
    }

    /** 任务清单快照（诊断用）：包名|f焦点v可见z形态。 */
    private fun describe(tasks: List<Any>): String =
        tasks.take(6).joinToString(",") { task ->
            val packageName = packageOfTask(task) ?: "?"
            val focus = if (isTaskFocused(task)) 1 else 0
            val visible = if (isTaskVisible(task)) 1 else 0
            "$packageName|f${focus}v${visible}z${ColorOsFlexibleWindowState.zoomStateOf(task)}"
        }

    private fun logOnce(code: String) {
        if (!reported.add(code)) return
        logger(code, null)
    }

    private fun isFlexibleScenario(task: Any): Boolean =
        OemReflect.callOne(controller, "isTaskInFlexibleScenario", task) as? Boolean ?: false

    private fun isTaskFocused(task: Any): Boolean =
        OemReflect.callNoArg(task, "isFocused") as? Boolean ?: false

    private fun isTaskVisible(task: Any): Boolean =
        OemReflect.callNoArg(task, "isVisible") as? Boolean ?: false

    private fun boundsOf(task: Any): Rect? = OemReflect.callNoArg(task, "getBounds") as? Rect

    private fun tasksOfFocusedDisplay(): List<Any>? =
        try {
            val atms = OemReflect.readField(controller, "mAtms") ?: return null
            val root = OemReflect.readField(atms, "mRootWindowContainer") ?: return null
            val display = OemReflect.callNoArg(root, "getTopFocusedDisplayContent") ?: return null
            val collected = ArrayList<Any>(8)
            collectTasks(display, collected, 0)
            collected
        } catch (exception: ReflectiveOperationException) {
            logger("AUTO_DOCK_TASK_SCAN_FAILED", exception)
            null
        } catch (exception: RuntimeException) {
            logger("AUTO_DOCK_TASK_SCAN_FAILED", exception)
            null
        }

    /** 只沿 DisplayArea / DisplayContent 下钻；任务节点一命中就收。 */
    private fun collectTasks(container: Any, out: MutableList<Any>, depth: Int) {
        if (depth > MAX_TASK_WALK_DEPTH) return
        if (OemReflect.callNoArg(container, "asTask") != null) {
            out.add(OemReflect.callNoArg(container, "asTask")!!)
            return
        }
        val typeName = container.javaClass.name
        if (!typeName.contains("DisplayArea") &&
            !typeName.contains("DisplayContent") &&
            !typeName.contains("RootWindowContainer")
        ) {
            return
        }
        val count = OemReflect.callNoArg(container, "getChildCount") as? Int ?: 0
        if (count <= 0) return
        val childAt = OemReflect.method(container.javaClass, "getChildAt", 1) ?: return
        childAt.isAccessible = true
        for (index in 0 until count) {
            val child = runCatching { childAt.invoke(container, index) }.getOrNull() ?: continue
            collectTasks(child, out, depth + 1)
        }
    }

    private fun packageOfTask(task: Any): String? {
        (OemReflect.callNoArg(task, "getBaseIntent") as? android.content.Intent)
            ?.component?.packageName?.let { return it }
        (OemReflect.callNoArg(task, "getRealActivity") as? android.content.ComponentName)
            ?.packageName?.let { return it }
        listOf("topRunningActivity", "getRootActivity", "getTopNonFinishingActivity").forEach { name ->
            val activity = OemReflect.callNoArg(task, name) ?: return@forEach
            (OemReflect.readField(activity, "packageName") as? String)?.let { return it }
        }
        return null
    }

    private companion object {
        /** FloatHandleController.FLAG_ADD_FLOAT：新加一个浮标。 */
        const val FLOAT_FLAG_ADD = 1

        /** exitFlexibleTask 的 flexibleCustomTransition：16 = 收到浮标（原厂 ToFloat 用的值）。 */
        const val FLOAT_EXIT_TO = 16

        /** 收窗来源：1 = 手势上滑回桌面。 */
        const val FLOAT_SOURCE_FROM = 1

        /** 浮标竖向锚点占窗口高度的比例。 */
        const val BALL_ANCHOR_FRACTION = 0.6f

        /** ColorOS 浮窗形态：1 普通小窗 / 2 迷你窗 / 8 贴边悬挂。 */
        const val ORDINARY_STATE = 1
        const val MINI_STATE = 2
        const val READY_STATE = 8

        const val FLOAT_HANDLE_CONTROLLER = "com.android.server.wm.FloatHandleController"
        const val FLOAT_HANDLE_INFO_CLASS = "com.android.server.wm.floathandle.FloatHandleInfo"
        const val REVEAL_LISTENER_CLASS =
            "com.android.server.wm.FloatHandleController\$IHandleViewStateChangeListener"
        const val FLEXIBLE_TASK_INFO_BUILDER = "com.android.server.wm.FlexibleTaskInfo\$Builder"
        const val EXIT_FLEXIBLE_TASK_TO_FLOAT_STRATEGY =
            "com.android.server.wm.ExitFlexibleTaskToFloatStrategy"
        const val ABS_FLEXIBLE_TASK_EXIT_STRATEGY =
            "com.android.server.wm.AbsFlexibleTaskExitStrategy"
        const val TASK_CLASS = "com.android.server.wm.Task"

        const val STEP_MS = 40L
        const val MAX_WAIT_MS = 1800L
        const val MAX_INVOKES = 4
        const val PENDING_WINDOW_MS = 2500L
        const val MAX_TASK_WALK_DEPTH = 8

        /** 树诊断最多打这么多行，避免异常结构把日志刷满。 */
        const val MAX_DUMP_NODES = 80

        /** 第 n 次转换调用最早在「开始后多少毫秒」发起：回桌面转场期间被拒时要留重试余量。 */
        val INVOKE_AT = longArrayOf(0L, 300L, 700L, 1100L)
    }
}
