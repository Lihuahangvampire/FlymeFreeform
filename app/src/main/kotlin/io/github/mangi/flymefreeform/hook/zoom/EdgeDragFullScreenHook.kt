package io.github.mangi.flymefreeform.hook.zoom

import android.graphics.Point
import android.graphics.Region
import android.os.SystemClock
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * @author bomo 边缘拖动变全屏（移植自 Free 的 `EdgeDragFullScreenHook`，按本项目门禁重写）。
 *
 * ## 系统现状（ColorOS 17 反编译确认）
 *
 * - 小窗底部有缩放区，往下拖到「最大化区域」会变全屏（`FlexibleTaskScaleManager#isInMaxingRegion`）；
 * - 左右两侧的缩放区只在全景工作台 / 小屏多比例机型上生成
 *   （`FlexibleCaptionViewTouchRegionMgr#updateTouchRegionInFlexible` 的两个分支），本机为空 ——
 *   所以「左右两侧拖不动」不是手感问题，是那条触摸区根本没注册。
 *
 * ## 补三处
 *
 * 1. `updateTouchRegion`：把左右各 [EDGE_DP] 一条并进 caption 的触摸区（不并进去，触摸到不了 caption，
 *    后面改判动作也没机会执行）；
 * 2. `getFlexibleTaskActionFlag`：原始判定为「没碰到任何区」时，把左右两条改判为 5 / 7（左右边缘缩放）；
 * 3. `isInMaxingRegion`：只要在往外拉就判定为最大化，松手走系统自己的 `fullScreenByScale`。
 *
 * 不改窗口尺寸、不自己执行全屏：只把系统本来就有的判定放开，动作仍由系统完成。
 * 因此关掉开关（甚至撤钩）之后，窗口状态不会残留半途的中间态。
 */
internal class EdgeDragFullScreenHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {
    private val density = android.content.res.Resources.getSystem().displayMetrics.density
    private val reported = AtomicBoolean(false)

    /** 本次拖动的起点横坐标（按任务记）：用来算「向外拉了多少」。 */
    private val startPoints = ConcurrentHashMap<Int, Int>()

    /** 每个任务最后一次被询问的时刻：超过 [GESTURE_GAP_MS] 视为新一次拖动。 */
    private val lastSeen = ConcurrentHashMap<Int, Long>()

    /** 本次拖的是哪一侧：5 = 左边缘，7 = 右边缘（由动作判定钩子写入）。 */
    private val sides = ConcurrentHashMap<Int, Int>()

    /** 每个 caption 触摸区管理器当前的窗口缩放：分区域尺寸必须除以它（与系统同名算法一致）。 */
    private val regionScales = ConcurrentHashMap<Any, Float>()

    fun install(classLoader: ClassLoader) {
        val regionClass = loadClass(classLoader, TOUCH_REGION_MGR)
        val scaleClass = loadClass(classLoader, SCALE_MANAGER)
        if (regionClass == null || scaleClass == null) {
            logger(Log.WARN, "EDGE_DRAG_NO_CLASS", null)
            return
        }
        val installed = hookActionFlag(regionClass) + hookMaxingRegion(scaleClass) + hookTouchRegion(regionClass)
        if (installed == 0) {
            logger(Log.WARN, "EDGE_DRAG_NO_METHOD", null)
        } else {
            logger(Log.INFO, "EDGE_DRAG_INSTALLED_n" + installed, null)
        }
    }

    // ------------------------------------------------------------ 侧边改判

    /**
     * 侧边空白区改判为「左/右边缘缩放」。
     *
     * `getFlexibleTaskActionFlag(x, y, caption)` 返回 0 表示「不在任何缩放区」，
     * 4/5 = 左侧（角/边），6/7 = 右侧。
     */
    private fun hookActionFlag(regionClass: Class<*>): Int {
        val method = OemReflect.method(regionClass, "getFlexibleTaskActionFlag", 3) ?: return 0
        return hook(method, "flymefreeform.edge_drag.flag") { chain ->
            val original = chain.proceed() as? Int ?: 0
            if (!configuration.snapshot.edgeDragFullScreenActive) return@hook original
            val x = chain.getArg(0) as? Int ?: return@hook original
            val y = chain.getArg(1) as? Int ?: return@hook original
            val caption = chain.getArg(2) ?: return@hook original
            val width = OemReflect.callNoArg(caption, "getWidth") as? Int ?: 0
            val height = OemReflect.callNoArg(caption, "getHeight") as? Int ?: 0
            // 记住这次拖的是哪一侧：横屏窗口小，实际抓到的是角上的 4/6 而不是侧边 5/7，
            // 不记的话方向判断只能退回「离屏幕中心」，横屏就变得很迟钝（Free 实测）。
            val taskId = OemReflect.readInt(OemReflect.readField(caption, "mTask"), "mTaskId", -1)
            when (original) {
                4, 5 -> if (taskId >= 0) sides[taskId] = 5
                6, 7 -> if (taskId >= 0) sides[taskId] = 7
            }
            if (original != 0) return@hook original
            if (width <= 0 || height <= 0 || x < 0 || y < 0) return@hook original
            // 顶部留给横条与按钮（固定 dp，按缩放折算；不用比例：横屏窗口矮，按比例会把侧边拖区吃掉一大块）。
            val scale = regionScales[chain.thisObject] ?: 1f
            val topBar = ((TOP_BAR_DP * density) / scale).toInt()
            if (y < topBar) return@hook original
            val edge = ((EDGE_DP * density) / scale).toInt()
            if (x > edge && x < width - edge) return@hook original
            val side = if (x <= edge) 5 else 7
            if (reported.compareAndSet(false, true)) {
                logger(Log.INFO, "EDGE_DRAG_FLAG_FIRST_x" + x + "_y" + y + "_w" + width + "_h" + height + "_side" + side, null)
            }
            side
        }
    }

    // ------------------------------------------------------------ 最大化判定

    /** 左右边缘也算「最大化区域」，不必先滑到屏幕下方。 */
    private fun hookMaxingRegion(scaleClass: Class<*>): Int {
        val method = OemReflect.method(scaleClass, "isInMaxingRegion", 3) ?: return 0
        return hook(method, "flymefreeform.edge_drag.maxing") { chain ->
            val original = chain.proceed() as? Boolean ?: false
            if (original || !configuration.snapshot.edgeDragFullScreenActive) return@hook original
            val width = chain.getArg(0) as? Int ?: return@hook original
            val point = chain.getArg(2) as? Point ?: return@hook original
            if (width <= 0) return@hook original
            val taskId = OemReflect.readInt(OemReflect.readField(chain.thisObject, "mTask"), "mTaskId", -1)
            // 一次拖动 = 连续的一串询问；间隔超过 GESTURE_GAP_MS 视为重新起手。
            val now = SystemClock.uptimeMillis()
            val previousAt = lastSeen[taskId] ?: 0L
            if (now - previousAt > GESTURE_GAP_MS) startPoints[taskId] = point.x
            lastSeen[taskId] = now
            val startX = startPoints[taskId] ?: point.x
            // 只看「被拖的那一侧」是否朝屏幕外走：横向屏幕左右两端到中心距离差很大，
            // 用「离屏幕中心远了没有」判会一边灵一边不灵（Free 实测横屏）。
            val center = width / 2f
            val movedOut =
                when (sides[taskId] ?: 0) {
                    5 -> (startX - point.x).toFloat()
                    7 -> (point.x - startX).toFloat()
                    else -> abs(point.x - center) - abs(startX - center)
                }
            // 口径：随便向外拉一点点就算（默认 12dp），松手即全屏。
            var hit = movedOut >= OUTWARD_DP * density
            // 兜底：已经贴到屏幕左右边缘也算（竖屏窗口本来就靠边）。
            val margin = OemReflect.readInt(chain.thisObject, "mMaxingHotRegionMargin", (EDGE_DP * density).toInt())
            if (!hit && margin > 0 && width > margin && point.x >= 0 &&
                (point.x <= margin || point.x >= width - margin)
            ) {
                hit = true
            }
            if (hit && reported.compareAndSet(false, true)) {
                logger(Log.INFO, "EDGE_DRAG_MAXING_FIRST_x" + point.x + "_sx" + startX + "_w" + width + "_m" + movedOut.toInt(), null)
            }
            hit
        }
    }

    // ------------------------------------------------------------ 侧边触摸区

    /**
     * 把左右两条边加进 caption 的可触摸区域。
     *
     * 这一步不能省：系统只把「已注册的缩放区」并进 `mRegion`，左右边在本机为空，
     * 触摸根本到不了 caption，后面改判 action flag 也没机会执行。
     *
     * 参数序（7 参）：height, width, ..., scale, caption。只取用得到的这两个，其余不管。
     */
    private fun hookTouchRegion(regionClass: Class<*>): Int {
        val method = OemReflect.method(regionClass, "updateTouchRegion", 7) ?: return 0
        return hook(method, "flymefreeform.edge_drag.region") { chain ->
            val result = chain.proceed()
            if (!configuration.snapshot.edgeDragFullScreenActive) return@hook result
            runCatching {
                val height = chain.getArg(0) as? Int ?: return@runCatching
                val width = chain.getArg(1) as? Int ?: return@runCatching
                val caption = chain.getArg(5) ?: return@runCatching
                if (width <= 0 || height <= 0) return@runCatching
                val region = OemReflect.readField(chain.thisObject, "mRegion") as? Region
                    ?: return@runCatching
                val scale = (chain.getArg(4) as? Float)?.takeIf { it > 0f } ?: 1f
                regionScales[chain.thisObject] = scale
                val band = ((EDGE_DP * density) / scale).toInt()
                val top = ((TOP_BAR_DP * density) / scale).toInt()
                if (band <= 0 || top >= height) return@runCatching
                val merged = Region(region)
                merged.op(Region(0, top, band, height), Region.Op.UNION)
                merged.op(Region(width - band, top, width, height), Region.Op.UNION)
                OemReflect.callOne(caption, "updateTouchableRegion", merged)
            }
            result
        }
    }

    // ------------------------------------------------------------ 工具

    private fun loadClass(classLoader: ClassLoader, className: String): Class<*>? =
        try {
            classLoader.loadClass(className)
        } catch (exception: ClassNotFoundException) {
            logger(Log.WARN, "EDGE_DRAG_CLASS_MISSING_" + className.substringAfterLast('.'), exception)
            null
        } catch (exception: LinkageError) {
            logger(Log.WARN, "EDGE_DRAG_LINKAGE_" + className.substringAfterLast('.'), exception)
            null
        }

    private inline fun hook(
        method: Method,
        hookId: String,
        crossinline body: (io.github.libxposed.api.XposedInterface.Chain) -> Any?,
    ): Int =
        runCatching {
            method.isAccessible = true
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId(hookId)
                .intercept { chain -> body(chain) }
            1
        }.onFailure { throwable ->
            logger(Log.WARN, "EDGE_DRAG_HOOK_FAILED_" + hookId, throwable)
        }.getOrDefault(0)

    private companion object {
        const val TOUCH_REGION_MGR = "com.android.server.wm.FlexibleCaptionViewTouchRegionMgr"
        const val SCALE_MANAGER = "com.android.server.wm.FlexibleTaskScaleManager"

        /**
         * 侧边可拖区域宽度（dp）。
         *
         * 由 18dp 放大到 28dp（用户 2026-12-02 反馈「触发区域太小、要多按几次才中」）：
         * 这条带子同时决定「手指按这里能不能被 caption 收到」（见 [hookTouchRegion]）与
         * 「按到了算不算左右边缘」（见 [hookActionFlag]），改一处两处同时生效。
         *
         * 代价：窗口内侧贴着边缘的 28dp 里，应用自身的点击会被拖拽优先吃掉。
         * 28dp 在 640dpi 上约 75px，仍在「手指宽度的一半」以内，取不到再往外靠就是窗口边框
         * 本身，所以没有继续加大。
         */
        const val EDGE_DP = 28f

        /** 顶部留给横条与按钮的高度（dp）：固定值，按窗口缩放折算，别用比例。 */
        const val TOP_BAR_DP = 40f

        /** 向外拉这么多 dp 就判定为「要全屏」：随便拉一点点即可，不用拖到屏幕边缘。 */
        const val OUTWARD_DP = 12f

        /** 两次询问间隔超过这么多毫秒，视为新的一次拖动。 */
        const val GESTURE_GAP_MS = 400L
    }
}
