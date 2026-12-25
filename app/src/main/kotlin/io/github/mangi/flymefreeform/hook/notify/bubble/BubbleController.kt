/*
 * FlymeFreeform — 通知域：气泡的窗口与生命周期（P3-C5 / P3-C6 / 多条展开）。
 *
 * 输入是「通知来了 / 通知没了 / 监听连上了 / 设置变了」四类事件，输出是屏幕上的气泡：
 *  - 纯气泡：一颗 52dp 圆；
 *  - 开启「显示内容」后：展开成 286dp 胶囊，默认最多展示前 N 条（1..3 可配），
 *    超出的在队列里等待，底部提示剩余条数；逐行点击打开 / 点 × 移出后自动补位；
 *  - 到点按三态处理：变暗 / 贴边收起（22×52dp） / 直接消失。
 *
 * 窗口用 TYPE_APPLICATION_OVERLAY：气泡要能被拖到任意位置，挂在 SystemUI 现有容器里
 * 只能在自己的窗口内移动（滚动通知那条路线就是这么做的，够用但不适合拖动）。
 *
 * 一条硬约束：SystemUI 崩了整个手机会黑屏重来，所以这里所有窗口操作都 runCatching，
 * 拿不到 WindowManager / 添加被拒时只打日志并退化成「不显示气泡」，绝不往上抛。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import io.github.mangi.flymefreeform.config.BubbleTimeoutAction
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.hook.notify.NotifyPayloadFactory
import io.github.mangi.flymefreeform.hook.notify.notifyIdentityKey
import io.github.mangi.flymefreeform.hook.notify.suggest.Suggestion

internal class BubbleController(
    private val context: Context,
    private val tag: String,
    /**
     * @author bomo 「此刻该不该保持全静默」（游戏模式 + 配置的合流，判定在 [GameModeSilence]）。
     *
     * 放在这里而不是每个调用点：通知有三条入口（新发布 / 连接后补扫 / 建议），
     * 逐个判一定会漏掉一条，收在一个函数里只判一次。
     */
    private val silenced: () -> Boolean = { false },
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager: WindowManager? =
        runCatching { context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager }
            .getOrNull()
    private val payloadFactory = BubblePayloadFactory(context, NotifyPayloadFactory(context))

    private val queue = BubbleQueue()
    private var snapshot: ModuleSettingsSnapshot = ModuleSettingsSnapshot()

    private var view: BubbleOverlayView? = null
    private var params: WindowManager.LayoutParams? = null

    /**
     * 收起态气泡（52dp 盒）左上角的屏幕坐标。
     *
     * 用「气泡盒」而不是窗口坐标：展开成 286dp 胶囊时以气泡中心/所在侧为锚点，
     * 气泡本身不该跟着跳；窗口 x/y 由 [applyLayout] 统一推导。
     */
    private var posX = Int.MIN_VALUE
    private var posY = Int.MIN_VALUE

    /** 贴边状态：0 = 未贴边，1 = 贴左，2 = 贴右。 */
    private var dockedEdge = 0

    private var dimmed = false
    private var timeoutPosted = false

    private val timeoutRunnable = Runnable { onTimeout() }

    // ---------------------------------------------------------------- 事件入口

    /** 设置快照变化：关掉功能立刻收掉，白名单收缩时把队列里不该留的剪掉。 */
    fun applySnapshot(newSnapshot: ModuleSettingsSnapshot) {
        snapshot = newSnapshot
        mainHandler.post {
            if (silenced() || !newSnapshot.bubbleActive) {
                if (queue.size > 0 || view != null) {
                    Log.i(tag, "BUBBLE_OFF_clear_${queue.size}")
                    queue.clear()
                    cancelTimeout()
                    dismissWindow()
                }
                return@post
            }
            val before = queue.size
            val headBefore = queue.head?.notificationKey
            queue.prune { newSnapshot.acceptsBubble(it.packageName) }
            if (queue.size != before) Log.i(tag, "BUBBLE_PRUNE_${before}_to_${queue.size}")
            if (queue.head?.notificationKey != headBefore) {
                showNext()
                return@post
            }
            if (queue.size == 0) {
                if (view != null) dismissWindow()
                return@post
            }
            refreshRows()
            rescheduleTimeout()
        }
    }

    /**
     * 新通知。白名单、常驻/组摘要排除、自身应用都在这层兜底。
     */
    fun onPosted(sbn: StatusBarNotification) {
        val packageName = sbn.packageName ?: return
        if (packageName == context.packageName) return
        // 与连接后的补扫保持同一套门槛：组摘要/常驻/通话/进度不冒气泡。
        if (!payloadFactory.isEligible(sbn)) return
        val item =
            runCatching {
                BubbleItem(
                    identityKey = notifyIdentityKey(packageName, sbn.userId),
                    packageName = packageName,
                    userId = sbn.userId,
                    notificationKey = sbn.key ?: (packageName + "|" + sbn.id),
                    payload = payloadFactory.build(sbn),
                    contentIntent = sbn.notification?.contentIntent,
                )
            }.getOrNull() ?: return

        mainHandler.post {
            if (silenced()) return@post
            if (!snapshot.bubbleActive) return@post
            if (!snapshot.acceptsBubble(packageName)) return@post
            queue.add(item)
            Log.i(
                tag,
                "BUBBLE_POST_${queue.size}_$packageName" +
                    (item.payload.title.takeIf { it.isNotEmpty() }?.let { "_" + it.take(24) } ?: ""),
            )
            // 有新通知就直接换屏上的内容：气泡的意义是「不用下拉也能看到最新一条」，
            // 让它排在旧条目后面等，用户就得多点一次才能看到刚来的消息。
            showNext()
        }
    }

    /**
     * 即时建议（P3-C7）。建议与通知同处一队，靠 suggestionId 去重：
     * 同一类建议反复触发（插拔耳机、连点安装器）只该看到一颗。
     */
    fun onSuggestion(suggestion: Suggestion) {
        mainHandler.post {
            if (silenced()) return@post
            if (!snapshot.acceptsSuggestion(suggestion.kind)) return@post
            val item =
                BubbleItem(
                    identityKey = suggestion.packageName,
                    packageName = suggestion.packageName,
                    userId = 0,
                    notificationKey = SUGGESTION_KEY_PREFIX + suggestion.id,
                    payload =
                        BubblePayload(
                            appName = suggestion.appName,
                            title = suggestion.title,
                            body = suggestion.body,
                            icon = suggestion.icon,
                        ),
                    contentIntent = null,
                    suggestionId = suggestion.id,
                    action = suggestion.action,
                )
            queue.add(item)
            Log.i(tag, "BUBBLE_SUGGEST_${suggestion.id}")
            showNext()
        }
    }

    /** 通知被移除：只有「用户主动清除」才收气泡，应用自己 cancel 不算。 */
    fun onRemoved(key: String?, reason: Int) {
        if (key == null) return
        if (!BubbleRemovalPolicy.shouldDrop(reason)) return
        mainHandler.post {
            val wasHead = queue.head?.notificationKey == key
            val removed = queue.remove(key) ?: return@post
            if (queue.size == 0) {
                Log.i(tag, "BUBBLE_REMOVED_${reason}_empty")
                showNext()
            } else if (wasHead) {
                Log.i(tag, "BUBBLE_REMOVED_${reason}_next_${queue.size}")
                showNext()
            } else {
                // 移出的是展示中/排队中的条目：展开列表与排队提示都要重新拍一次，
                // 让后面排队的自动补位，而不只是刷新一下角标数字。
                Log.i(tag, "BUBBLE_REMOVED_QUEUED_${removed.packageName}_${queue.size}")
                refreshRows()
            }
        }
    }

    /**
     * 进入「全静默」（游戏模式）时把屏上的气泡收掉。
     *
     * 只收不记：那一批通知还在通知栏里，退出游戏后下拉就能看到，不需要我们在气泡里重放。
     */
    fun clearSilently() {
        mainHandler.post {
            if (queue.size == 0 && view == null) return@post
            Log.i(tag, "BUBBLE_SILENCED_clear_${queue.size}")
            queue.clear()
            cancelTimeout()
            dismissWindow()
        }
    }

    /** 监听刚连上：先把已存在的那批补进队列，否则重启后第一条通知之前气泡是空的。 */
    fun onConnected(active: List<StatusBarNotification>) {
        mainHandler.post {
            if (silenced()) return@post
            if (!snapshot.bubbleActive) return@post
            active.forEach { sbn ->
                val packageName = sbn.packageName ?: return@forEach
                if (packageName == context.packageName) return@forEach
                if (!snapshot.acceptsBubble(packageName)) return@forEach
                if (!payloadFactory.isEligible(sbn)) return@forEach
                val item =
                    runCatching {
                        BubbleItem(
                            identityKey = notifyIdentityKey(packageName, sbn.userId),
                            packageName = packageName,
                            userId = sbn.userId,
                            notificationKey = sbn.key ?: (packageName + "|" + sbn.id),
                            payload = payloadFactory.build(sbn),
                            contentIntent = sbn.notification?.contentIntent,
                        )
                    }.getOrNull() ?: return@forEach
                queue.add(item)
            }
            if (queue.size > 0) showNext() else refreshRows()
        }
    }

    /** 进程退出前收干净，避免 WindowManager 里留一个野窗口。 */
    fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { dismissWindow() }
        queue.clear()
    }

    // ---------------------------------------------------------------- 窗口

    private fun showNext() {
        cancelTimeout()
        if (queue.head == null) {
            dismissWindow()
            return
        }
        dimmed = false
        // 新内容一律回到完整形态：贴边的小条上没法逐条展示与操作。
        dockedEdge = 0
        ensureWindow()
        rescheduleTimeout()
    }

    private fun ensureWindow() {
        val wm = windowManager ?: run {
            Log.w(tag, "BUBBLE_NO_WM")
            return
        }
        val existing = view
        if (existing == null) {
            val screen = screenBounds()
            val anchor = BubbleOverlayView.bubbleSizePx(context)
            val bubbleView = createView()
            bindRows(bubbleView)
            bubbleView.setPreviewEnabled(snapshot.bubblePreviewActive)
            if (posX == Int.MIN_VALUE || posY == Int.MIN_VALUE) {
                // 默认落在右侧中部偏下：单手能拖到，又压不住底部导航条。
                posX = screen.first - anchor - dpToPx(EDGE_MARGIN_DP)
                posY = (screen.second * DEFAULT_Y_RATIO).toInt()
            }
            val lp =
                WindowManager.LayoutParams(
                    bubbleView.widthPx(),
                    bubbleView.heightPx(),
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
            applyLayout(lp, bubbleView, screen, anchor)
            val added = runCatching { wm.addView(bubbleView, lp) }
            if (added.isFailure) {
                Log.w(tag, "BUBBLE_ADD_FAIL", added.exceptionOrNull())
                return
            }
            view = bubbleView
            params = lp
            Log.i(tag, "BUBBLE_SHOW_${queue.head?.packageName}_${posX}_${posY}")
            return
        }
        // 已经有窗口：换内容即可，不动坐标，避免每来一条通知都跳位置。
        existing.setDocked(false, false)
        existing.setDimmed(false)
        bindRows(existing)
        existing.setPreviewEnabled(snapshot.bubblePreviewActive)
        existing.requestLayout()
        existing.invalidate()
        syncWindow()
    }

    private fun createView(): BubbleOverlayView =
        BubbleOverlayView(
            context,
            object : BubbleOverlayView.Host {
                override fun onDragBy(dx: Int, dy: Int) = moveBy(dx, dy)
                override fun onDragSettled() = snapToEdge()
                override fun onTap(index: Int) = openAt(index)
                override fun onDismiss(index: Int) = dismissAt(index)
                override fun onSwipeAway() = swipeAwayCurrent()
                override fun onUndock() = undock()
            },
        )

    /**
     * 把 View 的尺寸/坐标同步进窗口参数。
     *
     * 所有形态变化（内容开关、展开条数、贴边、拖动）都走这一个出口，
     * 避免「哪条路径忘了 updateViewLayout」导致的尺寸与内容不一致。
     */
    private fun syncWindow() {
        val v = view ?: return
        val lp = params ?: return
        val wm = windowManager ?: return
        val screen = screenBounds()
        val anchor = BubbleOverlayView.bubbleSizePx(context)
        applyLayout(lp, v, screen, anchor)
        runCatching { wm.updateViewLayout(v, lp) }
            .onFailure { Log.w(tag, "BUBBLE_LAYOUT_FAIL", it) }
    }

    /**
     * 根据当前 View 尺寸和气泡锚点计算窗口位置。
     *
     * - 非贴边：横向以气泡所在的半屏为锚，贴右时胶囊右缘对齐气泡右缘，贴左时左缘对齐气泡左缘；
     *   纵向以气泡中心为锚，展开/收起时胶囊围绕气泡中心长高，不会突然跳到屏幕顶部；
     * - 贴边：窗口宽度只有 22dp，直接贴屏幕左/右缘，高度沿用气泡顶部位置。
     */
    private fun applyLayout(
        lp: WindowManager.LayoutParams,
        v: BubbleOverlayView,
        screen: Pair<Int, Int>,
        anchor: Int,
    ) {
        lp.width = v.widthPx()
        lp.height = v.heightPx()
        if (dockedEdge != 0) {
            lp.x = if (dockedEdge == 1) 0 else (screen.first - lp.width).coerceAtLeast(0)
            lp.y = posY.coerceIn(0, (screen.second - lp.height).coerceAtLeast(0))
            return
        }
        val margin = dpToPx(EDGE_MARGIN_DP)
        val minTop = dpToPx(MIN_TOP_DP)
        val maxBubbleTop = (screen.second - dpToPx(BOTTOM_SAFE_DP) - anchor).coerceAtLeast(minTop)
        posX = posX.coerceIn(margin, (screen.first - anchor - margin).coerceAtLeast(margin))
        posY = posY.coerceIn(minTop, maxBubbleTop)

        val anchorRight = posX + anchor / 2 >= screen.first / 2
        val desiredX = if (anchorRight) posX + anchor - lp.width else posX
        lp.x = desiredX.coerceIn(0, (screen.first - lp.width).coerceAtLeast(0))

        val centerY = posY + anchor / 2f
        val desiredTop = (centerY - lp.height / 2f).toInt()
        val maxTop = (screen.second - dpToPx(BOTTOM_SAFE_DP) - lp.height).coerceAtLeast(minTop)
        lp.y = desiredTop.coerceIn(minTop, maxTop)
    }

    private fun moveBy(dx: Int, dy: Int) {
        if (dockedEdge != 0) return
        posX += dx
        posY += dy
        syncWindow()
    }

    /** 松手吸边：左右各半个屏幕算近哪边，和气泡原行为一致。 */
    private fun snapToEdge() {
        val screen = screenBounds()
        val anchor = BubbleOverlayView.bubbleSizePx(context)
        val margin = dpToPx(EDGE_MARGIN_DP)
        val center = posX + anchor / 2
        val left = center < screen.first / 2
        posX = if (left) margin else (screen.first - anchor - margin).coerceAtLeast(margin)
        syncWindow()
        Log.i(tag, "BUBBLE_SNAP_${if (left) "left" else "right"}")
    }

    private fun dismissWindow() {
        cancelTimeout()
        view?.let { v -> runCatching { windowManager?.removeView(v) } }
        view = null
        params = null
        dockedEdge = 0
        dimmed = false
    }

    /** 展开态/排队数量/设置变化时重绑列表并同步窗口尺寸；空队列时会自己收窗。 */
    private fun refreshRows() {
        val v = view ?: return
        if (queue.size == 0) {
            dismissWindow()
            return
        }
        bindRows(v)
        v.setPreviewEnabled(snapshot.bubblePreviewActive && !v.isDocked())
        v.requestLayout()
        v.invalidate()
        syncWindow()
    }

    /** 把「前 N 条 + 剩余排队数」灌给 View；纯气泡/贴边态只需要队首一条。 */
    private fun bindRows(v: BubbleOverlayView) {
        val all = queue.snapshot()
        val preview = snapshot.bubblePreviewActive
        val visible = if (preview) all.take(snapshot.bubbleMaxExpandedClamped) else all.take(1)
        val rows = visible.map { BubbleOverlayView.Row(it.payload, badgeFor(it)) }
        val queued = if (preview) (all.size - visible.size).coerceAtLeast(0) else 0
        v.setRows(rows, queued)
    }

    private fun visibleItems(): List<BubbleItem> {
        val all = queue.snapshot()
        return if (snapshot.bubblePreviewActive) all.take(snapshot.bubbleMaxExpandedClamped) else all.take(1)
    }

    /** 角标 = 队列里同包名的条数（含自己），1 条时不画角标。 */
    private fun badgeFor(item: BubbleItem): Int =
        queue.snapshot().count { it.packageName == item.packageName }

    // ---------------------------------------------------------------- 动作

    private fun openAt(index: Int) {
        if (dockedEdge != 0) return
        val item = visibleItems().getOrNull(index) ?: queue.head ?: return
        Log.i(tag, "BUBBLE_TAP_${index}_${item.packageName}")
        val action = item.action
        if (action != null) {
            // 建议自带动作；通知走 contentIntent。两条路都不能让异常冒到 SystemUI 的主线程。
            runCatching { action() }
                .onFailure { Log.w(tag, "BUBBLE_SUGGEST_ACTION_FAIL_${item.suggestionId}", it) }
            Log.i(tag, "BUBBLE_SUGGEST_RUN_${item.suggestionId}")
        } else {
            val intent = item.contentIntent
            if (intent != null) {
                val ok =
                    runCatching {
                        intent.send()
                        true
                    }.getOrElse {
                        Log.w(tag, "BUBBLE_SEND_FAIL_${item.packageName}", it)
                        false
                    }
                if (ok) Log.i(tag, "BUBBLE_OPEN_${item.packageName}")
            }
        }
        // 点过就收：系统会随后发一条 REASON_CLICK 的移除，这里主动收能立刻让出屏幕并补位。
        queue.remove(item.notificationKey)
        showNext()
    }

    /** 点某一行右侧 ×：只从气泡移出，系统通知保留；排队项自动补位。 */
    private fun dismissAt(index: Int) {
        if (dockedEdge != 0) return
        val item = visibleItems().getOrNull(index) ?: return
        Log.i(tag, "BUBBLE_ROW_DISMISS_${item.packageName}")
        queue.remove(item.notificationKey)
        showNext()
    }

    private fun swipeAwayCurrent() {
        val item = queue.head ?: return
        Log.i(tag, "BUBBLE_SWIPE_${item.packageName}")
        queue.remove(item.notificationKey)
        showNext()
    }

    /** 贴边形态被点：回到完整气泡/展开态，并重新给一轮停留时间。 */
    private fun undock() {
        if (dockedEdge == 0) return
        Log.i(tag, "BUBBLE_UNDOCK_$dockedEdge")
        dockedEdge = 0
        dimmed = false
        val v = view ?: return
        v.setDocked(false, false)
        v.setDimmed(false)
        bindRows(v)
        v.setPreviewEnabled(snapshot.bubblePreviewActive)
        v.requestLayout()
        v.invalidate()
        // 贴边前是在屏边，展开后气泡要整个回到屏幕里。
        val screen = screenBounds()
        val anchor = BubbleOverlayView.bubbleSizePx(context)
        val margin = dpToPx(EDGE_MARGIN_DP)
        posX = if (posX + anchor / 2 < screen.first / 2) margin else (screen.first - anchor - margin).coerceAtLeast(margin)
        syncWindow()
        rescheduleTimeout()
    }

    private fun onTimeout() {
        timeoutPosted = false
        if (queue.head == null) return
        when (snapshot.bubbleTimeoutActionEffective) {
            BubbleTimeoutAction.DOCK -> {
                Log.i(tag, "BUBBLE_TIMEOUT_dock")
                val v = view ?: return
                val screen = screenBounds()
                val anchor = BubbleOverlayView.bubbleSizePx(context)
                dockedEdge = if (posX + anchor / 2 < screen.first / 2) 1 else 2
                v.setDocked(true, dockedEdge == 2)
                v.setPreviewEnabled(false)
                v.requestLayout()
                v.invalidate()
                syncWindow()
            }

            BubbleTimeoutAction.DISMISS -> {
                Log.i(tag, "BUBBLE_TIMEOUT_dismiss")
                val item = queue.head ?: return
                queue.remove(item.notificationKey)
                showNext()
            }

            else -> {
                Log.i(tag, "BUBBLE_TIMEOUT_dim")
                dimmed = true
                view?.setDimmed(true)
            }
        }
    }

    private fun rescheduleTimeout() {
        cancelTimeout()
        val seconds = snapshot.bubbleTimeoutClamped
        if (seconds <= 0) return
        if (queue.head == null) return
        if (dockedEdge != 0) return
        dimmed = false
        view?.setDimmed(false)
        timeoutPosted = true
        mainHandler.postDelayed(timeoutRunnable, seconds * 1000L)
    }

    private fun cancelTimeout() {
        if (timeoutPosted) {
            mainHandler.removeCallbacks(timeoutRunnable)
            timeoutPosted = false
        }
    }

    // ---------------------------------------------------------------- 工具

    private fun screenBounds(): Pair<Int, Int> {
        val wm = windowManager ?: return 1080 to 2400
        return runCatching {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        }.getOrDefault(1080 to 2400)
    }

    private fun density(): Float = context.resources.displayMetrics.density

    private fun dpToPx(dp: Float): Int = (dp * density()).toInt()

    private companion object {
        const val EDGE_MARGIN_DP = 8f
        const val DEFAULT_Y_RATIO = 0.62f

        /** 气泡/展开胶囊离状态栏至少留出的顶部空间（dp）。 */
        const val MIN_TOP_DP = 48f

        /** 底部给导航条/手势区留出的安全区（dp），避免胶囊压住系统导航。 */
        const val BOTTOM_SAFE_DP = 88f

        /** 建议的 notificationKey 前缀：与系统通知 key（`0|包名|id|tag|uid`）不会撞。 */
        const val SUGGESTION_KEY_PREFIX = "suggestion:"
    }
}