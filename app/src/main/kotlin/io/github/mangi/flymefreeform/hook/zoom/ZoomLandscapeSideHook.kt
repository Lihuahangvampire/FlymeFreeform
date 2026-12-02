package io.github.mangi.flymefreeform.hook.zoom

import android.graphics.Rect
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.util.concurrent.atomic.AtomicBoolean

/**
 * @author bomo 横屏小窗落点（P3-B1）：把系统算出来的位置固定到屏幕左侧或右侧。
 *
 * ## 为什么只改横向
 *
 * 落点由 `OplusFlexibleTaskLayoutPolicy` 算（`calcLaunchBounds` / `layoutLaunchBounds` /
 * `layoutLaunchBoundsWhenDisplayChanged`）。这里只动算完之后那个 Rect 的 x，
 * 宽高、比例、缩放、动画一律不碰 —— 竖屏的落点本来就是 ROM 按热区算好的，动它反而别扭。
 *
 * ## 两个坑
 *
 * 1. **屏幕范围不能靠候选区列表判**：没有别的窗口时列表是空的，系统直接走默认落点。
 *    所以读策略对象自己的 `mScreenWidth` / `mScreenHeight` / `mWindowBounds`。
 * 2. **Rect 是布局尺寸，不等于看得见的宽度**：窗口还会按 task scale 缩小显示。
 *    右侧落点必须用 `width × scale`，否则按布局宽度推会离屏幕边差好几百像素。
 */
internal class ZoomLandscapeSideHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private val reported = java.util.concurrent.ConcurrentHashMap<String, AtomicBoolean>()
    private val density = android.content.res.Resources.getSystem().displayMetrics.density

    fun install(classLoader: ClassLoader) {
        val policy =
            runCatching { classLoader.loadClass(LAYOUT_POLICY_CLASS) }.getOrNull()
        if (policy == null) {
            module.log(Log.WARN, TAG, "ZOOM_SIDE_NO_CLASS", null)
            return
        }
        val targets =
            policy.declaredMethods.filter { method ->
                method.name in PLACEMENT_METHODS && method.parameterTypes.any { it == Rect::class.java }
            }
        if (targets.isEmpty()) {
            module.log(Log.WARN, TAG, "ZOOM_SIDE_NO_METHOD", null)
            return
        }
        targets.forEach { method ->
            runCatching {
                method.isAccessible = true
                module
                    .hook(method)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .setId("flymefreeform.zoom_side." + method.name + "." + method.parameterCount)
                    .intercept { chain ->
                        // 先让系统把矩形算完，再改 —— 提前改会被后续计算覆盖。
                        val result = chain.proceed()
                        runCatching { apply(chain.thisObject, chain.args, method.name) }
                            .onFailure { module.log(Log.WARN, TAG, "ZOOM_SIDE_APPLY_FAILED", it) }
                        result
                    }
            }.onFailure { module.log(Log.WARN, TAG, "ZOOM_SIDE_HOOK_FAILED_" + method.name, it) }
        }
        module.log(Log.INFO, TAG, "ZOOM_SIDE_INSTALLED_n" + targets.size, null)
    }

    /** 可见宽度 = 布局宽度 × 窗口 scale；取不到时按 1 处理。 */
    private fun taskScale(args: List<Any?>?): Float {
        args.orEmpty().forEach { arg ->
            if (arg == null) return@forEach
            val direct = OemReflect.callNoArg(arg, "getScale") as? Float
            if (direct != null && direct > 0.05f && direct <= 1.05f) return direct
            val wrapper = OemReflect.callNoArg(arg, "getWrapper")
            val ext = wrapper?.let { OemReflect.callNoArg(it, "getExtImpl") }
            val scale = ext?.let { OemReflect.callNoArg(it, "getScale") } as? Float
            if (scale != null && scale > 0.05f && scale <= 1.05f) return scale
        }
        return 1f
    }

    private fun apply(policy: Any?, args: List<Any?>?, methodName: String) {
        // 入口先留痕：不然后面每一处早退都是静默的，真机上分不清「没被调用」还是「被判掉了」。
        report("ZOOM_SIDE_ENTER_" + methodName)
        report(
            "ZOOM_SIDE_ARGS_" + methodName + "_pc" + (args?.size ?: 0) + "_" +
                args.orEmpty().joinToString("-") { it?.javaClass?.simpleName ?: "null" },
        )
        val settings = configuration.snapshot
        if (!settings.zoomLandscapeSideActive) {
            report("ZOOM_SIDE_SKIP_INACTIVE_s" + settings.zoomLandscapeSide)
            return
        }
        val target = args.orEmpty().firstOrNull { it is Rect } as? Rect ?: return
        if (target.width() <= 0) return
        val screenW = OemReflect.readField(policy, "mScreenWidth") as? Int ?: 0
        val screenH = OemReflect.readField(policy, "mScreenHeight") as? Int ?: 0
        if (screenW <= 0 || screenH <= 0) {
            report("ZOOM_SIDE_SKIP_NO_SCREEN_" + methodName)
            return
        }
        // 竖屏不接管（宽 > 高 才是横屏）。
        if (screenW <= screenH) {
            report("ZOOM_SIDE_SKIP_PORTRAIT_" + screenW + "x" + screenH)
            return
        }
        val windowBounds = OemReflect.readField(policy, "mWindowBounds") as? Rect
        val left = windowBounds?.left?.takeIf { it >= 0 && it < screenW } ?: 0
        val right = windowBounds?.right?.takeIf { it > left && it <= screenW } ?: screenW
        // 离物理边缘留一点缝：贴上去会被屏幕圆角与阴影裁掉。
        val margin = (SIDE_MARGIN_DP * density).toInt()
        val visibleWidth = (target.width() * taskScale(args)).toInt().coerceAtLeast(1)
        val x =
            when (settings.zoomLandscapeSide) {
                SIDE_LEFT -> left + margin
                SIDE_RIGHT -> (right - visibleWidth - margin).coerceAtLeast(left)
                else -> return
            }
        if (target.left == x) return
        target.offsetTo(x, target.top)
        report("ZOOM_SIDE_APPLIED_" + settings.zoomLandscapeSide + "_x" + x + "_" + screenW + "x" + screenH)
    }

    /** 同一结果只报一次，横屏下每次布局都会调进来，不节流日志会刷爆。 */
    private fun report(code: String) {
        if (reported.getOrPut(code) { AtomicBoolean(false) }.compareAndSet(false, true)) {
            module.log(Log.INFO, TAG, code, null)
        }
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val LAYOUT_POLICY_CLASS = "com.android.server.wm.OplusFlexibleTaskLayoutPolicy"

        /** 贴边时离物理屏幕边缘留的缝（dp）。 */
        const val SIDE_MARGIN_DP = 36f

        const val SIDE_LEFT = 1
        const val SIDE_RIGHT = 2

        val PLACEMENT_METHODS =
            setOf("calcLaunchBounds", "layoutLaunchBounds", "layoutLaunchBoundsWhenDisplayChanged")
    }
}
