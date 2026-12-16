package io.github.mangi.flymefreeform.hook.zoom

import android.content.res.Resources
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.MiniDockLayout
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * @author bomo 迷你浮窗停靠：收成迷你窗时按「右上角起、从右往左、排满换行」落位。
 *
 * ## 为什么落在 `getDefaultMiniRect` / `getDefaultMulitMiniRect`
 *
 * 这两个方法是原厂**唯一**决定迷你窗落点的地方（`changeFullToMiniWindow → startFullToMiniAnim`
 * 与 `switchStateAll(2)` 最终都会走到）。我们只覆盖返回值，动画、状态机、DCS 上报、caption
 * 全部仍由原厂执行 —— 即「接系统通道，只改坐标」。
 *
 * 反编译 `oplus-services.jar` 的 `FlexibleTaskController`（第 4282 / 11268 / 11465 行）可见：
 * - `getDefaultMiniRect(...)`：拿候选点列表做避让，`actionTag == 0` 时从右往左；
 * - `getDefaultMulitMiniRect(...)`：**只有右上角一个位置**，第二扇重叠时才 `top += 25 / left -= 25`。
 * 本机（多窗机型）走后者，所以几扇窗会堆在同一个点上。
 *
 * ## 只在「我们自己触发收起」时生效
 *
 * 用 [MiniDockWindow] 开一个时间窗，窗内才算，避免影响用户手动拖到底部小三角、系统自己
 * 收起等原生路径（那些路径原厂落点本来就对）。
 */
internal class MiniDockHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private var classLoader: ClassLoader? = null
    private val reported = ConcurrentHashMap<String, AtomicBoolean>()

    fun install(classLoader: ClassLoader) {
        this.classLoader = classLoader
        val controller =
            runCatching { classLoader.loadClass(CONTROLLER_CLASS) }.getOrNull()
        if (controller == null) {
            module.log(Log.WARN, TAG, "ZOOM_MINI_DOCK_NO_CLASS", null)
            return
        }
        val targets =
            controller.declaredMethods.filter { method ->
                (method.name == MINI_RECT && method.parameterCount == 6) ||
                    (method.name == MULTI_MINI_RECT && method.parameterCount == 4)
            }
        if (targets.isEmpty()) {
            module.log(Log.WARN, TAG, "ZOOM_MINI_DOCK_NO_METHOD", null)
            return
        }
        targets.forEach { method ->
            runCatching {
                method.isAccessible = true
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("flymefreeform.mini_dock." + method.name + "." + method.parameterCount)
                    .intercept { chain ->
                        val raw = chain.proceed()
                        val patched =
                            runCatching { retarget(chain.thisObject, chain.args, raw) }
                                .onFailure { module.log(Log.WARN, TAG, "ZOOM_MINI_DOCK_FAILED", it) }
                                .getOrNull()
                        patched ?: raw
                    }
            }.onFailure { module.log(Log.WARN, TAG, "ZOOM_MINI_DOCK_HOOK_FAILED", it) }
        }
        module.log(Log.INFO, TAG, "ZOOM_MINI_DOCK_INSTALLED_n" + targets.size, null)
    }

    /** 用原厂返回的 rect 换上我们算的落点；不满足条件时原样返回。 */
    private fun retarget(controller: Any?, args: List<Any?>?, raw: Any?): Any? {
        if (!MiniDockWindow.active()) return raw
        val result = raw as? Rect ?: return raw
        val safeArgs = args.orEmpty()
        val curr = safeArgs.filterIsInstance<Rect>().firstOrNull { !it.isEmpty } ?: return raw
        val scale =
            safeArgs.filterIsInstance<Float>().firstOrNull { it.isFinite() && it > 0.05f && it <= 1.05f }
                ?: return raw
        val settings = configuration.snapshot
        if (!settings.categorySystemEnabled) {
            report("ZOOM_MINI_DOCK_GATE_inactive")
            return raw
        }
        val metrics = metrics(scale) ?: return raw
        val visibleWidth = (curr.width() * scale).roundToInt()
        val visibleHeight = (curr.height() * scale).roundToInt()
        if (visibleWidth <= 0 || visibleHeight <= 0) return raw

        val occupied = ArrayList<MiniDockLayout.Box>()
        // 原厂已经算好的「其它迷你窗」列表（可见坐标），直接复用。
        safeArgs.firstOrNull { it is List<*> }?.let { list ->
            (list as List<*>).forEach { item -> (item as? Rect)?.let { occupied += it.toBox() } }
        }
        occupied += existingMiniWindows(controller, scale)

        val anchor = MiniDockLayout.Box(curr.left, curr.top, curr.right, curr.bottom)
        val docked =
            MiniDockLayout.dock(
                anchor = anchor,
                visibleWidth = visibleWidth,
                visibleHeight = visibleHeight,
                occupied = occupied,
                metrics = metrics,
            )
        result.set(docked.left, docked.top, docked.left + curr.width(), docked.top + curr.height())
        report(
            "ZOOM_MINI_DOCK_l" + docked.left + "_t" + docked.top +
                "_w" + visibleWidth + "_h" + visibleHeight +
                "_s" + scale + "_o" + occupied.size,
        )
        return result
    }

    /** 原厂屏幕参数：优先 `OplusZoomDisplay` 的真实值，拿不到才退化成屏幕比例。 */
    private fun metrics(scale: Float): MiniDockLayout.Metrics? {
        val loader = classLoader ?: return null
        val display =
            runCatching {
                val clazz = loader.loadClass(ZOOM_DISPLAY_CLASS)
                val getInstance = clazz.getDeclaredMethod("getInstance").apply { isAccessible = true }
                getInstance.invoke(null)
            }.getOrNull()
        val width = OemReflect.callNoArg(display, "getScreenWidth") as? Int
        val height = OemReflect.callNoArg(display, "getScreenHeight") as? Int
        val density =
            runCatching { Resources.getSystem().displayMetrics.density }.getOrDefault(1f)
                .coerceAtLeast(0.5f)
        val gap = (GAP_DP * density).roundToInt()
        if (width != null && height != null && width > 0 && height > 0) {
            val side = OemReflect.callNoArg(display, "getLeftRightLimitInMini") as? Int ?: 0
            val top = OemReflect.callNoArg(display, "getTopBottomLimitInMini") as? Int ?: 0
            return MiniDockLayout.Metrics(
                screenWidth = width,
                screenHeight = height,
                sideLimit = side.coerceAtLeast(0),
                topLimit = top.coerceAtLeast(0),
                gapPx = gap,
            )
        }
        val displayMetrics = runCatching { Resources.getSystem().displayMetrics }.getOrNull()
            ?: return null
        if (displayMetrics.widthPixels <= 0 || displayMetrics.heightPixels <= 0) return null
        return MiniDockLayout.Metrics(
            screenWidth = displayMetrics.widthPixels,
            screenHeight = displayMetrics.heightPixels,
            sideLimit = (displayMetrics.widthPixels * FALLBACK_SIDE_RATIO).roundToInt(),
            topLimit = (displayMetrics.heightPixels * FALLBACK_TOP_RATIO).roundToInt(),
            gapPx = gap,
        )
    }

    /** 已经停在迷你态的窗（flag = 1），换算成可见坐标当占位。 */
    private fun existingMiniWindows(controller: Any?, scale: Float): List<MiniDockLayout.Box> {
        if (controller == null) return emptyList()
        val method: Method =
            OemReflect.method(
                controller.javaClass,
                "getAllFlexibleTasksByFlag",
                Int::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
            ) ?: return emptyList()
        val tasks = runCatching { method.invoke(controller, 1, true) as? List<*> }.getOrNull()
            ?: return emptyList()
        return tasks.mapNotNull { task ->
            val bounds = OemReflect.callNoArg(task, "getBounds") as? Rect ?: return@mapNotNull null
            if (bounds.isEmpty) return@mapNotNull null
            val width = (bounds.width() * scale).roundToInt()
            val height = (bounds.height() * scale).roundToInt()
            if (width <= 0 || height <= 0) return@mapNotNull null
            MiniDockLayout.Box(bounds.left, bounds.top, bounds.left + width, bounds.top + height)
        }
    }

    private fun Rect.toBox() = MiniDockLayout.Box(left, top, right, bottom)

    private fun report(code: String) {
        if (reported.getOrPut(code) { AtomicBoolean(false) }.compareAndSet(false, true)) {
            module.log(Log.INFO, TAG, code, null)
        }
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val CONTROLLER_CLASS = "com.android.server.wm.FlexibleTaskController"
        const val ZOOM_DISPLAY_CLASS = "com.android.server.wm.OplusZoomDisplay"
        const val MINI_RECT = "getDefaultMiniRect"
        const val MULTI_MINI_RECT = "getDefaultMulitMiniRect"

        /** 相邻迷你浮窗的间距（dp）。 */
        const val GAP_DP = 8f

        /** 拿不到 `OplusZoomDisplay` 时的安全边距比例（屏宽 4.8% / 屏高 5%）。 */
        const val FALLBACK_SIDE_RATIO = 0.048f
        const val FALLBACK_TOP_RATIO = 0.05f
    }
}

/**
 * 「这次收起是我们发起的」时间窗。
 *
 * 不能用 ThreadLocal：原厂的 `getDefaultMiniRect` 会在动画/事务线程上被调用，
 * 与发起收起的输入线程不是同一个。
 */
internal object MiniDockWindow {
    private val until = AtomicLong(0)

    fun arm(durationMs: Long) {
        until.set(SystemClock.uptimeMillis() + durationMs)
    }

    fun disarm() {
        until.set(0)
    }

    fun active(): Boolean = SystemClock.uptimeMillis() <= until.get()
}
