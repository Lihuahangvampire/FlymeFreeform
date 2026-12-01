package io.github.mangi.flymefreeform.hook

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MotionEvent
import android.view.View
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @author bomo 全面屏手势指示条的「沉浸式隐藏」（设置项：系统 → 横条沉浸）。
 * 移植自 Free 的 `NavigationHandleImmersiveHook`，判定改为受「系统」大类总闸约束。
 *
 * ## 它解决什么
 *
 * ColorOS 自带的「隐藏手势指示条」是把整条导航栏连同它的 inset 一起撤掉，应用会因此
 * **重新布局、内容整体下沉**。这里不做那件事：inset 与布局完全不动，只让那根横条
 * **空闲时不绘制**，手指碰到屏幕底部时再出现。应用的位置从头到尾不变。
 *
 * ## 实现
 *
 * 只碰 `OplusNavigationHandle`（ColorOS 手势导航那根横条的 View）的两个方法：
 *
 * - `onDraw(Canvas)`：空闲时不交给原方法，View 自身透明，等于没画。不改可见性、
 *   不改布局参数、不碰 inset，所以不会有任何重新测量或应用位移。
 * - `handleValidTouchEvent(MotionEvent)`：ColorOS 自己把底部手势区的触摸喂给这里
 *   （`SideGestureDetector` 内两条路径都调它），因此它就是「手指碰到底部」的准确信号。
 *   收到就显示并 `invalidate()`，抬手后延时 [HIDE_DELAY_MS] 再收回空闲态。
 *
 * ## 为什么不改 alpha / 可见性
 *
 * `setAlpha` 被厂商重写过、并与长按/跟手动画共用同一条属性，从外部改会被动画下一帧
 * 采样覆盖；`onDraw` 每帧都会被问一次，判定结果永远是最新的。
 *
 * ## 与官方开关的关系
 *
 * 官方「隐藏手势指示条」开着时这条 View 通常根本不创建或绘制，本钩子自然不生效，
 * 不会有「又隐藏一次」的副作用。三键导航下没有这个 View，同样不生效。
 */
@SuppressLint("PrivateApi")
internal class NavigationHandleImmersiveHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private val installed = AtomicBoolean(false)
    private val handler = Handler(Looper.getMainLooper())

    /** 当前是否处于「显示」状态：触摸期间与触摸后的短暂停留期内为 true。 */
    @Volatile private var revealed = false

    /** 最后一次被触摸的手柄；延时收回时用它重绘。弱引用，不拖住已被销毁的窗口。 */
    private var lastHandle: WeakReference<View>? = null

    private val hideAction =
        Runnable {
            revealed = false
            lastHandle?.get()?.invalidate()
        }

    fun install(classLoader: ClassLoader) {
        val handleClass =
            runCatching { classLoader.loadClass(HANDLE_CLASS) }.getOrNull()
        if (handleClass == null) {
            module.log(Log.INFO, TAG, "NAV_HANDLE_IMMERSIVE_CLASS_MISSING", null)
            return
        }
        if (!installed.compareAndSet(false, true)) return

        val draw =
            runCatching { handleClass.getDeclaredMethod("onDraw", Canvas::class.java) }
                .getOrNull()
        val touch =
            runCatching { handleClass.getDeclaredMethod("handleValidTouchEvent", MotionEvent::class.java) }
                .getOrNull()
        if (draw == null && touch == null) {
            module.log(Log.WARN, TAG, "NAV_HANDLE_IMMERSIVE_TARGET_UNAVAILABLE", null)
            return
        }
        if (draw != null) hookDraw(draw)
        if (touch != null) hookTouch(touch)
        module.log(Log.INFO, TAG, "NAV_HANDLE_IMMERSIVE_INSTALLED_draw=" + (draw != null) + "_touch=" + (touch != null), null)
    }

    /**
     * 空闲时不绘制。
     *
     * 返回 null 表示「这次调用什么都不做」，对返回 void 的 `onDraw` 就是跳过一次绘制；
     * 脏区域由 [View.invalidate] 负责刷新，不会留残影。
     */
    private fun hookDraw(draw: java.lang.reflect.Method) {
        runCatching {
            draw.isAccessible = true
            module
                .hook(draw)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.nav_handle_immersive_draw")
                .intercept { chain ->
                    if (!revealed && configuration.snapshot.navHandleImmersiveActive) {
                        return@intercept null
                    }
                    chain.proceed()
                }
        }.onFailure { module.log(Log.WARN, TAG, "NAV_HANDLE_IMMERSIVE_DRAW_HOOK_FAILED", it) }
    }

    /** 手指碰到底部手势区就显示，并重新计时收回。 */
    private fun hookTouch(touch: java.lang.reflect.Method) {
        runCatching {
            touch.isAccessible = true
            module
                .hook(touch)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.nav_handle_immersive_touch")
                .intercept { chain ->
                    val handle = chain.thisObject as? View
                    if (handle != null && configuration.snapshot.navHandleImmersiveActive) {
                        reveal(handle)
                    }
                    chain.proceed()
                }
        }.onFailure { module.log(Log.WARN, TAG, "NAV_HANDLE_IMMERSIVE_TOUCH_HOOK_FAILED", it) }
    }

    private fun reveal(handle: View) {
        lastHandle = WeakReference(handle)
        if (!revealed) {
            revealed = true
            handle.invalidate()
        }
        handler.removeCallbacks(hideAction)
        handler.postDelayed(hideAction, HIDE_DELAY_MS)
    }

    private companion object {
        const val TAG = "FlymeFreeform"

        /** ColorOS 手势导航的家条 View。 */
        const val HANDLE_CLASS =
            "com.oplus.systemui.navigationbar.gesture.sidegesture.OplusNavigationHandle"

        /**
         * 抬手后停留多久再收回空闲态（毫秒）。
         *
         * 太短会在手指刚离开时闪一下；太长则上滑回桌面之后横条还挂在那儿。
         * 1.2 秒与系统自己的操作提示节奏相当。
         */
        const val HIDE_DELAY_MS = 1200L
    }
}
