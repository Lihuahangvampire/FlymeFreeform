package io.github.mangi.flymefreeform.hook.zoom

import android.content.res.Resources
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.MiniDockAllocator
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
 * ## 占位尺寸必须用原厂迷你窗宽
 *
 * 第一版按 `bounds.width() × finishScale` 当占位宽（本机 ≈ 558px），一行只放得下 2 扇，
 * 于是 4 扇排成 2×2、整体被推到屏幕中段（用户 2026-12-17 现场：四宫格、尺寸正常但位置不对）。
 * 原厂自己造迷你窗位置时用的是 `getCurrentRatioMiniVisualWidth(ratio)`
 * （`FlexibleTaskController` 第 2931–2937 行），这里改成同一个口径。
 *
 * ## 只在「我们自己触发收起」时生效
 *
 * 用 [MiniDockWindow] 开一个时间窗，窗内才算，避免影响用户手动拖到底部小三角、系统自己
 * 收起等原生路径（那些路径原厂落点本来就对）。窗内还按 Task 身份记账（[MiniDockAllocator]），
 * 让同批几扇彼此避让 —— 相当于「一扇一扇收」，但没有延迟。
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
        val display = zoomDisplay() ?: return raw
        val metrics = metrics(display) ?: return raw
        val ratio = curr.height().toFloat() / curr.width().coerceAtLeast(1)
        val visualWidth = miniVisualWidth(display, ratio) ?: (curr.width() * scale).roundToInt()
        val visualHeight = (visualWidth * ratio).roundToInt()
        if (visualWidth <= 0 || visualHeight <= 0) return raw

        val task =
            safeArgs.filterNotNull().firstOrNull { arg ->
                arg !is Rect && arg !is Number && arg !is Boolean && arg !is List<*>
            }
        val ctl = controller ?: return raw
        val selfVisible = task?.let { visibleBoxOf(ctl, it, scale) }
        // 这扇如果**已经**停在迷你态（可见宽 == 原厂迷你宽），说明系统在给已有浮窗重算落点。
        // 必须原样留在原地：否则它自己会被算进占位、把自己挤到下一格，连带整排左移/下移
        // —— 用户 2026-12-17 现场：「旧的不许被整体下移，要填空」。
        if (selfVisible != null && MiniDockLayout.isAlreadyDocked(selfVisible.width, visualWidth)) {
            result.offsetTo(selfVisible.left, selfVisible.top)
            report("ZOOM_MINI_DOCK_KEEP_l" + selfVisible.left + "_t" + selfVisible.top)
            return result
        }

        // 占位：原厂列表 + 实际停在迷你态的窗，去重后使用（同一框算两次只是数字虚高，
        // 但会让日志 `_o` 抖动、难以判读，且叠算会挤掉本该空着的格）。
        val occupied = ArrayList<MiniDockLayout.Box>()
        fun addOccupied(box: MiniDockLayout.Box) {
            if (box.width <= 0 || box.height <= 0) return
            if (occupied.any { sameCorner(it, box) }) return
            // 本扇自己的框不算占位（全屏小窗的可见框可能正好压在某个迷你窗上）。
            if (selfVisible != null && sameCorner(selfVisible, box)) return
            occupied += box
        }
        safeArgs.firstOrNull { it is List<*> }?.let { list ->
            (list as List<*>).forEach { item -> (item as? Rect)?.let { addOccupied(it.toBox()) } }
        }
        existingMiniWindows(controller, scale).forEach(::addOccupied)

        val anchor = MiniDockLayout.Box(curr.left, curr.top, curr.right, curr.bottom)
        val key = keyOf(task, curr)
        val docked =
            MiniDockWindow.allocate(key, occupied, visualWidth, visualHeight) { taken ->
                MiniDockLayout.dock(
                    anchor = anchor,
                    visibleWidth = visualWidth,
                    visibleHeight = visualHeight,
                    occupied = taken,
                    metrics = metrics,
                )
            }
        result.set(docked.left, docked.top, docked.left + curr.width(), docked.top + curr.height())
        report(
            "ZOOM_MINI_DOCK_l" + docked.left + "_t" + docked.top +
                "_vw" + visualWidth + "_vh" + visualHeight +
                "_r" + ratio + "_s" + scale +
                "_sd" + metrics.sideLimit + "_tp" + metrics.topLimit + "_gp" + metrics.gapPx +
                "_o" + occupied.size + "_i" + MiniDockWindow.allocated(),
        )
        return result
    }

    /** 原厂迷你窗可见宽（与 `FlexibleTaskController` 第 2931 行同一口径）。 */
    private fun miniVisualWidth(display: Any?, ratio: Float): Int? {
        if (display == null) return null
        val width = OemReflect.call(display, "getCurrentRatioMiniVisualWidth", ratio) as? Int
        return width?.takeIf { it > 0 }
    }

    /** 原厂屏幕参数；拿不到返回 null（此时连锚点都没意义，直接不动）。 */
    private fun metrics(display: Any?): MiniDockLayout.Metrics? {
        val width = OemReflect.callNoArg(display, "getScreenWidth") as? Int
        val height = OemReflect.callNoArg(display, "getScreenHeight") as? Int
        if (width == null || width <= 0 || height == null || height <= 0) return null
        val density =
            runCatching { Resources.getSystem().displayMetrics.density }.getOrDefault(1f)
                .coerceAtLeast(0.5f)
        val side = OemReflect.callNoArg(display, "getLeftRightLimitInMini") as? Int ?: 0
        val top = OemReflect.callNoArg(display, "getTopBottomLimitInMini") as? Int ?: 0
        // 间距照抄原厂 `getDefaultMiniRect`：落点 `left = position.x - limitBetwScreen - visBoundsWidth`，
        // 即相邻两扇的间隙就是 getLeftRightLimitInMini()，不是我们自拟的 dp（8dp 太挤，用户 2026-12-17 反馈）。
        return MiniDockLayout.Metrics(
            screenWidth = width,
            screenHeight = height,
            sideLimit = side.coerceAtLeast(0),
            topLimit = top.coerceAtLeast(0),
            gapPx = if (side > 0) side else (GAP_DP * density).roundToInt(),
        )
    }

    private fun zoomDisplay(): Any? {
        val loader = classLoader ?: return null
        return runCatching {
            val clazz = loader.loadClass(ZOOM_DISPLAY_CLASS)
            clazz.getDeclaredMethod("getInstance").apply { isAccessible = true }.invoke(null)
        }.getOrNull()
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
        return tasks.mapNotNull { task -> task?.let { visibleBoxOf(controller, it, scale) } }
    }

    /**
     * 一扇迷你窗在屏幕上的可见矩形。
     *
     * 必须优先用原厂 `getFlexibleTaskVisibleBounds(task)`：mini 窗的 `getBounds()` 已经是
     * 可见尺寸（不是 launch 尺寸），再乘 scale 会缩成一小块 → 落点算法以为第一格是空的，
     * 新窗压到已有浮窗上，系统再自己挪旧的 → 用户看到「整体下移」
     * （2026-12-17 现场：收第二批时整排被推下去，期望「填空」）。
     */
    private fun visibleBoxOf(controller: Any, task: Any, scale: Float): MiniDockLayout.Box? {
        val precise =
            runCatching {
                OemReflect.method(controller.javaClass, "getFlexibleTaskVisibleBounds", task.javaClass)
                    ?.invoke(controller, task) as? Rect
            }.getOrNull()
        if (precise != null && !precise.isEmpty) return precise.toBox()
        val bounds = OemReflect.callNoArg(task, "getBounds") as? Rect ?: return null
        if (bounds.isEmpty) return null
        val width = (bounds.width() * scale).roundToInt()
        val height = (bounds.height() * scale).roundToInt()
        if (width <= 0 || height <= 0) return null
        return MiniDockLayout.Box(
            bounds.left,
            bounds.top,
            minOf(bounds.left + width, bounds.right),
            minOf(bounds.top + height, bounds.bottom),
        )
    }

    private fun Rect.toBox() = MiniDockLayout.Box(left, top, right, bottom)

    /** 左上角是否同一格（同一扇窗重复计入时用）。 */
    private fun sameCorner(a: MiniDockLayout.Box, b: MiniDockLayout.Box): Boolean =
        kotlin.math.abs(a.left - b.left) <= 2 && kotlin.math.abs(a.top - b.top) <= 2

    /**
     * 本批记账的稳定键。
     *
     * 不能用 `args.firstOrNull()` 直接当键：系统对同一扇窗会经由
     * `getDefaultMiniRect`（6 参）与 `getDefaultMulitMiniRect`（4 参）两条路径重复问，
     * 参数第 0 位在个别分支是 `Rect`，键会漂移 → 同一扇窗被记两账、越排越靠左。
     */
    private fun keyOf(task: Any?, curr: Rect): String =
        when {
            task != null -> "task" + System.identityHashCode(task)
            else -> "rect" + System.identityHashCode(curr)
        }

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
    }
}

/**
 * 「这次收起是我们发起的」时间窗 + 本批落点记账。
 *
 * 不能用 ThreadLocal：原厂的 `getDefaultMiniRect` 会在动画/事务线程上被调用，
 * 与发起收起的输入线程不是同一个。
 */
internal object MiniDockWindow {
    private val until = AtomicLong(0)
    private val allocator = MiniDockAllocator()

    fun arm(durationMs: Long) {
        allocator.reset()
        until.set(SystemClock.uptimeMillis() + durationMs)
    }

    fun disarm() {
        until.set(0)
        allocator.reset()
    }

    fun active(): Boolean = SystemClock.uptimeMillis() <= until.get()

    fun allocate(
        key: String,
        occupied: List<MiniDockLayout.Box>,
        visibleWidth: Int,
        visibleHeight: Int,
        compute: (List<MiniDockLayout.Box>) -> MiniDockLayout.Box,
    ): MiniDockLayout.Box = allocator.allocate(key, occupied, visibleWidth, visibleHeight, compute)

    fun allocated(): Int = allocator.size()
}
