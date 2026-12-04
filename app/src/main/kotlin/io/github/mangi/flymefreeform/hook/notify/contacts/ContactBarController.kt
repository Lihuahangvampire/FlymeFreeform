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

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout

internal class ContactBarController(
    private val context: Context,
    private val log: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {

    private val handler = Handler(Looper.getMainLooper())
    private val windowManager: WindowManager? =
        runCatching { context.getSystemService(Context.WINDOW_SERVICE) as WindowManager }.getOrNull()

    private var view: LinearLayout? = null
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

    /** 条子当前缩放比（相对正常小窗），迷你窗时跟小窗等比例。 */
    private var barScale = 1f

    /** 迷你窗的窗口矩形：条子要锚在它下面跟随；null 时退回屏幕底部居中。 */
    private var anchorBounds: Rect? = null

    /** 条子是否因「最小化成侧边小气泡」而隐藏：隐藏不清除，恢复即回来。 */
    private var sideHidden = false

    /** 看门狗心跳计数，用来节流日志。 */
    private var watchTicks = 0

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
     * 小窗任务变化：只有聊天应用处于「小窗形态」时才允许聚合条出现。
     *
     * 用户明确要求：非小窗（全屏、桌面）一律不触发；小窗消失了条子跟着消失。
     * 判据用这次回调给的矩形 —— 满屏就不是小窗。
     */
    fun onTask(taskId: Int, pkg: String, bounds: Rect) {
        lastTaskId = taskId
        lastPackage = pkg
        lastBounds = Rect(bounds)
        val floating = RecentContacts.wanted(pkg) && !isFullscreen(bounds)
        if (floating) {
            // 从小窗「刚出现」到「出现」只开一轮：条子展示的是这一轮里到达的会话。
            if (floatingTaskId != taskId) {
                RecentContactsStore.instance?.beginSession()
                baselineScale = 0f
                barScale = 1f
                anchorBounds = null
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
     * 平台侧没有回调，这个信号由 [ZoomBubbleHook] 从 SystemUI 自己的悬浮窗标题里拿到。
     * 气泡出现就收起（不清会话），气泡消失就按当前会话重新聚合。
     */
    fun onZoomBubble(taskId: Int, shown: Boolean) {
        if (taskId != floatingTaskId) return
        if (shown) {
            sideHidden = true
            hideNow()
            return
        }
        sideHidden = false
        showAggregated()
    }

    fun onTaskGone(taskId: Int) {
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
     * 数据层变了（新通知、点掉一个会话）：按跨应用聚合结果重画。
     */
    fun refresh() = showAggregated()

    /** 把 QQ/微信/TIM 里「点得动」的最近会话合成一排（前提：有聊天小窗在前台）。 */
    fun showAggregated() {
        if (floatingTaskId < 0) return
        // 侧边小气泡期间：只隐藏不清除，这时不许把条子又画出来。
        val client = MiniTaskProbe.clientState()
        if (client?.shown == false) {
            sideHidden = true
            if (view != null) hideNow()
            return
        }
        if (client == null && isMiniNow()) {
            if (view != null) {
                hideNow()
                log(Log.INFO, "CONTACT_BAR_HIDE_mini", null)
            }
            return
        }
        // 锁屏上系统自带概览，条子浮在上面既没用也难看，直接不显示。
        if (isKeyguardLocked()) {
            hide()
            return
        }
        val store = RecentContactsStore.instance ?: run {
            log(Log.INFO, "CONTACT_BAR_AGGTRY_no_store", null)
            return
        }
        val list = store.liveAll(barConfig().maxBubbles * MAX_ROWS)
        log(Log.INFO, "CONTACT_BAR_AGGTRY_n" + list.size + "_t" + floatingTaskId + "_side" + sideHidden, null)
        if (list.isEmpty()) {
            hide()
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

    fun hide() {
        handler.post { hideNow() }
    }

    private fun hideNow() {
        val current = view ?: return
        runCatching { windowManager?.removeViewImmediate(current) }
            .onFailure { log(Log.WARN, "CONTACT_BAR_REMOVE_FAILED", it) }
        view = null
        params = null
        shownForTaskId = -1
        shownSignature = ""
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
            hideNow()
            build(taskId, pkg, list, store, width, height)
        }
        val current = view ?: return
        val layoutParams = params ?: return
        val geo = applyGeometry(current, layoutParams)
        runCatching { windowManager?.updateViewLayout(current, layoutParams) }
            .onFailure { log(Log.WARN, "CONTACT_BAR_UPDATE_FAILED", it) }
        if (samples <= 20) {
            log(Log.INFO, "CONTACT_BAR_SHOWN_n" + samples + "_" + pkg + "_x" + geo.first + "_y" + geo.second + "_cnt" + list.size + "_w" + width + "_sc" + barScale, null)
        }
        scheduleRecheck()
        scheduleAutoHide()
    }

    /**
     * 自动收起：默认**不消失**（0 = 常驻，直到退出小窗形态或点掉全部会话）。
     *
     * 想让它像一过性提醒，就把毫秒数写进 SystemUI filesDir 下的 contact_bar_autohide_ms，
     * 下次读到即生效；设置页之后接这个值。
     */
    private fun scheduleAutoHide() {
        handler.removeCallbacks(autoHide)
        val ms = autoHideMs
        if (ms <= 0) return
        handler.postDelayed(autoHide, ms)
    }

    private val autoHideMs: Long
        get() = barConfig().autoHideMs

    /**
     * 读配置：一行一个 key=value。
     *
     * 默认值按用户这轮的取舍定：圆头像、点后保留、小窗方式打开、不自动收。
     * 键名：shape=circle|rounded|original / corner=<dp> / open=window|full / keep=1|0 / autohide=<ms>
     */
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

    private val autoHide = object : Runnable {
        override fun run() {
            if (view == null) return
            log(Log.INFO, "CONTACT_BAR_HIDE_timeout", null)
            hideNow()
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
                    hideNow()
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
     * @return 形态是否发生了变化（缩放或锚点）；客户端不可用时返回 false。
     */
    private fun evaluateForm(): Boolean {
        val state = MiniTaskProbe.clientState() ?: return false
        if (!state.shown) {
            if (!sideHidden) {
                sideHidden = true
                hideNow()
                log(Log.INFO, "CONTACT_BAR_HIDE_side", null)
            }
            return true
        }
        if (baselineScale <= 0f) baselineScale = state.scale
        val newScale = (state.scale / baselineScale).coerceIn(MIN_BAR_SCALE, MAX_BAR_SCALE)
        val anchor = MiniTaskProbe.zoomBounds(floatingTaskId)
        val scaleChanged = kotlin.math.abs(newScale - barScale) > SCALE_EPSILON
        val anchorChanged = anchor != anchorBounds
        sideHidden = false
        barScale = newScale
        anchorBounds = anchor
        val current = view
        val layoutParams = params
        if (current != null && layoutParams != null && (scaleChanged || anchorChanged)) {
            applyGeometry(current, layoutParams)
            runCatching { windowManager?.updateViewLayout(current, layoutParams) }
                .onFailure { log(Log.WARN, "CONTACT_BAR_UPDATE_FAILED", it) }
        }
        return scaleChanged || anchorChanged
    }

    /**
     * 把缩放和锚点落到窗口上：窗口本身保持正常尺寸，只对内容做 scale，
     * 窗口位置按缩放后的实际占位计算，锚在迷你窗下方（放不下就翻到上方）。
     */
    private fun applyGeometry(current: View, layoutParams: WindowManager.LayoutParams): Pair<Int, Int> {
        val scaledW = (layoutParams.width * barScale).toInt().coerceAtLeast(1)
        val scaledH = (layoutParams.height * barScale).toInt().coerceAtLeast(1)
        current.pivotX = 0f
        current.pivotY = 0f
        current.scaleX = barScale
        current.scaleY = barScale
        val anchor = anchorBounds
        val centerX: Int
        val y: Int
        if (anchor != null && !anchor.isEmpty) {
            centerX = anchor.centerX()
            val below = anchor.bottom + dp(BOTTOM_GAP_DP)
            y = if (below + scaledH <= screenHeight()) {
                below
            } else {
                (anchor.top - dp(BOTTOM_GAP_DP) - scaledH).coerceAtLeast(0)
            }
        } else {
            centerX = screenWidth() / 2
            y = screenHeight() - scaledH - dp(BOTTOM_MARGIN_DP)
        }
        val minX = dp(SCREEN_INSET_DP)
        val x = (centerX - scaledW / 2)
            .coerceIn(minX, (screenWidth() - scaledW - minX).coerceAtLeast(minX))
        layoutParams.x = x
        layoutParams.y = y
        return x to y
    }

    /** 迷你窗：矩形小到摆不下，或者被系统最小化成了边缘小气泡。 */
    private fun isMiniNow(): Boolean =
        taskIsMini ||
            (lastBounds?.let { isMiniWindow(it) } == true) ||
            MiniTaskProbe.isMinimized(floatingTaskId)

    /**
     * 小窗存活期间每秒问一次形态。
     *
     * `FlexibleController` 在「最小化」这一步什么都不发，只能自己轮询；顺便当作条子的
     * 形态看门狗：最小化就收起，恢复成正常小窗就重新聚合出来。
     */
    private val watch = object : Runnable {
        override fun run() {
            if (floatingTaskId < 0) return
            val state = MiniTaskProbe.clientState()
            if (watchTicks % 4 == 0) {
                log(Log.INFO, "CONTACT_BAR_WATCH_tick" + watchTicks + "_" + (state?.let { "sh" + it.shown + "_sc" + it.scale } ?: "null"), null)
            }
            watchTicks++
            if (state != null) {
                val wasHidden = sideHidden
                evaluateForm()
                // 从侧边小气泡恢复，或条子还没建出来：按当前会话重新聚合。
                if (state.shown && (wasHidden || view == null)) showAggregated()
            } else {
                // 客户端 zoom 类不可用的兜底：退回矩形/旧探针判断。
                probeState()
                if (isMiniNow()) {
                    if (!taskIsMini) {
                        taskIsMini = true
                        hideNow()
                        log(Log.INFO, "CONTACT_BAR_HIDE_mini", null)
                    }
                } else if (taskIsMini) {
                    taskIsMini = false
                    showAggregated()
                }
            }
            handler.postDelayed(this, WATCH_MS)
        }
    }

    private fun startWatch() {
        handler.removeCallbacks(watch)
        handler.postDelayed(watch, WATCH_MS)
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
        // ColorOS 的柔性窗在 APPLICATION_OVERLAY 之上（看得见、点不着），所以按层从高到低试：
        // 状态栏子面板 → 导航栏面板 → 普通应用悬浮窗（兜底）。
        var added = false
        for (type in WINDOW_TYPES) {
            val layoutParams =
                WindowManager.LayoutParams(
                    width,
                    height,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    android.graphics.PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    title = "FlymeFreeformContactBar"
                }
            val ok =
                runCatching { manager.addView(container, layoutParams) }
                    .onFailure { log(Log.WARN, "CONTACT_BAR_ADD_FAILED_t" + type, it) }
                    .isSuccess
            if (ok) {
                view = container
                params = layoutParams
                shownForTaskId = taskId
                shownSignature = RecentContacts.signature(list)
                added = true
                log(Log.INFO, "CONTACT_BAR_TYPE_" + type, null)
                break
            }
        }
        if (!added) {
            view = null
            params = null
        }
    }

    /** 没有头像时按会话名画一张「首字 + 由名字决定的底色」。 */
    private fun initialBitmap(name: String, size: Int): android.graphics.Bitmap {
        val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        val palette = intArrayOf(0xFF5B8DEF.toInt(), 0xFF34C759.toInt(), 0xFFFF9500.toInt(), 0xFFAF52DE.toInt(), 0xFFFF3B30.toInt())
        val color = palette[(name.hashCode() and 0x7FFFFFFF) % palette.size]
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        val text = name.trim().take(1).ifEmpty { "?" }
        val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = android.graphics.Color.WHITE
            textSize = size * 0.52f
            textAlign = android.graphics.Paint.Align.CENTER
        }
        val baseline = size / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(text, size / 2f, baseline, textPaint)
        return bitmap
    }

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

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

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

        /** 形态看门狗的间隔：最小化/恢复/缩放都靠它发现，500ms 跟手一点。 */
        const val WATCH_MS = 500L

        /** 条子缩放钳制：再小头像就点不中了，再大没意义。 */
        const val MIN_BAR_SCALE = 0.35f
        const val MAX_BAR_SCALE = 1.2f
        const val SCALE_EPSILON = 0.01f

        /** 点完头像等目标页面起来再重算。 */
        const val OPEN_SETTLE_MS = 600L
    const val PREOPEN_DELAY_MS = 900L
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

/** 联系人条的运行时配置（外观 + 打开方式 + 生命周期）。 */
internal data class BarConfig(
    val shape: String,
    val cornerDp: Int,
    val openWindow: Boolean,
    val keepAfterOpen: Boolean,
    val autoHideMs: Long,
    /** 每行最多几个气泡；超出的折到第二行（最多两行）。 */
    val maxBubbles: Int = 5,
)