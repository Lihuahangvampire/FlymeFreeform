package io.github.mangi.flymefreeform.hook

import android.annotation.SuppressLint
import android.app.BroadcastOptions
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import io.github.mangi.flymefreeform.config.WindowGestureAction
import io.github.mangi.flymefreeform.config.effectiveWindowGestureHandleDouble
import io.github.mangi.flymefreeform.config.effectiveWindowGestureHandleSingle
import io.github.mangi.flymefreeform.gesture.NavHandleGestureEngine
import io.github.mangi.flymefreeform.gesture.TapKind
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @author bomo 小白条（底部手势横条）的单击 / 双击（2026-12-19）。
 *
 * ## 钩在哪
 *
 * `com.oplus.systemui.navigationbar.gesture.sidegesture.OplusNavigationHandle#handleValidTouchEvent`
 * —— 与「横条沉浸」同一个方法。ColorOS 把底部手势区的触摸都喂给它（`SideGestureDetector`
 * 内两条路径都调），所以竖屏手势导航下点一下横条，这里一定收得到完整的 DOWN/UP。
 *
 * 只观察、不拦截：上滑回桌面、横滑切应用的系统行为一个字节都不改。位移超过触摸阈值
 * 或按住超过长按阈值的一律不算点击，所以滑动绝不会被误判成「点了一下」。
 *
 * ## 动作在哪执行
 *
 * 回桌面（[WindowGestureAction.Home]）就地起 HOME intent —— SystemUI 有这个权限，一条广播都省。
 * 关窗 / 收迷你浮窗 / 收迷你气泡要动 WMS 里的 Task，只能交给 system_server，
 * 于是发 [SharedStateProtocol.ACTION_NAV_HANDLE_TAP]，由 `ColorOsNavHandleTapBridge` 接住。
 *
 * ## 单击为什么要等
 *
 * 双击位配了动作时，单击不能当场执行 —— 否则双击的第一下已经先把小窗收走了。
 * 这种情况下单击挂起一个双击超时，引擎里的那一击还没被第二击吃掉才补发。
 * 双击位留「无动作」时单击零延迟，和系统开关一个手感。
 */
@SuppressLint("PrivateApi")
internal class NavHandleTapHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val context: Context,
) {
    private val installed = AtomicBoolean(false)
    private val handler = Handler(Looper.getMainLooper())

    private val slopPx: Float by lazy {
        runCatching { NavHandleGestureEngine.slopOf(ViewConfiguration.get(context)) }
            .getOrDefault(8f * context.resources.displayMetrics.density)
    }
    private val doubleTapMs: Long by lazy {
        runCatching { NavHandleGestureEngine.doubleTapOf(ViewConfiguration.get(context)) }
            .getOrDefault(NavHandleGestureEngine.DEFAULT_DOUBLE_TAP_MS)
    }
    private val engine = NavHandleGestureEngine(slopPx = slopPx, doubleTapMs = doubleTapMs)

    /** 挂起中的单击任务：第二击成立时取消它。 */
    private var pendingRunnable: Runnable? = null

    fun install(classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return
        val handleClass =
            NAV_HANDLE_CLASSES.firstNotNullOfOrNull { name ->
                runCatching { classLoader.loadClass(name) }.getOrNull()
            }
        if (handleClass == null) {
            module.log(Log.WARN, TAG, "NAV_TAP_CLASS_MISSING", null)
            return
        }
        val method =
            runCatching {
                handleClass.getDeclaredMethod("handleValidTouchEvent", MotionEvent::class.java)
                    .apply { isAccessible = true }
            }.getOrNull()
        if (method == null) {
            module.log(Log.WARN, TAG, "NAV_TAP_NO_METHOD", null)
            return
        }
        runCatching {
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.systemui.nav_handle_tap")
                .intercept { chain ->
                    val event = chain.getArg(0) as? MotionEvent
                    if (event != null) {
                        runCatching { observe(event) }
                            .onFailure { module.log(Log.WARN, TAG, "NAV_TAP_OBSERVE_FAILED", it) }
                    }
                    chain.proceed()
                }
            module.log(Log.INFO, TAG, "NAV_TAP_INSTALLED", null)
        }.onFailure { module.log(Log.WARN, TAG, "NAV_TAP_HOOK_FAILED", it as? Throwable) }
    }

    private fun observe(event: MotionEvent) {
        if (event.source and InputDevice.SOURCE_TOUCHSCREEN == 0) return
        val settings = configuration.snapshot
        val single =
            if (settings.enabled) {
                settings.effectiveWindowGestureHandleSingle
            } else {
                WindowGestureAction.None
            }
        val double =
            if (settings.enabled) {
                settings.effectiveWindowGestureHandleDouble
            } else {
                WindowGestureAction.None
            }
        if (single == WindowGestureAction.None && double == WindowGestureAction.None) {
            engine.reset()
            return
        }
        val now = SystemClock.uptimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> engine.begin(event.x, event.y, now)
            MotionEvent.ACTION_MOVE -> Unit
            MotionEvent.ACTION_UP -> {
                val kind = engine.finish(event.x, event.y, now) ?: return
                fire(kind, single, double)
            }
            MotionEvent.ACTION_POINTER_DOWN,
            MotionEvent.ACTION_CANCEL,
            -> engine.interrupt()
        }
    }

    private fun fire(kind: TapKind, single: WindowGestureAction, double: WindowGestureAction) {
        if (kind == TapKind.Double) {
            cancelPending()
            module.log(Log.INFO, TAG, "NAV_TAP_DOUBLE_" + double.name, null)
            execute(double)
            return
        }
        if (single == WindowGestureAction.None) return
        if (double == WindowGestureAction.None) {
            module.log(Log.INFO, TAG, "NAV_TAP_SINGLE_" + single.name, null)
            execute(single)
            return
        }
        cancelPending()
        val runnable =
            Runnable {
                pendingRunnable = null
                if (engine.consumePendingSingle(SystemClock.uptimeMillis())) {
                    module.log(Log.INFO, TAG, "NAV_TAP_SINGLE_" + single.name, null)
                    execute(single)
                }
            }
        pendingRunnable = runnable
        handler.postDelayed(runnable, doubleTapMs + DEFER_SLACK_MS)
    }

    private fun cancelPending() {
        pendingRunnable?.let { handler.removeCallbacks(it) }
        pendingRunnable = null
    }

    private fun execute(action: WindowGestureAction) {
        when (action) {
            WindowGestureAction.None -> Unit
            WindowGestureAction.Home -> goHome()
            else -> send(action)
        }
    }

    private fun goHome() {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            module.log(Log.INFO, TAG, "NAV_TAP_HOME_DONE", null)
        }.onFailure { module.log(Log.WARN, TAG, "NAV_TAP_HOME_FAILED", it) }
    }

    private fun send(action: WindowGestureAction) {
        runCatching {
            val options = BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
            // @author bomo 不能 setPackage(模块包)（2026-12-19 实测）：接收端是 system_server
            // 里用 system context 注册的运行时 receiver，包名是 android，指定模块包会把它整个过滤掉
            // （SystemUI 打了 NAV_TAP_SINGLE_*，system_server 一条都没收到）。运行时注册的
            // receiver 不受隐式广播限制，action 又是模块私有串，直接发即可。
            val intent =
                Intent(SharedStateProtocol.ACTION_NAV_HANDLE_TAP)
                    .putExtra(SharedStateProtocol.EXTRA_NAV_HANDLE_ACTION, action.name)
            context.sendBroadcast(intent, null, options)
        }.onFailure { module.log(Log.WARN, TAG, "NAV_TAP_BROADCAST_FAILED", it) }
    }

    private companion object {
        const val TAG = "FlymeFreeform"

        /** 延迟判定多加的一点余量，保证到点时引擎那边已经过了双击窗口。 */
        const val DEFER_SLACK_MS = 30L

        /**
         * 横条 View 的候选类名。
         *
         * C16 实测是第一个；C17 的 SystemUI 包结构改过（Application 迁到 `application.impl`，
         * 横条换了命名空间），这里按「同一个类在不同 ROM 上的位置」列全，逐个尝试。
         */
        val NAV_HANDLE_CLASSES =
            listOf(
                "com.oplus.systemui.navigationbar.gesture.sidegesture.OplusNavigationHandle",
                "com.oplus.systemui.navigationbar.gesture.OplusNavigationHandle",
                "com.android.systemui.navigationbar.gesture.OplusNavigationHandle",
            )
    }
}
