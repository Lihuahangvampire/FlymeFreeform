package io.github.mangi.flymefreeform.hook.zoom

import android.graphics.Rect
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import io.github.mangi.flymefreeform.hook.OemReflect

/**
 * 在一堆浮动任务里找出「按下点落在这个迷你窗的可见矩形内」的那个。
 *
 * 为什么不能只问 `getTopZoomTask()`：迷你窗是同一任务缩放后的另一层，顶层的那个
 * 可能仍是原来那个大窗口，永远判成「不是迷你窗」。所以全部浮动任务过一遍，按可见矩形命中。
 *
 * 从 [MiniWindowMute] 抽出来：这段只有读取与日志，跟静音链路没有状态耦合。
 */
internal class MiniWindowLocator(
    private val metrics: DisplayMetrics,
    private val controller: Any,
    private val zoomTasks: () -> List<Any>,
    private val log: (priority: Int, code: String, throwable: Throwable?) -> Unit,
    /** 已经报过「按下了一个浮动窗口但不是迷你窗」的任务号。 */
    private val reportedNonMini: MutableSet<Int>,
    /**
     * @author bomo 手势调试日志开关（2026-12-19，默认关）。
     *
     * 这里几条日志是每次按下都会写的探针（把候选任务的可见矩形全打出来），
     * 只在对坐标调参时需要。关掉时连字符串拼接一起跳过，不给每次点击加负担。
     */
    private val trace: () -> Boolean = { true },
) {
    private var lastMiniSeenLog = 0L

    fun miniWindowAt(x: Float, y: Float, quiet: Boolean = false): Any? {
        val tracing = trace()
        val screenArea = metrics.widthPixels.toLong() * metrics.heightPixels
        val candidates = zoomTasks()
        if (candidates.isEmpty()) return null
        val trace = StringBuilder()
        var nonMiniHit: Any? = null
        var nonMiniTrace = ""
        var shown = 0
        val seenMini = StringBuilder()
        for (task in candidates) {
            val taskBounds = OemReflect.callNoArg(task, "getBounds") as? Rect ?: continue
            val visible = visibleBoundsOf(task) ?: taskBounds
            val apiSaysMini = isInState(task, ColorOsFlexibleWindowState.MINI)
            val state = ColorOsFlexibleWindowState.zoomStateOf(task)
            val hit = visible.contains(x.toInt(), y.toInt())
            val area = visible.width().toLong() * visible.height()
            // 全屏窗口的可见矩形就是整块屏幕，按点判定必中，但它跟迷你窗没关系；空矩形
            // （在别的任务栈里、当前不可见）也不进日志，否则有效行会被几十条 0,0,0,0 挤掉。
            val floating = area > 0 && area * 100 < screenArea * 80
            if (tracing && floating && shown < 12) {
                shown++
                trace
                    .append("|t").append(OemReflect.taskIdOf(task))
                    .append("_vb").append(rectText(visible))
                    .append("_api").append(apiSaysMini)
                    .append("_z").append(state)
                    .append(if (hit) "_HIT" else "_miss")
                    .append("_").append(OemReflect.callNoArg(task, "getBasePackageName") as? String)
            }
            // 不管这一下按没按中，只要树里存在迷你窗就每秒记一次：命中判定失手时也能从
            // 日志看出「迷你窗在哪、当时判成了什么」，不用再猜。
            if (tracing && (apiSaysMini == true || state == ColorOsFlexibleWindowState.MINI)) {
                seenMini
                    .append("|t").append(OemReflect.taskIdOf(task))
                    .append("_vb").append(rectText(visible))
                    .append(if (hit) "_HIT" else "_miss")
            }
            if (!hit) continue
            val mini =
                when {
                    apiSaysMini == true -> true
                    state == ColorOsFlexibleWindowState.MINI -> true
                    apiSaysMini == false -> false
                    state != ColorOsFlexibleWindowState.UNREADABLE -> false
                    // 两条系统判据都拿不到时才按尺寸兜底：宽高都明显小于屏幕才算迷你窗。
                    visible.width() > 0 && visible.height() > 0 ->
                        visible.width() * 100 <= metrics.widthPixels * MINI_SIZE_PERCENT &&
                            visible.height() * 100 <= metrics.heightPixels * MINI_SIZE_PERCENT
                    else -> false
                }
            if (mini) {
                if (tracing && !quiet) {
                    log(
                        Log.INFO,
                        "MINI_LONG_PRESS_ARMED_x" + x.toInt() + "_y" + y.toInt() + "_api$apiSaysMini" +
                            "_zoom${state}_vb" + rectText(visible) + "_cand" + candidates.size,
                        null,
                    )
                }
                return task
            }
            // 普通小窗上的长按要留给系统的「缩成迷你窗」：不能在这里静音。
            // 但候选里可能还有真正的迷你窗，先记下来继续找，别急着收手。
            if (floating && nonMiniHit == null) {
                nonMiniHit = task
                nonMiniTrace =
                    "_api$apiSaysMini" + "_zoom$state" + "_vb" + rectText(visible) +
                        "_task" + OemReflect.taskIdOf(task) + "_" +
                        (OemReflect.callNoArg(task, "getBasePackageName") as? String)
            }
        }
        if (tracing && seenMini.isNotEmpty()) {
            val now = SystemClock.uptimeMillis()
            if (now - lastMiniSeenLog > 1000L) {
                lastMiniSeenLog = now
                log(Log.INFO, "MINI_SEEN$seenMini", null)
            }
        }
        if (nonMiniHit != null) {
            // 每个窗口只报一次，用来区分「判据说不是迷你窗」和「事件根本没到」。
            if (tracing && reportedNonMini.add(OemReflect.taskIdOf(nonMiniHit))) {
                log(Log.INFO, "MINI_LONG_PRESS_NOT_MINI$nonMiniTrace", null)
            }
            return null
        }
        // 一下都没命中：把候选任务的可见矩形都打出来，直接对坐标就知道差在哪。
        if (tracing) {
            log(
                Log.INFO,
                "MINI_TOUCH_MISS_x" + x.toInt() + "_y" + y.toInt() + "_n" + candidates.size + trace,
                null,
            )
        }
        return null
    }

    /** 任务当前的可见矩形（迷你窗是缩放后的窗口，task bounds 仍是整块区域，不能用）。 */
    fun visibleBoundsOf(task: Any): Rect? =
        ((OemReflect.call(controller, "getFlexibleTaskVisibleBounds", task) as? Rect)
            ?.takeIf { !it.isEmpty })
            ?: (OemReflect.callNoArg(task, "getBounds") as? Rect)?.takeIf { !it.isEmpty }

    fun rectText(rect: Rect?): String =
        if (rect == null) "none" else rect.left.toString() + "," + rect.top + "," + rect.right + "," + rect.bottom

    private fun isInState(task: Any, state: Int): Boolean? =
        OemReflect.call(controller, "isTaskInFlexibleState", task, state) as? Boolean

    private companion object {
        /** 尺寸兜底：可见矩形宽高都不超过屏幕的这个百分比才算迷你窗（与长按判定一致）。 */
        const val MINI_SIZE_PERCENT = 55
    }
}
