/*
 * FlymeFreeform — 小窗底部联系人条（P4-17 宿主部分，跑在 SystemUI 进程）。
 *
 * 一条浮在小窗下沿的头像排：点一下就进那个会话。
 *
 * 窗口走 TYPE_APPLICATION_OVERLAY（和悬浮气泡同一条路），所有窗口操作都包 runCatching ——
 * 这里一旦抛异常就是 SystemUI 崩，条子宁可不显示也不能把人桌面搞挂。
 *
 * 几何由 [ContactBarHook] 从 FlexibleController 的任务回调里递进来（C17 的 bounds）。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.hook.notify.contacts

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.LinearLayout

internal class ContactBarController(
    private val context: Context,
    private val log: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {

    private val handler = Handler(Looper.getMainLooper())
    private val windowManager: WindowManager? =
        runCatching { context.getSystemService(Context.WINDOW_SERVICE) as WindowManager }.getOrNull()

    private var view: android.widget.FrameLayout? = null
    private var content: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var shownForTaskId = -1
    private var shownSignature = ""
    private var lastTaskId = -1
    private var lastPackage = ""
    private var lastBounds: Rect? = null
    private var samples = 0
    private var floatingTaskId = -1

    /** 当前小窗是不是被收缩成了迷你窗（客户端不可用的兜底路径才用）。 */
    private var taskIsMini = false

    /** 正常小窗的 scale 基准：当前任务第一次见到的 scale 就是 1.0 基准。 */
    private var baselineScale = 0f

    /** 条子当前缩放比；同一时刻就等于刚体模型的 s。 */
    private var barScale = 1f

    /** 刚性锚定基准：同一 (taskId, 屏幕宽高) 下只采样一次，之后永不重采。 */
    private var anchor: AnchorState? = null

    /** 采样去抖：上一帧视觉矩形 + 连续稳定命中次数，避免把入场动画的中间帧锁成基准。 */
    private var lastSeenRect: Rect? = null
    private var stableHits = 0

    /** 上一拍的视觉矩形：变化中就用高频采样跟手，静止后退回低频。 */
    private var lastTickRect: Rect? = null

    /** 上一轮几何日志，值没变就不重复打。 */
    private var lastGeoText = ""

    /** 条子未缩放的像素尺寸（窗口是全屏宿主，尺寸由这里记着）。 */
    private var barW = 0
    private var barH = 0

    /** 最近一次生效的变换：触摸区收紧与日志都用它。 */
    private var lastTransform: BarTransform? = null

    /** 是否用「全屏宿主 + 纯 translation」模式；触摸区装不上就为 false，退回老的小窗口模式。 */
    private var fullscreenHost = false

    /** 触摸区复用的矩形，避免每帧遍历都新建对象。 */
    private val touchRegionRect = android.graphics.Rect()


    /** 条子是否因「最小化成侧边小气泡」而隐藏：隐藏不清除，恢复即回来。 */
    private var sideHidden = false

    /** 条子当前是否可见（只切 alpha，不拆窗口）。 */
    private var barVisible = true

    /** 上一次见到的「正常小窗」矩形：小窗一出生就是迷你态时，拿它当锚定基准。 */
    private var lastNormalW: RectF? = null
    private var lastNormalDisplayW = 0
    private var lastNormalDisplayH = 0

    /** 看门狗心跳计数，用来节流日志。 */
    private var watchTicks = 0

    /** 迷你窗 → 小窗的本地补间（点恢复时启动，真实矩形一到就撤）。 */
    private var restoreTween: ValueAnimator? = null

    /** 补间启动那一刻的迷你矩形：之后只要这个矩形变了，就说明真实数据来了，立刻撤补间。 */
    private var tweenBaseRect: Rect? = null

    /** 补间跑完、真实矩形还没到时的「原地保持」标记（等于当时的迷你矩形）。 */
    private var tweenHoldRect: Rect? = null

    /** 这次结束是不是我们主动 cancel 的（cancel 也会回调 onAnimationEnd）。 */
    private var tweenCancelled = false

    /** 上一轮探针输出，值没变就不刷日志。 */
    private var lastProbeText = ""

    /**
     * 当前最前那个任务的包名（ActivityManager.getRunningTasks 版）。
     *
     * ActivityTaskManager.getTasks 在 C17 恒返回空列表，这条公共 API 路反而能拿到最前一条；
     * 只用来回答「小窗还在不在最前面」，拿不到就返回 null（不据此做判断）。
     */
    internal fun topPackage(): String? =
        runCatching {
            val manager =
                context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
                    ?: return@runCatching null
            @Suppress("DEPRECATION")
            manager.getRunningTasks(1)?.firstOrNull()?.topActivity?.packageName
        }.getOrNull()

    /** 屏幕尺寸：判断「这个矩形到底是不是小窗」用（全屏任务不给条子留位置）。 */
    internal fun screenWidth(): Int = context.resources.displayMetrics.widthPixels

    internal fun screenHeight(): Int = context.resources.displayMetrics.heightPixels

    /**
     * 迷你窗被点了一下（system_server 在抬手那一刻发来）：ColorOS 恢复动画全程 `zoomRect` 不动
     * （实测抬手到终态 851ms），所以抬手就按「目标 = 上次正常小窗矩形」起本地补间，真实矩形一到
     * （[applyGeometry]）就撤掉补间、落到真实值。只在迷你尺度启动。
     */
    fun onMiniRestoreTap() {
        handler.post {
            val skip = when {
                view == null || content == null -> "noview"
                restoreTween != null -> "running"
                anchor == null -> "noanchor"
                anchor!!.taskId != floatingTaskId -> "task"
                (lastTransform?.scale ?: 1f) > MINI_TWEEN_MAX_SCALE -> "notmini"
                barW <= 0 || barH <= 0 -> "nosize"
                else -> ""
            }
            if (skip.isNotEmpty()) {
                log(Log.INFO, "CONTACT_BAR_TWEEN_SKIP_" + skip + "_s" + barScale + "_a" + anchor?.taskId + "_f" + floatingTaskId, null)
                return@post
            }
            val a = anchor ?: return@post
            val from = lastTransform ?: return@post
            val displayW = screenWidth()
            val displayH = screenHeight()
            val w = barW.toFloat()
            val h = barH.toFloat()
            if (w <= 0f || h <= 0f) return@post
            val target = computeBubbleTransform(
                normalWindowRef(displayW, displayH),
                a,
                w,
                h,
                safeInsets(),
                displayW,
                displayH,
            )
            if (kotlin.math.abs(target.scale - from.scale) < MINI_TWEEN_MIN_DELTA) {
                log(Log.INFO, "CONTACT_BAR_TWEEN_SKIP_delta_s" + from.scale + "_t" + target.scale, null)
                return@post
            }
            tweenBaseRect = MiniTaskProbe.clientState()?.zoomRect?.let { Rect(it) }
            val animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = RESTORE_TWEEN_MS
                interpolator = TWEEN_INTERPOLATOR
                addUpdateListener { va ->
                    applyTransform(lerpTransform(from, target, va.animatedFraction), w)
                }
            }
            animator.addListener(
                object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        if (restoreTween !== animator) return
                        restoreTween = null
                        if (tweenCancelled) {
                            tweenCancelled = false
                            tweenBaseRect = null
                            return
                        }
                        // 补间跑完但真实矩形还没到（实测终态比抬手晚 860ms）：把迷你矩形留作
                        // 「保持标记」，否则下一拍采样又把气泡拍回迷你尺寸 —— 那才是更大的跳变。
                        tweenHoldRect = tweenBaseRect
                        tweenBaseRect = null
                        log(Log.INFO, "CONTACT_BAR_TWEEN_HOLD_s" + barScale, null)
                        // 看门狗：这一拍点击没能恢复窗口时（真机见过 9s 后才恢复），不许一直挂在放大态。
                        handler.postDelayed(
                            {
                                if (tweenHoldRect != null && restoreTween == null) {
                                    cancelRestoreTween("hold_timeout")
                                }
                            },
                            HOLD_WATCHDOG_MS,
                        )
                    }
                },
            )
            restoreTween = animator
            log(
                Log.INFO,
                "CONTACT_BAR_TWEEN_START_s" + from.scale + "_to" + target.scale + "_d" + RESTORE_TWEEN_MS,
                null,
            )
            animator.start()
        }
    }

    /** 撤掉补间：真实几何到来、窗口被拆、任务换人时都必须立刻停，绝不让补间压住真数据。 */
    private fun cancelRestoreTween(reason: String) {
        val current = restoreTween
        val holding = tweenHoldRect
        if (current == null && holding == null) return
        restoreTween = null
        tweenBaseRect = null
        tweenHoldRect = null
        if (current != null) {
            // 标记成「主动取消」：cancel() 也会回调 onAnimationEnd，不能让它再把保持标记立起来。
            tweenCancelled = true
            runCatching { current.cancel() }
        }
        log(Log.INFO, "CONTACT_BAR_TWEEN_END_" + reason + "_s" + barScale, null)
    }

    /** 补间用：两个变换之间按比例插值（见 [ContactBarGeometry.lerp]）。 */
    private fun lerpTransform(from: BarTransform, to: BarTransform, f: Float): BarTransform =
        ContactBarGeometry.lerp(from, to, f)

    /** 所有碰视图的入口都强制回到主线程：wmshell 钩子在 wmshell.main 线程回调，直接 removeView 会炸。 */
    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            handler.post(block)
        }
    }

    fun onTask(taskId: Int, pkg: String, bounds: Rect) = onMain {
        handleTask(taskId, pkg, bounds)
    }

    private fun handleTask(taskId: Int, pkg: String, bounds: Rect) {
        lastTaskId = taskId
        lastPackage = pkg
        lastBounds = Rect(bounds)
        if (!barConfig().enabled) {
            // 总开关关闭：记住最近一次任务回调，重新打开时不必等小窗下一次变化。
            if (floatingTaskId >= 0 || view != null) stopSessionForDisabled()
            return
        }
        val floating = RecentContacts.wanted(pkg) && !isFullscreen(bounds)
        if (floating) {
            // 从小窗「刚出现」到「出现」只开一轮：条子展示的是这一轮里到达的会话。
            if (floatingTaskId != taskId) {
                RecentContactsStore.instance?.beginSession()
                baselineScale = 0f
                barScale = 1f
                anchor = null
                stableHits = 0
                lastSeenRect = null
                lastTickRect = null
                sideHidden = false
            }
            floatingTaskId = taskId
            startWatch()
            taskIsMini = false
            showAggregated()
            return
        }
        // 这个任务不再是可挂条的小窗：如果条子正挂的就是它，收掉并结束这一轮。
        if (floatingTaskId == taskId) {
            floatingTaskId = -1
            taskIsMini = false
            baselineScale = 0f
            stopWatch()
            RecentContactsStore.instance?.endSession()
            runCatching { RecentContactsStore.instance?.clearAll() }
            hide()
        }
    }

    /**
     * 小窗被「最小化」成侧边小气泡 / 从小气泡恢复。
     *
     * 平台侧没有回调，这个信号由看门狗轮询客户端 OplusZoomWindowManager 的 windowShown 拿到。
     * 气泡出现就收起（不清会话），气泡消失就按当前会话重新聚合。
     */
    fun onZoomBubble(taskId: Int, shown: Boolean) = onMain {
        handleZoomBubble(taskId, shown)
    }

    private fun handleZoomBubble(taskId: Int, shown: Boolean) {
        if (taskId != floatingTaskId) return
        if (shown) {
            sideHidden = true
            hideNow("side")
            return
        }
        sideHidden = false
        showAggregated()
    }

    fun onTaskGone(taskId: Int) = onMain {
        handleTaskGone(taskId)
    }

    private fun handleTaskGone(taskId: Int) {
        if (lastTaskId == taskId) {
            lastTaskId = -1
            lastPackage = ""
            lastBounds = null
        }
        if (floatingTaskId == taskId) {
            floatingTaskId = -1
            taskIsMini = false
            baselineScale = 0f
            anchor = null
            stableHits = 0
            lastSeenRect = null
            lastTickRect = null
            stopWatch()
            RecentContactsStore.instance?.endSession()
            runCatching { RecentContactsStore.instance?.clearAll() }
            hide()
        }
    }

    /**
     * 数据层变了（新通知、点掉一个会话）：按跨应用聚合结果重画。
     */
    fun refresh() = onMain { showAggregated() }

    /** 把 QQ/微信/TIM 里「点得动」的最近会话合成一排（前提：有聊天小窗在前台）。 */
    fun showAggregated() {
        // 入口可能来自模块加载线程或 wmshell 线程：统一回主线程，避免视图操作跨线程。
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { showAggregated() }
            return
        }
        if (!barConfig().enabled) {
            if (floatingTaskId >= 0 || view != null) stopSessionForDisabled()
            return
        }
        if (floatingTaskId < 0) return
        // 侧边小气泡期间：只隐藏不清除，这时不许把条子又画出来。
        val client = MiniTaskProbe.clientState()
        if (client?.shown == false) {
            sideHidden = true
            setBarVisible(false)
            return
        }
        if (client == null && isMiniNow()) {
            if (view != null) hideNow("mini")
            return
        }
        // 锁屏上系统自带概览，条子浮在上面既没用也难看，直接不显示。
        if (isKeyguardLocked()) {
            hide("keyguard")
            return
        }
        val store = RecentContactsStore.instance ?: return
        val list = store.liveAll(barConfig().maxBubbles * MAX_ROWS)
        if (list.isEmpty()) {
            // 迷你窗 / 侧边气泡期间不清窗：会话只是暂时没进这一轮，恢复后还要原样回来，
            // 真拆了窗口下次恢复就得多花一次 addView，看起来就是「气泡慢半拍」。
            if (client != null && (!client.shown || barScale < 0.999f)) return
            hide("empty")
            return
        }
        if (samples < 20) {
            samples++
            log(Log.INFO, "CONTACT_BAR_AGG_n$samples" + "_" + list.joinToString(",") { it.chat }, null)
        }
        val screen = Rect(0, 0, screenWidth(), screenHeight())
        handler.post { render(AGGREGATED_TASK_ID, "", screen, list, store) }
    }

    private fun isKeyguardLocked(): Boolean =
        runCatching {
            (context.getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked
        }.getOrDefault(false)

    fun hide(reason: String = "caller") {
        handler.post { hideNow(reason) }
    }

    /**
     * 拆窗口。
     *
     * @param reason 为什么拆，打日志用 —— 恢复小窗时条子要重建一次、多花 1~2 帧，
     *   而「谁把它拆了」以前是无声的，排查只能靠猜。
     */
    private fun hideNow(reason: String) {
        val current = view ?: return
        // 移除失败（如线程不对）时保留引用，绝不能把视图孤儿留在屏幕上；下轮还能再试。
        val removed = runCatching { windowManager?.removeViewImmediate(current) }
            .onFailure { log(Log.WARN, "CONTACT_BAR_REMOVE_FAILED", it) }
            .isSuccess
        if (!removed) return
        log(Log.INFO, "CONTACT_BAR_HIDE_$reason", null)
        // 窗口没了，补间必须停：它每一帧都在往已经分离的视图上写 translation。
        cancelRestoreTween("hide")
        view = null
        content = null
        params = null
        // 视图没了，旧的变换/触摸区一律作废：重建时重新算，别拿上次的位置碰运气。
        lastTransform = null
        lastGeoText = ""
        shownForTaskId = -1
        shownSignature = ""
        barVisible = true
        handler.removeCallbacks(sideHide)
    }

    private fun render(
        taskId: Int,
        pkg: String,
        bounds: Rect,
        list: List<RecentContact>,
        store: RecentContactsStore,
    ) {
        if (bounds.width() <= 0 || bounds.height() <= 0) return
        val signature = RecentContacts.signature(list)
        val rebuild = view == null || shownTaskId() != taskId || shownSignature != signature
        // 数量可配（默认 5）：一行最多 maxBubbles 个，超出折到第二行，最多两行。
        val max = barConfig().maxBubbles
        val columns = list.size.coerceIn(1, max)
        val rows = rowsOf(list.size, max)
        val width = barWidth(columns)
        val height = dp(BAR_HEIGHT_DP) * rows
        if (rebuild) {
            hideNow("rebuild")
            build(taskId, pkg, list, store, width, height)
        }
        view ?: return
        // 重建出来的新视图默认停在原点：先把上一拍的变换原样补上，否则会闪一帧「初始位置」。
        if (rebuild) lastTransform?.takeIf { anchor != null }?.let { applyTransform(it, barW.toFloat()) }
        // alpha 每拍对齐一次：重建后 content 是新的，别让显隐标志和视图实际状态分叉。
        content?.alpha = if (barVisible) 1f else 0f
        applyGeometry()
        if (samples <= 20) {
            val at = lastTransform
            log(Log.INFO, "CONTACT_BAR_SHOWN_n" + samples + "_" + pkg + "_x" + (at?.left ?: 0) + "_y" + (at?.top ?: 0) + "_cnt" + list.size + "_w" + width + "_sc" + barScale, null)
        }
        scheduleRecheck()
        scheduleAutoHide()
    }

    /** 自动收起：0 = 常驻（直到退出小窗形态或点掉全部会话）；秒数由设置页下发。 */
    private fun scheduleAutoHide() {
        handler.removeCallbacks(autoHide)
        val ms = autoHideMs
        if (ms <= 0) return
        handler.postDelayed(autoHide, ms)
    }

    private val autoHideMs: Long
        get() = barConfig().autoHideMs

    /** 读配置（一行一个 key=value）：shape / corner / open / keep / autohide / max，由设置页落盘。 */
    internal fun barConfig(): BarConfig {
        val raw = runCatching { java.io.File(context.filesDir, CONFIG_FILE).readText() }.getOrDefault("")
        val map =
            raw.lines()
                .mapNotNull { line ->
                    val index = line.indexOf('=')
                    if (index <= 0) null else line.substring(0, index).trim() to line.substring(index + 1).trim()
                }
                .toMap()
        return BarConfig(
            enabled = (map["enabled"] ?: "1") != "0",
            shape = map["shape"] ?: SHAPE_CIRCLE,
            cornerDp = map["corner"]?.toIntOrNull() ?: 8,
            openWindow = (map["open"] ?: "window") == "window",
            keepAfterOpen = (map["keep"] ?: "1") != "0",
            autoHideMs = map["autohide"]?.toLongOrNull() ?: 0L,
            // 每行最多几个气泡：默认 5，允许 1..MAX_AVATARS（再多一行放不下）。
            maxBubbles = (map["max"]?.toIntOrNull() ?: DEFAULT_MAX_BUBBLES)
                .coerceIn(1, MAX_AVATARS),
        )
    }

    /**
     * 设置页改了外观 / 打开方式：SystemUI 侧自己把它落成 `contact_bar_config.txt`
     * （设置进程写不进 SystemUI 私有目录），再重建一次条子让形状立即生效。
     */
    internal fun applyBarConfig(
        enabled: Boolean,
        shape: String,
        cornerDp: Int,
        openWindow: Boolean,
        keep: Boolean,
        autoHideMs: Long,
    ) {
        val current = barConfig()
        // 其它设置项变动也会触发快照回调：值没变就什么都不做，绝不因此重建条子。
        if (current.enabled == enabled && current.shape == shape && current.cornerDp == cornerDp &&
            current.openWindow == openWindow && current.keepAfterOpen == keep &&
            current.autoHideMs == autoHideMs
        ) {
            return
        }
        val text = buildString {
            appendLine("enabled=" + (if (enabled) "1" else "0"))
            appendLine("shape=" + shape)
            appendLine("corner=" + cornerDp)
            appendLine("open=" + (if (openWindow) "window" else "full"))
            appendLine("keep=" + (if (keep) "1" else "0"))
            appendLine("autohide=" + autoHideMs)
            appendLine("max=" + current.maxBubbles)
        }
        runCatching { java.io.File(context.filesDir, CONFIG_FILE).writeText(text) }
        log(Log.INFO, "CONTACT_BAR_CONFIG_APPLIED_e" + enabled + "_" + shape + "_c" + cornerDp + "_w" + openWindow + "_k" + keep + "_a" + autoHideMs, null)
        if (!enabled) {
            // 总开关关闭：立即收掉条子并结束本轮会话；lastTask 保留，重新打开时可直接恢复评估。
            stopSessionForDisabled()
            return
        }
        hideNow("rebuild")
        handler.post {
            val taskId = lastTaskId
            val bounds = lastBounds
            if (taskId >= 0 && bounds != null) {
                handleTask(taskId, lastPackage, bounds)
            } else {
                runCatching { showAggregated() }
            }
        }
    }

    /** 关闭总开关时收尾：结束本轮会话并拆窗口，但不清掉最近一次任务回调。 */
    private fun stopSessionForDisabled() {
        if (floatingTaskId >= 0) {
            floatingTaskId = -1
            taskIsMini = false
            baselineScale = 0f
            anchor = null
            stableHits = 0
            lastSeenRect = null
            lastTickRect = null
            stopWatch()
            RecentContactsStore.instance?.endSession()
            runCatching { RecentContactsStore.instance?.clearAll() }
        }
        hideNow("disabled")
    }

    /** 侧边气泡确认：`windowShown` 在形态切换那几帧会短暂变 false，所以「藏起来」≠「拆窗口」。 */
    private val sideHide = object : Runnable {
        override fun run() {
            if (view == null) return
            if (MiniTaskProbe.clientState() != null) return
            hideNow("gone")
        }
    }

    private fun scheduleSideHide() {
        handler.removeCallbacks(sideHide)
        handler.postDelayed(sideHide, SIDE_GRACE_MS)
    }

    /**
     * 只切显隐、不拆窗口。
     *
     * 迷你窗 / 侧边气泡 / 形态切换瞬态都走这里：`alpha` 是 RenderNode 属性，不动布局，
     * 下一拍要显示时也是零成本 —— 这是「点迷你窗立刻回来」的前提。
     */
    private fun setBarVisible(visible: Boolean) {
        val changed = barVisible != visible
        barVisible = visible
        // 每次都落一次 alpha，不信 `barVisible` 这个标志：重建/首帧可能把 alpha 留在 0，
        // 而标志还是 true，早期版本的早退就会让条子永久隐形。
        content?.alpha = if (visible) 1f else 0f
        if (changed) {
            log(Log.INFO, "CONTACT_BAR_VIS_" + visible, null)
            // 触摸区跟着刷新：不可见时 computeTouchRegion 直接返回 false（整窗不接触摸）。
            view?.requestLayout()
        }
    }

    private val autoHide = object : Runnable {
        override fun run() {
            if (view == null) return
            // 迷你 / 侧边气泡态：条子正贴着小窗走，这时候绝不能拆窗口 —— 一拆，点回小窗就得
            // 重新 addView，看起来就是「迷你窗先变、气泡慢半拍」。顺延到小窗恢复后再收。
            val st = MiniTaskProbe.clientState()
            if (st != null && (!st.shown || barScale < 0.999f)) {
                handler.postDelayed(this, autoHideMs.coerceAtLeast(1000L))
                return
            }
            hideNow("timeout")
        }
    }

    /**
     * 条子挂着的这段时间，每 800ms 重新聚合一次。
     *
     * 用于兜住「点了会话、那条通知被消费」与「又来了新消息」两种变化；条子本身的位置、
     * 显示时长由固定规则决定（屏幕居中 + 8 秒自动收），不再跟任何窗口绑定。
     */
    private fun scheduleRecheck() {
        handler.removeCallbacks(recheck)
        handler.postDelayed(recheck, RECHECK_MS)
    }

    private val recheck = object : Runnable {
        override fun run() {
            if (view == null) return
            evaluateForm()
            if (sideHidden) return
            val store = RecentContactsStore.instance
            if (store != null) {
                val list = store.liveAll(barConfig().maxBubbles * MAX_ROWS)
                if (list.isEmpty()) {
                    hideNow("empty")
                    return
                }
                if (RecentContacts.signature(list) != shownSignature) {
                    showAggregated()
                    return
                }
            }
            handler.postDelayed(this, RECHECK_MS)
        }
    }

    /**
     * 按客户端 zoom 状态更新条子的缩放/锚点。
     *
     * @param snapshot 本拍已经取到的状态，避免一拍里反射取三四次。
     * @return 形态是否发生了变化（缩放或锚点）；客户端不可用时返回 false。
     */
    private fun evaluateForm(snapshot: MiniTaskProbe.ZoomClientState? = null): Boolean {
        val state = snapshot ?: MiniTaskProbe.clientState() ?: return false
        if (!state.shown) {
            // `windowShown=false` 只是「这一帧没展现」——迷你窗、侧边气泡、形态切换的瞬态都可能是。
            // 不代表小窗没了，所以只把气泡藏起来（alpha=0 + 触摸区置空），窗口留着：
            // 恢复时零 addView，才可能跟手。真没了由 onTaskGone / clientState()==null 收尾。
            sideHidden = true
            setBarVisible(false)
            // 藏起来的条子不该继续补间：下一拍亮出来时位置已经过期。
            cancelRestoreTween("hidden")
            return true
        }
        sideHidden = false
        setBarVisible(true)
        if (baselineScale <= 0f) baselineScale = state.scale
        if (view == null) return false
        // 全屏宿主 + 纯 translation：跟随路径上不再调 updateViewLayout，零 Binder relayout。
        return applyGeometry(state.zoomRect)
    }

    /** 刚体几何：基准 W0 只采一次，之后所有形态都按同一个等比因子 s 还原（迷你态气泡尺寸与相对位置同缩）。 */
    private fun applyGeometry(rect: Rect? = null): Boolean {
        val displayW = screenWidth()
        val displayH = screenHeight()
        // 屏幕尺寸变了（旋转/折叠屏）→ 基准全部过期，清掉重新锚定。
        anchor?.let {
            if (it.taskId != floatingTaskId || it.displayW != displayW || it.displayH != displayH) {
                anchor = null
                stableHits = 0
                lastSeenRect = null
            }
        }
        val w = barW.toFloat()
        val h = barH.toFloat()
        if (w <= 0f || h <= 0f) return false
        val box = rect ?: MiniTaskProbe.clientState()?.zoomRect
        // 补间期间真实矩形还没变（恢复动画不写这个字段）：让补间独占变换，别每拍把迷你值拍回去。
        if (restoreTween != null) {
            val base = tweenBaseRect
            if (box == null || base == null || !sameRect(box, base, tweenRectTolerance())) {
                cancelRestoreTween("real")
            } else {
                return false
            }
        }
        // 补间跑完、终态还没到：保持补间终点，等真实矩形一变就交还控制权。
        tweenHoldRect?.let { hold ->
            if (box == null || sameRect(box, hold, tweenRectTolerance())) return false
            tweenHoldRect = null
            log(Log.INFO, "CONTACT_BAR_TWEEN_RELEASE_r" + box.toShortString(), null)
        }
        val a = anchor ?: run {
            // 基准还没稳：先按老版本几何摆着，绝不用半截数据算。
            if (box != null && trySampleAnchor(RectF(box), displayW, displayH, w, h)) {
                anchor
            } else {
                null
            }
        }
        val beforeScale = barScale
        val before = lastTransform
        // 客户端这一刻没有矩形（创建/销毁/换形态的瞬态帧）：原地保持，绝不退回 legacy 位置闪一下。
        if (box == null || box.isEmpty) {
            if (a != null && before != null) {
                if (lastGeoText != "hold") {
                    lastGeoText = "hold"
                    log(Log.INFO, "CONTACT_BAR_GEO_HOLD_s" + barScale, null)
                }
                return false
            }
            applyTransform(legacyTransform(displayW, displayH, w, h), w)
            return true
        }
        // 正常小窗态持续刷新「上次正常矩形」：迷你窗恢复的真实目标就是它，用锚定时的旧值会先飞错位置再跳。
        if (a != null && box.width() >= displayW * MINI_MAX_WIDTH_RATIO &&
            box.height() >= displayH * MINI_MAX_HEIGHT_RATIO
        ) {
            lastNormalW = RectF(box)
            lastNormalDisplayW = displayW
            lastNormalDisplayH = displayH
        }
        val t = if (a == null) {
            // 还没有基准（首次出现 / 基准采样中）：先按老几何摆着，绝不用半截数据算。
            legacyTransform(displayW, displayH, w, h)
        } else {
            computeBubbleTransform(RectF(box), a, w, h, safeInsets(), displayW, displayH)
        }
        applyTransform(t, w)
        // 值变了才打一行：排查「到底跟没跟、跟到哪」用。
        val geo = box.toShortString() + "_s" + t.scale + "_x" + t.left + "_y" + t.top
        if (geo != lastGeoText) {
            lastGeoText = geo
            log(Log.INFO, "CONTACT_BAR_GEO_$geo", null)
        }
        return kotlin.math.abs(t.scale - beforeScale) > SCALE_EPSILON || before != t
    }

    /** 把变换落到视图：全屏宿主只改 translation + scale（零 relayout），退路模式走 lp.x/y。 */
    private fun applyTransform(t: BarTransform, barW: Float) {
        val target = content
        barScale = t.scale
        lastTransform = t
        if (target == null) return
        if (target.pivotX != barW / 2f || target.pivotY != 0f) {
            target.pivotX = barW / 2f
            target.pivotY = 0f
        }
        val scaleChanged = kotlin.math.abs(target.scaleX - t.scale) > SCALE_EPSILON
        if (scaleChanged) {
            target.scaleX = t.scale
            target.scaleY = t.scale
        }
        if (fullscreenHost) {
            // 亚像素也一起给出去：120Hz 下 0.x 像素的取整抖动肉眼可见。
            target.translationX = t.subX + t.left
            target.translationY = t.subY + t.top
            return
        }
        val lp = params
        if (lp == null) {
            target.translationX = t.subX + t.left
            target.translationY = t.subY + t.top
            return
        }
        target.translationX = t.subX
        target.translationY = t.subY
        if (lp.x != t.left || lp.y != t.top) {
            lp.x = t.left
            lp.y = t.top
            val root = view ?: return
            runCatching { windowManager?.updateViewLayout(root, lp) }
                .onFailure { log(Log.WARN, "CONTACT_BAR_UPDATE_FAILED", it) }
        }
    }

    private fun legacyTransform(displayW: Int, displayH: Int, barW: Float, barH: Float): BarTransform =
        ContactBarGeometry.legacyTransform(
            displayW, displayH, barW, barH, dp(SCREEN_INSET_DP), dp(BOTTOM_MARGIN_DP),
        )

    /**
     * 试采基准 W0（正常小窗稳态视觉矩形）。
     *
     * 门禁只有两条：矩形必须是「正常小窗」尺寸（宽高双阈值，天然排除迷你窗/侧边气泡），
     * 且同一矩形连续两拍一致（排除入场/回弹/上滑收起的动画中间帧）。
     *
     * 早期版本还要求 `scale == 首次观测值`，这是错的：首次观测往往落在小窗入场动画里，
     * 基准 scale 就被记成动画帧的值，此后永远匹配不上，锚定永久失效——「直接上滑不跟随」
     * 和「重开小窗后失效」都是这个原因。
     */
    private fun trySampleAnchor(
        rect: RectF,
        displayW: Int,
        displayH: Int,
        barW: Float,
        barH: Float,
    ): Boolean {
        val state = MiniTaskProbe.clientState() ?: return false
        if (!state.shown) return false
        val looksMini = rect.width() < displayW * MINI_MAX_WIDTH_RATIO ||
            rect.height() < displayH * MINI_MAX_HEIGHT_RATIO
        if (looksMini) {
            // 小窗一出生就是迷你态（或第一眼就落在收起动画里）：这一刻的矩形不能当基准 ——
            // 拿它当 W0 会让 s 恒等于 1，气泡就按「正常小窗」的尺寸摆在大窗位置（真机反馈 3）。
            anchor = AnchorState(
                taskId = floatingTaskId,
                displayW = displayW,
                displayH = displayH,
                w0 = normalWindowRef(displayW, displayH),
                dx0 = 0f,
                dy0 = dpFloat(ANCHOR_DY0_DP),
            )
            log(
                Log.INFO,
                "CONTACT_BAR_ANCHOR_MINI_" + rect.toShortString() + "_w0" + anchor!!.w0.width().toInt() +
                    "_h0" + anchor!!.w0.height().toInt(),
                null,
            )
            return true
        }
        val prev = lastSeenRect
        val anchorStable = anchorStablePx()
        val same = prev != null &&
            kotlin.math.abs(prev.left - rect.left) <= anchorStable &&
            kotlin.math.abs(prev.top - rect.top) <= anchorStable &&
            kotlin.math.abs(prev.right - rect.right) <= anchorStable &&
            kotlin.math.abs(prev.bottom - rect.bottom) <= anchorStable
        stableHits = if (same) stableHits + 1 else 1
        lastSeenRect = Rect(
            rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt(),
        )
        if (stableHits < ANCHOR_STABLE_HITS) return false
        // 基准条子位置 = 老版本几何（屏幕横向居中、距底 120dp）。
        val barTop = displayH - barH - dp(BOTTOM_MARGIN_DP)
        val barCx = displayW / 2f
        anchor = AnchorState(
            taskId = floatingTaskId,
            displayW = displayW,
            displayH = displayH,
            w0 = RectF(rect),
            dx0 = barCx - rect.centerX(),
            dy0 = barTop - rect.bottom,
        )
        log(Log.INFO, "CONTACT_BAR_ANCHOR_" + rect.toShortString() + "_dx" + anchor!!.dx0 + "_dy" + anchor!!.dy0, null)
        // 记住这颗屏幕上真正的「正常小窗」尺寸，供「迷你窗直开」时反推基准。
        lastNormalW = RectF(rect)
        lastNormalDisplayW = displayW
        lastNormalDisplayH = displayH
        return true
    }

    /** 正常小窗的参考矩形：优先用上一次真正见过的，没有就按这颗屏幕的标准小窗比例反推。 */
    private fun normalWindowRef(displayW: Int, displayH: Int): RectF {
        val seen = lastNormalW
        if (seen != null && lastNormalDisplayW == displayW && lastNormalDisplayH == displayH &&
            seen.width() > 0f && seen.height() > 0f
        ) {
            return RectF(seen)
        }
        return ContactBarGeometry.defaultWindowRect(displayW, displayH)
    }

    /** 屏幕安全区：状态栏/挖孔在上、手势条在下，避免气泡压进系统栏点不到。 */
    private fun safeInsets(): SafeInsets =
        runCatching {
            val metrics = windowManager?.currentWindowMetrics ?: return SafeInsets()
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            val maxInset = maxInsetPx()
            SafeInsets(
                left = insets.left.coerceIn(0, maxInset),
                top = insets.top.coerceIn(0, maxInset),
                right = insets.right.coerceIn(0, maxInset),
                bottom = insets.bottom.coerceIn(0, maxInset),
            )
        }.getOrDefault(SafeInsets())

    /** 刚体变换（见 [ContactBarGeometry.computeBubbleTransform]）。 */
    private fun computeBubbleTransform(
        r: RectF,
        anchor: AnchorState,
        barW: Float,
        barH: Float,
        insets: SafeInsets,
        displayW: Int,
        displayH: Int,
    ): BarTransform = ContactBarGeometry.computeBubbleTransform(
        r, anchor, barW, barH, insets, displayW, displayH, dp(BOTTOM_MARGIN_DP), MIN_BAR_SCALE,
    )

    /** 两个矩形是否几乎重合（补间用：容忍 1~2px 的取整差）。 */
    private fun sameRect(a: Rect, b: Rect, tolerance: Int): Boolean =
        ContactBarGeometry.sameRect(a, b, tolerance)

    /** 迷你窗：矩形小到摆不下，或者被系统最小化成了边缘小气泡。 */
    private fun isMiniNow(): Boolean =        taskIsMini ||
            (lastBounds?.let { isMiniWindow(it) } == true) ||
            MiniTaskProbe.isMinimized(floatingTaskId)

    /** 小窗存活期间每秒问一次形态（`FlexibleController` 在最小化这步什么都不发），兼作形态看门狗。 */
    private val watch = object : Runnable {
        override fun run() {
            if (floatingTaskId < 0) return
            val state = MiniTaskProbe.clientState()
            if (watchTicks % 4 == 0) {
                val body = state?.let {
                    "sh" + it.shown + "_sc" + it.scale + "_ty" + it.windowType + "_sd" + it.side +
                        "_r" + (it.zoomRect?.toShortString() ?: "none")
                } ?: "null"
                log(Log.INFO, "CONTACT_BAR_WATCH_tick" + watchTicks + "_" + body, null)
            }
            watchTicks++
            if (state != null) {
                val wasHidden = sideHidden
                evaluateForm(state)
                // 从侧边小气泡恢复，或条子还没建出来：按当前会话重新聚合。
                if (state.shown && (wasHidden || view == null)) showAggregated()
            } else {
                // 客户端 zoom 类不可用的兜底：退回矩形/旧探针判断。
                probeState()
                if (isMiniNow()) {
                    if (!taskIsMini) {
                        taskIsMini = true
                        hideNow("mini")
                    }
                } else if (taskIsMini) {
                    taskIsMini = false
                    showAggregated()
                }
            }
            // 跟手：矩形还在变、或者小窗正处在「迷你 / 侧边气泡」这种随时会被点开的状态，
            // 就一直高频采样 —— 恢复小窗是系统动画，等它把状态刷出来才动就已经晚了。
            val now = state?.zoomRect
            val prev = lastTickRect
            val stablePx = anchorStablePx()
            val moving = now != null && (
                prev == null ||
                    kotlin.math.abs(prev.left - now.left) > stablePx ||
                    kotlin.math.abs(prev.top - now.top) > stablePx ||
                    kotlin.math.abs(prev.right - now.right) > stablePx ||
                    kotlin.math.abs(prev.bottom - now.bottom) > stablePx
                )
            lastTickRect = now?.let { Rect(it) }
            // 迷你态 / 侧边气泡态一律高频：这两种状态下小窗随时会被点开，恢复动画只有几百毫秒，
            // 等一个低频拍才动就已经晚了。正常小窗态（s=1）没东西要动，退回低频省电。
            val awaitingRestore = state != null && (!state.shown || barScale < 0.999f)
            handler.postDelayed(this, if (moving || awaitingRestore) FOLLOW_MS else WATCH_MS)
        }
    }

    private fun startWatch() {
        handler.removeCallbacks(watch)
        // 首拍也走高频：否则「刚要开始拖」时要白等一个静止档才动起来。
        handler.postDelayed(watch, FOLLOW_MS)
    }

    private fun stopWatch() {
        handler.removeCallbacks(watch)
    }

    /** 形态探针：值变了才打一行，用来定位「最小化/缩放」到底是什么状态。 */
    private fun probeState() {
        val text =
            "min" + MiniTaskProbe.minimizedTaskId() +
                "_minB" + (MiniTaskProbe.minimizedBounds(floatingTaskId)?.toShortString() ?: "none") +
                "_focus" + (MiniTaskProbe.focusBounds()?.toShortString() ?: "none") +
                "_info" + MiniTaskProbe.minimizedInfoText(context) +
                "_zoom" + MiniTaskProbe.zoomText()
        if (text != lastProbeText) {
            lastProbeText = text
            log(Log.INFO, "CONTACT_BAR_FLEX_" + text, null)
        }
    }

    private fun shownTaskId(): Int = shownForTaskId

    private fun build(
        taskId: Int,
        pkg: String,
        list: List<RecentContact>,
        store: RecentContactsStore,
        width: Int,
        height: Int,
    ) {
        val manager = windowManager ?: return
        val max = barConfig().maxBubbles
        // 外层竖排：超过一行就折到第二行（用户要「滚动或双排」，双排不依赖手势，更稳）。
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(SIDE_PAD_DP), 0, dp(SIDE_PAD_DP), 0)
            // 用户要求去掉胶囊背景：只留头像本身，别在屏幕上再糊一块深色底。
            setBackgroundColor(Color.TRANSPARENT)
            // 条子自身不抢焦点，点空白处透给小窗
            isClickable = false
            setOnTouchListener { _, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                    log(Log.INFO, "CONTACT_BAR_TOUCH_x" + event.x.toInt() + "_y" + event.y.toInt() + "_w" + this.width, null)
                }
                false
            }
        }
        list.chunked(max).take(MAX_ROWS).forEach { chunk ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(BAR_HEIGHT_DP),
                )
                isClickable = false
            }
            chunk.forEach { contact ->
                // 头像右下角叠一个所属应用的小图标：几个应用的头像长得像时，靠角标区分是谁的消息。
                val cell =
                    android.widget.FrameLayout(context).apply {
                        layoutParams =
                            LinearLayout.LayoutParams(dp(AVATAR_DP), dp(AVATAR_DP)).apply {
                                marginStart = dp(AVATAR_GAP_DP / 2)
                                marginEnd = dp(AVATAR_GAP_DP / 2)
                            }
                        isClickable = true
                        setOnClickListener {
                            log(Log.INFO, "CONTACT_BAR_CELL_CLICK_" + contact.pkg + "#" + contact.uid + "_" + contact.chat, null)
                            open(contact, store, pkg)
                        }
                    }
                cell.addView(avatar(contact, store, dp(AVATAR_DP), contact.pkg))
                badge(contact.pkg, contact.uid)?.let { cell.addView(it) }
                row.addView(cell)
            }
            container.addView(row)
        }
        // 坐标层与缩放层分开：root 只管挂窗口和整像素定位（尺寸永不改），
        // content 只管缩放与亚像素微调。直接对窗口根 View 做 scale 在部分版本会被窗口裁剪截断。
        container.clipChildren = false
        container.clipToPadding = false
        container.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            v.pivotX = v.width * 0.5f
            v.pivotY = 0f
        }
        val root = android.widget.FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            setBackgroundColor(Color.TRANSPARENT)
            addView(
                container,
                android.widget.FrameLayout.LayoutParams(width, height),
            )
        }
        barW = width
        barH = height
        // 触摸区能收紧成「只有气泡那一块」才敢用全屏宿主；装不上就退回老的小窗口模式，
        // 否则一个全屏且可触摸的窗口会把底层所有点击都吃掉。
        fullscreenHost = installTouchableRegion(root)
        // ColorOS 的柔性窗在 APPLICATION_OVERLAY 之上（看得见、点不着），所以按层从高到低试：
        // 状态栏子面板 → 导航栏面板 → 普通应用悬浮窗（兜底）。
        var added = false
        for (type in WINDOW_TYPES) {
            val layoutParams =
                WindowManager.LayoutParams(
                    // 全屏宿主时窗口固定不动，气泡靠 translation 走，跟随时零 Binder relayout；
                    // 退路模式仍按条子实际尺寸开窗，用 lp.x/y 定位。
                    if (fullscreenHost) WindowManager.LayoutParams.MATCH_PARENT else width,
                    if (fullscreenHost) WindowManager.LayoutParams.MATCH_PARENT else height,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    android.graphics.PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = 0
                    y = 0
                    title = "FlymeFreeformContactBar"
                    // 关掉系统栏自动避让：否则 WM 会把 y 偷偷顶到状态栏以下，坐标就不再是屏幕坐标。
                    fitInsetsTypes = 0
                }
            val ok =
                runCatching { manager.addView(root, layoutParams) }
                    .onFailure { log(Log.WARN, "CONTACT_BAR_ADD_FAILED_t" + type, it) }
                    .isSuccess
            if (ok) {
                view = root
                content = container
                params = layoutParams
                shownForTaskId = taskId
                shownSignature = RecentContacts.signature(list)
                // 迷你 / 侧边态下重建出来的视图必须保持「藏起来」，不能闪一下。
                container.alpha = if (barVisible) 1f else 0f
                added = true
                log(Log.INFO, "CONTACT_BAR_TYPE_" + type, null)
                break
            }
        }
        if (!added) {
            view = null
            content = null
            params = null
        }
    }

    /**
     * 把窗口触摸区收紧到气泡的视觉矩形。
     *
     * `ViewTreeObserver.OnComputeInternalInsetsListener` 是 @hide 接口，SDK 里拿不到，
     * 只能反射 + 动态代理挂上去。返回 false 表示挂不上——此时宿主不能开成全屏，
     * 否则会吞掉底层所有点击，调用方必须退回老的小窗口模式。
     */
    /** 触摸区收紧（见 [installTouchableRegion]）。 */
    private fun installTouchableRegion(root: View): Boolean =
        installTouchableRegion(root, touchRegionRect, ::computeTouchRegion, log)

    /** 按当前变换算出气泡的屏幕像素矩形；没有变换时返回 false。 */
    private fun computeTouchRegion(out: Rect): Boolean {
        if (!barVisible) return false
        val t = lastTransform ?: return false
        if (barW <= 0 || barH <= 0) return false
        val s = t.scale
        val halfScaledW = barW * s * 0.5f
        val cx = t.left + barW * 0.5f
        val sw = screenWidth()
        val sh = screenHeight()
        val left = (cx - halfScaledW).toInt().coerceIn(0, sw)
        val right = (cx + halfScaledW).toInt().coerceIn(left, sw)
        val top = t.top.coerceIn(0, sh)
        val bottom = (t.top + (barH * s).toInt()).coerceIn(top, sh)
        out.set(left, top, right, bottom)
        return !out.isEmpty
    }

    /** 没有头像时按会话名画一张「首字 + 由名字决定的底色」（见 [initialBitmap]）。 */
    private fun initialBitmap(name: String, size: Int): android.graphics.Bitmap = initialBitmap(name, size)


    /**
     * 头像右下角的应用角标；拿不到图标就返回 null。
     *
     * 分身（包名相同、uid 不同）会多一圈橙色描边：不然同一应用主空间和分身里的
     * 两个同名联系人长得一模一样，用户没法判断这个气泡属于哪个空间。
     */
    private fun badge(pkg: String, uid: Int): View? =
        runCatching {
            val info = context.packageManager.getApplicationInfo(pkg, 0)
            val drawable = context.packageManager.getApplicationIcon(info)
            val size = dp(BADGE_DP)
            val clone = uid != 0 && uid != info.uid
            val cell =
                android.widget.FrameLayout(context).apply {
                    layoutParams =
                        android.widget.FrameLayout.LayoutParams(size, size).apply {
                            gravity = Gravity.END or Gravity.BOTTOM
                        }
                }
            cell.addView(
                ImageView(context).apply {
                    layoutParams =
                        android.widget.FrameLayout.LayoutParams(
                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                            android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                        )
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageDrawable(drawable)
                    clipToOutline = true
                    outlineProvider =
                        object : android.view.ViewOutlineProvider() {
                            override fun getOutline(target: View, outline: android.graphics.Outline) {
                                outline.setOval(0, 0, size, size)
                            }
                        }
                },
            )
            if (clone) {
                cell.addView(
                    View(context).apply {
                        layoutParams =
                            android.widget.FrameLayout.LayoutParams(
                                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                            )
                        background =
                            GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(Color.TRANSPARENT)
                                setStroke(dp(2).coerceAtLeast(2), CLONE_RING_COLOR)
                            }
                    },
                )
            }
            cell
        }.getOrNull()

    private fun avatar(contact: RecentContact, store: RecentContactsStore, size: Int, pkg: String): View =
        ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(size, size)
            scaleType = ImageView.ScaleType.CENTER_CROP
            val bitmap = runCatching { store.avatarFile(contact)?.let { BitmapFactory.decodeFile(it.path) } }.getOrNull()
            if (bitmap != null) {
                setImageBitmap(bitmap)
            } else {
                // 没有头像（微信聚合通知常常不给图）：用会话名首字画一张，靠名字区分是谁，
                // 避免所有人共用一个灰色方块、也避免退化成应用图标分不清会话。
                setImageBitmap(initialBitmap(contact.chat, size))
            }
            // 形状可配：圆 / 圆角矩形（圆角自定义）/ 原图。头像落盘存的是方图，这里只做裁剪。
            val config = barConfig()
            clipToOutline = true
            outlineProvider =
                object : android.view.ViewOutlineProvider() {
                    override fun getOutline(target: View, outline: android.graphics.Outline) {
                        val radius =
                            when (config.shape) {
                                SHAPE_CIRCLE -> size / 2f
                                SHAPE_ORIGINAL -> 0f
                                else -> dp(config.cornerDp).toFloat()
                            }
                        outline.setRoundRect(0, 0, size, size, radius)
                    }
                }
            contentDescription = contact.chat
            // 点击统一交给外层 cell：头像铺满整格，自己再抢点击会让角标那一小块点击落空。
            isClickable = false
        }

    /**
     * 点头像：优先 send 那条通知自己的 PendingIntent（等于点通知，直达会话），否则拉起应用。
     *
     * 打开方式可配（`open=window|full`，默认 window）：window 用 ActivityOptions 指定
     * freeform 窗口模式，尽量让目标会话直接开成小窗；full 就是普通全屏打开。
     */
    private fun open(contact: RecentContact, store: RecentContactsStore, pkg: String) {
        val config = barConfig()
        // 注意：通知里那条「浮窗回复」action 实测 send 之后毫无动静（既不弹小窗也不报错），
        // 它应该是由 SystemUI 的通知点击链路内部消费的，外部 send 唤不起，故不再尝试。
        // 不再区分跨应用：一律先 send 通知自己的 contentIntent —— 它带目标应用的会话路由参数，
        // 只有它能落到具体会话。跨应用时改走 getLaunchIntentForPackage 会弹分身选择器、
        // 而且只能进应用主页（真机已确认），所以那条路只留作兜底。
        // 跨应用时目标应用当前不是小窗，直接 send 会话 intent 会被拉成全屏（真机已确认）。
        // 折中做法：先把目标应用本身拉成小窗，等它起来后再 send 会话 intent —— 目标应用已经有
        // freeform 任务时，它内部打开的会话 Activity 留在同一个任务里，于是就是「小窗里的那个会话」。
        // Android 17 的 BAL 硬化：通知自带的 PendingIntent 只在 post 之后 30 秒内允许发起 activity，
        // 过期后 send() 会被 AMS 静静掐掉（logcat：Background activity launch blocked! /
        // Abort background activity starts from <uid>）。真机现象就是「刚来的消息能跳、
        // 放了一会儿的消息点了没反应」。下面两条路都绕开「创建方白名单已过期」这条判据：
        //  A. send 时带 setPendingIntentBackgroundActivityStartMode(ALLOWED)，走「发送方允许」分支；
        //  B. A 不行就用 AMS 的 getIntentForIntentSender 把原始 Intent 掏出来，由 SystemUI
        //     自己（持久系统进程 + 可见浮层）直接 startActivity。
        val target = store.openTarget(contact)
        val sent = target != null && (sendPiWithBal(target) || startFromPi(target))
        log(
            Log.INFO,
            "CONTACT_BAR_OPEN_" + (if (sent) "pi" else "app") + "_" + contact.chat +
                "_" + (if (config.openWindow) "win" else "full"),
            null,
        )
        // 默认不摘：用户要来回切会话，点过的气泡留着更方便。keep=0 时才按老行为移除。
        if (!config.keepAfterOpen) store.markOpened(contact)
        if (!sent) {
            runCatching {
                val launch =
                    context.packageManager.getLaunchIntentForPackage(contact.pkg)
                        ?: return@runCatching
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                if (config.openWindow) {
                    val options =
                        android.app.ActivityOptions.makeBasic().apply {
                            runCatching {
                                javaClass.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                                    .invoke(this, WINDOWING_FREEFORM)
                            }
                        }
                    context.startActivity(launch, options.toBundle())
                } else {
                    context.startActivity(launch)
                }
            }.onFailure { log(Log.WARN, "CONTACT_BAR_LAUNCH_FAILED", it) }
        }
        if (!sent) {
            log(Log.WARN, "CONTACT_BAR_OPEN_NO_TARGET_" + contact.pkg + "_" + contact.chat, null)
        }
        // 这里不再整条收起来：小窗还在就留着，只把这个会话从条子上摘掉；
        // 真的离开小窗形态（进全屏会话、回桌面）由 recheck 收尾。
        handler.postDelayed({ refresh() }, OPEN_SETTLE_MS)
    }

    /** A 方案：send 时带上「发送方允许后台启动」，绕开「创建方通知白名单已过期」。 */
    private fun sendPiWithBal(target: PendingIntent): Boolean =
        runCatching {
            target.send(context, 0, null, null, null, null, balOptions())
            log(Log.INFO, "CONTACT_BAR_PI_SEND_ok_" + target.creatorPackage, null)
            true
        }.getOrElse {
            log(Log.WARN, "CONTACT_BAR_PI_SEND_FAILED", it)
            false
        }

    /** B 方案：掏出 PendingIntent 里的原始 Intent，以 SystemUI 身份直接启动。 */
    private fun startFromPi(target: PendingIntent): Boolean =
        runCatching {
            val intent =
                intentOfSender(target) ?: run {
                    log(Log.INFO, "CONTACT_BAR_PI_INTENT_none", null)
                    return false
                }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent, balOptions())
            log(
                Log.INFO,
                "CONTACT_BAR_SELF_START_ok_" + target.creatorPackage + "_" + (intent.action ?: "-"),
                null,
            )
            true
        }.getOrElse {
            log(Log.WARN, "CONTACT_BAR_SELF_START_FAILED", it)
            false
        }

    /** `ActivityOptions`：把「发起方允许后台启动」打开，过期内容也能拉起来。 */
    private fun balOptions(): Bundle =
        android.app.ActivityOptions.makeBasic().apply {
            runCatching {
                javaClass
                    .getMethod("setPendingIntentBackgroundActivityStartMode", Int::class.javaPrimitiveType)
                    .invoke(this, BAL_MODE_ALLOWED)
            }.onFailure { log(Log.WARN, "CONTACT_BAR_BAL_OPT_FAILED", it) }
        }.toBundle()

    /** 通过 AMS 把 PendingIntent 的原始 Intent（含会话 extras）取出来。 */
    private fun intentOfSender(target: PendingIntent): Intent? =
        runCatching {
            val field =
                PendingIntent::class.java.getDeclaredField("mTarget").apply { isAccessible = true }
            val sender = field.get(target) ?: return null
            val service =
                Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)
                    ?: return null
            val method =
                service.javaClass.methods.firstOrNull {
                    it.name == "getIntentForIntentSender" && it.parameterCount == 1
                } ?: run {
                    log(Log.WARN, "CONTACT_BAR_INTENT_NO_API", null)
                    return null
                }
            method.isAccessible = true
            method.invoke(service, sender) as? Intent
        }.getOrNull()

    /**
     * 先把目标应用拉成小窗，随后再把会话 intent 发进去。
     *
     * 返回 true 表示“已经接管打开动作”，调用方就不要再立刻 send 了。
     */
    private fun preopenFreeform(contact: RecentContact, store: RecentContactsStore): Boolean =
        runCatching {
            val launch = context.packageManager.getLaunchIntentForPackage(contact.pkg) ?: return false
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val options =
                android.app.ActivityOptions.makeBasic().apply {
                    javaClass.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                        .invoke(this, WINDOWING_FREEFORM)
                }
            log(Log.INFO, "CONTACT_BAR_PREOPEN_" + contact.pkg, null)
            context.startActivity(launch, options.toBundle())
            // 应用起来需要一点时间；等它以小窗形态存在后再把会话塞进去，会话才会继承任务窗口模式。
            handler.postDelayed(
                {
                    runCatching { store.openTarget(contact)?.send() }
                        .onFailure { log(Log.WARN, "CONTACT_BAR_PREOPEN_SEND_FAILED", it) }
                },
                PREOPEN_DELAY_MS,
            )
            true
        }.getOrDefault(false)

    private fun barWidth(count: Int): Int =
        dp(SIDE_PAD_DP) * 2 + count * dp(AVATAR_DP) + count * dp(AVATAR_GAP_DP)

    /** 气泡折成几行：一行 maxBubbles 个，最多 MAX_ROWS 行。 */
    private fun rowsOf(count: Int, max: Int): Int =
        ((count + max - 1) / max).coerceIn(1, MAX_ROWS)

    private fun dp(value: Int): Int = (value * density()).toInt()

    private fun dpFloat(value: Float): Float = value * density()

    private fun density(): Float =
        context.resources.displayMetrics.density.takeIf { it.isFinite() && it > 0f } ?: 1f

    private fun tweenRectTolerance(): Int =
        maxOf(1, Math.round(TWEEN_RECT_TOLERANCE_DP * density()))

    private fun anchorStablePx(): Float = maxOf(1f, ANCHOR_STABLE_DP * density())

    private fun maxInsetPx(): Int = (MAX_INSET_DP * density()).toInt().coerceAtLeast(1)

    /**
     * 迷你窗：往上滑之后缩成一小块的那种形态。
     *
     * 用相对屏幕的比例判断而不是绝对 dp：不同分辨率下「巴掌大」的像素数不一样。
     */
    private fun isMiniWindow(bounds: Rect): Boolean =
        bounds.width() < screenWidth() * MINI_MAX_WIDTH_RATIO ||
            bounds.height() < screenHeight() * MINI_MAX_HEIGHT_RATIO

    /** 全屏任务：宽高都贴着屏幕（留 2% 容差，状态栏/挖孔会让它略微不满）。 */
    private fun isFullscreen(bounds: Rect): Boolean {
        val metrics = context.resources.displayMetrics
        val slackWidth = metrics.widthPixels / 50
        val slackHeight = metrics.heightPixels / 50
        return bounds.width() >= metrics.widthPixels - slackWidth &&
            bounds.height() >= metrics.heightPixels - slackHeight
    }

    private companion object {
        const val MAX_AVATARS = 5

        /** 默认每行 5 个；配置项 `max` 可以在 1..5 之间改。 */
        const val DEFAULT_MAX_BUBBLES = 5

        /** 最多折两行：再多会盖住小窗内容。 */
        const val MAX_ROWS = 2

        /** 小于屏幕这个比例的窗口算迷你窗：此时条子整体收起。 */
        const val MINI_MAX_WIDTH_RATIO = 0.45f
        const val MINI_MAX_HEIGHT_RATIO = 0.32f
        const val AVATAR_DP = 40
    const val BADGE_DP = 16
        const val AVATAR_GAP_DP = 6
        const val SIDE_PAD_DP = 6
        const val BAR_HEIGHT_DP = 52
        const val BOTTOM_INSET_DP = 10

        /** 条子离屏幕底的距离：太贴底会被手势条压住，也不好看。 */
        const val BOTTOM_MARGIN_DP = 120

        /** 没人点多久自己收（毫秒）。 */
        const val AUTO_HIDE_FILE = "contact_bar_autohide_ms"

        /** 外观 / 行为配置：一行一个 key=value，设置页写这个文件即可。 */
        const val CONFIG_FILE = "contact_bar_config.txt"

        const val SHAPE_CIRCLE = "circle"
        const val SHAPE_ROUNDED = "rounded"
        const val SHAPE_ORIGINAL = "original"

        /** WINDOWING_MODE_FREEFORM：点会话时尽量开成小窗。 */
        const val WINDOWING_FREEFORM = 5

        /** ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED：允许发起方后台启动。 */
        const val BAL_MODE_ALLOWED = 1

        /** 分身角标外面那圈描边色（橙），用来区分主空间与分身。 */
        const val CLONE_RING_COLOR = 0xFFFF9500.toInt()

        /** 聚合条不绑定任务，统一用这个哨兵 taskId。 */
        const val AGGREGATED_TASK_ID = -2

        /** 条子挂在小窗下沿「外侧」时，与窗底的间距。 */
        const val BOTTOM_GAP_DP = 6

        /** 距离屏幕边缘至少留这么多，免得被圆角/手势条切掉。 */
        const val SCREEN_INSET_DP = 4

        /** 条子挂着时多久自检一次「小窗还在不在」。 */
        const val RECHECK_MS = 800L

        /** 形态看门狗的间隔：静止时的兜底采样，也是「开始拖」的最坏发现延迟。 */
        const val WATCH_MS = 120L

        /** 条子缩放钳制：再小头像就点不中了；上限锁 1.0，拉大时尺寸与间距一起锁死。 */
        const val MIN_BAR_SCALE = 0.35f
        const val SCALE_EPSILON = 0.01f

        /** 跟手采样间隔：视觉矩形还在变化时用这个（≈60Hz 一拍）。零 IPC 后拉满不心疼。 */
        const val FOLLOW_MS = 16L

        /** 状态抖成「侧边气泡」后等这么久再拆窗口：躲开迷你窗 ⇄ 小窗切换的瞬态帧。 */
        const val SIDE_GRACE_MS = 220L

        /** 「迷你窗直开」时反推正常小窗尺寸由屏宽与统一窗形推出，见 [ContactBarGeometry.defaultWindowRect]。 */

        /** 气泡顶边相对小窗底边的默认间距（dp）：迷你态按 s 等比缩小。 */
        const val ANCHOR_DY0_DP = 11.25f

        /**
         * 迷你窗 → 小窗的本地补间时长（ms）。真机实测（19:44 段）：抬手到终态矩形 851ms，
         * 700ms 那版补间 713ms 收尾、HOLD 74ms 等真值，仍短 138ms；这里顶到 820ms 与窗口同刻收尾。
         */
        const val RESTORE_TWEEN_MS = 820L

        /** 只有迷你尺度（s ≤ 0.5）才起补间：正常小窗上点一下不该动。 */
        const val MINI_TWEEN_MAX_SCALE = 0.5f

        /** 缩放差小于这个值就不补间，直接落位（避免为 1~2px 起动画）。 */
        const val MINI_TWEEN_MIN_DELTA = 0.15f

        /** 补间期间判定「真实矩形变了」的容差（dp）。 */
        const val TWEEN_RECT_TOLERANCE_DP = 0.5f

        /** 补间正常收尾后等真实矩形的上限（ms）：超了说明这一拍没恢复窗口，撤回跟随真实几何。 */
        const val HOLD_WATCHDOG_MS = 400L

        /** 补间曲线：直接用 ColorOS 恢复动画的插值器
         * （`oplus-framework-res.apk` 的 `res/anim/oplus_task_open_zoom_interpolator.xml`）。
         * 旧的 (0.4, 0, 0.2, 1) 起步陡得多，观感是「气泡一下冲到底、窗口还在慢慢长」。
         */
        val TWEEN_INTERPOLATOR = PathInterpolator(0.15f, 0f, 0.5f, 1f)

        /** 判定「矩形没动」的容差（dp），同时用于基准采样去抖。 */
        const val ANCHOR_STABLE_DP = 0.5f

        /** 同一矩形连续命中这么多拍才认定基准稳定（避开入场/回弹动画的中间帧）。 */
        const val ANCHOR_STABLE_HITS = 2

        /** 系统栏 Insets 的合理上限（dp），用于挡掉异常值把气泡顶飞。 */
        const val MAX_INSET_DP = 50f

        /** 点完头像等目标页面起来再重算。 */
        const val OPEN_SETTLE_MS = 600L
        const val PREOPEN_DELAY_MS = 900L

        /** ViewTreeObserver.InternalInsetsInfo.TOUCHABLE_INSETS_REGION 的值（@hide 常量）。 */
        const val TOUCHABLE_INSETS_REGION = 3
        val BAR_COLOR = Color.argb(0xE6, 0x2B, 0x2B, 0x2E)
        val FALLBACK_COLOR = Color.rgb(0x55, 0x55, 0x5A)

        /** 状态栏子面板 2041 → 导航栏面板 2024 → 应用悬浮窗 2038。 */
        val WINDOW_TYPES = intArrayOf(2041, 2024, 2038)
    }
}

/** 当前最前面那个任务的身份 + 矩形；只有它是小窗时才会被返回。 */
internal data class ContactBarLiveTask(
    val taskId: Int,
    val pkg: String,
    val bounds: Rect,
)

/** 联系人条的运行时配置（总开关 + 外观 + 打开方式 + 生命周期）。 */
internal data class BarConfig(
    /** 总开关（同时受通知大类总闸约束）；关闭时控制器不创建/保留任何条子窗口。 */
    val enabled: Boolean = true,
    val shape: String,
    val cornerDp: Int,
    val openWindow: Boolean,
    val keepAfterOpen: Boolean,
    val autoHideMs: Long,
    /** 每行最多几个气泡；超出的折到第二行（最多两行）。 */
    val maxBubbles: Int = 5,
)

