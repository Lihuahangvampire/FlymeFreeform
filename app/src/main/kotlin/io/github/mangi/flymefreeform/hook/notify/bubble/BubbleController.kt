/*
 * FlymeFreeform — 通知域：气泡的窗口与生命周期（P3-C5）。
 *
 * 输入是「通知来了 / 通知没了 / 监听连上了 / 设置变了」四类事件，输出是屏幕上最多一颗圆。
 * 窗口用 TYPE_APPLICATION_OVERLAY：气泡要能被拖到任意位置，挂在 SystemUI 现有容器里
 * 只能在自己的窗口内移动（滚动通知那条路线就是这么做的，够用但不适合拖动）。
 *
 * 一条硬约束：SystemUI 崩了整个手机会黑屏重来，所以这里所有窗口操作都 runCatching，
 * 拿不到 WindowManager / 添加被拒时只打日志并退化成「不显示气泡」，绝不往上抛。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.app.PendingIntent
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.hook.notify.NotifyPayloadFactory
import io.github.mangi.flymefreeform.hook.notify.notifyIdentityKey

internal class BubbleController(
    private val context: Context,
    private val tag: String,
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

    /** 屏幕上这一颗对应的条目；队列里其余的同应用条目只贡献角标数字。 */
    private var current: BubbleItem? = null

    /** 当前坐标（屏幕像素，窗口左上角）；旋转或设置变化后仍按它恢复。 */
    private var posX = Int.MIN_VALUE
    private var posY = Int.MIN_VALUE

    private var dimmed = false
    private var timeoutPosted = false

    private val timeoutRunnable = Runnable { onTimeout() }

    // ---------------------------------------------------------------- 事件入口

    /** 设置快照变化：关掉功能立刻收掉，白名单收缩时把队列里不该留的剪掉。 */
    fun applySnapshot(newSnapshot: ModuleSettingsSnapshot) {
        snapshot = newSnapshot
        mainHandler.post {
            if (!newSnapshot.bubbleActive) {
                if (queue.size > 0 || current != null) {
                    Log.i(tag, "BUBBLE_OFF_clear_${queue.size}")
                    queue.clear()
                    dismissWindow()
                }
                return@post
            }
            val before = queue.size
            queue.prune { newSnapshot.acceptsBubble(it.packageName) }
            if (queue.size != before) Log.i(tag, "BUBBLE_PRUNE_${before}_to_${queue.size}")
            if (current != null && !newSnapshot.acceptsBubble(current?.packageName)) {
                showNext()
                return@post
            }
            view?.let { v -> current?.let { v.bind(it.payload, badgeFor(it)) } }
            rescheduleTimeout()
        }
    }

    /**
     * 新通知。调用方已经在 hook 线程判过「这条通知是否合格」，这里只做气泡自己的一层兜底：
     * 白名单、常驻/组摘要排除、自身应用（模块自己的提示不该冒气泡）。
     */
    fun onPosted(sbn: StatusBarNotification) {
        val packageName = sbn.packageName ?: return
        if (packageName == context.packageName) return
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

    /** 通知被移除：只有「用户主动清除」才收气泡，应用自己 cancel 不算。 */
    fun onRemoved(key: String?, reason: Int) {
        if (key == null) return
        if (!BubbleRemovalPolicy.shouldDrop(reason)) return
        mainHandler.post {
            val removedHead = current?.notificationKey == key
            queue.remove(key)
            if (removedHead) {
                Log.i(tag, "BUBBLE_REMOVED_${reason}_next_${queue.size}")
                showNext()
            } else {
                refreshBadgeOnly()
            }
        }
    }

    /** 监听刚连上：先把已存在的那批补进队列，否则重启后第一条通知之前气泡是空的。 */
    fun onConnected(active: List<StatusBarNotification>) {
        mainHandler.post {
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
            if (queue.size > 0 && current == null) showNext() else refreshBadgeOnly()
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
        val next = queue.head
        if (next == null) {
            current = null
            dismissWindow()
            return
        }
        current = next
        dimmed = false
        ensureWindow(next)
        rescheduleTimeout()
    }

    private fun ensureWindow(item: BubbleItem) {
        val wm = windowManager ?: run {
            Log.w(tag, "BUBBLE_NO_WM")
            return
        }
        val screen = screenBounds()
        val size = BubbleOverlayView.windowSizePx(context)
        val bubbleView =
            BubbleOverlayView(
                context,
                object : BubbleOverlayView.Host {
                    override fun onDragBy(dx: Int, dy: Int) = moveWindow(posX + dx, posY + dy)
                    override fun onDragSettled() = snapToEdge()
                    override fun onTap() = openCurrent()
                    override fun onSwipeAway() = swipeAwayCurrent()
                },
            )
        bubbleView.bind(item.payload, badgeFor(item))

        if (view == null) {
            val lp =
                WindowManager.LayoutParams(
                    size,
                    size,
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
            if (posX == Int.MIN_VALUE || posY == Int.MIN_VALUE) {
                // 默认落在右侧中部偏下：单手能拖到，又压不住底部导航条。
                posX = screen.first - size - (EDGE_MARGIN_DP * density()).toInt()
                posY = (screen.second * DEFAULT_Y_RATIO).toInt()
            }
            posX = posX.coerceIn(0, (screen.first - size).coerceAtLeast(0))
            posY = posY.coerceIn(0, (screen.second - size).coerceAtLeast(0))
            lp.x = posX
            lp.y = posY
            val added = runCatching { wm.addView(bubbleView, lp) }
            if (added.isFailure) {
                Log.w(tag, "BUBBLE_ADD_FAIL", added.exceptionOrNull())
                return
            }
            view = bubbleView
            params = lp
            Log.i(tag, "BUBBLE_SHOW_${item.packageName}_${posX}_${posY}")
        } else {
            // 已经有窗口：换内容即可，不动坐标，避免每来一条通知都跳位置。
            view?.bind(item.payload, badgeFor(item))
        }
    }

    private fun moveWindow(x: Int, y: Int) {
        val v = view ?: return
        val lp = params ?: return
        val screen = screenBounds()
        val size = v.windowSize
        posX = x.coerceIn(0, (screen.first - size).coerceAtLeast(0))
        posY = y.coerceIn(0, (screen.second - size).coerceAtLeast(0))
        lp.x = posX
        lp.y = posY
        runCatching { windowManager?.updateViewLayout(v, lp) }
    }

    /** 松手吸边：左右各半个屏幕算近哪边。 */
    private fun snapToEdge() {
        val v = view ?: return
        val screen = screenBounds()
        val size = v.windowSize
        val aligned = if (posX + size / 2 < screen.first / 2) 0 else (screen.first - size)
        moveWindow(aligned, posY)
    }

    private fun dismissWindow() {
        cancelTimeout()
        val v = view ?: return
        runCatching { windowManager?.removeView(v) }
        view = null
        params = null
        dimmed = false
    }

    private fun refreshBadgeOnly() {
        val item = current ?: return
        view?.updateBadge(badgeFor(item))
    }

    /** 角标 = 队列里同包名的条数（含队首自己），1 条时不画角标。 */
    private fun badgeFor(item: BubbleItem): Int =
        queue.snapshot().count { it.packageName == item.packageName }

    // ---------------------------------------------------------------- 动作

    private fun openCurrent() {
        val item = current ?: return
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
        // 点过就收：系统会随后发一条 REASON_CLICK 的移除，这里主动收能立刻让出屏幕。
        queue.remove(item.notificationKey)
        showNext()
    }

    private fun swipeAwayCurrent() {
        val item = current ?: return
        Log.i(tag, "BUBBLE_SWIPE_${item.packageName}")
        queue.remove(item.notificationKey)
        showNext()
    }

    private fun onTimeout() {
        timeoutPosted = false
        if (current == null) return
        if (snapshot.bubbleDismissOnTimeout) {
            Log.i(tag, "BUBBLE_TIMEOUT_dismiss")
            val item = current ?: return
            queue.remove(item.notificationKey)
            showNext()
        } else {
            Log.i(tag, "BUBBLE_TIMEOUT_dim")
            dimmed = true
            view?.setDimmed(true)
        }
    }

    private fun rescheduleTimeout() {
        cancelTimeout()
        val seconds = snapshot.bubbleTimeoutClamped
        if (seconds <= 0) return
        if (current == null) return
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

    private companion object {
        const val EDGE_MARGIN_DP = 8f
        const val DEFAULT_Y_RATIO = 0.62f
    }
}
