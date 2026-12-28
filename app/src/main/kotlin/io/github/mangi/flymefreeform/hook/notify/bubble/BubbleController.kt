/*
 * FlymeFreeform — 气泡通知 v4 编排（消息气泡 / 贴边把手与重叠图标组 / 对话消息态 / 全量消息态）。
 *
 * 数据：全局扁平队列 [BubbleQueue] 保留「最新在前」顺序；按来源 [BubbleSource] 聚合；
 * 每个来源独立维护 phase（BUBBLE 气泡 / DOCK 贴边）；另有两个不改变 phase 的覆盖层状态：
 *  - dockExpanded：贴边把手展开成全屏舞台里的重叠图标组；
 *  - panelSource + panelMode：对话消息态 / 全量消息态（来源必须处于气泡态）。
 *
 * 窗口：空闲态最多两个紧凑悬浮窗（BubbleStackView + BubbleDockView），只覆盖自身区域；
 * 进入全屏舞台时移除这两个小窗，关闭后再重建，避免全屏常驻窗拦截所有触摸。
 *
 * 所有窗口操作保持 runCatching，绝不把异常抛回 SystemUI 主线程。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import io.github.mangi.flymefreeform.config.BubblePosition
import io.github.mangi.flymefreeform.config.BubbleV4Settings
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.hook.notify.NotifyPayloadFactory
import io.github.mangi.flymefreeform.hook.notify.notifyIdentityKey
import io.github.mangi.flymefreeform.hook.notify.suggest.Suggestion
import java.lang.reflect.Method
import kotlin.math.roundToInt

internal class BubbleController(
    private val context: Context,
    private val tag: String,
    /**
     * 「此刻该不该保持全静默」（游戏模式 + 配置的合流）。所有通知入口都先过这一关。
     */
    private val silenced: () -> Boolean = { false },
    /** 拖动松手/换边后广播给模块 App 落盘的位置记忆（Hook 进程对 RemotePreferences 只读）。 */
    private val onPositionChanged: (BubblePosition) -> Unit = {},
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager: WindowManager? =
        runCatching { context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager }.getOrNull()
    private val payloadFactory = BubblePayloadFactory(context, NotifyPayloadFactory(context))
    private val painter = BubblePainter(context)

    private val queue = BubbleQueue()
    private var snapshot: ModuleSettingsSnapshot = ModuleSettingsSnapshot()
    private var cfg: BubbleV4Settings = snapshot.bubbleV4

    // ---------------------------------------------------------------- 四态状态

    private val phases = HashMap<String, BubbleSourcePhase>()
    private var globalDockExpanded = false
    private var panelSourceKey: String? = null
    private var panelMode: BubbleStageMode? = null
    private var pendingNewKey: String? = null
    private var dialogueScrollIndex = 0
    private var dialogueHeld = false
    private var replyItemKey: String? = null
    private var imeInsetPx = 0
    private var dockMorphStyle: String? = null
    private var dockMorphCenterY = 0f
    private var dockMorphStartMs = -1L
    private var lastDockTop = -1f
    private var lastDockHandleH = 0f

    private var breatheKey: String? = null
    private var breatheStartMs = -1L

    /** 拖动中的本地位置（session 级）：默认取快照值，仅在快照值本身变化时重置。 */
    private var dockOnLeft = snapshot.bubbleV4.dockOnLeft
    private var stackYPercent = snapshot.bubbleV4.stackYPercent
    private var dockAnchorPercent = snapshot.bubbleV4.dockAnchorPercent
    private var dragStartStackY = stackYPercent
    private var dragStartAnchor = dockAnchorPercent
    private var dragUsablePx = 1f

    // ---------------------------------------------------------------- 窗口

    private var stackView: BubbleStackView? = null
    private var stackParams: WindowManager.LayoutParams? = null
    private var dockView: BubbleDockView? = null
    private var dockParams: WindowManager.LayoutParams? = null
    private var stageView: BubbleStageView? = null
    private var stageParams: WindowManager.LayoutParams? = null
    private var replyWindow: BubbleReplyWindow? = null

    // ---------------------------------------------------------------- 通知监听（左滑清除系统通知用）

    private var listener: Any? = null

    // ---------------------------------------------------------------- 计时器

    private val autoDockRunnable = Runnable { autoDockNow() }
    private val panelAutoRunnable = Runnable { autoCollapsePanel() }
    private val dialogueTickRunnable = Runnable { advanceDialogueTick() }
    private val dialogueResumeRunnable =
        Runnable {
            if (panelMode == BubbleStageMode.DIALOGUE && !dialogueHeld) {
                scheduleDialogueTick(cfg.dialogueScrollIntervalMs.toLong())
            }
        }

    // ================================================================ 事件入口

    fun attachListener(target: Any?) {
        listener = target
        Log.i(tag, "BUBBLE_V4_LISTENER_" + (target?.javaClass?.name ?: "none"))
    }

    /** 设置快照变化：关功能立刻收；白名单收缩剪枝；外观/行为变化即时重绘。 */
    fun applySnapshot(newSnapshot: ModuleSettingsSnapshot) {
        mainHandler.post {
            val oldCfg = snapshot.bubbleV4
            val newCfg = newSnapshot.bubbleV4
            if (newCfg.dockSide != oldCfg.dockSide) dockOnLeft = newCfg.dockOnLeft
            if (newCfg.stackYPercent != oldCfg.stackYPercent) stackYPercent = newCfg.stackYPercent
            if (newCfg.dockAnchorPercent != oldCfg.dockAnchorPercent) dockAnchorPercent = newCfg.dockAnchorPercent
            val oldPackages = snapshot.bubblePackages
            snapshot = newSnapshot
            cfg = newCfg

            if (silenced() || !newSnapshot.bubbleActive) {
                if (queue.size > 0 || hasAnyWindow()) {
                    Log.i(tag, "BUBBLE_V4_OFF_clear_${queue.size}")
                    clearAllState()
                }
                return@post
            }

            val before = queue.size
            val packagesChanged = oldPackages != newSnapshot.bubblePackages
            if (packagesChanged || before > 0) {
                queue.prune { newSnapshot.acceptsBubble(it.packageName) }
                if (queue.size != before) Log.i(tag, "BUBBLE_V4_PRUNE_${before}_to_${queue.size}")
            }
            if (queue.size == 0) {
                cancelTimers()
                dismissAllWindows()
                resetTransientState()
                return@post
            }
            cleanupPhases(sourcesNow())
            ensurePanelValid()
            if (panelMode == BubbleStageMode.DIALOGUE) clampDialogueScroll()
            renderAll()
            rescheduleTimers()
        }
    }

    private fun clampDialogueScroll() {
        val count = sourcesNow().firstOrNull { it.key == panelSourceKey }?.items?.size ?: 0
        dialogueScrollIndex = BubbleV41Math.clampDialogueScrollIndex(dialogueScrollIndex, count, cfg.dialogueVisibleRows)
    }

    /** 新通知。白名单、常备/组摘要排除、自身应用都在这层兜底。 */
    fun onPosted(sbn: StatusBarNotification) {
        val packageName = sbn.packageName ?: return
        if (packageName == context.packageName) return
        if (!payloadFactory.isEligible(sbn)) return
        val item = buildItem(sbn) ?: return
        mainHandler.post {
            if (silenced()) return@post
            if (!snapshot.bubbleActive) return@post
            if (!snapshot.acceptsBubble(packageName)) return@post
            enqueueItem(item)
            Log.i(
                tag,
                "BUBBLE_V4_POST_${queue.size}_$packageName" +
                    (item.payload.title.takeIf { it.isNotEmpty() }?.let { "_" + it.take(24) } ?: ""),
            )
            afterIncoming()
        }
    }

    /** 即时建议：与通知同队，靠 suggestionId 去重。 */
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
            enqueueItem(item)
            Log.i(tag, "BUBBLE_SUGGEST_${suggestion.id}")
            afterIncoming()
        }
    }

    /** 通知被系统移除：只认用户主动清除；应用自己 cancel 不算。 */
    fun onRemoved(key: String?, reason: Int) {
        if (key == null) return
        if (!BubbleRemovalPolicy.shouldDrop(reason)) return
        mainHandler.post {
            val removed = queue.remove(key) ?: return@post
            Log.i(tag, "BUBBLE_V4_REMOVED_${reason}_${removed.packageName}_${queue.size}")
            afterRemoval(removed.identityKey, "REMOVED")
        }
    }

    /** 进入全静默（游戏模式）：只收不记，通知栏里还在。 */
    fun clearSilently() {
        mainHandler.post {
            if (queue.size == 0 && !hasAnyWindow()) return@post
            Log.i(tag, "BUBBLE_V4_SILENCED_clear_${queue.size}")
            clearAllState()
        }
    }

    /** 监听刚连上：把已存在的通知补进队列。 */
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
                enqueueItem(item, incoming = false)
            }
            if (queue.size > 0) {
                Log.i(tag, "BUBBLE_V4_CONNECTED_n${queue.size}")
                cleanupPhases(sourcesNow())
                ensurePanelValid()
                renderAll()
                scheduleAutoDock()
            }
        }
    }

    /** 进程退出前收干净。 */
    fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { closeReplyState(render = false) }
        replyWindow?.release()
        replyWindow = null
        runCatching { dismissAllWindows() }
        queue.clear()
        phases.clear()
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

    /** 从通知自带 actions 提取操作条与 RemoteInput 元数据；不支持的字段一律跳过。 */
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

    private fun enqueueItem(item: BubbleItem, incoming: Boolean = true) {
        val key = item.identityKey
        val before = sourcesNow()
        val existed = before.any { it.key == key }
        val wasDock = existed && phaseOf(key) == BubbleSourcePhase.DOCK
        queue.add(item)
        when {
            !existed -> {
                phases[key] = BubbleSourcePhase.BUBBLE
            }

            wasDock -> {
                if (cfg.dockNewBehavior == BubbleV4Settings.NEW_BEHAVIOR_BREATHE) {
                    // 保持贴边，把手/图标组呼吸 3 轮 + 角标自然 +1。
                    phases[key] = BubbleSourcePhase.DOCK
                    if (incoming) {
                        breatheKey = key
                        breatheStartMs = SystemClock.uptimeMillis()
                    }
                } else {
                    // 该来源弹出为气泡，其余贴边来源保持不动。
                    phases[key] = BubbleSourcePhase.BUBBLE
                    if (globalDockExpanded) globalDockExpanded = false
                }
            }

            else -> {
                phases[key] = BubbleSourcePhase.BUBBLE
            }
        }
        if (phaseOf(key) == BubbleSourcePhase.BUBBLE && panelSourceKey == key) {
            pendingNewKey = item.notificationKey
            dialogueScrollIndex = 0
        }
    }

    private fun afterIncoming() {
        val sources = sourcesNow()
        cleanupPhases(sources)
        ensurePanelValid()
        renderAll()
        touchActivity()
    }

    private fun afterRemoval(sourceKey: String, reason: String) {
        val sources = sourcesNow()
        cleanupPhases(sources)
        val sourceGone = sources.none { it.key == sourceKey }
        if (sourceGone && panelSourceKey == sourceKey) {
            panelSourceKey = null
            panelMode = null
            pendingNewKey = null
            dialogueHeld = false
            closeReplyState(render = false)
            cancelPanelAuto()
            Log.i(tag, "BUBBLE_V4_PANEL_SOURCE_GONE_$reason")
        }
        if (sources.isEmpty()) {
            Log.i(tag, "BUBBLE_V4_EMPTY_$reason")
            cancelTimers()
            queue.clear()
            resetTransientState()
            dismissAllWindows()
            return
        }
        ensurePanelValid()
        if (panelMode == BubbleStageMode.DIALOGUE) clampDialogueScroll()
        renderAll()
        if (panelMode == null) scheduleAutoDock() else rescheduleTimers()
    }

    private fun clearAllState() {
        cancelTimers()
        queue.clear()
        resetTransientState()
        dismissAllWindows()
    }

    private fun resetTransientState() {
        phases.clear()
        globalDockExpanded = false
        panelSourceKey = null
        panelMode = null
        pendingNewKey = null
        breatheKey = null
        breatheStartMs = -1L
        dialogueScrollIndex = 0
        dialogueHeld = false
        dockMorphStyle = null
        dockMorphCenterY = 0f
        dockMorphStartMs = -1L
        closeReplyState()
    }

    private fun cleanupPhases(sources: List<BubbleSource>) {
        val keys = sources.map { it.key }.toSet()
        phases.keys.retainAll(keys)
        sources.forEach { phases.putIfAbsent(it.key, BubbleSourcePhase.BUBBLE) }
        if (breatheKey != null) {
            val key = breatheKey
            val stillDocked = sources.any { it.key == key && phaseOf(key) == BubbleSourcePhase.DOCK }
            if (!stillDocked) {
                breatheKey = null
                breatheStartMs = -1L
            }
        }
    }

    private fun ensurePanelValid() {
        if (panelMode == null && panelSourceKey == null) return
        val key = panelSourceKey
        if (key == null || sourcesNow().none { it.key == key }) {
            panelSourceKey = null
            panelMode = null
            pendingNewKey = null
            dialogueHeld = false
            closeReplyState()
            cancelPanelAuto()
        }
    }

    private fun sourcesNow(): List<BubbleSource> = groupBubbleSources(queue.snapshot())

    private fun phaseOf(key: String): BubbleSourcePhase = phases[key] ?: BubbleSourcePhase.BUBBLE

    // ================================================================ 计时器

    private fun autoDockNow() {
        if (panelMode != null || globalDockExpanded) return
        val sources = sourcesNow()
        var moved = 0
        sources.forEach { src ->
            if (phaseOf(src.key) == BubbleSourcePhase.BUBBLE) {
                phases[src.key] = BubbleSourcePhase.DOCK
                moved++
            }
        }
        if (moved == 0) return
        Log.i(tag, "BUBBLE_V4_AUTODOCK_n$moved")
        renderAll()
    }

    private fun autoCollapsePanel() {
        if (panelMode == null) return
        Log.i(tag, "BUBBLE_V4_PANEL_AUTOCOLLAPSE_$panelMode")
        panelSourceKey = null
        panelMode = null
        pendingNewKey = null
        dialogueHeld = false
        closeReplyState()
        renderAll()
        scheduleAutoDock()
    }

    private fun scheduleDialogueTick(delayMs: Long = cfg.dialogueScrollIntervalMs.toLong()) {
        mainHandler.removeCallbacks(dialogueTickRunnable)
        if (panelMode != BubbleStageMode.DIALOGUE || dialogueHeld || !cfg.dialogueAutoScroll) return
        if (replyItemKey != null) return
        val count = sourcesNow().firstOrNull { it.key == panelSourceKey }?.items?.size ?: return
        if (count <= cfg.dialogueVisibleRows) return
        mainHandler.postDelayed(dialogueTickRunnable, delayMs.coerceAtLeast(500L))
    }

    private fun advanceDialogueTick() {
        if (panelMode != BubbleStageMode.DIALOGUE || dialogueHeld || !cfg.dialogueAutoScroll) return
        val count = sourcesNow().firstOrNull { it.key == panelSourceKey }?.items?.size ?: return
        dialogueScrollIndex = BubbleV41Math.nextDialogueScrollIndex(dialogueScrollIndex, count, cfg.dialogueVisibleRows)
        Log.i(tag, "BUBBLE_V4_DIALOGUE_SCROLL_$dialogueScrollIndex/$count")
        renderAll()
        scheduleDialogueTick()
    }

    private fun scheduleAutoDock() {
        mainHandler.removeCallbacks(autoDockRunnable)
        val seconds = cfg.autoDockSeconds
        if (seconds <= 0) return
        if (panelMode != null || globalDockExpanded) return
        val hasBubble = sourcesNow().any { phaseOf(it.key) == BubbleSourcePhase.BUBBLE }
        if (!hasBubble) return
        mainHandler.postDelayed(autoDockRunnable, seconds * 1000L)
    }

    private fun schedulePanelAuto() {
        mainHandler.removeCallbacks(panelAutoRunnable)
        val seconds = cfg.panelAutoCollapseSeconds
        if (panelMode == null || replyItemKey != null || seconds <= 0) return
        mainHandler.postDelayed(panelAutoRunnable, seconds * 1000L)
    }

    private fun cancelAutoDock() {
        mainHandler.removeCallbacks(autoDockRunnable)
    }

    private fun cancelPanelAuto() {
        mainHandler.removeCallbacks(panelAutoRunnable)
    }

    private fun cancelTimers() {
        mainHandler.removeCallbacks(autoDockRunnable)
        mainHandler.removeCallbacks(panelAutoRunnable)
        mainHandler.removeCallbacks(dialogueTickRunnable)
        mainHandler.removeCallbacks(dialogueResumeRunnable)
    }

    private fun rescheduleTimers() {
        if (panelMode != null) {
            cancelAutoDock()
            schedulePanelAuto()
            if (panelMode == BubbleStageMode.DIALOGUE) scheduleDialogueTick() else mainHandler.removeCallbacks(dialogueTickRunnable)
        } else {
            cancelPanelAuto()
            mainHandler.removeCallbacks(dialogueTickRunnable)
            mainHandler.removeCallbacks(dialogueResumeRunnable)
            scheduleAutoDock()
        }
    }

    private fun touchActivity() {
        if (panelMode != null) {
            schedulePanelAuto()
            if (panelMode == BubbleStageMode.DIALOGUE && !dialogueHeld) scheduleDialogueTick()
        } else {
            scheduleAutoDock()
        }
    }

    // ================================================================ 渲染与窗口布局

    private data class ScreenInfo(
        val width: Int,
        val height: Int,
        val safeTop: Float,
        val safeBottom: Float,
    )

    private data class LayoutResult(
        val bubbleOriginX: Float,
        val bubbleOriginY: Float,
        val dockTop: Float,
    )

    private fun renderAll() {
        if (queue.size == 0) {
            dismissAllWindows()
            return
        }
        val sources = sourcesNow()
        cleanupPhases(sources)
        ensurePanelValid()
        val screen = screenInfo()
        val bubbles = sources.filter { phaseOf(it.key) == BubbleSourcePhase.BUBBLE }
        val docked = sources.filter { phaseOf(it.key) == BubbleSourcePhase.DOCK }

        val stageMode =
            when {
                panelMode != null -> panelMode
                globalDockExpanded && docked.isNotEmpty() -> BubbleStageMode.DOCK
                else -> null
            }

        if (stageMode != null) {
            removeStackView()
            removeDockView()
            val dockVisible = stageMode == BubbleStageMode.DOCK
            val dockVisualH = if (dockVisible) painter.dockGroupSize(cfg, docked.size).second else 0f
            val geom = painter.stackGeometry(cfg, bubbles.size)
            val layout = computeLayout(screen, geom, dockVisualH, bubbles.isNotEmpty(), dockVisible && docked.isNotEmpty())
            val panelSource =
                if (stageMode == BubbleStageMode.DOCK) {
                    null
                } else {
                    sources.firstOrNull { it.key == panelSourceKey && phaseOf(it.key) == BubbleSourcePhase.BUBBLE }
                }
            if (stageMode == BubbleStageMode.DIALOGUE) {
                dialogueScrollIndex =
                    BubbleV41Math.clampDialogueScrollIndex(
                        dialogueScrollIndex,
                        panelSource?.items?.size ?: 0,
                        cfg.dialogueVisibleRows,
                    )
            }
            if (replyItemKey != null) {
                val valid =
                    stageMode == BubbleStageMode.FULL &&
                        panelSource?.items?.any { it.notificationKey == replyItemKey } == true
                if (!valid) closeReplyState(render = false)
            }
            val state =
                BubbleStageState(
                    mode = stageMode,
                    cfg = cfg,
                    screenWidth = screen.width,
                    screenHeight = screen.height,
                    safeTop = screen.safeTop.roundToInt(),
                    safeBottom = screen.safeBottom.roundToInt(),
                    bubbleSources = bubbles,
                    bubbleOriginX = layout.bubbleOriginX,
                    bubbleOriginY = layout.bubbleOriginY,
                    dockedSources = docked,
                    dockTopPx = layout.dockTop,
                    panelSource = panelSource,
                    newItemKey = pendingNewKey,
                    breatheKey = breatheKey,
                    breatheStartMs = breatheStartMs,
                    dockMorphStyle = dockMorphStyle,
                    dockMorphCenterY = dockMorphCenterY,
                    dockMorphStartMs = dockMorphStartMs,
                    dialogueScrollIndex = dialogueScrollIndex,
                    replyItemKey = replyItemKey,
                    imeInsetPx = imeInsetPx,
                )
            showOrUpdateStage(state, screen)
            pendingNewKey = null
            return
        }

        removeStageView()
        if (docked.isEmpty()) globalDockExpanded = false
        val geom = painter.stackGeometry(cfg, bubbles.size)
        val handleH = painter.dockHandleSize(cfg).second
        lastDockHandleH = handleH
        val layout =
            computeLayout(
                screen = screen,
                geom = geom,
                dockVisualH = if (docked.isNotEmpty()) handleH else 0f,
                hasBubbles = bubbles.isNotEmpty(),
                hasDock = docked.isNotEmpty(),
            )
        lastDockTop = layout.dockTop
        pendingNewKey = null
        if (bubbles.isNotEmpty()) showOrUpdateStack(bubbles, layout, screen) else removeStackView()
        if (docked.isNotEmpty()) showOrUpdateDock(docked, layout, screen) else removeDockView()
    }

    private fun computeLayout(
        screen: ScreenInfo,
        geom: StackGeometry,
        dockVisualH: Float,
        hasBubbles: Boolean,
        hasDock: Boolean,
    ): LayoutResult {
        val stackW = geom.contentWidth
        val stackH = geom.contentHeight
        val maxBubbleTop = (screen.height - screen.safeBottom - stackH).coerceAtLeast(screen.safeTop)
        var bubbleTop = (screen.height * stackYPercent / 100f).coerceIn(screen.safeTop, maxBubbleTop)
        val maxDockTop = (screen.height - screen.safeBottom - dockVisualH).coerceAtLeast(screen.safeTop)
        var dockTop = (screen.height * dockAnchorPercent / 100f).coerceIn(screen.safeTop, maxDockTop)
        if (hasBubbles && hasDock) {
            val gap = painter.dp(14f)
            val overlaps = bubbleTop < dockTop + dockVisualH + gap && bubbleTop + stackH + gap > dockTop
            if (overlaps) {
                val below = dockTop + dockVisualH + gap
                val above = dockTop - gap - stackH
                when {
                    below + stackH <= screen.height - screen.safeBottom -> bubbleTop = below
                    above >= screen.safeTop -> bubbleTop = above
                    else -> {
                        bubbleTop = screen.safeTop
                        val shifted = screen.safeTop + stackH + gap
                        dockTop = shifted.coerceIn(screen.safeTop, maxDockTop)
                    }
                }
            }
        }
        val originX =
            if (dockOnLeft) {
                painter.dp(8f)
            } else {
                screen.width - painter.dp(8f) - stackW
            }
        return LayoutResult(originX, bubbleTop, dockTop)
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
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }

    private fun showOrUpdateStack(bubbles: List<BubbleSource>, layout: LayoutResult, screen: ScreenInfo) {
        val wm = windowManager ?: return
        val v =
            stackView ?: run {
                val created = BubbleStackView(context, stackHost)
                val lp = makeParams(1, 1)
                val added = runCatching { wm.addView(created, lp) }
                if (added.isFailure) {
                    Log.w(tag, "BUBBLE_V4_ADD_STACK_FAIL", added.exceptionOrNull())
                    return
                }
                stackView = created
                stackParams = lp
                created
            }
        v.setData(bubbles, cfg)
        val w = v.windowWidthPx()
        val h = v.windowHeightPx()
        val pad = painter.stackPad()
        val x = (layout.bubbleOriginX - pad).roundToInt()
        val y = (layout.bubbleOriginY - pad).roundToInt()
        updateWindow(v, stackParams, x, y, w, h, screen)
    }

    private fun showOrUpdateDock(docked: List<BubbleSource>, layout: LayoutResult, screen: ScreenInfo) {
        val wm = windowManager ?: return
        val v =
            dockView ?: run {
                val created = BubbleDockView(context, dockHost)
                val lp = makeParams(1, 1)
                val added = runCatching { wm.addView(created, lp) }
                if (added.isFailure) {
                    Log.w(tag, "BUBBLE_V4_ADD_DOCK_FAIL", added.exceptionOrNull())
                    return
                }
                dockView = created
                dockParams = lp
                created
            }
        v.setData(docked, cfg)
        if (breatheKey != null && breatheStartMs > 0L) v.startBreathe(breatheStartMs) else v.clearBreathe()
        val w = v.windowWidthPx()
        val h = v.windowHeightPx()
        val x = if (cfg.dockOnLeft) 0 else screen.width - w
        val y = (layout.dockTop - painter.dockVerticalPad()).roundToInt()
        updateWindow(v, dockParams, x, y, w, h, screen)
    }

    private fun showOrUpdateStage(state: BubbleStageState, screen: ScreenInfo) {
        val wm = windowManager ?: return
        val v =
            stageView ?: run {
                val created = BubbleStageView(context, stageHost)
                val lp = makeParams(screen.width, screen.height)
                val added = runCatching { wm.addView(created, lp) }
                if (added.isFailure) {
                    Log.w(tag, "BUBBLE_V4_ADD_STAGE_FAIL", added.exceptionOrNull())
                    return
                }
                stageView = created
                stageParams = lp
                created
            }
        stageParams?.let { lp ->
            if (lp.width != screen.width || lp.height != screen.height || lp.x != 0 || lp.y != 0) {
                lp.width = screen.width
                lp.height = screen.height
                lp.x = 0
                lp.y = 0
                runCatching { wm.updateViewLayout(v, lp) }
                    .onFailure { Log.w(tag, "BUBBLE_V4_STAGE_LAYOUT_FAIL", it) }
            }
        }
        v.render(state)
        if (replyItemKey != null && replyWindow?.isShowing() == true) {
            v.replyBarRect()?.let { replyWindow?.moveTo(it) }
        }
    }

    private fun updateWindow(
        view: View,
        lp: WindowManager.LayoutParams?,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        screen: ScreenInfo,
    ) {
        val wm = windowManager ?: return
        val params = lp ?: return
        val left = x.coerceIn(0, (screen.width - w).coerceAtLeast(0))
        val top = y.coerceIn(0, (screen.height - h).coerceAtLeast(0))
        if (params.width == w && params.height == h && params.x == left && params.y == top) return
        params.width = w
        params.height = h
        params.x = left
        params.y = top
        runCatching { wm.updateViewLayout(view, params) }
            .onFailure { Log.w(tag, "BUBBLE_V4_LAYOUT_FAIL", it) }
    }

    private fun removeStackView() {
        val v = stackView ?: return
        runCatching { windowManager?.removeView(v) }
        stackView = null
        stackParams = null
    }

    private fun removeDockView() {
        val v = dockView ?: return
        runCatching { windowManager?.removeView(v) }
        dockView = null
        dockParams = null
    }

    private fun removeStageView() {
        val v = stageView ?: return
        runCatching { windowManager?.removeView(v) }
        stageView = null
        stageParams = null
    }

    private fun dismissAllWindows() {
        closeReplyState(render = false)
        replyWindow?.release()
        replyWindow = null
        removeStageView()
        removeStackView()
        removeDockView()
    }

    private fun hasAnyWindow(): Boolean =
        stackView != null || dockView != null || stageView != null || replyWindow?.isShowing() == true

    private fun screenInfo(): ScreenInfo {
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
            }.onFailure { Log.w(tag, "BUBBLE_V4_METRICS_FAIL", it) }
        }
        val res = context.resources
        val statusFallback = dimenPx("status_bar_height", 28f, res)
        val navFallback = dimenPx("navigation_bar_height", 24f, res)
        val status = if (statusInset > 0) statusInset.toFloat() else statusFallback
        val nav = if (navInset > 0) navInset.toFloat() else navFallback
        return ScreenInfo(
            width = width,
            height = height,
            safeTop = status + painter.dp(6f),
            safeBottom = nav + painter.dp(8f),
        )
    }

    private fun dimenPx(name: String, fallbackDp: Float, res: Resources): Float {
        val id = runCatching { res.getIdentifier(name, "dimen", "android") }.getOrDefault(0)
        val px = if (id != 0) runCatching { res.getDimensionPixelSize(id) }.getOrDefault(-1) else -1
        return if (px > 0) px.toFloat() else fallbackDp * painter.density
    }

    private fun usableHeightPx(): Float {
        val screen = screenInfo()
        return (screen.height - screen.safeTop - screen.safeBottom).coerceAtLeast(1f)
    }

    // ================================================================ 状态切换

    private fun openDialogue(key: String) {
        val src = sourcesNow().firstOrNull { it.key == key } ?: return
        if (phaseOf(key) == BubbleSourcePhase.DOCK) phases[key] = BubbleSourcePhase.BUBBLE
        val changed = panelSourceKey != key || panelMode != BubbleStageMode.DIALOGUE
        if (changed) {
            closeReplyState(render = false)
            dialogueScrollIndex = 0
        }
        globalDockExpanded = false
        dockMorphStyle = null
        dockMorphStartMs = -1L
        panelSourceKey = key
        panelMode = BubbleStageMode.DIALOGUE
        pendingNewKey = null
        dialogueHeld = false
        mainHandler.removeCallbacks(dialogueResumeRunnable)
        cancelAutoDock()
        cancelPanelAuto()
        Log.i(tag, "BUBBLE_V4_DIALOGUE_OPEN_${src.packageName}_${src.count}")
        renderAll()
        schedulePanelAuto()
        scheduleDialogueTick()
    }

    private fun openFull(key: String) {
        val src = sourcesNow().firstOrNull { it.key == key } ?: return
        if (phaseOf(key) == BubbleSourcePhase.DOCK) phases[key] = BubbleSourcePhase.BUBBLE
        if (panelSourceKey != key) {
            closeReplyState(render = false)
            dialogueScrollIndex = 0
        }
        globalDockExpanded = false
        dockMorphStyle = null
        dockMorphStartMs = -1L
        panelSourceKey = key
        panelMode = BubbleStageMode.FULL
        pendingNewKey = null
        dialogueHeld = false
        mainHandler.removeCallbacks(dialogueTickRunnable)
        mainHandler.removeCallbacks(dialogueResumeRunnable)
        cancelAutoDock()
        cancelPanelAuto()
        Log.i(tag, "BUBBLE_V4_FULL_OPEN_${src.packageName}_${src.count}")
        renderAll()
        schedulePanelAuto()
    }

    private fun closePanel() {
        val key = panelSourceKey
        val mode = panelMode
        if (key == null && mode == null) return
        Log.i(tag, "BUBBLE_V4_PANEL_CLOSE_${mode}_${key ?: "none"}")
        panelSourceKey = null
        panelMode = null
        pendingNewKey = null
        dialogueHeld = false
        dialogueScrollIndex = 0
        closeReplyState(render = false)
        mainHandler.removeCallbacks(dialogueTickRunnable)
        mainHandler.removeCallbacks(dialogueResumeRunnable)
        cancelPanelAuto()
        renderAll()
        scheduleAutoDock()
    }

    private fun openDockStage() {
        val docked = sourcesNow().filter { phaseOf(it.key) == BubbleSourcePhase.DOCK }
        if (docked.isEmpty()) return
        closeReplyState(render = false)
        globalDockExpanded = true
        panelSourceKey = null
        panelMode = null
        pendingNewKey = null
        cancelAutoDock()
        cancelPanelAuto()
        menuMorphStateForDock(docked)
        Log.i(tag, "BUBBLE_V4_DOCK_OPEN_n${docked.size}_${cfg.dockHandleStyle}")
        renderAll()
    }

    private fun menuMorphStateForDock(docked: List<BubbleSource>) {
        val screen = screenInfo()
        val handleH = painter.dockHandleSize(cfg).second
        val centerBase =
            if (lastDockTop > 0f) {
                lastDockTop + handleH / 2f
            } else {
                screen.height * dockAnchorPercent / 100f
            }
        dockMorphStyle = cfg.dockHandleStyle
        dockMorphCenterY = centerBase
        dockMorphStartMs = if (cfg.motion) SystemClock.uptimeMillis() else -1L
        if (docked.isEmpty()) dockMorphStyle = null
    }

    private fun closeDockStage() {
        if (!globalDockExpanded) return
        globalDockExpanded = false
        dockMorphStyle = null
        dockMorphStartMs = -1L
        Log.i(tag, "BUBBLE_V4_DOCK_CLOSE")
        renderAll()
        scheduleAutoDock()
    }

    private fun expandAllDocked() {
        val docked = sourcesNow().filter { phaseOf(it.key) == BubbleSourcePhase.DOCK }
        if (docked.isEmpty()) return
        docked.forEach { phases[it.key] = BubbleSourcePhase.BUBBLE }
        globalDockExpanded = false
        dockMorphStyle = null
        dockMorphStartMs = -1L
        Log.i(tag, "BUBBLE_V4_DOCK_EXPAND_ALL_n${docked.size}")
        renderAll()
        scheduleAutoDock()
    }

    private fun popDockSource(key: String, openDialogueAfter: Boolean) {
        val src = sourcesNow().firstOrNull { it.key == key } ?: return
        if (phaseOf(key) != BubbleSourcePhase.DOCK) return
        phases[key] = BubbleSourcePhase.BUBBLE
        Log.i(tag, "BUBBLE_V4_UNDOCK_${src.packageName}")
        if (openDialogueAfter) {
            openDialogue(key)
            return
        }
        globalDockExpanded = false
        dockMorphStyle = null
        dockMorphStartMs = -1L
        renderAll()
        scheduleAutoDock()
    }

    private fun dockPanelSource() {
        val key = panelSourceKey ?: return
        val src = sourcesNow().firstOrNull { it.key == key }
        panelSourceKey = null
        panelMode = null
        pendingNewKey = null
        dialogueHeld = false
        closeReplyState(render = false)
        mainHandler.removeCallbacks(dialogueTickRunnable)
        mainHandler.removeCallbacks(dialogueResumeRunnable)
        cancelPanelAuto()
        if (src != null) {
            phases[key] = BubbleSourcePhase.DOCK
            Log.i(tag, "BUBBLE_V4_PANEL_DOCK_${src.packageName}")
        }
        renderAll()
        scheduleAutoDock()
    }

    private fun removePanelSource() {
        val key = panelSourceKey ?: return
        val src = sourcesNow().firstOrNull { it.key == key }
        queue.prune { it.identityKey != key }
        phases.remove(key)
        panelSourceKey = null
        panelMode = null
        pendingNewKey = null
        dialogueHeld = false
        closeReplyState(render = false)
        mainHandler.removeCallbacks(dialogueTickRunnable)
        mainHandler.removeCallbacks(dialogueResumeRunnable)
        cancelPanelAuto()
        Log.i(tag, "BUBBLE_V4_SOURCE_REMOVE_${src?.packageName ?: key}")
        val sources = sourcesNow()
        if (sources.isEmpty()) {
            cancelTimers()
            resetTransientState()
            dismissAllWindows()
            return
        }
        cleanupPhases(sources)
        renderAll()
        scheduleAutoDock()
    }

    // ================================================================ 消息动作

    private fun executeItem(item: BubbleItem) {
        val action = item.action
        if (action != null) {
            runCatching { action() }
                .onFailure { Log.w(tag, "BUBBLE_SUGGEST_ACTION_FAIL_${item.suggestionId}", it) }
            Log.i(tag, "BUBBLE_SUGGEST_RUN_${item.suggestionId}")
            return
        }
        val intent = item.contentIntent
        if (intent != null) {
            val ok =
                runCatching {
                    intent.send(context, 0, null, null, null, null, bubbleSendOptions())
                    true
                }.getOrElse {
                    Log.w(tag, "BUBBLE_SEND_FAIL_${item.packageName}", it)
                    false
                }
            if (ok) Log.i(tag, "BUBBLE_OPEN_${item.packageName}")
        }
    }

    private fun onMessageTap(item: BubbleItem) {
        Log.i(tag, "BUBBLE_V4_MSG_TAP_${item.packageName}")
        executeItem(item)
        if (item.suggestionId == null && item.autoCancel) {
            cancelSystemNotification(item.notificationKey)
        }
        if (replyItemKey == item.notificationKey) closeReplyState(render = false)
        queue.remove(item.notificationKey)
        dockAllRemaining("MSG_TAP")
    }

    private fun onMessageDismiss(item: BubbleItem) {
        Log.i(tag, "BUBBLE_ROW_DISMISS_${item.packageName}")
        if (replyItemKey == item.notificationKey) closeReplyState(render = false)
        queue.remove(item.notificationKey)
        afterRemoval(item.identityKey, "DISMISS")
    }

    private fun onMessageClear(item: BubbleItem) {
        Log.i(tag, "BUBBLE_V4_MSG_CLEAR_${item.packageName}")
        if (item.suggestionId == null) cancelSystemNotification(item.notificationKey)
        if (replyItemKey == item.notificationKey) closeReplyState(render = false)
        queue.remove(item.notificationKey)
        afterRemoval(item.identityKey, "CLEAR")
    }

    // ---------------------------------------------------------------- 展开详情动作 / 浮窗回复

    private fun onNotificationAction(item: BubbleItem, actionIndex: Int) {
        val action = item.actions.getOrNull(actionIndex) ?: return
        val pending = action.pendingIntent ?: return
        val ok = runCatching { pending.send(context, 0, null, null, null, null, bubbleSendOptions()) }.isSuccess
        Log.i(tag, "BUBBLE_V4_ACTION_${item.packageName}_idx${actionIndex}_ok$ok")
    }

    private fun onReplyTap(item: BubbleItem) {
        val reply = item.replyAction
        if (reply == null) {
            Log.i(tag, "BUBBLE_V4_REPLY_FALLBACK_no_remote_${item.packageName}")
            onMessageTap(item)
            return
        }
        if (panelMode != BubbleStageMode.FULL) return
        closeReplyState(render = false)
        replyItemKey = item.notificationKey
        imeInsetPx = 0
        mainHandler.removeCallbacks(panelAutoRunnable)
        renderAll()
        val rect = stageView?.replyBarRect()
        val window = replyWindow ?: BubbleReplyWindow(context, replyHost).also { replyWindow = it }
        val ok = rect != null && window.show(rect)
        val remote = reply.remoteInput
        Log.i(tag, "BUBBLE_V4_REPLY_OPEN_${item.packageName}_key=${remote?.resultKey}_ok=$ok")
        if (!ok) {
            closeReplyState(render = false)
            renderAll()
            Log.i(tag, "BUBBLE_V4_REPLY_FALLBACK_window_${item.packageName}")
            onMessageTap(item)
        }
    }

    private fun sendRemoteReply(item: BubbleItem, text: String) {
        val action = item.replyAction
        val remote = action?.remoteInput
        val pending = action?.pendingIntent
        if (remote == null || pending == null) {
            Log.w(tag, "BUBBLE_V4_REPLY_SEND_NO_ACTION")
            closeReplyState()
            return
        }
        val ok =
            runCatching {
                val fillIn = Intent()
                val result = Bundle().apply { putCharSequence(remote.resultKey, text) }
                val inputs = arrayOf(android.app.RemoteInput.Builder(remote.resultKey).build())
                android.app.RemoteInput.addResultsToIntent(inputs, fillIn, result)
                pending.send(context, 0, fillIn, null, null, null, bubbleSendOptions())
                true
            }.getOrElse {
                Log.w(tag, "BUBBLE_V4_REPLY_SEND_FAIL_${item.packageName}", it)
                false
            }
        Log.i(tag, "BUBBLE_V4_REPLY_SEND_${item.packageName}_len${text.length}_ok=$ok")
        closeReplyState(render = false)
        pendingNewKey = item.notificationKey
        renderAll()
        schedulePanelAuto()
    }

    private fun closeReplyState(render: Boolean = true) {
        val had = replyItemKey != null || replyWindow?.isShowing() == true
        if (!had) return
        replyItemKey = null
        imeInsetPx = 0
        replyWindow?.hide()
        mainHandler.removeCallbacks(panelAutoRunnable)
        if (render) {
            renderAll()
            if (panelMode != null) schedulePanelAuto()
        }
    }

    private val replyHost =
        object : BubbleReplyWindow.Host {
            override fun onReplySend(text: String) {
                val item = currentReplyItem() ?: run {
                    closeReplyState()
                    return
                }
                sendRemoteReply(item, text)
            }
            override fun onReplyCancel() {
                Log.i(tag, "BUBBLE_V4_REPLY_CANCEL")
                closeReplyState()
            }
            override fun onImeInsetChanged(insetPx: Int) {
                if (replyItemKey == null) return
                if (insetPx == imeInsetPx) return
                imeInsetPx = insetPx.coerceAtLeast(0)
                Log.i(tag, "BUBBLE_V4_REPLY_IME_$imeInsetPx")
                renderAll()
            }
        }

    private fun currentReplyItem(): BubbleItem? {
        val key = replyItemKey ?: return null
        val srcKey = panelSourceKey ?: return null
        return sourcesNow().firstOrNull { it.key == srcKey }?.items?.firstOrNull { it.notificationKey == key }
    }

    /** 点任意消息后：所有剩余来源收为贴边、关闭面板。 */
    private fun dockAllRemaining(reason: String) {
        val sources = sourcesNow()
        phases.keys.retainAll(sources.map { it.key }.toSet())
        sources.forEach { phases[it.key] = BubbleSourcePhase.DOCK }
        globalDockExpanded = false
        dockMorphStyle = null
        dockMorphStartMs = -1L
        panelSourceKey = null
        panelMode = null
        pendingNewKey = null
        dialogueHeld = false
        dialogueScrollIndex = 0
        closeReplyState(render = false)
        breatheKey = null
        breatheStartMs = -1L
        cancelTimers()
        Log.i(tag, "BUBBLE_V4_$reason remaining_${queue.size}")
        if (sources.isEmpty()) {
            phases.clear()
            dismissAllWindows()
            return
        }
        renderAll()
    }

    private fun cancelSystemNotification(key: String): Boolean {
        val target = listener
        if (target == null) {
            Log.w(tag, "BUBBLE_V4_CANCEL_NO_LISTENER")
            return false
        }
        val method = findCancelMethod(target.javaClass)
        if (method == null) {
            Log.w(tag, "BUBBLE_V4_CANCEL_NO_METHOD_${target.javaClass.simpleName}")
            return false
        }
        val ok =
            runCatching {
                method.isAccessible = true
                method.invoke(target, key)
                true
            }.getOrElse {
                Log.w(tag, "BUBBLE_V4_CANCEL_FAIL", it)
                false
            }
        Log.i(tag, "BUBBLE_V4_CANCEL_" + if (ok) "OK" else "FAIL")
        return ok
    }

    private fun findCancelMethod(type: Class<*>): Method? {
        var current: Class<*>? = type
        while (current != null && current != Any::class.java) {
            current.declaredMethods
                .firstOrNull {
                    it.name == "cancelNotification" &&
                        it.parameterCount == 1 &&
                        it.parameterTypes[0] == String::class.java
                }
                ?.let { return it }
            current = current.superclass
        }
        return null
    }

    private fun haptic() {
        if (!cfg.haptic) return
        val v = stageView ?: stackView ?: dockView ?: return
        runCatching { v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
    }

    // ================================================================ 手势 Host

    private val stackHost =
        object : BubbleStackView.Host {
            override fun onGroupDragStart() {
                dragStartStackY = stackYPercent
                dragUsablePx = usableHeightPx()
                cancelTimers()
                Log.i(tag, "BUBBLE_V4_STACK_DRAG_START_$stackYPercent")
            }
            override fun onGroupDragBy(dy: Float) {
                val raw = dragStartStackY + dy / dragUsablePx * 100f
                val clamped =
                    raw.roundToInt().coerceIn(
                        BubbleV4Settings.MIN_STACK_Y_PERCENT,
                        BubbleV4Settings.MAX_STACK_Y_PERCENT,
                    )
                if (clamped != stackYPercent) {
                    stackYPercent = clamped
                    renderAll()
                }
            }
            override fun onGroupDragEnd() {
                Log.i(tag, "BUBBLE_V4_STACK_DRAG_END_$stackYPercent")
                touchActivity()
                renderAll()
                savePosition()
            }
            override fun onGroupDragCancel() {
                stackYPercent = dragStartStackY
                renderAll()
            }
            override fun onBubbleTap(key: String) {
                openDialogue(key)
            }
            override fun onBubbleLongPress(key: String) {
                haptic()
                Log.i(tag, "BUBBLE_V4_BUBBLE_LONGPRESS")
                openFull(key)
            }
            override fun onBubbleFlingDown(key: String) {
                stackYPercent = dragStartStackY
                phases[key] = BubbleSourcePhase.DOCK
                Log.i(tag, "BUBBLE_V4_FLING_DOCK")
                renderAll()
                touchActivity()
            }
        }

    private val dockHost =
        object : BubbleDockView.Host {
            override fun onDockTap() {
                openDockStage()
            }
            override fun onDockExpandAll() {
                expandAllDocked()
            }
            override fun onDockDragStart() {
                beginAnchorDrag()
            }
            override fun onDockDragBy(dy: Float) {
                dragAnchorBy(dy)
            }
            override fun onDockDragEnd() {
                endAnchorDrag()
            }
            override fun onDockDragCancel() {
                cancelAnchorDrag()
            }
        }

    private val stageHost =
        object : BubbleStageView.Host {
            override fun onUserInteraction() {
                touchActivity()
            }
            override fun onBubbleTap(key: String) {
                if (panelMode != null) {
                    if (key == panelSourceKey) closePanel() else openDialogue(key)
                } else {
                    openDialogue(key)
                }
            }
            override fun onDockIconTap(key: String) {
                popDockSource(key, openDialogueAfter = false)
            }
            override fun onDockIconLongPress(key: String) {
                haptic()
                Log.i(tag, "BUBBLE_V4_DOCK_LONGPRESS")
                phases[key] = BubbleSourcePhase.BUBBLE
                globalDockExpanded = false
                dockMorphStyle = null
                dockMorphStartMs = -1L
                openDialogue(key)
            }
            override fun onDockExpandAll() {
                expandAllDocked()
            }
            override fun onDockCollapse() {
                closeDockStage()
            }
            override fun onDockDragStart() {
                beginAnchorDrag()
            }
            override fun onDockDragBy(dy: Float) {
                dragAnchorBy(dy)
            }
            override fun onDockDragEnd() {
                endAnchorDrag()
            }
            override fun onDockDragCancel() {
                cancelAnchorDrag()
            }
            override fun onDialogueAll() {
                if (panelMode == null) return
                panelMode = BubbleStageMode.FULL
                pendingNewKey = null
                dialogueHeld = false
                mainHandler.removeCallbacks(dialogueTickRunnable)
                mainHandler.removeCallbacks(dialogueResumeRunnable)
                Log.i(tag, "BUBBLE_V4_FULL_FROM_DIALOGUE")
                renderAll()
                schedulePanelAuto()
            }
            override fun onDialogueClose() {
                closePanel()
            }
            override fun onDialogueHoldChanged(hold: Boolean) {
                dialogueHeld = hold
                mainHandler.removeCallbacks(dialogueTickRunnable)
                mainHandler.removeCallbacks(dialogueResumeRunnable)
                if (!hold && panelMode == BubbleStageMode.DIALOGUE) {
                    mainHandler.postDelayed(dialogueResumeRunnable, DIALOGUE_RESUME_MS)
                }
            }
            override fun onFullCollapse() {
                if (panelMode != BubbleStageMode.FULL) return
                closeReplyState(render = false)
                panelMode = BubbleStageMode.DIALOGUE
                pendingNewKey = null
                dialogueHeld = false
                Log.i(tag, "BUBBLE_V4_FULL_TO_DIALOGUE")
                renderAll()
                schedulePanelAuto()
                scheduleDialogueTick(cfg.dialogueScrollIntervalMs.toLong())
            }
            override fun onFullDock() {
                dockPanelSource()
            }
            override fun onFullClose() {
                closePanel()
            }
            override fun onMessageTap(item: BubbleItem) {
                this@BubbleController.onMessageTap(item)
            }
            override fun onMessageDismiss(item: BubbleItem) {
                this@BubbleController.onMessageDismiss(item)
            }
            override fun onMessageClear(item: BubbleItem) {
                this@BubbleController.onMessageClear(item)
            }
            override fun onReplyTap(item: BubbleItem) {
                this@BubbleController.onReplyTap(item)
            }
            override fun onNotificationAction(item: BubbleItem, actionIndex: Int) {
                this@BubbleController.onNotificationAction(item, actionIndex)
            }
        }

    private fun beginAnchorDrag() {
        dragStartAnchor = dockAnchorPercent
        dragUsablePx = usableHeightPx()
        cancelTimers()
        Log.i(tag, "BUBBLE_V4_DOCK_DRAG_START_$dockAnchorPercent")
    }

    private fun dragAnchorBy(dy: Float) {
        val raw = dragStartAnchor + dy / dragUsablePx * 100f
        val clamped =
            raw.roundToInt().coerceIn(
                BubbleV4Settings.MIN_DOCK_ANCHOR_PERCENT,
                BubbleV4Settings.MAX_DOCK_ANCHOR_PERCENT,
            )
        if (clamped != dockAnchorPercent) {
            dockAnchorPercent = clamped
            renderAll()
        }
    }

    private fun endAnchorDrag() {
        Log.i(tag, "BUBBLE_V4_DOCK_DRAG_END_$dockAnchorPercent")
        touchActivity()
        renderAll()
        savePosition()
    }

    private fun savePosition() {
        val position =
            BubblePosition(
                dockSide = if (dockOnLeft) BubbleV4Settings.SIDE_LEFT else BubbleV4Settings.SIDE_RIGHT,
                stackYPercent = stackYPercent,
                dockAnchorPercent = dockAnchorPercent,
            ).normalized()
        Log.i(tag, "BUBBLE_V4_POSITION_SAVE_${position.dockSide}_${position.stackYPercent}_${position.dockAnchorPercent}")
        runCatching { onPositionChanged(position) }
            .onFailure { Log.w(tag, "BUBBLE_V4_POSITION_CALLBACK_FAIL", it) }
    }

    private fun cancelAnchorDrag() {
        dockAnchorPercent = dragStartAnchor
        renderAll()
    }

    private companion object {
        /** 建议的 notificationKey 前缀：与系统通知 key（`0|包名|id|tag|uid`）不会撞。 */
        const val SUGGESTION_KEY_PREFIX = "suggestion:"
        const val DIALOGUE_RESUME_MS = 1500L
    }
}
