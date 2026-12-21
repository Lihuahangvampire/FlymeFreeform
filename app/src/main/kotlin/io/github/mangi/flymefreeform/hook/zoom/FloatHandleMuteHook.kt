package io.github.mangi.flymefreeform.hook.zoom

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.floatStripLongPressMuteActive
import io.github.mangi.flymefreeform.config.floatStripLongPressPauseActive
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration

/**
 * @author bomo 长按**侧边收起的小条（贴边浮标）**静音 / 再长按恢复。
 *
 * ## 为什么单独一个钩子
 *
 * 迷你窗收成侧边那条之后，画面已经不在窗口里了，宿主是 SystemUI 的
 * `com.oplus.zoom.ui.floathandle.FloatHandleTouchHandler#processTouchEvent`，
 * 触摸根本不经过 system_server 的那条指针流——所以在窗口侧做判定永远等不到事件。
 * 这条路径只能挂在 SystemUI 进程里。
 *
 * ## 判定
 *
 * 只做「按住不放」这一件事：按住超过 [HOLD_MS]、位移不超过 [SLOP_DP] 才算数。
 * 一旦触发，这一下抬手会被吞掉（返回 true），否则系统会把它当成单击去把小窗展开。
 *
 * ## 谁去静音
 *
 * 音频只在 system_server 里（`AudioService`），SystemUI 这边够不到。所以这里只写一条
 * 一次性请求到 `Settings.Global`，由 system_server 侧（[MiniWindowMute]）落账并真正改音量。
 * 走设置而不是 Binder，是因为这条通道在本模块里已经用熟了：跨进程、不需要权限、
 * 丢了也只是这一次不生效，不会留下半截状态。
 */
@SuppressLint("PrivateApi")
internal class FloatHandleMuteHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val context: Context,
) {
    private val handler = Handler(Looper.getMainLooper())

    /** 位移容差按 dp 折算，随分辨率/显示大小变化。 */
    private val slopPx: Float
        get() = SLOP_DP * context.resources.displayMetrics.density

    /** 每个浮标 View 一套按压状态：浮标实例不固定，用身份表跟着实例走。 */
    private val states = java.util.Collections.synchronizedMap(
        java.util.IdentityHashMap<Any, PressState>(),
    )

    /** 两条诊断日志的节流时间戳（各一秒一行，避免每次按下都刷）。 */
    private var lastDownLog = 0L
    private var lastMissLog = 0L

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

    fun install(classLoader: ClassLoader) {
        val target =
            runCatching { classLoader.loadClass(HANDLER_CLASS) }.getOrNull()
        if (target == null) {
            module.log(Log.WARN, TAG, "FLOAT_HANDLE_MUTE_CLASS_MISSING", null)
            return
        }
        val method =
            runCatching { target.getDeclaredMethod("processTouchEvent", MotionEvent::class.java) }
                .getOrNull()
        if (method == null) {
            module.log(Log.WARN, TAG, "FLOAT_HANDLE_MUTE_METHOD_MISSING", null)
            return
        }
        runCatching {
            method.isAccessible = true
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.float_handle_mute_touch")
                .intercept { chain ->
                    val owner = chain.thisObject
                    val event = chain.args.firstOrNull() as? MotionEvent
                    if (owner == null || event == null) {
                        return@intercept chain.proceed()
                    }
                    if (handleTouch(owner, event)) true else chain.proceed()
                }
        }.onFailure {
            module.log(Log.WARN, TAG, "FLOAT_HANDLE_MUTE_HOOK_FAILED", it)
            return
        }
        module.log(Log.INFO, TAG, "FLOAT_HANDLE_MUTE_INSTALLED", null)
    }

    private fun isActive(): Boolean {
        val snapshot = configuration.snapshot
        return snapshot.enabled &&
            (snapshot.floatStripLongPressMuteActive || snapshot.floatStripLongPressPauseActive)
    }

    /** 返回 true 表示这一下已经由我们接管（抬手时吞掉，避免被当成单击展开小窗）。 */
    private fun handleTouch(owner: Any, event: MotionEvent): Boolean {
        if (!isActive()) return false
        val state = states[owner] ?: PressState().also { states[owner] = it }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelPending(state)
                state.fired = false
                state.armed = false
                state.x = event.x
                state.y = event.y
                state.downAt = SystemClock.uptimeMillis()
                val now = targetOf(owner)
                if (now == null) {
                    // 触摸到了但读不出目标：字段名变了或这一下不是浮标。每秒最多记一行，
                    // 免得分不清「没收到事件」和「收到了但解析不出应用」。
                    val at = SystemClock.uptimeMillis()
                    if (at - lastMissLog > 1000L) {
                        lastMissLog = at
                        module.log(Log.WARN, TAG, "FLOAT_HANDLE_MUTE_NO_TARGET", null)
                    }
                    return false
                }
                state.packageName = now.first
                state.taskId = now.second
                state.armed = true
                // 按下就能确认「事件到了、目标也解析出来了」，每秒最多一行。
                val at = SystemClock.uptimeMillis()
                if (at - lastDownLog > 1000L) {
                    lastDownLog = at
                    module.log(
                        Log.INFO,
                        TAG,
                        "FLOAT_HANDLE_MUTE_DOWN_" + now.first + "_t" + now.second,
                        null,
                    )
                }
                val runnable = Runnable { fire(owner, state) }
                state.pending = runnable
                handler.postDelayed(runnable, HOLD_MS)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!state.armed) return false
                val dx = event.x - state.x
                val dy = event.y - state.y
                if (dx * dx + dy * dy > slopPx * slopPx) cancel(state)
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

    private fun fire(owner: Any, state: PressState) {
        if (!state.armed) return
        state.armed = false
        state.fired = true
        val packageName = state.packageName ?: return
        val seq = SystemClock.uptimeMillis()
        val value = packageName + "|" + state.taskId + "|" + seq
        val ok =
            runCatching {
                Settings.Global.putString(context.contentResolver, REQUEST_KEY, value)
            }.isSuccess
        module.log(
            if (ok) Log.INFO else Log.WARN,
            TAG,
            "FLOAT_HANDLE_MUTE_REQ_" + packageName + "_t" + state.taskId + "_ok" + (if (ok) 1 else 0),
            null,
        )
    }

    private fun cancel(state: PressState) {
        state.armed = false
        cancelPending(state)
    }

    private fun cancelPending(state: PressState) {
        state.pending?.let { handler.removeCallbacks(it) }
        state.pending = null
    }

    /** 从浮标的 `FloatHandleStatus.mFloatHandleInfo` 里拿包名与任务号。 */
    private fun targetOf(owner: Any): Pair<String, Int>? {
        val status = OemReflect.readField(owner, "mStatus") ?: return null
        val info = OemReflect.readField(status, "mFloatHandleInfo") ?: return null
        val packageName = OemReflect.readField(info, "packageName") as? String
        if (packageName.isNullOrEmpty()) return null
        val taskId = OemReflect.readField(info, "taskId") as? Int ?: -1
        return packageName to taskId
    }

    private companion object {
        const val TAG = "FlymeFreeform"

        /** ColorOS 17 侧边浮标的触摸处理类（SystemUI 进程）。 */
        const val HANDLER_CLASS = "com.oplus.zoom.ui.floathandle.FloatHandleTouchHandler"

        /** 与窗口侧同一套手感：按住 280ms 就算长按（比系统的长按阈值早一拍）。 */
        const val HOLD_MS = 280L

        /** 位移容差：10dp（参考机 640dpi 为 40px）。 */
        const val SLOP_DP = 10f

        /** 与 system_server 侧约定的请求键：`包名|任务号|序号`。 */
        const val REQUEST_KEY = "flymefreeform_mute_request"
    }
}
