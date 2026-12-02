package io.github.mangi.flymefreeform.hook.back

import android.annotation.SuppressLint
import android.app.BroadcastOptions
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Method
import kotlin.math.abs

/**
 * @author bomo 侧滑扩展：边缘内滑开始返回手势后，**不松手**继续上滑或下拉，越过距离就执行动作。
 *
 * ## 钩在哪
 *
 * `com.android.wm.shell.back.BackAnimationController#onMotionEvent(x, y, action, index, displayId)`
 * 跑在 SystemUI 进程里，返回手势的每一帧都会经过它。这里**只观察不改写**：
 * 没滑够距离就松手时走原厂路径，行为和没装模块时完全一样。
 *
 * ## 为什么不按时间触发
 *
 * 判据是「方向 + 距离」而不是停留时长：手指停多久都不会触发，停住期间滑回原位或直接松手
 * 就等于取消这次返回。按时间触发做不到这一点 —— 时间一到就必须执行，想反悔已经晚了。
 *
 * ## 滑够之后做两件事
 *
 * 1. 给 system_server 发一条广播，由它执行动作（切窗口形态 / 打开「更多」面板）；
 * 2. 立刻向控制器注入一次 `ACTION_CANCEL` 结束这次返回手势，之后松手不会再返回。
 *
 * ## 距离为什么只量纵向
 *
 * `onMotionEvent` 的 DOWN 落在返回手势真正开始之后，那时手指已经完成内滑，`downX` 本身就在
 * 内滑后的位置；而且上滑抬手时 dx 还会一路回收（实测 -149 → -115）。把 dx 算进距离只会稀释
 * 真实行程。横向位移另有用途：它是「还在往外拉」的信号，遇到这种采样段就把量测锚点挪过去。
 */
@SuppressLint("PrivateApi")
internal class SideSwipeHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val context: Context,
) {
    @Volatile private var armed = false
    @Volatile private var fired = false

    /** 正在注入取消事件：让这次调用原样穿过钩子，不再被自己的逻辑改写。 */
    @Volatile private var injecting = false

    private var controller: Any? = null
    private var motionMethod: Method? = null

    private var downX = 0f
    private var downY = 0f

    /** 竖向行程与角度的量测锚点：横滑段会被移出，不计入竖向行程。 */
    private var anchorX = 0f
    private var anchorY = 0f

    private var lastX = 0f
    private var lastY = 0f

    /** 最近一小段（约 [SAMPLE_MS] 内）的位移方向。 */
    private var recentDx = 0f
    private var recentDy = 0f
    private var sampleX = 0f
    private var sampleY = 0f
    private var sampleAt = 0L

    private var lastIndex = 0
    private var lastDisplay = 0

    /** 起手在屏幕左半边：打开面板时按这一侧选分组。 */
    private var leftEdge = true

    private val screenWidth = context.resources.displayMetrics.widthPixels.toFloat()
    private val density = context.resources.displayMetrics.density

    /** 只在第一次装上时打一行，避免每版 ROM 调试时刷屏。 */
    private val installedOnce = java.util.concurrent.atomic.AtomicBoolean(false)

    fun install(classLoader: ClassLoader) {
        if (!installedOnce.compareAndSet(false, true)) return
        val type = runCatching { classLoader.loadClass(CONTROLLER_CLASS) }.getOrNull()
        if (type == null) {
            module.log(Log.WARN, TAG, "SIDE_SWIPE_NO_CONTROLLER", null)
            return
        }
        val method =
            runCatching {
                type.getDeclaredMethod(
                    "onMotionEvent",
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                ).apply { isAccessible = true }
            }.getOrNull()
        if (method == null) {
            module.log(Log.WARN, TAG, "SIDE_SWIPE_NO_METHOD", null)
            return
        }
        runCatching {
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.systemui.side_swipe")
                .intercept { chain ->
                    if (!injecting) {
                        when ((chain.getArg(2) as? Number)?.toInt() ?: -1) {
                            ACTION_DOWN -> onDown(chain)
                            ACTION_MOVE -> {
                                // 触发之后手势已经结束，后续移动不再交给原厂。
                                if (fired) return@intercept null
                                onMove(chain)
                            }
                            ACTION_UP, ACTION_CANCEL -> {
                                if (fired) {
                                    // 触发后松手：抬手事件不再交给原厂，否则会提交一次返回。
                                    resetGesture()
                                    return@intercept null
                                }
                                resetGesture()
                            }
                        }
                    }
                    chain.proceed()
                }
        }.onSuccess {
            module.log(Log.INFO, TAG, "SIDE_SWIPE_INSTALLED")
        }.onFailure {
            module.log(Log.WARN, TAG, "SIDE_SWIPE_HOOK_FAILED", it as? Throwable)
        }
    }

    private fun onDown(chain: XposedInterface.Chain) {
        resetGesture()
        controller = chain.thisObject
        motionMethod = chain.executable as? Method
        downX = (chain.getArg(0) as? Number)?.toFloat() ?: 0f
        downY = (chain.getArg(1) as? Number)?.toFloat() ?: 0f
        lastX = downX
        lastY = downY
        anchorX = downX
        anchorY = downY
        recentDx = 0f
        recentDy = 0f
        sampleX = downX
        sampleY = downY
        sampleAt = SystemClock.uptimeMillis()
        lastIndex = (chain.getArg(3) as? Number)?.toInt() ?: 0
        lastDisplay = (chain.getArg(4) as? Number)?.toInt() ?: 0
        leftEdge = downX < screenWidth / 2f
        if (!configuration.snapshot.sideSwipeActive) return
        armed = true
    }

    private fun onMove(chain: XposedInterface.Chain) {
        if (!armed) return
        val x = (chain.getArg(0) as? Number)?.toFloat() ?: return
        val y = (chain.getArg(1) as? Number)?.toFloat() ?: return
        lastX = x
        lastY = y
        val settings = configuration.snapshot
        if (!settings.sideSwipeActive) {
            armed = false
            return
        }
        val threshold = settings.sideSwipeDistanceDp * density
        sample(x, y)
        val delta = y - anchorY
        val action = SideSwipeMath.actionFor(settings.sideSwipeMode, delta, threshold) ?: return
        // 角度约束只加在下拉上：上滑本来就要先克服手腕内旋，不需要再限制。
        if (delta >= threshold &&
            !SideSwipeMath.allowDownward(x - anchorX, y - anchorY, recentDx, recentDy)
        ) {
            module.log(
                Log.INFO,
                TAG,
                "SIDE_SWIPE_ANGLE_REJECT_t" +
                    SideSwipeMath.degreesFromVertical(x - anchorX, y - anchorY) +
                    "_r" + SideSwipeMath.degreesFromVertical(recentDx, recentDy),
                null,
            )
            return
        }
        fire(action)
    }

    /** 每 [SAMPLE_MS] 记一段走向；横向占优的段把锚点挪过去，从根上不计入竖向行程。 */
    private fun sample(x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        if (now - sampleAt < SAMPLE_MS) return
        val sx = x - sampleX
        val sy = y - sampleY
        val minSample = MIN_SAMPLE_DP * density
        if (abs(sx) >= minSample && abs(sx) > HORIZONTAL_LEAD_FACTOR * abs(sy)) {
            anchorX = x
            anchorY = y
        }
        if (abs(sy) >= minSample) {
            recentDx = sx
            recentDy = sy
        }
        sampleX = x
        sampleY = y
        sampleAt = now
    }

    private fun fire(action: SideSwipeAction) {
        if (!armed || fired) return
        if (!configuration.snapshot.sideSwipeActive) {
            armed = false
            return
        }
        fired = true
        armed = false
        send(action)
        module.log(
            Log.INFO,
            TAG,
            if (action == SideSwipeAction.OpenPanel) "SIDE_SWIPE_PANEL" else "SIDE_SWIPE_FORM",
            null,
        )
        injectCancel()
    }

    private fun send(action: SideSwipeAction) {
        runCatching {
            val options =
                BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle()
            val intent =
                Intent(SharedStateProtocol.ACTION_SIDE_SWIPE)
                    .putExtra(SharedStateProtocol.EXTRA_SIDE_SWIPE_ACTION, action.name)
                    .putExtra(SharedStateProtocol.EXTRA_GESTURE_LEFT, leftEdge)
                    .putExtra(SharedStateProtocol.EXTRA_GESTURE_X, downX)
                    .putExtra(SharedStateProtocol.EXTRA_GESTURE_Y, downY)
            // 指定包名：system_server 里的 context 包名不是模块包，隐式广播到不了。
            intent.setPackage(SharedStateProtocol.MODULE_PACKAGE)
            context.sendBroadcast(intent, null, options)
        }.onFailure {
            module.log(Log.WARN, TAG, "SIDE_SWIPE_BROADCAST_FAILED", it as? Throwable)
        }
    }

    /**
     * 直接把一次 `ACTION_CANCEL` 交给控制器。
     *
     * 不这么做的话，用户松手时控制器仍会按「手势完成」提交返回；注入取消后控制器走的是取消分支，
     * 预览动画收回，返回不会发生。
     */
    private fun injectCancel() {
        val target = controller ?: return
        val method = motionMethod ?: return
        injecting = true
        try {
            method.invoke(target, lastX, lastY, ACTION_CANCEL, lastIndex, lastDisplay)
        } catch (exception: ReflectiveOperationException) {
            module.log(Log.WARN, TAG, "SIDE_SWIPE_CANCEL_FAILED", exception)
        } catch (exception: RuntimeException) {
            module.log(Log.WARN, TAG, "SIDE_SWIPE_CANCEL_FAILED", exception)
        } finally {
            injecting = false
        }
    }

    private fun resetGesture() {
        armed = false
        fired = false
        recentDx = 0f
        recentDy = 0f
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val CONTROLLER_CLASS = "com.android.wm.shell.back.BackAnimationController"

        /** 走向采样间隔：只看最近这一小段的方向，避免斜起手、后段转正被「洗白」。 */
        const val SAMPLE_MS = 32L

        /** 采样段的最小纵向位移（dp）：太小的抖动不参与方向判定。 */
        const val MIN_SAMPLE_DP = 6f

        /**
         * 横向占优的判据：最近一段的 |dx| 超过 |dy| 的这个倍数，就认为这一段是横滑
         * （边缘内滑的尾巴 / 斜划的横向部分），把量测锚点挪过去、不计入竖向行程。
         * 取 0.8：45° 斜划的比值是 1.0，每一段都会被剔除，竖向永远攒不够。
         */
        const val HORIZONTAL_LEAD_FACTOR = 0.8f

        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MOVE = 2
        const val ACTION_CANCEL = 3
    }
}
