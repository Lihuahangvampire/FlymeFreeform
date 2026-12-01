package io.github.mangi.flymefreeform.hook.zoom

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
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
 * 和服务端另一条（迷你窗）一致：按住 [HOLD_MS] 且位移不超过 [SLOP_PX] 才算长按；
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

    private class PressState {
        var downAt = 0L
        var x = 0f
        var y = 0f
        var armed = false
        var fired = false
        var pending: Runnable? = null
        var packageName: String? = null
        var taskId = -1
    }

    private val states = java.util.Collections.synchronizedMap(
        java.util.IdentityHashMap<Any, PressState>(),
    )

    /** 诊断日志节流：各一秒一行。 */
    private var lastDownLog = 0L
    private var lastMissLog = 0L
    private var lastMultiLog = 0L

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
        return snapshot.enabled && snapshot.miniLongPressMuteActive
    }

    private fun handleTouch(owner: Any, event: MotionEvent): Boolean {
        val state = states[owner] ?: PressState().also { states[owner] = it }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelPending(state)
                state.fired = false
                state.armed = false
                if (!isActive()) return false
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
                val runnable = Runnable { fire(state) }
                state.pending = runnable
                handler.postDelayed(runnable, HOLD_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!state.armed) return false
                val dx = event.x - state.x
                val dy = event.y - state.y
                if (dx * dx + dy * dy > SLOP_PX * SLOP_PX) cancel(state)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasFired = state.fired
                cancel(state)
                state.fired = false
                return wasFired
            }
        }
        return false
    }

    private fun fire(state: PressState) {
        if (!state.armed) return
        state.armed = false
        state.fired = true
        val packageName = state.packageName ?: return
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

    /** 浮标里挂着的信息列表；多图标时取第一个，并每秒最多记一行数量。 */
    private fun targetOf(owner: Any): Pair<String, Int>? {
        val list =
            runCatching {
                val getter = owner.javaClass.getMethod("getFloatHandleInfoList")
                getter.invoke(owner) as? List<*>
            }.getOrNull() ?: return null
        val first = list.firstOrNull { it != null } ?: return null
        if (list.size > 1) {
            val at = SystemClock.uptimeMillis()
            if (at - lastMultiLog > 1000L) {
                lastMultiLog = at
                log(Log.INFO, "PILL_TOUCH_MULTI_n" + list.size, null)
            }
        }
        return infoOf(first)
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

        /** 与迷你窗那条一致：按住 280ms 即算长按。 */
        const val HOLD_MS = 280L

        /** 位移容差：超过就不算「按住不动」。 */
        const val SLOP_PX = 40f
    }
}
