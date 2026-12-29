/*
 * FlymeFreeform — 气泡通知 v5 编排。
 *
 * 一套消息、一个容器、三种形态（对齐已验收的 bubble-flow-demo.html）：
 *  - 消息提示：新通知从锚点下方弹出键形长条，显示时长到点或向内滑后收成贴边把手；
 *  - 贴边把手：只露容器与首个应用图标 1/3，多应用时底部叠影；上下拖记住位置；
 *  - 展开图标组：同一容器右缘固定、下边界不动向上生长，图标原尺寸按百分比间距排列。
 *
 * 点击提示或展开态的应用图标：优先通过 ColorOS 小窗协议打开对应应用，失败走通知
 * contentIntent（带 BAL 选项）全屏兜底，再失败用启动器 Intent 全屏；打开后立即移除该
 * 应用在所有状态中的展示，其余来源收回贴边把手。全部处理完移除全部状态。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.WindowInsets
import android.view.WindowManager
import io.github.mangi.flymefreeform.config.BubblePosition
import io.github.mangi.flymefreeform.config.BubbleV4Settings
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.hook.notify.NotifyPayloadFactory
import io.github.mangi.flymefreeform.hook.notify.notifyIdentityKey
import io.github.mangi.flymefreeform.hook.notify.suggest.Suggestion
import io.github.mangi.flymefreeform.platform.coloros.ColorOsFreeformLauncher
import io.github.mangi.flymefreeform.platform.coloros.FreeformLaunchResult
import kotlin.math.roundToInt

internal class BubbleController(
    private val context: Context,
    private val tag: String,
    private val silenced: () -> Boolean = { false },
    private val onPositionChanged: (BubblePosition) -> Unit = {},
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager: WindowManager? =
        runCatching { context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager }.getOrNull()
    private val payloadFactory = BubblePayloadFactory(context, NotifyPayloadFactory(context))
    private val density: Float = context.resources.displayMetrics.density

    private val queue = BubbleQueue()
    private var snapshot: ModuleSettingsSnapshot = ModuleSettingsSnapshot()
    private var cfg: BubbleV4Settings = snapshot.bubbleV4

    private enum class Mode {
        NONE,
        HINT,
        DOCKING,
        EDGE,
        EXPANDING,
        EXPANDED,
        COLLAPSING,
        HIDING,
    }

    private var mode: Mode = Mode.NONE
    private var activeHintKey: String? = null

    private var dockOnLeft = snapshot.bubbleV4.dockOnLeft
    private var anchorPercent = snapshot.bubbleV4.dockAnchorPercent
    private var edgeDragActive = false
    private var edgeDragBaseY = 0
    private var edgeDragStartAnchor = 0

    private var overlayView: BubbleOverlayView? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var listener: Any? = null

    // ================================================================ 事件入口

    fun attachListener(target: Any?) {
        listener = target
        Log.i(tag, "BUBBLE_V5_LISTENER_" + (target?.javaClass?.name ?: "none"))
    }

    fun applySnapshot(newSnapshot: ModuleSettingsSnapshot) {
        mainHandler.post {
            val oldCfg = snapshot.bubbleV4
            val newCfg = newSnapshot.bubbleV4
            if (newCfg.dockSide != oldCfg.dockSide) dockOnLeft = newCfg.dockOnLeft
            if (newCfg.dockAnchorPercent != oldCfg.dockAnchorPercent) anchorPercent = newCfg.dockAnchorPercent
            val oldPackages = snapshot.bubblePackages
            snapshot = newSnapshot
            cfg = newCfg

            if (silenced() || !newSnapshot.bubbleActive) {
                if (queue.size > 0 || overlayView != null) {
                    Log.i(tag, "BUBBLE_V5_OFF_clear_${queue.size}")
                    clearAllState()
                }
                return@post
            }

            val before = queue.size
            val packagesChanged = oldPackages != newSnapshot.bubblePackages
            if (packagesChanged || before > 0) {
                queue.prune { newSnapshot.acceptsBubble(it.packageName) }
                if (queue.size != before) Log.i(tag, "BUBBLE_V5_PRUNE_${before}_to_${queue.size}")
            }
            if (queue.size == 0) {
                clearAllState()
                return@post
            }
            refreshForConfig(oldCfg, newCfg)
        }
    }

    private fun refreshForConfig(oldCfg: BubbleV4Settings, newCfg: BubbleV4Settings) {
        val sources = sourcesNow()
        if (sources.isEmpty()) {
            clearAllState()
            return
        }
        val oldLeft = oldCfg.dockOnLeft
        val oldIcon = oldCfg.dockIconSizeDp
        val oldSpacing = oldCfg.dockIconSpacingPercent
        val oldDuration = oldCfg.hintDurationSeconds
        when (mode) {
            Mode.HINT -> {
                val active = sources.firstOrNull { it.key == activeHintKey } ?: sources.first()
                if (oldDuration != newCfg.hintDurationSeconds ||
                    oldLeft != newCfg.dockOnLeft ||
                    oldIcon != newCfg.dockIconSizeDp ||
                    oldSpacing != newCfg.dockIconSpacingPercent
                ) {
                    showHintFor(active)
                } else {
                    overlayView?.setSourcesOnly(sources, active.key)
                }
            }

            Mode.EDGE -> {
                if (!newCfg.showDockHandle) {
                    hideOverlay()
                } else {
                    showEdgeFor(sources, pulse = false)
                }
            }

            Mode.EXPANDED -> {
                val screen = screenInfo()
                val m = metricsFor(screen)
                val frame = BubbleOverlayMath.expandedFrame(m, screen, sources)
                if (overlayView != null) {
                    applyWindowBounds(BubbleOverlayMath.windowBounds(frame, screen, density))
                    overlayView?.showExpanded(m, screen, sources)
                }
            }

            Mode.HIDING, Mode.NONE -> {
                if (newCfg.showDockHandle && overlayView == null) showEdgeFor(sources, pulse = false)
            }

            Mode.DOCKING, Mode.EXPANDING, Mode.COLLAPSING -> Unit
        }
    }

    fun onPosted(sbn: StatusBarNotification) {
        val packageName = sbn.packageName ?: return
        if (packageName == context.packageName) return
        if (!payloadFactory.isEligible(sbn)) return
        val item = buildItem(sbn) ?: return
        mainHandler.post {
            if (silenced()) return@post
            if (!snapshot.bubbleActive) return@post
            if (!snapshot.acceptsBubble(packageName)) return@post
            val sourceAlreadyTracked = sourcesNow().any { it.key == item.identityKey }
            queue.add(item)
            Log.i(
                tag,
                "BUBBLE_V5_POST_${queue.size}_$packageName" +
                    (item.payload.title.takeIf { it.isNotEmpty() }?.let { "_" + it.take(24) } ?: ""),
            )
            if (sourceAlreadyTracked && updateTrackedSourceInPlace(item.identityKey)) return@post
            afterIncoming()
        }
    }

    /**
     * 同一来源已在把手/提示里时，新消息只原地刷新内容，不重新播放入场动画，也不从贴边态再次弹回消息提示。
     * 返回 true 表示已消化；false 表示仍按「新来源」走 [afterIncoming]。
     */
    private fun updateTrackedSourceInPlace(sourceKey: String): Boolean {
        if (!cfg.showDockHandle) return false
        return when (mode) {
            Mode.HINT -> {
                if (activeHintKey != sourceKey) return false
                val sources = sourcesNow()
                overlayView?.setSourcesOnly(sources, activeHintKey)
                overlayView?.restartHintProgress()
                Log.i(tag, "BUBBLE_V5_HINT_UPDATE_n${sources.size}")
                true
            }

            Mode.EDGE -> {
                val sources = sourcesNow()
                if (sources.isNotEmpty()) {
                    // 不脉冲、不重播入场，直接原位刷新图标与底部叠影。
                    showEdgeFor(sources, pulse = false)
                    Log.i(tag, "BUBBLE_V5_EDGE_UPDATE_n${sources.size}")
                }
                true
            }

            Mode.EXPANDED -> {
                val sources = sourcesNow()
                if (sources.isNotEmpty()) {
                    val screen = screenInfo()
                    val m = metricsFor(screen)
                    val frame = BubbleOverlayMath.expandedFrame(m, screen, sources)
                    if (overlayView != null) {
                        applyWindowBounds(BubbleOverlayMath.windowBounds(frame, screen, density))
                        overlayView?.showExpanded(m, screen, sources)
                    }
                    Log.i(tag, "BUBBLE_V5_EXPANDED_UPDATE_n${sources.size}")
                }
                true
            }

            // 过渡态不打断动画：落位回调会从队列重新取最新来源，提示也不会重新弹出。
            Mode.DOCKING, Mode.COLLAPSING, Mode.EXPANDING -> true

            Mode.HIDING, Mode.NONE -> false
        }
    }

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
                    autoCancel = false,
                )
            queue.add(item)
            Log.i(tag, "BUBBLE_V5_SUGGEST_${suggestion.id}")
            afterIncoming()
        }
    }

    fun onRemoved(key: String?, reason: Int) {
        if (key == null) return
        if (!BubbleRemovalPolicy.shouldDrop(reason)) return
        mainHandler.post {
            val removed = queue.remove(key) ?: return@post
            Log.i(tag, "BUBBLE_V5_REMOVED_${reason}_${removed.packageName}_${queue.size}")
            afterRemoval(removed.identityKey)
        }
    }

    fun clearSilently() {
        mainHandler.post {
            if (queue.size == 0 && overlayView == null) return@post
            Log.i(tag, "BUBBLE_V5_SILENCED_clear_${queue.size}")
            clearAllState()
        }
    }

    fun onConnected(active: List<StatusBarNotification>) {
        mainHandler.post {
            if (silenced()) return@post
            if (!snapshot.bubbleActive) return@post
            active.forEach { sbn ->
                val packageName = sbn.packageName ?: return@forEach
                if (packageName == context.packageName) return@forEach
                if (!snapshot.acceptsBubble(packageName)) return@forEach
                if (!payloadFactory.isEligible(sbn)) return@forEach
                val item = buildItem(sbn) ?: return@forEach
                queue.add(item)
            }
            if (queue.size > 0) {
                Log.i(tag, "BUBBLE_V5_CONNECTED_n${queue.size}")
                val sources = sourcesNow()
                if (sources.isNotEmpty()) {
                    if (cfg.showDockHandle) showEdgeFor(sources, pulse = false) else hideOverlay()
                }
            }
        }
    }

    fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        clearAllState()
        listener = null
    }

    // ================================================================ 入队 / 移除

    private fun buildItem(sbn: StatusBarNotification): BubbleItem? {
        val packageName = sbn.packageName ?: return null
        return runCatching {
            val flags = sbn.notification?.flags ?: 0
            BubbleItem(
                identityKey = notifyIdentityKey(packageName, sbn.userId),
                packageName = packageName,
                userId = sbn.userId,
                notificationKey = sbn.key ?: (packageName + "|" + sbn.id),
                payload = payloadFactory.build(sbn),
                contentIntent = sbn.notification?.contentIntent,
                autoCancel = (flags and Notification.FLAG_AUTO_CANCEL) != 0,
                actions = extractBubbleActions(sbn.notification),
            )
        }.getOrNull()
    }

    private fun extractBubbleActions(notification: Notification?): List<BubbleAction> =
        notification?.actions?.mapNotNull { action ->
            val label = action.title?.toString()?.trim().orEmpty()
            val pending = action.actionIntent ?: return@mapNotNull null
            if (label.isEmpty()) return@mapNotNull null
            val remote =
                action.remoteInputs?.firstOrNull { it.allowFreeFormInput }?.let { input ->
                    BubbleRemoteInput(
                        resultKey = input.resultKey ?: "",
                        allowFreeFormInput = input.allowFreeFormInput,
                        choices = input.choices?.map { it?.toString().orEmpty() }.orEmpty(),
                    )
                }
            BubbleAction(label = label, pendingIntent = pending, remoteInput = remote?.takeIf { it.resultKey.isNotEmpty() })
        }.orEmpty()

    private fun afterIncoming() {
        val sources = sourcesNow()
        if (sources.isEmpty()) {
            clearAllState()
            return
        }
        // 新消息永远先以消息提示出现（最新来源在前）。
        showHintFor(sources.first())
    }

    private fun afterRemoval(sourceKey: String) {
        val sources = sourcesNow()
        if (sources.isEmpty()) {
            Log.i(tag, "BUBBLE_V5_EMPTY_REMOVE_$sourceKey")
            if (overlayView != null && mode != Mode.NONE) {
                hideOverlay(fade = true)
            } else {
                clearAllState()
            }
            return
        }
        when (mode) {
            Mode.HINT -> {
                val active = activeHintKey
                if (active != null && sources.any { it.key == active }) {
                    overlayView?.setSourcesOnly(sources, active)
                } else {
                    val screen = screenInfo()
                    val m = metricsFor(screen)
                    activeHintKey = null
                    mode = Mode.DOCKING
                    overlayView?.dockFromHint(m, screen, sources, pulse = false)
                    Log.i(tag, "BUBBLE_V5_HINT_SOURCE_GONE_DOCK")
                }
            }

            Mode.EDGE -> {
                if (!cfg.showDockHandle) hideOverlay() else showEdgeFor(sources, pulse = false)
            }

            Mode.EXPANDED -> {
                val screen = screenInfo()
                val m = metricsFor(screen)
                val frame = BubbleOverlayMath.expandedFrame(m, screen, sources)
                if (!cfg.showDockHandle) {
                    hideOverlay(fade = true)
                } else if (overlayView != null) {
                    applyWindowBounds(BubbleOverlayMath.windowBounds(frame, screen, density))
                    overlayView?.showExpanded(m, screen, sources)
                }
            }

            Mode.EXPANDING, Mode.DOCKING, Mode.COLLAPSING -> {
                overlayView?.cancelAllAnimations()
                showEdgeFor(sources, pulse = false)
            }

            Mode.NONE -> {
                if (cfg.showDockHandle) showEdgeFor(sources, pulse = false)
            }

            Mode.HIDING -> Unit
        }
    }

    private fun clearAllState() {
        queue.clear()
        mode = Mode.NONE
        activeHintKey = null
        edgeDragActive = false
        removeOverlay()
    }

    private fun sourcesNow(): List<BubbleSource> = groupBubbleSources(queue.snapshot())

    // ================================================================ 形态切换

    private fun showHintFor(source: BubbleSource) {
        val sources = sourcesNow()
        if (sources.none { it.key == source.key }) return
        val screen = screenInfo()
        val m = metricsFor(screen)
        val view = ensureOverlay() ?: return
        activeHintKey = source.key
        mode = Mode.HINT
        edgeDragActive = false
        val bar = BubbleOverlayMath.barFrame(m, screen, source.key)
        val start = BubbleOverlayMath.hintEnterStartFrame(m, screen, source.key)
        val bounds =
            BubbleOverlayMath.unionBounds(
                BubbleOverlayMath.windowBounds(bar, screen, density),
                BubbleOverlayMath.windowBounds(start, screen, density),
            )
        applyWindowBounds(bounds, force = true)
        view.setViewport(overlayParams?.x ?: 0, overlayParams?.y ?: 0)
        view.enterHint(m, screen, sources, source.key, cfg.hintDurationSeconds * 1000L)
        Log.i(tag, "BUBBLE_V5_HINT_OPEN_${source.packageName}_${source.count}")
    }

    private fun dockHint(pulse: Boolean) {
        if (mode != Mode.HINT) return
        val sources = sourcesNow()
        val view = overlayView
        if (sources.isEmpty() || view == null) {
            clearAllState()
            return
        }
        val screen = screenInfo()
        val m = metricsFor(screen)
        activeHintKey = null
        mode = Mode.DOCKING
        view.dockFromHint(m, screen, sources, pulse)
        Log.i(tag, "BUBBLE_V5_DOCK_START_n${sources.size}")
    }

    private fun showEdgeFor(sources: List<BubbleSource>, pulse: Boolean) {
        if (sources.isEmpty()) {
            clearAllState()
            return
        }
        if (!cfg.showDockHandle) {
            hideOverlay()
            return
        }
        val screen = screenInfo()
        val m = metricsFor(screen)
        val view = ensureOverlay() ?: return
        val frame = BubbleOverlayMath.edgeFrame(m, screen, sources)
        activeHintKey = null
        mode = Mode.EDGE
        edgeDragActive = false
        applyWindowBounds(BubbleOverlayMath.windowBounds(frame, screen, density))
        view.setViewport(overlayParams?.x ?: 0, overlayParams?.y ?: 0)
        view.showEdge(m, screen, sources, pulse)
    }

    private fun expandEdge() {
        if (mode != Mode.EDGE) return
        val sources = sourcesNow()
        if (sources.isEmpty()) {
            clearAllState()
            return
        }
        val screen = screenInfo()
        val m = metricsFor(screen)
        val view = ensureOverlay() ?: return
        val target = BubbleOverlayMath.expandedFrame(m, screen, sources)
        activeHintKey = null
        mode = Mode.EXPANDING
        // 先把窗口扩到展开后的包围盒；View 内部仍按屏幕坐标绘制，旧把手不会跳位。
        applyWindowBounds(BubbleOverlayMath.windowBounds(target, screen, density))
        view.setViewport(overlayParams?.x ?: 0, overlayParams?.y ?: 0)
        view.startExpand(m, screen, sources)
        Log.i(tag, "BUBBLE_V5_EXPAND_n${sources.size}_spacing${cfg.dockIconSpacingPercent}")
    }

    private fun collapseExpanded(pulse: Boolean) {
        if (mode != Mode.EXPANDED) return
        val sources = sourcesNow()
        val view = overlayView
        if (sources.isEmpty() || view == null) {
            clearAllState()
            return
        }
        if (!cfg.showDockHandle) {
            hideOverlay(fade = true)
            return
        }
        val screen = screenInfo()
        val m = metricsFor(screen)
        mode = Mode.COLLAPSING
        view.collapseToEdge(m, screen, sources, pulse)
        Log.i(tag, "BUBBLE_V5_COLLAPSE_n${sources.size}")
    }

    private fun settleDock(pulse: Boolean) {
        val sources = sourcesNow()
        if (sources.isEmpty()) {
            hideOverlay(fade = true)
            return
        }
        if (!cfg.showDockHandle) {
            // 把手隐藏：停到贴边几何后立即移除窗口，来源仍留在队列里等新消息提示。
            hideOverlay()
            return
        }
        showEdgeFor(sources, pulse)
        Log.i(tag, "BUBBLE_V5_EDGE_READY_n${sources.size}")
    }

    private fun hideOverlay(fade: Boolean = false) {
        activeHintKey = null
        edgeDragActive = false
        val view = overlayView
        if (fade && view != null && mode != Mode.NONE && mode != Mode.HIDING) {
            mode = Mode.HIDING
            view.fadeOutAndHide()
        } else {
            mode = Mode.NONE
            removeOverlay()
        }
    }

    // ================================================================ 打开应用并移除对应状态

    private fun onHintTap() {
        if (mode != Mode.HINT) return
        val key = activeHintKey ?: return
        haptic()
        handleSource(key, "HINT_TAP")
    }

    private fun onIconTap(key: String) {
        if (mode != Mode.EXPANDED) return
        haptic()
        handleSource(key, "ICON_TAP")
    }

    private fun handleSource(key: String, reason: String) {
        val source = sourcesNow().firstOrNull { it.key == key } ?: return
        val item = source.latest
        if (item.action != null) {
            runCatching { item.action() }
                .onFailure { Log.w(tag, "BUBBLE_SUGGEST_ACTION_FAIL_${item.suggestionId}", it) }
            Log.i(tag, "BUBBLE_SUGGEST_RUN_${item.suggestionId}")
            queue.remove(item.notificationKey)
        } else {
            launchSource(source)
            queue.prune { it.identityKey != key }
        }
        Log.i(tag, "BUBBLE_V5_HANDLE_${reason}_${source.packageName}_remaining_${queue.size}")
        afterSourceHandled()
    }

    private fun launchSource(source: BubbleSource): Boolean {
        val pkg = source.packageName
        val launchIntent = runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
        if (launchIntent != null) {
            val result =
                runCatching { ColorOsFreeformLauncher(context).launchIntent(launchIntent, freeform = true) }
                    .getOrNull()
            if (result is FreeformLaunchResult.Started) {
                Log.i(tag, "BUBBLE_V5_OPEN_FREEFORM_$pkg")
                return true
            }
            if (result is FreeformLaunchResult.Failed) {
                Log.w(tag, "BUBBLE_V5_FREEFORM_FAIL_${pkg}_${result.diagnosticCode}", result.cause)
            }
        }
        // 兜底 1：通知 contentIntent（带 BAL 选项，全屏打开具体会话）。
        val sent =
            source.latest.contentIntent?.let { pending ->
                runCatching {
                    pending.send(context, 0, null, null, null, null, bubbleSendOptions())
                    true
                }.getOrDefault(false)
            } ?: false
        if (sent) {
            Log.i(tag, "BUBBLE_V5_OPEN_FULL_$pkg")
            return true
        }
        // 兜底 2：普通全屏启动。
        if (launchIntent != null) {
            val ok =
                runCatching {
                    context.startActivity(Intent(launchIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
            if (ok) {
                Log.i(tag, "BUBBLE_V5_OPEN_PLAIN_$pkg")
                return true
            }
        }
        Log.w(tag, "BUBBLE_V5_OPEN_FAIL_$pkg")
        return false
    }

    private fun afterSourceHandled() {
        val sources = sourcesNow()
        val view = overlayView
        if (sources.isEmpty()) {
            Log.i(tag, "BUBBLE_V5_ALL_HANDLED")
            if (view != null && mode != Mode.NONE) hideOverlay(fade = true) else clearAllState()
            return
        }
        if (!cfg.showDockHandle) {
            hideOverlay(fade = true)
            return
        }
        val screen = screenInfo()
        val m = metricsFor(screen)
        when (mode) {
            Mode.HINT -> {
                activeHintKey = null
                mode = Mode.DOCKING
                view?.dockFromHint(m, screen, sources, pulse = true)
            }

            Mode.EXPANDED -> {
                activeHintKey = null
                mode = Mode.COLLAPSING
                view?.collapseToEdge(m, screen, sources, pulse = true)
            }

            Mode.EDGE -> {
                showEdgeFor(sources, pulse = true)
            }

            Mode.DOCKING, Mode.EXPANDING, Mode.COLLAPSING, Mode.HIDING, Mode.NONE -> {
                view?.cancelAllAnimations()
                showEdgeFor(sources, pulse = true)
            }
        }
    }

    // ================================================================ 窗口

    private fun screenInfo(): BubbleScreen {
        val wm = windowManager
        var width = 1080
        var height = 2400
        var statusInset = 0
        var navInset = 0
        if (wm != null) {
            runCatching {
                val metrics = wm.currentWindowMetrics
                val bounds = metrics.bounds
                if (bounds.width() > 0 && bounds.height() > 0) {
                    width = bounds.width()
                    height = bounds.height()
                }
                val insets = metrics.windowInsets
                statusInset = insets.getInsets(WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()).top
                navInset = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            }.onFailure { Log.w(tag, "BUBBLE_V5_METRICS_FAIL", it) }
        }
        val res = context.resources
        val statusFallback = dimenPx("status_bar_height", 28f, res)
        val navFallback = dimenPx("navigation_bar_height", 24f, res)
        val status = if (statusInset > 0) statusInset.toFloat() else statusFallback
        val nav = if (navInset > 0) navInset.toFloat() else navFallback
        return BubbleScreen(
            width = width,
            height = height,
            safeTop = status + 6f * density,
            safeBottom = nav + 8f * density,
        )
    }

    private fun metricsFor(screen: BubbleScreen): BubbleMetrics =
        BubbleOverlayMath.metrics(
            density = density,
            iconSizeDp = cfg.dockIconSizeDp,
            spacingPercent = cfg.dockIconSpacingPercent,
            screen = screen,
            anchorPercent = anchorPercent,
            onLeft = dockOnLeft,
            motion = cfg.motion,
        )

    private fun dimenPx(name: String, fallbackDp: Float, res: Resources): Float {
        val id = runCatching { res.getIdentifier(name, "dimen", "android") }.getOrDefault(0)
        val px = if (id != 0) runCatching { res.getDimensionPixelSize(id) }.getOrDefault(-1) else -1
        return if (px > 0) px.toFloat() else fallbackDp * density
    }

    private fun makeParams(width: Int, height: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

    private fun ensureOverlay(): BubbleOverlayView? {
        overlayView?.let { return it }
        val wm = windowManager ?: return null
        val created = BubbleOverlayView(context, viewHost)
        val lp = makeParams(1, 1)
        val added = runCatching { wm.addView(created, lp) }
        if (added.isFailure) {
            Log.w(tag, "BUBBLE_V5_ADD_FAIL", added.exceptionOrNull())
            return null
        }
        overlayView = created
        overlayParams = lp
        return created
    }

    private fun applyWindowBounds(bounds: Rect, force: Boolean = false) {
        val wm = windowManager ?: return
        val v = overlayView ?: return
        val lp = overlayParams ?: return
        val w = bounds.width().coerceAtLeast(1)
        val h = bounds.height().coerceAtLeast(1)
        val x = bounds.left
        val y = bounds.top
        if (!force && lp.width == w && lp.height == h && lp.x == x && lp.y == y) return
        lp.width = w
        lp.height = h
        lp.x = x
        lp.y = y
        runCatching { wm.updateViewLayout(v, lp) }
            .onFailure { Log.w(tag, "BUBBLE_V5_LAYOUT_FAIL", it) }
        v.setViewport(x, y)
    }

    private fun removeOverlay() {
        val v = overlayView ?: return
        v.cancelAllAnimations()
        runCatching { windowManager?.removeView(v) }
        overlayView = null
        overlayParams = null
    }

    // ================================================================ 位置记忆

    private fun usableHeightPx(): Float {
        val screen = screenInfo()
        return (screen.height - screen.safeTop - screen.safeBottom).coerceAtLeast(1f)
    }

    private fun savePosition() {
        val position =
            BubblePosition(
                dockSide = if (dockOnLeft) BubbleV4Settings.SIDE_LEFT else BubbleV4Settings.SIDE_RIGHT,
                stackYPercent = cfg.stackYPercent,
                dockAnchorPercent = anchorPercent,
            ).normalized()
        Log.i(tag, "BUBBLE_V5_POSITION_SAVE_${position.dockSide}_${position.dockAnchorPercent}")
        runCatching { onPositionChanged(position) }
            .onFailure { Log.w(tag, "BUBBLE_V5_POSITION_CALLBACK_FAIL", it) }
    }

    private fun haptic() {
        if (!cfg.haptic) return
        val v = overlayView ?: return
        runCatching { v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    }

    // ================================================================ View 回调

    private val viewHost =
        object : BubbleOverlayView.Host {
            override fun onHintEnterEnd() {
                if (mode != Mode.HINT) return
                val key = activeHintKey ?: return
                val screen = screenInfo()
                val m = metricsFor(screen)
                val bar = BubbleOverlayMath.barFrame(m, screen, key)
                applyWindowBounds(BubbleOverlayMath.windowBounds(bar, screen, density))
                overlayView?.setViewport(overlayParams?.x ?: 0, overlayParams?.y ?: 0)
            }

            override fun onHintTimeout() {
                dockHint(pulse = false)
            }

            override fun onHintTap() {
                this@BubbleController.onHintTap()
            }

            override fun onHintSwipeDock() {
                dockHint(pulse = true)
            }

            override fun onHintDragCancel() {
                if (mode != Mode.HINT) return
                overlayView?.restartHintProgress()
            }

            override fun onEdgeTap() {
                if (mode != Mode.EDGE) return
                haptic()
                expandEdge()
            }

            override fun onEdgeDragBy(dy: Float) {
                if (mode != Mode.EDGE) return
                val screen = screenInfo()
                val lp = overlayParams ?: return
                if (!edgeDragActive) {
                    edgeDragActive = true
                    edgeDragBaseY = lp.y
                    edgeDragStartAnchor = anchorPercent
                }
                val maxY = (screen.height - lp.height).coerceAtLeast(0)
                val ny = (edgeDragBaseY + dy).roundToInt().coerceIn(0, maxY)
                if (ny == lp.y) return
                lp.y = ny
                // 只移动窗口本身：保持 View 的 origin 不变，画面就跟着窗口一起走，
                // 松手后再由 showEdgeFor 按新锚点重算几何与 origin。
                runCatching { windowManager?.updateViewLayout(overlayView, lp) }
                    .onFailure { Log.w(tag, "BUBBLE_V5_DRAG_LAYOUT_FAIL", it) }
            }

            override fun onEdgeDragEnd(dy: Float) {
                if (mode != Mode.EDGE) return
                if (!edgeDragActive) {
                    edgeDragStartAnchor = anchorPercent
                    edgeDragActive = false
                }
                val raw = edgeDragStartAnchor + dy / usableHeightPx() * 100f
                anchorPercent =
                    raw.roundToInt().coerceIn(
                        BubbleV4Settings.MIN_DOCK_ANCHOR_PERCENT,
                        BubbleV4Settings.MAX_DOCK_ANCHOR_PERCENT,
                    )
                edgeDragActive = false
                val sources = sourcesNow()
                if (sources.isNotEmpty()) showEdgeFor(sources, pulse = false)
                savePosition()
                Log.i(tag, "BUBBLE_V5_EDGE_DRAG_END_$anchorPercent")
            }

            override fun onEdgeDragCancel() {
                if (mode != Mode.EDGE) return
                edgeDragActive = false
                val sources = sourcesNow()
                if (sources.isNotEmpty()) showEdgeFor(sources, pulse = false)
            }

            override fun onIconTap(key: String) {
                this@BubbleController.onIconTap(key)
            }

            override fun onExpandedTapEmpty() {
                collapseExpanded(pulse = false)
            }

            override fun onExpandedCollapseSwipe() {
                collapseExpanded(pulse = false)
            }

            override fun onDockAnimEnd(pulse: Boolean) {
                if (mode != Mode.DOCKING) return
                settleDock(pulse)
            }

            override fun onExpandAnimEnd() {
                if (mode != Mode.EXPANDING) return
                mode = Mode.EXPANDED
                Log.i(tag, "BUBBLE_V5_EXPANDED")
            }

            override fun onCollapseAnimEnd(pulse: Boolean) {
                if (mode != Mode.COLLAPSING) return
                settleDock(pulse)
            }

            override fun onHideAnimEnd() {
                removeOverlay()
                if (mode == Mode.HIDING || mode == Mode.NONE) mode = Mode.NONE
                activeHintKey = null
                Log.i(tag, "BUBBLE_V5_OVERLAY_HIDDEN")
            }
        }

    private companion object {
        const val SUGGESTION_KEY_PREFIX = "suggestion:"
    }
}