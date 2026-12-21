package io.github.mangi.flymefreeform.hook.zoom

import android.graphics.Point
import android.graphics.Rect
import android.graphics.Region
import android.os.SystemClock
import android.util.Log
import android.view.View
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import java.lang.reflect.Method
import java.util.WeakHashMap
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
 * 1. `updateTouchRegion`：系统原生左右缩放热区已完整覆盖所需几何时不叠加；否则按当前窗口几何
 *    （见 [EdgeDragGeometry]）把左右两条并进 caption 的触摸区（不并进去，触摸到不了 caption，
 *    后面改判动作也没机会执行）；
 * 2. `getFlexibleTaskActionFlag`：原始判定为「没碰到任何区」时，按同一份已注入几何改判为 5 / 7；
 * 3. `isInMaxingRegion`：只要在往外拉就判定为最大化，松手走系统自己的 `fullScreenByScale`。
 *
 * 不改窗口尺寸、不自己执行全屏：只把系统本来就有的判定放开，动作仍由系统完成。
 * 因此关掉开关（甚至撤钩）之后，窗口状态不会残留半途的中间态。
 *
 * 2026-12-22 C17 用户反馈「浮窗里面靠近边缘的部分不能被点击」：28dp 的侧边带从顶部 40dp
 * 一直铺到底，应用顶栏的返回/菜单、底部的发送按钮都落在 caption 触摸区里，点击被拖拽优先吃掉。
 * 先用 12/72/96dp 补丁修过 PKJ110，但固定 dp 无法跟随不同分辨率、窗口比例与缩放；随后改为
 * 「原生热区优先 + 窗口几何自适应」，不再写死某台设备的数值。
 */
internal class EdgeDragFullScreenHook(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {
    /** 密度现取：安装期缓存会在显示大小/分辨率变更后漂移 dp 折算。 */
    private val density: Float
        get() = android.content.res.Resources.getSystem().displayMetrics.density

    private val reported = AtomicBoolean(false)

    /** 本次拖动的起点横坐标（按任务记）：用来算「向外拉了多少」。 */
    private val startPoints = ConcurrentHashMap<Int, Int>()

    /** 每个任务最后一次被询问的时刻：超过 [GESTURE_GAP_MS] 视为新一次拖动。 */
    private val lastSeen = ConcurrentHashMap<Int, Long>()

    /** 本次拖的是哪一侧：5 = 左边缘，7 = 右边缘（由动作判定钩子写入）。 */
    private val sides = ConcurrentHashMap<Int, Int>()

    /** 本次拖动是否由自定义侧带发起（区别于系统原生底角缩放区）。 */
    private val injectedSides = ConcurrentHashMap<Int, Int>()

    /** ColorOS 16 同比例缩放只读 rawY；记录当前手指 rawX，给侧带补上横向伸缩。 */
    private val lastFingerX = ConcurrentHashMap<Int, Float>()

    /**
     * 每个 caption 触摸区管理器当前的自适应几何：仅注入自定义侧带时存在。
     * 弱键 + 同步访问：强键会拖住已销毁窗口的区域管理器，system_server 慢泄漏。
     */
    private val edgeMetrics = WeakHashMap<Any, EdgeDragGeometry.Metrics>()

    private val reportedGeometry = AtomicBoolean(false)
    private val reportedNativeSkip = AtomicBoolean(false)
    private val reportedMaxProbe = AtomicBoolean(false)

    /** 已见 caption（弱引用）：开关变化时逐个触发触摸区重算，及时并入/撤销左右触摸带。 */
    private val captions = WeakHashMap<Any, Unit>()

    /** caption 自身的无参 `updateTouchRegion()`，用于主动触发系统按当前开关重算触摸区。 */
    private var refreshTouchRegion: Method? = null

    /** 最近一次已应用到触摸区的开关状态：仅变化时重算。 */
    @Volatile
    private var appliedActive: Boolean? = null

    fun install(classLoader: ClassLoader) {
        val regionClass = loadClass(classLoader, TOUCH_REGION_MGR)
        val scaleClass = loadClass(classLoader, SCALE_MANAGER)
        if (regionClass == null || scaleClass == null) {
            logger(Log.WARN, "EDGE_DRAG_NO_CLASS", null)
            return
        }
        val touchRegion = regionClass.declaredMethods.firstOrNull { candidate ->
            candidate.name == "updateTouchRegion" && touchRegionIndices(candidate) != null
        }
        val legacyCornerFlags = touchRegion?.parameterCount?.let { it <= 6 } == true
        val installed =
            hookActionFlag(regionClass, legacyCornerFlags) +
                hookMaxingRegion(scaleClass) +
                hookTouchRegion(regionClass, touchRegion) +
                if (legacyCornerFlags) {
                    // C16 小屏走同比例缩放：系统只按 rawY 改尺寸，且只有宽度顶到最大值才询问
                    // isInMaxingRegion。补三处让侧带横向外拖也能走原生 fullScreenByScale。
                    hookLegacySameRatio(scaleClass)
                } else {
                    0
                }
        if (installed == 0) {
            logger(Log.WARN, "EDGE_DRAG_NO_METHOD", null)
            return
        }
        logger(Log.INFO, "EDGE_DRAG_INSTALLED_n" + installed, null)
        refreshTouchRegion =
            runCatching {
                val captionClass = classLoader.loadClass(FLEXIBLE_CAPTION_VIEW)
                OemReflect.method(captionClass, "updateTouchRegion", 0)
            }.getOrNull()
        if (refreshTouchRegion == null) {
            logger(Log.WARN, "EDGE_DRAG_REFRESH_METHOD_MISSING", null)
        }
        // 开关切换后已打开的 caption 不会自行重算，需主动触发，否则旧触摸带会残留到下次系统布局。
        configuration.observe { snapshot -> onSettingsChanged(snapshot.edgeDragFullScreenActive) }
    }

    /** 开关变化时重算所有已见 caption 的触摸区：关闭即撤销并入的左右触摸带，开启则重新并入。 */
    private fun onSettingsChanged(active: Boolean) {
        if (appliedActive == active) return
        appliedActive = active
        val refresh = refreshTouchRegion ?: return
        val seen = synchronized(captions) { captions.keys.toList() }
        for (caption in seen) {
            // 回调线程不定（设置推送/forceReload 兜底在调用方线程同步派发）；
            // caption 属 android.ui 线程，必须 post 回其自身 Handler 重算（与贴边白条同范式）。
            val handler = (caption as? View)?.handler
            if (handler == null) {
                // 未附着窗口：无触摸区可重算；重新附着时系统会再次触发 updateTouchRegion。
                continue
            }
            handler.post {
                runCatching { refresh.invoke(caption) }
                    .onFailure { logger(Log.WARN, "EDGE_DRAG_TOUCH_REGION_REFRESH_FAILED", it) }
            }
        }
    }

    // ------------------------------------------------------------ 侧边改判

    /**
     * 侧边空白区改判为「左/右边缘缩放」。
     *
     * `getFlexibleTaskActionFlag(x, y, caption)` 返回 0 表示「不在任何缩放区」，
     * 4/5 = 左侧（角/边），6/7 = 右侧。
     */
    private fun hookActionFlag(regionClass: Class<*>, legacyCornerFlags: Boolean): Int {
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
            if (original != 0) {
                if (taskId >= 0) injectedSides.remove(taskId)
                return@hook original
            }
            // 窗外防穿透会把坐标空间扩到窗口外，仅窗口内且位于可拖带内才改判。
            if (width <= 0 || height <= 0 || x <= 0 || x >= width || y < 0) return@hook original
            // 复用 updateTouchRegion 刚刚计算并注入的同一份几何，避免两边口径漂移。
            // 系统已有原生热区或开关关闭时 edgeMetrics 不存在，直接沿用原始判定。
            val metrics =
                synchronized(edgeMetrics) { edgeMetrics[chain.thisObject] } ?: return@hook original
            if (metrics.width != width || metrics.height != height) return@hook original
            if (y < metrics.top || y > metrics.bottom) return@hook original
            if (x > metrics.band && x < width - metrics.band) return@hook original
            val side = if (x <= metrics.band) 5 else 7
            if (taskId >= 0) {
                sides[taskId] = side
                injectedSides[taskId] = side
            }
            if (reported.compareAndSet(false, true)) {
                logger(Log.INFO, "EDGE_DRAG_FLAG_FIRST_x" + x + "_y" + y + "_w" + width + "_h" + height + "_side" + side, null)
            }
            // ColorOS 16 的缩放动作只识别 4/6（左/右角），没有 5/7 的「边」语义；
            // 返回 7 会被 isInScaleAction 放行却在 ScaleManager 里无分支可走。C16 注入的侧带
            // 复用左右角标志 4/6；C17 仍返回边标志 5/7。
            when {
                !legacyCornerFlags -> side
                side == 5 -> 4
                else -> 6
            }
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
            if (now - previousAt > GESTURE_GAP_MS) {
                // 新拖动开始时顺带清理早已结束的其他任务：三张表只增不减，
                // 不清理会在 system_server 慢泄漏。间隔超过 GESTURE_GAP_MS 即
                // 不在拖动中，移除不影响进行中的手势。
                for (entry in lastSeen.entries) {
                    val staleId = entry.key
                    if (staleId != taskId && now - entry.value > GESTURE_GAP_MS) {
                        lastSeen.remove(staleId)
                        startPoints.remove(staleId)
                        sides.remove(staleId)
                        injectedSides.remove(staleId)
                        lastFingerX.remove(staleId)
                    }
                }
                startPoints[taskId] = point.x
            }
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
            val margin =
                OemReflect.readInt(
                    chain.thisObject,
                    "mMaxingHotRegionMargin",
                    (EdgeDragGeometry.MIN_EDGE_DP * density).toInt(),
                )
            if (!hit && margin > 0 && width > margin && point.x >= 0 &&
                (point.x <= margin || point.x >= width - margin)
            ) {
                hit = true
            }
            if (reportedMaxProbe.compareAndSet(false, true)) {
                logger(
                    Log.INFO,
                    "EDGE_DRAG_MAX_PROBE_x" + point.x + "_y" + point.y + "_w" + width +
                        "_sx" + startX + "_side" + (sides[taskId] ?: 0) + "_out" + movedOut.toInt() +
                        "_hit" + hit,
                    null,
                )
            }
            if (hit && reported.compareAndSet(false, true)) {
                logger(Log.INFO, "EDGE_DRAG_MAXING_FIRST_x" + point.x + "_sx" + startX + "_w" + width + "_m" + movedOut.toInt(), null)
            }
            hit
        }
    }

    /**
     * ColorOS 16 小屏没有多比例缩放：`updateFlexibleTaskPos` 只由 rawY 驱动，
     * 横向拖侧边不会改变尺寸；且 `isMaxingWaitState` 要等宽度顶到 maxVisualWidth
     * 才会询问最大化区。这三处钩子只对「自定义侧带发起的拖动」生效，把横向位移
     * 折算成同比例可见高度，并让系统按现有阈值询问 [isInMaxingRegion]。
     */
    private fun hookLegacySameRatio(scaleClass: Class<*>): Int {
        val motion =
            hook(
                OemReflect.method(scaleClass, "updateCurrMotionEvent", 2) ?: return 0,
                "flymefreeform.edge_drag.legacy_motion",
            ) { chain ->
                val x = (chain.getArg(0) as? Number)?.toFloat() ?: -1f
                if (x >= 0f) {
                    val taskId = taskIdOf(chain.thisObject)
                    if (taskId >= 0 && injectedSides.containsKey(taskId)) {
                        lastFingerX[taskId] = x
                    }
                }
                chain.proceed()
            }
        val pos =
            hook(
                OemReflect.method(scaleClass, "updateFlexibleTaskPos", 3) ?: return motion,
                "flymefreeform.edge_drag.legacy_pos",
            ) { chain ->
                val taskId = taskIdOf(chain.thisObject)
                val side = injectedSides[taskId] ?: return@hook chain.proceed()
                val rawX = lastFingerX[taskId] ?: return@hook chain.proceed()
                val start = chain.getArg(2) as? Point ?: return@hook chain.proceed()
                val task = OemReflect.readField(chain.thisObject, "mTask") ?: return@hook chain.proceed()
                val bounds = OemReflect.callNoArg(task, "getBounds") as? Rect
                    ?: return@hook chain.proceed()
                if (bounds.width() <= 0 || bounds.height() <= 0) return@hook chain.proceed()
                val outward = if (side == 7) rawX - start.x else start.x - rawX
                val value = (chain.getArg(0) as? Number)?.toFloat() ?: return@hook chain.proceed()
                val aspect = bounds.height().toFloat() / bounds.width().toFloat()
                val adjusted = (value + outward * aspect).coerceAtLeast(1f)
                chain.proceed(arrayOf(adjusted, chain.getArg(1), start))
            }
        val notify =
            hook(
                OemReflect.method(scaleClass, "notifyTaskStateChangedIfNeed", 5) ?: return motion + pos,
                "flymefreeform.edge_drag.legacy_notify",
            ) { chain ->
                val taskId = taskIdOf(chain.thisObject)
                val side = injectedSides[taskId]
                val rawX = lastFingerX[taskId]
                val start = chain.getArg(0) as? Point
                if (side != null && rawX != null && start != null) {
                    val outward = if (side == 7) rawX - start.x else start.x - rawX
                    if (outward > 0f) {
                        val maxWidth = (chain.getArg(3) as? Number)?.toFloat()
                        if (maxWidth != null) {
                            return@hook chain.proceed(
                                arrayOf(start, maxWidth, chain.getArg(2), chain.getArg(3), chain.getArg(4)),
                            )
                        }
                    }
                }
                chain.proceed()
            }
        return motion + pos + notify
    }

    private fun taskIdOf(scaleManager: Any?): Int {
        val task = OemReflect.readField(scaleManager, "mTask") ?: return -1
        return OemReflect.readInt(task, "mTaskId", -1)
    }

    // ------------------------------------------------------------ 侧边触摸区

    /**
     * 把左右两条边加进 caption 的可触摸区域。
     *
     * 这一步不能省：系统只把「已注册的缩放区」并进 `mRegion`，左右边在本机为空，
     * 触摸根本到不了 caption，后面改判 action flag 也没机会执行。
     *
     * 顺序上先让系统算完：若系统已经填充原生左右边缘热区（全景工作台 / 小屏多比例机型），
     * 直接跳过自定义侧带，避免叠加后再次吃掉应用边缘点击；只有原生态为空时才按当前窗口
     * 实时几何注入。
     *
     * 参数序（7 参）：height, width, ..., scale, caption。只取用得到的这几个，其余不管。
     */
    private fun hookTouchRegion(regionClass: Class<*>, method: Method?): Int {
        if (method == null) return 0
        val indices = touchRegionIndices(method) ?: return 0
        return hook(method, "flymefreeform.edge_drag.region") { chain ->
            val result = chain.proceed()
            val caption: Any? = chain.getArg(indices.caption)
            val manager = chain.thisObject
            if (caption != null) {
                synchronized(captions) { captions[caption] = Unit }
            }
            if (caption == null || !configuration.snapshot.edgeDragFullScreenActive) {
                synchronized(edgeMetrics) { edgeMetrics.remove(manager) }
                return@hook result
            }
            // 先清掉旧几何；只有本轮成功注入自定义侧带时才重新写入，
            // 原生热区命中或计算失败都不会让 action flag 用到过期尺寸。
            synchronized(edgeMetrics) { edgeMetrics.remove(manager) }
            runCatching {
                val height = chain.getArg(indices.height) as? Int ?: return@runCatching
                val width = chain.getArg(indices.width) as? Int ?: return@runCatching
                if (width <= 0 || height <= 0) return@runCatching
                val region = OemReflect.readField(manager, "mRegion") as? Region
                    ?: return@runCatching
                val scale = (chain.getArg(indices.scale) as? Float)?.takeIf { it > 0f } ?: 1f
                val currentDensity = density
                val toolbar = toolbarBottom(caption, manager, currentDensity)
                val metrics =
                    EdgeDragGeometry.metrics(width, height, scale, currentDensity, toolbar)
                        ?: return@runCatching
                // 原生优先：只有系统左右热区已经完整覆盖本轮自适应几何时才不叠加；
                // 实测 ColorOS 原生内侧仅约 5dp~底角区域，远窄于所需带宽，仍要并上自适应侧带。
                if (nativeCoversGeometry(manager, width, metrics)) {
                    if (reportedNativeSkip.compareAndSet(false, true)) {
                        logger(
                            Log.INFO,
                            "EDGE_DRAG_NATIVE_REGION_SKIP_w" + width + "_h" + height +
                                "_band" + metrics.band,
                            null,
                        )
                    }
                    return@runCatching
                }
                synchronized(edgeMetrics) { edgeMetrics[manager] = metrics }
                val merged = Region(region)
                merged.op(Region(0, metrics.top, metrics.band, metrics.bottom), Region.Op.UNION)
                merged.op(Region(width - metrics.band, metrics.top, width, metrics.bottom), Region.Op.UNION)
                OemReflect.callOne(caption, "updateTouchableRegion", merged)
                if (reportedGeometry.compareAndSet(false, true)) {
                    logger(
                        Log.INFO,
                        "EDGE_DRAG_ADAPTIVE_w" + width + "_h" + height + "_s" + scale +
                            "_d" + currentDensity + "_tb" + toolbar + "_band" + metrics.band +
                            "_top" + metrics.top + "_bottom" + metrics.bottom,
                        null,
                    )
                }
            }
            result
        }
    }

    /**
     * 兼容 C16 的 6 参 `(h,w,mini,scale,caption,simple)` 与 C17 的 7 参
     * `(h,w,mini,full,scale,caption,simple)`：按参数类型定位，不写死版本号。
     */
    private fun touchRegionIndices(method: Method): TouchRegionIndices? {
        val types = method.parameterTypes
        val ints = types.withIndex().filter { it.value == Int::class.javaPrimitiveType }
        val height = ints.getOrNull(0)?.index ?: return null
        val width = ints.getOrNull(1)?.index ?: return null
        val scale = types.indexOfFirst { it == Float::class.javaPrimitiveType }
        if (scale < 0) return null
        val caption =
            types.indexOfLast { type ->
                type.name == "com.android.server.wm.FlexibleCaptionView" ||
                    type.simpleName == "FlexibleCaptionView"
            }
        if (caption < 0) return null
        return TouchRegionIndices(height, width, scale, caption)
    }

    private data class TouchRegionIndices(
        val height: Int,
        val width: Int,
        val scale: Int,
        val caption: Int,
    )

    /**
     * 系统原生左右边缘热区是否已经完整覆盖本轮所需的自适应几何。
     *
     * 仅“非空”不算：ColorOS 原生热区内侧通常只有约 5dp，且顶部从工具栏底边开始，
     * 直接跳过会把自定义侧带整体关掉。必须带宽、顶底范围都不弱于本轮几何才交给系统。
     */
    private fun nativeCoversGeometry(
        manager: Any,
        width: Int,
        metrics: EdgeDragGeometry.Metrics,
    ): Boolean {
        // C17 是 mLeft/RightEdgeScaleBoundRegion(Rect)；C16 只有底角缩放区 Region。
        val left = nativeRegionBounds(manager, "mLeftEdgeScaleBoundRegion", "mLeftCornerScaleBoundRegion")
            ?: return false
        val right = nativeRegionBounds(manager, "mRightEdgeScaleBoundRegion", "mRightCornerScaleBoundRegion")
            ?: return false
        if (!left.hasArea() || !right.hasArea()) return false
        val leftInside = minOf(left.right, width) - maxOf(left.left, 0)
        val rightInside = minOf(right.right, width) - maxOf(right.left, 0)
        val verticalCovered =
            left.top <= metrics.top &&
                left.bottom >= metrics.bottom &&
                right.top <= metrics.top &&
                right.bottom >= metrics.bottom
        return verticalCovered && leftInside >= metrics.band && rightInside >= metrics.band
    }

    private fun nativeRegionBounds(manager: Any, vararg fieldNames: String): Rect? {
        for (name in fieldNames) {
            val value = OemReflect.readField(manager, name) ?: continue
            when (value) {
                is Rect -> if (value.hasArea()) return Rect(value)
                is Region -> if (!value.isEmpty) {
                    val bounds = Rect()
                    value.getBounds(bounds)
                    if (bounds.hasArea()) return bounds
                }
            }
        }
        return null
    }

    private fun Rect?.hasArea(): Boolean = this != null && width() > 0 && height() > 0

    /** 系统工具栏底部（窗口本地 px）：优先取已布局的 toolbar frame，其次顶部拖动区底边。 */
    private fun toolbarBottom(caption: Any, manager: Any, currentDensity: Float): Int {
        val toolbar = OemReflect.callNoArg(caption, "getToolbarModeFrame") as? View
        if (toolbar != null && toolbar.height > 0) return toolbar.height
        val handleRegion = OemReflect.readField(manager, "mTopHandleMoveRegion") as? Rect
        if (handleRegion != null && handleRegion.bottom > 0) return handleRegion.bottom
        return (EdgeDragGeometry.FALLBACK_TOOLBAR_DP * currentDensity).toInt()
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
        const val FLEXIBLE_CAPTION_VIEW = "com.android.server.wm.FlexibleCaptionView"

        /*
         * 侧边触摸带、顶部预留与底部让位全部由 [EdgeDragGeometry] 按当前窗口几何计算：
         * 侧边带宽跟随窗口宽度并夹在物理 8~16dp，顶部以系统工具栏实际高度 + 本地 56dp
         * 应用顶栏为准，底部沿用 ColorOS 各屏幕参数类一致的 20% 让位。
         *
         * 不再使用固定 12/72/96dp；这两个钩子（触摸区与 action flag）共享同一份本次
         * `updateTouchRegion` 算出的 [EdgeDragGeometry.Metrics]。
         */

        /** 向外拉这么多 dp 就判定为「要全屏」：随便拉一点点即可，不用拖到屏幕边缘。 */
        const val OUTWARD_DP = 12f

        /** 两次询问间隔超过这么多毫秒，视为新的一次拖动。 */
        const val GESTURE_GAP_MS = 400L
    }
}