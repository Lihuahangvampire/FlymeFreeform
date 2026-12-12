package io.github.mangi.flymefreeform.hook.zoom

import android.content.res.Resources
import android.graphics.Rect
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.CascadePlacement
import io.github.mangi.flymefreeform.config.CascadeStepRange
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/**
 * @author bomo 小窗叠放自动错开（P4-E）。
 *
 * ## 落点：`avoidOverlappingAreas(Rect, ArrayList<Rect>, int, float, int)`
 *
 * 反编译 `oplus-services.jar` 逐个排除后确定的唯一可用落点：
 * - `calcLaunchBounds` 拿到的是 `displayBoundsList`（元素是屏幕区域，不是已有小窗）——p4.10 就是在这里
 *   把屏幕当成了"别的窗口"，才把新窗往错误方向推；
 * - `calcRectAfterAvoidance` 只服务拖拽分享与动画；
 * - `avoidOverlappingAreas` 真机日志实测在开窗时被调用，且它的 `ArrayList` **就是已有小窗的落点矩形**
 *   （第 1 个窗时代 size=0，第 2 个窗时 size=1，元素类名 `Rect`），第 4 个参数是这次布局的
 *   `scale`（实测 0.80833334，和 `dumpsys` 里的一致）。
 *
 * ## 坐标：左上角锚点，可见高 = 高 × scale
 *
 * 真机量过：launch 矩形 `[234,462][1674,3022]`、scale 0.8083，截图里窗口可见上沿正好 462、
 * 下沿 2531 = 462 + 2560×0.8083。也就是说 **`rect.top` 直接就是可见上沿**，只有宽高要乘 scale。
 * 所以错开一步只需要把 `rect.top` 加一个值，宽高一点都不能碰。
 *
 * ## 三步走的算法
 *
 * 1. 把已有小窗矩形换算到"可见坐标系"（宽高 × scale，左上角不动）；
 * 2. 交给 [CascadePlacement.cascadedTop]：步长按实际余量收缩、放不下改试往上，算不出来返回 null；
 * 3. 只有算出来且与当前不同才 `offsetTo`，否则一个像素都不动（宁可叠着也不挪进状态栏）。
 */
internal class FloatCascadeHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
) {
    private val reported = ConcurrentHashMap<String, AtomicBoolean>()

    /** 首扇小窗的自然顶边（px）：量程要拿它当基准，只在 list 为空那次记得下来。 */
    private val firstTop = AtomicInteger(0)

    fun install(classLoader: ClassLoader) {
        val policy =
            runCatching { classLoader.loadClass(LAYOUT_POLICY_CLASS) }.getOrNull()
        if (policy == null) {
            module.log(Log.WARN, TAG, "ZOOM_CASCADE_NO_CLASS", null)
            return
        }
        val targets =
            policy.declaredMethods.filter { method ->
                method.name == PLACEMENT_METHOD &&
                    method.parameterTypes.any { it == Rect::class.java } &&
                    method.parameterTypes.any { List::class.java.isAssignableFrom(it) } &&
                    method.parameterTypes.any { it == Float::class.javaPrimitiveType }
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
                        // 先让系统算完自己的落点，再在它上面加错开 —— 提前改会被后续步骤覆盖。
                        val result = chain.proceed()
                        runCatching { apply(chain.thisObject, chain.args) }
                            .onFailure { module.log(Log.WARN, TAG, "ZOOM_CASCADE_FAILED", it) }
                        result
                    }
            }.onFailure { module.log(Log.WARN, TAG, "ZOOM_CASCADE_HOOK_FAILED", it) }
        }
        module.log(Log.INFO, TAG, "ZOOM_CASCADE_INSTALLED_n" + targets.size, null)
    }

    private fun apply(policy: Any?, args: List<Any?>?) {
        val settings = configuration.snapshot
        if (!CascadePlacement.isActive(settings.categoryZoomEnabled, settings.zoomMaxWindows)) {
            report("ZOOM_CASCADE_GATE_inactive")
            return
        }
        val self = policy ?: return
        val all = args.orEmpty()
        val rect = all.filterIsInstance<Rect>().firstOrNull { !it.isEmpty }
        if (rect == null) {
            report("ZOOM_CASCADE_NO_RECT")
            return
        }
        val others = all.firstOrNull { it is List<*> } as? List<*>
        if (others.isNullOrEmpty()) {
            // 只有这一扇窗，没什么可错开的；原厂第一次给的落点就挺好。
            // 顺手记下自然顶边：后面算量程要用它当基准（0 表示还没量到）。
            firstTop.compareAndSet(0, rect.top)
            ZoomZigzagPending.reset()
            report("ZOOM_CASCADE_NO_OTHERS")
            return
        }
        val scale =
            all.filterIsInstance<Float>().firstOrNull { it.isFinite() && it > 0.05f && it <= 1.05f }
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
        if (visibleHeight <= 0 || visibleWidth <= 0) {
            report("ZOOM_CASCADE_BAD_SIZE")
            return
        }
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
                CascadePlacement.Span(
                    other.left,
                    other.top,
                    other.left + (other.width() * scale).toInt(),
                    other.top + (other.height() * scale).toInt(),
                )
            }
        if (spans.isEmpty()) {
            report("ZOOM_CASCADE_NO_SPANS")
            return
        }
        val from = rect.top
        val density =
            runCatching { Resources.getSystem().displayMetrics.density }
                .getOrDefault(1f)
                .coerceAtLeast(0.5f)
        // 首扇顶边没记到（模块晚于首窗注入、或这次布局根本没经过空 list）时，
        // 用「屏高 × 原厂首窗比例」估一个自然顶边——绝不能拿当前 top 当基准：
        // 窗越开越靠下，余量会被算得越来越小，步长跟着塌成 96px 甚至放弃（p4.13 四扇的现场）。
        val base =
            firstTop.get().takeIf { it > 0 }
                ?: (windowBounds.height() * CascadeStepRange.WINDOW_TOP_RATIO).roundToInt()
        val stepPx = resolveStepPx(settings.cascadeStepDp, visibleHeight, base, topMax, density, settings.zoomMaxWindows)
        val otherTops = spans.take(6).joinToString("-") { it.top.toString() }
        val next =
            CascadePlacement.cascadedTop(
                top = from,
                visibleHeight = visibleHeight,
                visibleWidth = visibleWidth,
                left = rect.left,
                others = spans,
                topMin = topMin,
                topMax = topMax,
                stepPx = stepPx,
            )
        val diag = "_s" + scale + "_h" + visibleHeight + "_max" + topMax + "_b" + bottom + "_st" + stepPx + "_n" + settings.zoomMaxWindows + "_ot" + otherTops
        if (next == null) {
            report("ZOOM_CASCADE_SKIP_RANGE_t" + from + "_o" + spans.size + diag)
            return
        }
        // 纵向错开只改 top：横向左右交替由 [ZoomCenterHook] 在居中那一层做，
        // 这里改 left 会被随后的居中覆盖（真机 2026-12-13 实测：left 又回到居中值）。
        //
        // 交错不能靠"看 left 坐标"判列：这个阶段拿到的小窗矩形还是原生右对齐值，
        // 而真机日志显示两扇的 left 完全相同（dx 恒 0），按坐标判永远只会往下。
        // 所以改成按"最近这次布局里的窗数"推进列状态：窗数增加 = 开了新窗 → 列取反；
        // 窗数不变（同一扇重算）→ 沿用上一列，避免来回抖。
        val nearest = spans.maxByOrNull { it.top }
        val shift = ZoomZigzagPending.decide(spans.size, stepPx, rect.left, nearest?.left ?: -1)
        if (next == from) {
            report("ZOOM_CASCADE_NO_CONFLICT_t" + from + "_o" + spans.size + "_dx" + shift + diag)
            return
        }
        rect.offsetTo(rect.left, next)
        report("ZOOM_CASCADE_applied_from" + from + "_next" + next + "_dx" + shift + "_o" + spans.size + diag)
    }


    /**
     * 设置页存的是 dp（0 = 跟随推荐），这里先换算成真实几何下的量程再取实际值。
     *
     * dp 只用来对齐「设置页显示」和「钩子实际用」的口径；进 [CascadeStepRange.of] 前
     * 用真实测量值（可见高、首窗顶边、可用底边），所以量程永远和这台机器当前状态一致。
     */
    private fun resolveStepPx(
        stepDp: Int,
        visibleHeight: Int,
        topBase: Int,
        topMax: Int,
        density: Float,
        windowCount: Int,
    ): Int {
        val range =
            CascadeStepRange.of(
                visibleHeightDp = (visibleHeight / density).roundToInt(),
                topBaseDp = (topBase / density).roundToInt(),
                topMaxDp = (topMax / density).roundToInt(),
                windowCount = windowCount,
            )
        return (CascadeStepRange.resolve(stepDp, range) * density).roundToInt()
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

        /** 真机实测的开窗落点：`(Rect, ArrayList<Rect>, int, float, int)`。 */
        const val PLACEMENT_METHOD = "avoidOverlappingAreas"
    }
}

/**
 * 一次开窗内「横向要不要右移」的传递通道 + 列状态。
 *
 * 列状态按「本阶段的窗数」推进：窗数比上次多 = 开了新窗 → 右移/左移取反；
 * 窗数不变 = 同一扇重算 → 沿用上次结果，避免同一扇在多次布局里来回抖。
 * 真机（C16）实测不能按 left 坐标判列：该阶段两扇的 left 相同（dx 恒 0）。
 */
internal object ZoomZigzagPending {
    private val threadShift = ThreadLocal<Int>()
    private var lastCount = 0
    private var lastShift = 0

    @Synchronized
    fun decide(count: Int, stepPx: Int, selfLeft: Int, nearestLeft: Int): Int {
        if (count <= 0) {
            lastCount = 0
            lastShift = 0
            threadShift.set(0)
            return 0
        }
        if (count != lastCount) {
            lastShift = if (lastShift == 0) stepPx else 0
            lastCount = count
        }
        threadShift.set(lastShift)
        return lastShift
    }

    fun take(): Int = (threadShift.get() ?: 0).also { threadShift.remove() }

    @Synchronized
    fun reset() {
        lastCount = 0
        lastShift = 0
        threadShift.set(0)
    }
}
