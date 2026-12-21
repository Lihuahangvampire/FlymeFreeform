package io.github.mangi.flymefreeform.hook.zoom

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.floatStripLongPressMuteActive
import io.github.mangi.flymefreeform.config.floatStripLongPressPauseActive
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration

/**
 * @author bomo 长按**贴边浮标**静音 / 再长按恢复（system_server 侧，真正生效的那一条）。
 *
 * ## 为什么要重写一版
 *
 * 之前挂在 SystemUI 的 `com.oplus.zoom.ui.floathandle.FloatHandleTouchHandler` 上，
 * 真机上按了小条毫无反应。查窗口表才发现：浮标那个窗口
 * `OplusOSZoomFloatHandleView#97` 的 `mSession` 指向 **system_server**（uid 1000），
 * 也即这条小条是 system_server 用 WindowManager 直接加的 View，
 * SystemUI 里那套同名类根本收不到触摸。
 *
 * 这个 ROM 的浮标实现在 `oplus-services.jar` 的
 * `com.android.server.wm.floathandle.FloatHandleView`，触摸入口同样是
 * `processTouchEvent(MotionEvent)`。
 *
 * ## 手感
 *
 * 和服务端另一条（迷你窗）一致：按住 [HOLD_MS] 且位移不超过 [SLOP_DP] 才算长按；
 * 触发后吞掉这次抬手，避免系统再把它当成单击去把窗口展开。读取目标是浮标自己的
 * `getFloatHandleInfoList()`（一个浮标里可能并排两个图标，取第一个并记一行数量诊断）。
 */
@SuppressLint("PrivateApi")
internal class PillTouchMuteHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val onToggle: (packageName: String, taskId: Int) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())

    /** 位移容差按当前系统显示密度折算（参考机 640dpi 为 80px）。 */
    private val slopPx: Float
        get() = SLOP_DP * android.content.res.Resources.getSystem().displayMetrics.density

    private class PressState {
        var downAt = 0L
        var x = 0f
        var y = 0f
        var armed = false
        var fired = false
        var pending: Runnable? = null
        var packageName: String? = null
        var taskId = -1

        /** 正在按的那个浮标 View，用来给一次长按震动反馈。 */
        var owner: Any? = null
    }

    private val states = java.util.Collections.synchronizedMap(
        java.util.IdentityHashMap<Any, PressState>(),
    )

    /** 诊断日志节流：各一秒一行。 */
    private var lastDownLog = 0L
    private var lastMissLog = 0L
    private var lastMultiLog = 0L

    /** 现场快照只打一次：字段列表属于代码结构，打多了只是噪声。 */
    private var dumped = false

    fun install(classLoader: ClassLoader) {
        val target = runCatching { classLoader.loadClass(VIEW_CLASS) }.getOrNull()
        if (target == null) {
            log(Log.WARN, "PILL_TOUCH_CLASS_MISSING", null)
            return
        }
        val method =
            runCatching { target.getDeclaredMethod("processTouchEvent", MotionEvent::class.java) }
                .getOrNull()
        if (method == null) {
            log(Log.WARN, "PILL_TOUCH_METHOD_MISSING", null)
            return
        }
        runCatching {
            method.isAccessible = true
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.pill_touch_mute")
                .intercept { chain ->
                    val owner = chain.thisObject
                    val event = chain.args.firstOrNull() as? MotionEvent
                    if (owner == null || event == null) {
                        return@intercept chain.proceed()
                    }
                    if (handleTouch(owner, event)) true else chain.proceed()
                }
        }.onFailure {
            log(Log.WARN, "PILL_TOUCH_HOOK_FAILED", it)
            return
        }
        log(Log.INFO, "PILL_TOUCH_INSTALLED", null)
    }

    private fun log(priority: Int, code: String, throwable: Throwable?) =
        module.log(priority, TAG, code, throwable)

    private fun isActive(): Boolean {
        val snapshot = configuration.snapshot
        return snapshot.enabled &&
            (snapshot.floatStripLongPressMuteActive || snapshot.floatStripLongPressPauseActive)
    }

    /**
     * 只旁听，不接管。
     *
     * 早期版本在按住到阈值时就触发，并把随后的抬手吞掉；真机结果是：小条松手后不回弹，
     * 停在手指离开的位置，还要再点一下才收回去——因为原厂的抬手事件被我们吃掉了，
     * 它自己的回弹/收起动画就没机会跑。现在改成**抬手时判定**，任何事件都不拦截，
     * 原厂那条长按拖拽与回弹照常走，我们只在这条流里读一下时长与位移。
     */
    private fun handleTouch(owner: Any, event: MotionEvent): Boolean {
        val state = states[owner] ?: PressState().also { states[owner] = it }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelPending(state)
                state.fired = false
                state.armed = false
                if (!isActive()) return false
                state.owner = owner
                state.x = event.x
                state.y = event.y
                state.downAt = SystemClock.uptimeMillis()
                val now = targetOf(owner)
                if (now == null) {
                    val at = SystemClock.uptimeMillis()
                    if (at - lastMissLog > 1000L) {
                        lastMissLog = at
                        log(Log.WARN, "PILL_TOUCH_NO_TARGET", null)
                    }
                    return false
                }
                state.packageName = now.first
                state.taskId = now.second
                state.armed = true
                val at = SystemClock.uptimeMillis()
                if (at - lastDownLog > 1000L) {
                    lastDownLog = at
                    log(
                        Log.INFO,
                        "PILL_TOUCH_DOWN_" + now.first + "_t" + now.second,
                        null,
                    )
                }
                // 按住够久就当场生效，不等抬手：用户是靠「声音关了没有」来判断长按有没有成功，
                // 等到抬手才动声音，手感是反的。这里只触发动作，不拦截任何事件，
                // 抬手照样交给原厂，回弹动画不受影响。
                val runnable = Runnable { fire(state) }
                state.pending = runnable
                handler.postDelayed(runnable, HOLD_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!state.armed) return false
                val dx = event.x - state.x
                val dy = event.y - state.y
                if (dx * dx + dy * dy > slopPx * slopPx) cancel(state)
            }
            MotionEvent.ACTION_UP -> {
                // 抬手只是收尾：定时器还没到就跑完的（手快的人），在这里补判一次；
                // 已经响应过的什么都不做。事件始终放行，回弹交给原厂。
                val held = SystemClock.uptimeMillis() - state.downAt
                if (state.armed && !state.fired && held >= HOLD_MS) fire(state)
                cancel(state)
                state.fired = false
            }
            MotionEvent.ACTION_CANCEL -> {
                cancel(state)
                state.fired = false
            }
        }
        return false
    }

    private fun fire(state: PressState) {
        if (!state.armed) return
        state.armed = false
        state.fired = true
        val packageName = state.packageName ?: return
        // 长按生效的那一刻给一次震动：这是「已经收下了」的唯一即时反馈，否则用户只能靠听。
        runCatching {
            (state.owner as? android.view.View)
                ?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        }
        runCatching { onToggle(packageName, state.taskId) }
            .onSuccess {
                log(
                    Log.INFO,
                    "PILL_TOUCH_FIRE_" + packageName + "_t" + state.taskId,
                    null,
                )
            }
            .onFailure { log(Log.WARN, "PILL_TOUCH_FIRE_FAILED_" + packageName, it) }
    }

    private fun cancel(state: PressState) {
        state.armed = false
        cancelPending(state)
    }

    private fun cancelPending(state: PressState) {
        state.pending?.let { handler.removeCallbacks(it) }
        state.pending = null
    }

    /**
     * 浮标里挂着的信息列表；多图标时取第一个，并每秒最多记一行数量。
     *
     * 注意 `FloatHandleView#getFloatHandleInfoList()` 在这个 ROM 上是 **private**，
     * 用 `getMethod` 取不到（p3.17 的 NO_TARGET 就是栽在这）。所以这里按「私有方法 →
     * 控制器上的同名方法 → 控制器里的 Info 集合字段」三级往下退，每一级失败都留一行码。
     */
    private fun targetOf(owner: Any): Pair<String, Int>? {
        val list = infoListOf(owner) ?: return null
        if (list.isEmpty()) {
            reportMiss("PILL_TOUCH_LIST_EMPTY")
            return null
        }
        val first = list.firstOrNull { it != null } ?: return null
        if (list.size > 1) {
            val at = SystemClock.uptimeMillis()
            if (at - lastMultiLog > 1000L) {
                lastMultiLog = at
                log(Log.INFO, "PILL_TOUCH_MULTI_n" + list.size, null)
            }
        }
        val resolved = infoOf(first)
        if (resolved == null) reportMiss("PILL_TOUCH_INFO_NO_PKG")
        return resolved
    }

    private fun infoListOf(owner: Any): List<*>? {
        // 一级：控制器上的 `mFloatHandleInfoList`（CopyOnWriteArrayList<FloatHandleInfo>），
        // 这是本 ROM 里浮标信息的真源，dex 里核实过字段名与类型。
        val controller = OemReflect.readField(owner, "mFloatHandleController")
        if (controller != null) {
            val own = OemReflect.readField(controller, "mFloatHandleInfoList") as? List<*>
            if (!own.isNullOrEmpty()) return own
            invokeNoArg(controller, "getFloatHandleInfoList")?.let { return it as? List<*> }
            fieldValues(controller).forEach { value ->
                if (value is List<*> && value.isNotEmpty() && isInfo(value.first())) return value
            }
        }
        invokeNoArg(owner, "getFloatHandleInfoList")?.let { return it as? List<*> }
        // 兜底：这一个还没并进列表（刚加进浮标的瞬间），读「待添加」那条。
        val pending = OemReflect.readField(owner, "mPendingAddFloatHandleInfo")
        if (pending != null && infoOf(pending) != null) return listOf(pending)
        reportMiss("PILL_TOUCH_LIST_NULL")
        dumpOnce(owner)
        return null
    }

    /**
     * 一次性的现场快照：真机上「读不到应用」时，光靠一行码分不清是视图上压根没有信息字段，
     * 还是信息在别的字段/别的对象上。把 View 和它怀里那个控制器的字段名列一遍，
     * 每条只报一次，之后不再打。
     */
    private fun dumpOnce(owner: Any) {
        if (dumped) return
        dumped = true
        log(Log.WARN, "PILL_TOUCH_DUMP_VIEW_" + owner.javaClass.name, null)
        describeFields(owner).forEach { log(Log.WARN, it, null) }
        val controller = OemReflect.readField(owner, "mFloatHandleController")
        if (controller != null) {
            log(Log.WARN, "PILL_TOUCH_DUMP_CTRL_" + controller.javaClass.name, null)
            describeFields(controller).forEach { log(Log.WARN, it, null) }
        } else {
            log(Log.WARN, "PILL_TOUCH_DUMP_CTRL_NONE", null)
        }
    }

    /** `字段名:类型[=值摘要]`，只取非静态字段；列表给出大小，避免把大对象打进日志。 */
    private fun describeFields(target: Any): List<String> =
        generateSequence<Class<*>>(target.javaClass) { it.superclass }
            .takeWhile { it != Any::class.java }
            .flatMap { clazz ->
                clazz.declaredFields.asSequence()
                    .filter { !java.lang.reflect.Modifier.isStatic(it.modifiers) }
                    .map { field ->
                        val value =
                            runCatching {
                                field.isAccessible = true
                                field.get(target)
                            }.getOrNull()
                        val brief = when (value) {
                            null -> "null"
                            is List<*> -> "list" + value.size
                            is String -> value
                            else -> value.javaClass.simpleName
                        }
                        field.name + ":" + field.type.simpleName + "=" + brief
                    }
            }.toList()

    private fun invokeNoArg(target: Any, name: String): Any? =
        runCatching {
            val method =
                generateSequence<Class<*>>(target.javaClass) { it.superclass }
                    .flatMap { clazz -> clazz.declaredMethods.asSequence() }
                    .firstOrNull { it.name == name && it.parameterCount == 0 }
                    ?: return null
            method.isAccessible = true
            method.invoke(target)
        }.getOrNull()

    private fun fieldValues(target: Any): List<Any?> =
        generateSequence<Class<*>>(target.javaClass) { it.superclass }
            .flatMap { clazz ->
                clazz.declaredFields.asSequence().filter {
                    !java.lang.reflect.Modifier.isStatic(it.modifiers)
                }.map { field ->
                    runCatching {
                        field.isAccessible = true
                        field.get(target)
                    }.getOrNull()
                }
            }.toList()

    private fun isInfo(value: Any?): Boolean {
        if (value == null) return false
        val name = value.javaClass.simpleName
        return name == "FloatHandleInfo" || name.endsWith("FloatHandleInfo")
    }

    /** 同一个诊断码一秒最多一行：这类回调会跟着每次按下反复来。 */
    private fun reportMiss(code: String) {
        val at = SystemClock.uptimeMillis()
        if (at - lastMissLog > 1000L) {
            lastMissLog = at
            log(Log.WARN, code, null)
        }
    }

    private fun infoOf(info: Any): Pair<String, Int>? {
        val packageName =
            runCatching {
                info.javaClass.getMethod("getPackageName").invoke(info) as? String
            }.getOrNull()
                ?: OemReflect.readField(info, "packageName") as? String
        if (packageName.isNullOrEmpty()) return null
        val taskId =
            runCatching {
                info.javaClass.getMethod("getTaskId").invoke(info) as? Int
            }.getOrNull()
                ?: OemReflect.readField(info, "taskId") as? Int
                ?: -1
        return packageName to taskId
    }

    private companion object {
        const val TAG = "FlymeFreeform"

        /** 本 ROM 浮标 View（oplus-services.jar，system_server 进程内）。 */
        const val VIEW_CLASS = "com.android.server.wm.floathandle.FloatHandleView"

        /**
         * 长按判定阈值：本 ROM 自己的长按阈值是 **400ms**
         * （`FloatHandleView.LONG_PRESS_TIME_OUT = 400`，dex 里直接读到的常量）。
         * 取 450ms 是为了保证「我们认定长按时，原厂已经进入它自己的长按态」，
         * 这样抬手会走原厂的收尾（回弹/收边），不会因为被当成单击而把小窗展开。
         */
        const val HOLD_MS = 450L

        /** 位移容差：20dp（参考机 640dpi 为 80px）。 */
        const val SLOP_DP = 20f
    }
}
