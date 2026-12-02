package io.github.mangi.flymefreeform.hook.zoom

import android.graphics.Rect
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.CascadePlacement
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @author bomo 小窗叠放自动错开（P4-E）：跟着 [ZoomLandscapeSideHook] 挂同一批落点方法。
 *
 * ## 为什么不再挂 `avoidOverlappingAreas`
 *
 * 最初挂的是 `OplusFlexibleTaskLayoutPolicy#avoidOverlappingAreas(Rect, List, int, float, int)`，
 * 真机上该方法**一次都没被调用**（钩子装上了，但没有任何入口日志）：17.0.1 的落点是走
 * `calcLaunchBounds(Rect, ArrayList<FlexibleTaskInfo>, Boolean, FlexibleTaskInfo, Integer)`。
 * 现在改成挂 [PLACEMENT_METHODS] 这批真实被调用的方法，逻辑不变。
 *
 * ## 三个刻意的取舍
 *
 * 1. **不改宽高**：错开只挪纵向位置，窗口大小与缩放保持系统算的；
 * 2. **不猜屏幕**：可用范围从策略对象自己的 `mWindowBounds` / `mStatusBarFrame` /
 *    `mNaviBarFrame` 读，读不到就不动（等于原厂行为）；
 * 3. **算不出来就放弃**：[CascadePlacement.cascadedTop] 返回 null 一律不碰矩形 ——
 *    宁可叠着，也不要把窗口挪到状态栏里或者屏幕外面。
 */
internal class FloatCascadeHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private val reported = ConcurrentHashMap<String, AtomicBoolean>()

    fun install(classLoader: ClassLoader) {
        val policy =
            runCatching { classLoader.loadClass(LAYOUT_POLICY_CLASS) }.getOrNull()
        if (policy == null) {
            module.log(Log.WARN, TAG, "ZOOM_CASCADE_NO_CLASS", null)
            return
        }
        val targets =
            policy.declaredMethods.filter { method ->
                method.name in PLACEMENT_METHODS &&
                    method.parameterTypes.any { it == Rect::class.java } &&
                    method.parameterTypes.any { List::class.java.isAssignableFrom(it) }
            }
        if (targets.isEmpty()) {
            module.log(Log.WARN, TAG, "ZOOM_CASCADE_NO_METHOD", null)
            return
        }
        targets.forEach { method ->
            runCatching {
                method.isAccessible = true
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("flymefreeform.zoom_cascade." + method.name + "." + method.parameterCount)
                    .intercept { chain ->
                        // 先让系统把矩形算完，再改 —— 提前改会被后续计算覆盖。
                        val result = chain.proceed()
                        runCatching { apply(chain.thisObject, chain.args, method.name) }
                            .onFailure { module.log(Log.WARN, TAG, "ZOOM_CASCADE_FAILED", it) }
                        result
                    }
            }.onFailure { module.log(Log.WARN, TAG, "ZOOM_CASCADE_HOOK_FAILED", it) }
        }
        module.log(Log.INFO, TAG, "ZOOM_CASCADE_INSTALLED_n" + targets.size, null)
    }

    private fun apply(policy: Any?, args: List<Any?>?, methodName: String) {
        val settings = configuration.snapshot
        if (!CascadePlacement.isActive(settings.categoryZoomEnabled, settings.zoomMaxWindows)) {
            report("ZOOM_CASCADE_GATE_inactive")
            return
        }
        val self = policy ?: return
        // 入口留痕：不然后面每处早退都是静默的，真机上分不清「没被调用」还是「被判掉了」。
        val rect = args.orEmpty().filterIsInstance<Rect>().firstOrNull { !it.isEmpty }
        if (rect == null) {
            report("ZOOM_CASCADE_NO_RECT_" + methodName)
            return
        }
        val windows = args.orEmpty().firstOrNull { it is List<*> } as? List<*>
        if (windows.isNullOrEmpty()) {
            report("ZOOM_CASCADE_NO_OTHERS_" + methodName)
            return
        }
        val scales = windows.mapNotNull { item -> taskScale(item) }
        val scale =
            (args.orEmpty().getOrNull(3) as? Float)?.takeIf { it.isFinite() && it > 0f }
                ?: scales.firstOrNull()
                ?: 1f
        val windowBounds = OemReflect.readField(self, "mWindowBounds") as? Rect
        if (windowBounds == null || windowBounds.isEmpty) {
            report("ZOOM_CASCADE_NO_BOUNDS")
            return
        }
        val statusBar = OemReflect.readField(self, "mStatusBarFrame") as? Rect ?: Rect()
        val navBar = OemReflect.readField(self, "mNaviBarFrame") as? Rect ?: Rect()

        val visibleHeight = (rect.height() * scale).toInt()
        val visibleWidth = (rect.width() * scale).toInt()
        val topMin = maxOf(windowBounds.top, statusBar.bottom)
        var bottom = windowBounds.bottom
        // 底部导航栏占满一整行时，最低位置要抬到导航栏之上。
        if (!navBar.isEmpty && navBar.width() >= windowBounds.width() / 2 && navBar.bottom >= windowBounds.bottom) {
            bottom = minOf(bottom, navBar.top)
        }
        val topMax = bottom - visibleHeight
        val spans =
            windows.mapNotNull { item ->
                val other = boundsOf(item) ?: return@mapNotNull null
                CascadePlacement.Span(other.left, other.top, other.right, other.bottom)
            }
        if (spans.isEmpty()) {
            report("ZOOM_CASCADE_NO_SPANS_" + methodName)
            return
        }
        val next =
            CascadePlacement.cascadedTop(
                top = rect.top,
                visibleHeight = visibleHeight,
                visibleWidth = visibleWidth,
                left = rect.left,
                others = spans,
                topMin = topMin,
                topMax = topMax,
            )
        if (next == null) {
            report("ZOOM_CASCADE_SKIP_RANGE_t" + rect.top + "_o" + spans.size)
            return
        }
        if (next == rect.top) {
            report("ZOOM_CASCADE_NO_CONFLICT_t" + rect.top + "_o" + spans.size)
            return
        }
        rect.offsetTo(rect.left, next)
        report("ZOOM_CASCADE_applied_n" + spans.size + "_" + next)
    }

    /**
     * 已有小窗的矩形：`FlexibleTaskInfo` 这个包装类在不同 build 上字段名不一样，
     * 依次试常见取值口，都拿不到就跳过这一项（不猜、不补）。
     */
    private fun boundsOf(item: Any?): Rect? {
        if (item == null) return null
        if (item is Rect) return item.takeUnless { it.isEmpty }?.let { Rect(it) }
        BOUNDS_CALLS.forEach { name ->
            val value = OemReflect.callNoArg(item, name) as? Rect
            if (value != null && !value.isEmpty) return Rect(value)
        }
        BOUNDS_FIELDS.forEach { name ->
            val value = OemReflect.readField(item, name) as? Rect
            if (value != null && !value.isEmpty) return Rect(value)
        }
        return null
    }

    /** 窗口缩放：`FlexibleTaskInfo` 自己带 getScale 时用它，读不到按 1 处理。 */
    private fun taskScale(item: Any?): Float? {
        if (item == null) return null
        val direct = OemReflect.callNoArg(item, "getScale") as? Float
        if (direct != null && direct > 0.05f && direct <= 1.05f) return direct
        val wrapper = OemReflect.callNoArg(item, "getWrapper")
        val ext = wrapper?.let { OemReflect.callNoArg(it, "getExtImpl") }
        val scale = ext?.let { OemReflect.callNoArg(it, "getScale") } as? Float
        return scale?.takeIf { it > 0.05f && it <= 1.05f }
    }

    /** 同一种结果只报一次：布局每次重算都会进来，不去重会刷爆日志。 */
    private fun report(code: String) {
        if (reported.getOrPut(code) { AtomicBoolean(false) }.compareAndSet(false, true)) {
            module.log(Log.INFO, TAG, code, null)
        }
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val LAYOUT_POLICY_CLASS = "com.android.server.wm.OplusFlexibleTaskLayoutPolicy"

        val PLACEMENT_METHODS =
            setOf("calcLaunchBounds", "layoutLaunchBounds", "layoutLaunchBoundsWhenDisplayChanged")

        val BOUNDS_CALLS =
            listOf("getBounds", "getLastBounds", "getWindowBounds", "getTaskBounds", "getDisplayBounds")

        val BOUNDS_FIELDS = listOf("mBounds", "mLastBounds", "mWindowBounds")
    }
}
