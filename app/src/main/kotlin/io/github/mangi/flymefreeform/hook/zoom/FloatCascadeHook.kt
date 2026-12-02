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
 * @author bomo 小窗叠放自动错开（P4-E）：挂 `OplusFlexibleTaskLayoutPolicy#avoidOverlappingAreas`。
 *
 * 系统自己在算位置时只做横向让位，算完就把矩形交出来用。这里在**算完之后**只改 top，
 * 与 [ZoomLandscapeSideHook] 改 x 是同一处、同一套路（那个管横屏落点，这个管多窗叠放）。
 *
 * 三个刻意的取舍：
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
        val target =
            policy.declaredMethods.firstOrNull { method ->
                method.name == ENTRY_METHOD &&
                    method.parameterCount == 5 &&
                    method.parameterTypes[0] == Rect::class.java &&
                    List::class.java.isAssignableFrom(method.parameterTypes[1]) &&
                    method.parameterTypes[2] == Integer.TYPE &&
                    method.parameterTypes[3] == Float::class.javaPrimitiveType &&
                    method.parameterTypes[4] == Integer.TYPE
            }
        if (target == null) {
            module.log(Log.WARN, TAG, "ZOOM_CASCADE_NO_METHOD", null)
            return
        }
        runCatching {
            target.isAccessible = true
            module
                .hook(target)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.zoom_cascade")
                .intercept { chain ->
                    val result = chain.proceed()
                    runCatching { apply(chain.thisObject, chain.args) }
                        .onFailure { module.log(Log.WARN, TAG, "ZOOM_CASCADE_FAILED", it) }
                    result
                }
        }.onFailure { module.log(Log.WARN, TAG, "ZOOM_CASCADE_HOOK_FAILED", it) }
        module.log(Log.INFO, TAG, "ZOOM_CASCADE_INSTALLED", null)
    }

    private fun apply(policy: Any?, args: List<Any?>?) {
        val settings = configuration.snapshot
        if (!CascadePlacement.isActive(settings.categoryZoomEnabled, settings.zoomMaxWindows)) {
            return
        }
        val self = policy ?: return
        // 入口留痕：不然后面每处早退都是静默的，真机上分不清「没被调用」还是「被判掉了」。
        val rect = args.orEmpty().firstOrNull { it is Rect } as? Rect ?: return
        if (rect.isEmpty) return
        val others = args.orEmpty().firstOrNull { it is List<*> } as? List<*> ?: return
        if (others.isEmpty()) return
        val scale = (args.orEmpty().getOrNull(3) as? Float)?.takeIf { it.isFinite() && it > 0f } ?: 1f
        val windowBounds = OemReflect.readField(self, "mWindowBounds") as? Rect ?: return
        if (windowBounds.isEmpty) return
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
            others.mapNotNull { item ->
                val other = item as? Rect ?: return@mapNotNull null
                if (other.isEmpty) return@mapNotNull null
                CascadePlacement.Span(other.left, other.top, other.right, other.bottom)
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
            ) ?: return
        rect.offsetTo(rect.left, next)
        report("ZOOM_CASCADE_applied_n" + spans.size + "_" + next)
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
        const val ENTRY_METHOD = "avoidOverlappingAreas"
    }
}
