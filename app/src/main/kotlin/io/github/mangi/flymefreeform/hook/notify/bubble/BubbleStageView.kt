/*
 * FlymeFreeform — 气泡 v4.1 全屏舞台。
 *
 *  - DOCK：贴边把手展开后的统一图标组（不重叠、图标尺寸/间距可调）。图标把手从贴边大图标向外/向下依次落位；
 *    胶囊/细条从贴边中点生长。点图标→回气泡，长按→直接进对话，点＋N/向内滑→全部展开，点空白→反向收起。
 *  - DIALOGUE（轻量对话态）：统一 44dp 通知行，可见 1/2 行；消息多于可见行时自动轮播（上下滚动过渡），
 *    按住暂停，松开 1.5s 后继续。头部「展开」进入同一面板的详情态，× 关闭。
 *  - FULL（展开详情态）：同一面板实例在对话矩形与全量矩形间 300ms 生长/收缩，展示当前来源消息展开详情、
 *    通知 Action 与浮窗回复/打开应用回复；底部输入条位置留给真实可聚焦输入浮窗。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.PathInterpolator
import io.github.mangi.flymefreeform.config.BubbleV4Settings
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class BubbleStageMode { DOCK, DIALOGUE, FULL }

internal data class BubbleStageState(
    val mode: BubbleStageMode,
    val cfg: BubbleV4Settings,
    val screenWidth: Int,
    val screenHeight: Int,
    val safeTop: Int,
    val safeBottom: Int,
    val bubbleSources: List<BubbleSource>,
    val bubbleOriginX: Float,
    val bubbleOriginY: Float,
    val dockedSources: List<BubbleSource>,
    val dockTopPx: Float,
    val panelSource: BubbleSource?,
    val newItemKey: String? = null,
    val breatheKey: String? = null,
    val breatheStartMs: Long = -1L,
    val dockMorphStyle: String? = null,
    val dockMorphCenterY: Float = 0f,
    val dockMorphStartMs: Long = -1L,
    val dialogueScrollIndex: Int = 0,
    val replyItemKey: String? = null,
    val imeInsetPx: Int = 0,
)

@SuppressLint("ViewConstructor")
internal class BubbleStageView(
    context: Context,
    private val host: Host,
) : View(context) {

    interface Host {
        fun onUserInteraction()
        fun onBubbleTap(key: String)
        fun onDockIconTap(key: String)
        fun onDockIconLongPress(key: String)
        fun onDockExpandAll()
        fun onDockCollapse()
        fun onDockDragStart()
        fun onDockDragBy(dy: Float)
        fun onDockDragEnd()
        fun onDockDragCancel()
        fun onDialogueAll()
        fun onDialogueClose()
        fun onDialogueHoldChanged(hold: Boolean)
        fun onFullCollapse()
        fun onFullDock()
        fun onFullClose()
        fun onMessageTap(item: BubbleItem)
        fun onMessageDismiss(item: BubbleItem)
        fun onMessageClear(item: BubbleItem)
        fun onReplyTap(item: BubbleItem)
        fun onNotificationAction(item: BubbleItem, actionIndex: Int)
    }

    private enum class Target {
        NONE, SCRIM, BUBBLE, DOCK_ICON, DOCK_MORE, DOCK_GROUP,
        DIALOGUE_EXPAND, DIALOGUE_CLOSE, FULL_SHRINK, FULL_DOCK, FULL_CLOSE,
        ROW, ROW_X, CARD, CARD_X, CHIP,
    }

    private enum class ChipKind { REPLY, OPEN, ACTION }

    private class ChipLayout(
        val kind: ChipKind,
        val label: String,
        val actionIndex: Int,
        val rect: RectF,
    )

    private class CardLayout(
        val item: BubbleItem,
        val top: Float,
        val height: Float,
        val titleLayout: StaticLayout?,
        val bodyLayout: StaticLayout?,
        val titleTop: Float,
        val bodyTop: Float,
        val xRect: RectF,
        val chips: List<ChipLayout>,
    )

    private class PanelLayout(val mode: BubbleStageMode) {
        val rect = RectF()
        val listRect = RectF()
        val replyBarRect = RectF()
        val growRect = RectF()
        val closeRect = RectF()
        val shrinkRect = RectF()
        val dockRect = RectF()
        val cards = ArrayList<CardLayout>()
        var contentHeight = 0f
    }

    private val painter = BubblePainter(context)
    private val density = painter.density
    private val spDensity = painter.scaledDensity

    private fun dp(v: Float): Float = v * density

    private fun sp(v: Float): Float = v * spDensity

    private var state: BubbleStageState? = null
    private var cfg: BubbleV4Settings = BubbleV4Settings()

    private val panelEase = PathInterpolator(0.2f, 0f, 0f, 1f)

    // ---------------------------------------------------------------- 几何缓存

    private var bubbleBoxes: List<BubbleBox> = emptyList()
    private var dockGroupRect = RectF()
    private var dockCellRects: List<RectF> = emptyList()
    private var dockSlice: DockGroupSlice = DockGroupSlice(emptyList(), 0)
    private val dialogueLayout = PanelLayout(BubbleStageMode.DIALOGUE)
    private val fullLayout = PanelLayout(BubbleStageMode.FULL)
    private var panelKey: String? = null

    // ---------------------------------------------------------------- 动效状态

    private var lastDrawRect = RectF()
    private var hasLastDrawRect = false
    private var lastMode: BubbleStageMode? = null
    private var morphFromMode: BubbleStageMode? = null
    private var morphFromRect = RectF()
    private var morphStart = -1L
    private var morphToMode: BubbleStageMode? = null

    private var scrollFromIndex = 0f
    private var scrollToIndex = 0f
    private var scrollAnimStart = -1L

    private var dockCloseStart = -1L
    private var dockCloseNotified = false

    private var flashKey: String? = null
    private var flashStart = -1L

    private var scrollY = 0f
    private var downScrollY = 0f

    // ---------------------------------------------------------------- 画笔

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true; color = COLOR_TEXT }
        private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = COLOR_BODY }
    private val chipPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val tmpRect = RectF()

    // ---------------------------------------------------------------- 触摸状态

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L
    private var lastY = 0f
    private var target = Target.NONE
    private var downKey: String? = null
    private var downItem: BubbleItem? = null
    private var downRowIndex = -1
    private var downChip: ChipLayout? = null
    private var moved = false
        private var scrolling = false
    private var swiping = false
    private var swipeDx = 0f
    private var swipeIndex = -1
    private var draggingDock = false
    private var inwardDock = false
    private var longPressFired = false
    private var dialogueHeld = false

    private val longPressRunnable =
        Runnable {
            if (!moved && !longPressFired && state?.mode == BubbleStageMode.DOCK && target == Target.DOCK_ICON && downKey != null) {
                longPressFired = true
                val key = downKey!!
                invalidate()
                host.onDockIconLongPress(key)
            }
        }

    // ---------------------------------------------------------------- 数据入口

    fun render(newState: BubbleStageState) {
        val old = state
        val oldLayout = if (old != null) currentLayoutFor(old) else null
        val oldDisplayRect = if (hasLastDrawRect) RectF(lastDrawRect) else oldLayout?.rect?.let { RectF(it) }
        val key = newState.panelSource?.key
        if (key != panelKey || newState.mode == BubbleStageMode.DOCK) {
            scrollY = 0f
            swipeDx = 0f
            swipeIndex = -1
            scrollAnimStart = -1L
            scrollToIndex =
                if (newState.mode == BubbleStageMode.DIALOGUE) newState.dialogueScrollIndex.toFloat() else 0f
            scrollFromIndex = scrollToIndex
        }
        val samePanel = key != null && key == panelKey
        val modeFlipped =
            old != null &&
                samePanel &&
                old.mode != newState.mode &&
                old.mode != BubbleStageMode.DOCK &&
                newState.mode != BubbleStageMode.DOCK
        if (modeFlipped && oldDisplayRect != null) {
            morphFromMode = old.mode
            morphFromRect.set(oldDisplayRect)
            morphToMode = newState.mode
            morphStart = if (newState.cfg.motion) SystemClock.uptimeMillis() else -1L
            if (!newState.cfg.motion) {
                morphFromMode = null
                morphToMode = null
            }
        } else if (old == null || old.mode != newState.mode) {
            morphFromMode = null
            morphToMode = null
            morphStart = -1L
        }
        if (newState.mode != BubbleStageMode.DOCK) {
            dockCloseStart = -1L
            dockCloseNotified = false
        }
        if (newState.newItemKey != null && newState.newItemKey != flashKey) {
            flashKey = newState.newItemKey
            flashStart = SystemClock.uptimeMillis()
        }
        val newScroll = newState.mode.takeIf { it == BubbleStageMode.DIALOGUE }?.let {
            newState.dialogueScrollIndex.toFloat()
        }
        if (newScroll != null && key == panelKey && newState.mode == BubbleStageMode.DIALOGUE) {
            val total = newState.panelSource?.items?.size ?: 0
            val visible = newState.cfg.dialogueVisibleRows
            val maxStart = BubbleV41Math.maxDialogueScrollStart(total, visible).toFloat()
            val to = newScroll.coerceIn(0f, maxStart)
            val currentShown =
                if (scrollAnimStart >= 0L) {
                    val raw = ((SystemClock.uptimeMillis() - scrollAnimStart) / BubbleV41Math.DIALOGUE_SCROLL_ANIM_MS.toFloat()).coerceIn(0f, 1f)
                    BubbleV41Math.lerp(scrollFromIndex, scrollToIndex, panelEase.getInterpolation(raw))
                } else {
                    scrollToIndex
                }
            if (to != scrollToIndex) {
                scrollFromIndex = currentShown
                scrollToIndex = to
                scrollAnimStart = if (newState.cfg.motion) SystemClock.uptimeMillis() else -1L
                if (!newState.cfg.motion) scrollFromIndex = to
            }
        }
        panelKey = key
        lastMode = newState.mode
        state = newState
        cfg = newState.cfg
        rebuildGeometry()
        invalidate()
    }

    private fun currentLayoutFor(st: BubbleStageState): PanelLayout? =
        when (st.mode) {
            BubbleStageMode.DIALOGUE -> if (st.panelSource != null) dialogueLayout else null
            BubbleStageMode.FULL -> if (st.panelSource != null) fullLayout else null
            else -> null
        }

    private fun currentLayout(): PanelLayout? {
        val st = state ?: return null
        return currentLayoutFor(st)
    }

    fun replyBarRect(): RectF? {
        val st = state ?: return null
        if (st.mode != BubbleStageMode.FULL || st.panelSource == null || st.replyItemKey == null) return null
        return if (fullLayout.replyBarRect.isEmpty) null else RectF(fullLayout.replyBarRect)
    }

    private fun easePanel(t: Float): Float = panelEase.getInterpolation(t.coerceIn(0f, 1f))

    // ---------------------------------------------------------------- 几何重建

    private fun rebuildGeometry() {
        val st = state ?: return
        if (st.mode == BubbleStageMode.DOCK) {
            rebuildDockGeometry(st)
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= 29) setSystemGestureExclusionRects(emptyList())
        val source = st.panelSource ?: return
        rebuildDialogueLayout(st, source)
        rebuildFullLayout(st, source)
    }

    private fun rebuildDockGeometry(st: BubbleStageState) {
        val sources = st.dockedSources
        val (w, h) = painter.dockGroupSize(st.cfg, sources.size)
        val top = st.dockTopPx
        val left =
            if (st.cfg.dockOnLeft) {
                dp(0f)
            } else {
                st.screenWidth - w
            }
        dockGroupRect.set(left, top, left + w, top + h)
        dockCellRects = painter.dockGroupCellRects(st.cfg, dockGroupRect, sources.size)
        dockSlice = sliceDockGroup(sources)
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val ex = android.graphics.Rect()
            dockGroupRect.roundOut(ex)
            setSystemGestureExclusionRects(listOf(ex))
        }
    }

    private fun rebuildDialogueLayout(st: BubbleStageState, source: BubbleSource) {
        val l = dialogueLayout
        val rows = st.cfg.dialogueVisibleRows.coerceIn(1, 2)
        val h = dp(BubbleV41Math.dialoguePanelHeightDp(rows))
        var w = dp(st.cfg.dialogueWidthDp.toFloat()).coerceAtMost(st.screenWidth - dp(24f))
        val gap = dp(st.cfg.bubbleGapDp.toFloat())
        val tileW = painter.bubbleTileWidth(st.cfg)
        val tileH = painter.bubbleTileHeight(st.cfg)
        val maxPanelW = (st.screenWidth - dp(20f) - tileW - gap).coerceAtLeast(dp(180f))
        w = w.coerceAtMost(maxPanelW)
        val bubbleLeft =
            if (st.cfg.dockOnLeft) dp(8f) else st.screenWidth - dp(8f) - tileW
        val bubbleTop =
            (st.screenHeight * st.cfg.stackYPercent / 100f).coerceIn(st.safeTop.toFloat(), max(st.safeTop.toFloat(), st.screenHeight - st.safeBottom - tileH))
        val leftRaw =
            if (st.cfg.dockOnLeft) bubbleLeft + tileW + gap else bubbleLeft - gap - w
        val left = leftRaw.coerceIn(dp(8f), (st.screenWidth - w - dp(8f)).coerceAtLeast(dp(8f)))
        val top = (bubbleTop - dp(2f)).coerceIn(
            st.safeTop + dp(2f),
            max(st.safeTop + dp(2f), st.screenHeight - st.safeBottom - h - dp(4f)),
        )
        l.rect.set(left, top, left + w, top + h)
        layoutHeaderButtons(l, st.cfg, BubbleStageMode.DIALOGUE)
        l.listRect.set(
            l.rect.left + dp(8f),
            l.rect.top + dp(BubbleV41Math.DIALOGUE_HEAD_DP),
            l.rect.right - dp(8f),
            l.rect.top + dp(BubbleV41Math.DIALOGUE_HEAD_DP) + dp(rows * 44f + (rows - 1) * 4f),
        )
        l.cards.clear()
    }

    private fun layoutHeaderButtons(l: PanelLayout, cfg: BubbleV4Settings, mode: BubbleStageMode) {
        val top = l.rect.top + dp(7f)
        val bottom = top + dp(24f)
        val closeSize = dp(22f)
        l.closeRect.set(l.rect.right - dp(9f) - closeSize, top, l.rect.right - dp(9f), bottom)
        textPaint.textSize = sp(11f)
        if (mode == BubbleStageMode.DIALOGUE) {
            val w = textPaint.measureText("展开") + dp(15f)
            l.growRect.set(l.closeRect.left - dp(3f) - w, top, l.closeRect.left - dp(3f), bottom)
        } else {
            val wDock = textPaint.measureText("贴边") + dp(15f)
            l.dockRect.set(l.closeRect.left - dp(3f) - wDock, top, l.closeRect.left - dp(3f), bottom)
            val wShrink = textPaint.measureText("收起") + dp(15f)
            l.shrinkRect.set(l.dockRect.left - dp(3f) - wShrink, top, l.dockRect.left - dp(3f), bottom)
        }
    }

    private fun rebuildFullLayout(st: BubbleStageState, source: BubbleSource) {
        val l = fullLayout
        val w = min(dp(360f), st.screenWidth - dp(20f))
        val left = (st.screenWidth - w) / 2f
        val topMin = st.safeTop + dp(4f)
        val ime = st.imeInsetPx.coerceAtLeast(0).toFloat()
        val bottomLimit = st.screenHeight - max(st.safeBottom.toFloat(), ime) - dp(6f)
        val maxH = st.screenHeight * st.cfg.fullHeightPercent / 100f
        val availableH = (bottomLimit - topMin).coerceAtLeast(dp(180f))
        var h = min(maxH, availableH)
        var top =
            (st.screenHeight * st.cfg.stackYPercent / 100f - dp(26f)).coerceIn(
                topMin,
                max(topMin, bottomLimit - h),
            )
        if (ime > 0f) {
            h = min(maxH, availableH)
            top = topMin.coerceAtLeast(bottomLimit - h)
        }
        l.rect.set(left, top, left + w, top + h)
        layoutHeaderButtons(l, st.cfg, BubbleStageMode.FULL)
        val replyActive = st.replyItemKey != null
        var listBottom = l.rect.bottom - dp(8f)
        if (replyActive) {
            val bh = dp(42f)
            l.replyBarRect.set(l.rect.left + dp(12f), l.rect.bottom - dp(10f) - bh, l.rect.right - dp(12f), l.rect.bottom - dp(10f))
            listBottom = l.replyBarRect.top - dp(6f)
        } else {
            l.replyBarRect.setEmpty()
        }
        l.listRect.set(l.rect.left, l.rect.top + dp(BubbleV41Math.DIALOGUE_HEAD_DP), l.rect.right, max(l.rect.top + dp(50f), listBottom))
        l.cards.clear()
        val cardW = w - dp(24f)
        val cardX = l.rect.left + dp(12f)
        var y = 0f
        val maxLines = st.cfg.fullBodyMaxLines
        source.items.forEach { item ->
            val cardTop = y
            val xSize = dp(20f)
            // 卡片内的坐标统一相对卡片左上角，绘制/命中时再平移。
            val xRect = RectF(cardW - dp(8f) - xSize, dp(8f), cardW - dp(8f), dp(8f) + xSize)
            val titleWidth = max(dp(80f), cardW - dp(20f) - dp(30f)).toInt()
            titlePaint.textSize = sp(13f)
            val titleText = item.payload.title.ifBlank { item.payload.appName.ifBlank { item.packageName } }
            val titleLayout =
                StaticLayout.Builder.obtain(titleText, 0, titleText.length, titlePaint, titleWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setIncludePad(false)
                    .setLineSpacing(0f, 1.15f)
                    .setMaxLines(2)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .build()
            val titleTop = dp(40f)
            val titleH = titleLayout.height.toFloat()
            val bodyTop = titleTop + titleH + dp(4f)
            val bodyText = item.payload.body
            val bodyLayout =
                if (bodyText.isBlank()) {
                    null
                } else {
                    bodyPaint.textSize = sp(11.5f)
                    val builder =
                        StaticLayout.Builder.obtain(bodyText, 0, bodyText.length, bodyPaint, cardW.toInt() - dp(20f).toInt())
                            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                            .setIncludePad(false)
                            .setLineSpacing(0f, 1.2f)
                            .setEllipsize(TextUtils.TruncateAt.END)
                    if (maxLines > 0) builder.setMaxLines(maxLines)
                    builder.build()
                }
            val bodyH = bodyLayout?.height?.toFloat() ?: 0f
            val chipsTop = bodyTop + bodyH + dp(8f)
            val chips = buildChips(item, cardW, chipsTop)
            val chipsBottom =
                if (chips.isEmpty()) chipsTop - dp(8f) else chips.maxOf { it.rect.bottom }
            val cardH = (chipsBottom + dp(10f)).coerceAtLeast(dp(58f))
            l.cards += CardLayout(item, cardTop, cardH, titleLayout, bodyLayout, titleTop, bodyTop, xRect, chips)
            y = cardTop + cardH + dp(8f)
        }
        l.contentHeight = max(0f, (if (l.cards.isEmpty()) 0f else l.cards.last().top + l.cards.last().height) + dp(8f))
    }

    private fun buildChips(item: BubbleItem, cardW: Float, top: Float): List<ChipLayout> {
        val specs = ArrayList<Triple<ChipKind, String, Int>>()
        val reply = item.replyAction
        if (reply != null) specs += Triple(ChipKind.REPLY, "浮窗回复", -1) else specs += Triple(ChipKind.OPEN, "打开应用回复", -1)
        item.customActions.forEach { action -> specs += Triple(ChipKind.ACTION, action.label, item.actions.indexOf(action)) }
        val result = ArrayList<ChipLayout>(specs.size)
        val gapX = dp(6f)
        val gapY = dp(6f)
        val chipH = dp(28f)
        chipPaint.textSize = sp(11f)
        val left = dp(10f)
        val maxRight = cardW - dp(10f)
        // 第一行紧跟正文，多出来的 chip 换行到第二行（最多两行）。
        var x = left
        var y = top
        var rows = 0
        specs.forEach { (kind, label, index) ->
            val w = min(maxRight - left, chipPaint.measureText(label) + dp(22f))
            if (x > left && x + w > maxRight) {
                rows++
                if (rows >= 2) return@forEach
                x = left
                y += chipH + gapY
            }
            result += ChipLayout(kind, label, index, RectF(x, y, x + w, y + chipH))
            x += w + gapX
        }
        return result
    }

    // ---------------------------------------------------------------- 绘制

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val st = state ?: return
        val now = SystemClock.uptimeMillis()
        var keepAnimating = false
        when (st.mode) {
            BubbleStageMode.DOCK -> {
                keepAnimating = drawDockStage(canvas, st, now)
            }
            else -> {
                keepAnimating = drawPanelStage(canvas, st, now)
            }
        }
        if (flashStart > 0L && now - flashStart < FLASH_MS) keepAnimating = true else if (now - flashStart >= FLASH_MS) flashStart = -1L
        if (keepAnimating) postInvalidateOnAnimation()
    }

    private fun drawScrim(canvas: Canvas, st: BubbleStageState, alpha: Float) {
        fillPaint.shader = null
        fillPaint.color = Color.argb((255 * alpha).toInt().coerceIn(0, 255), 10, 12, 20)
        canvas.drawRect(0f, 0f, st.screenWidth.toFloat(), st.screenHeight.toFloat(), fillPaint)
    }

    private fun drawDockStage(canvas: Canvas, st: BubbleStageState, now: Long): Boolean {
        drawScrim(canvas, st, 0.14f)
        val handleAlpha = (255 * st.cfg.handleOpacity() / 100f).toInt().coerceIn(0, 255)
        val opacitySave =
            if (handleAlpha < 255) canvas.saveLayerAlpha(0f, 0f, st.screenWidth.toFloat(), st.screenHeight.toFloat(), handleAlpha) else -1
        val rawClose = dockCloseStart
        var rawMs: Float
        var style: String? = st.dockMorphStyle
        var animating = false
        if (rawClose >= 0L) {
            val total = DOCK_CLOSE_MS
            rawMs = (now - rawClose).toFloat()
            animating = rawMs < total
            if (!animating && !dockCloseNotified) {
                dockCloseNotified = true
                post { host.onDockCollapse() }
            }
            rawMs = (total - rawMs.coerceIn(0f, total.toFloat()))
            if (style == null) style = st.cfg.dockHandleStyle
        } else if (st.cfg.motion && style != null && st.dockMorphStartMs > 0L) {
            val total = BubbleV41Math.DOCK_OPEN_MS
            rawMs = (now - st.dockMorphStartMs).coerceAtLeast(0).toFloat()
            animating = rawMs < total
            rawMs = rawMs.coerceIn(0f, total.toFloat())
        } else {
            rawMs = 99999f
            style = null
        }
        val raw01 = (rawMs / BubbleV41Math.DOCK_OPEN_MS.toFloat()).coerceIn(0f, 1f)
        val sources = st.dockedSources
        val slice = dockSlice
        val group = dockGroupRect
        val onLeft = st.cfg.dockOnLeft
        val dir = if (onLeft) -1f else 1f
        val inward = -dir
        val iconSize = dp(st.cfg.dockIconSizeDp.toFloat())
        val gap = dp(st.cfg.dockIconSpacingDp.toFloat())
        val step = iconSize + gap
        // 1) 底板：胶囊/细条从贴边中点生长；图标把手淡入。
        val bgAlpha =
            when (style) {
                BubbleV4Settings.DOCK_STYLE_CAPSULE, BubbleV4Settings.DOCK_STYLE_BAR -> easePanel((rawMs / 270f).coerceIn(0f, 1f))
                BubbleV4Settings.DOCK_STYLE_ICON -> easePanel(raw01)
                else -> 1f
            }
        drawDockGroupBackground(canvas, st, style, rawMs, bgAlpha)
        // 2) 各个单元格。
        val cells = dockCellRects
        val pulse = if (st.cfg.motion) painter.breathePulse(if (st.breatheStartMs > 0L) (SystemClock.uptimeMillis() - st.breatheStartMs) / BREATHE_TOTAL_MS else -1f) else 0f
        for (index in cells.indices) {
            val cell = cells[index]
            val isMore = index >= slice.visible.size
            val src = if (isMore) null else slice.visible.getOrNull(index)
            var dx = 0f
            var dy = 0f
            var scale = 1f
            var alpha = 1f
            if (style == BubbleV4Settings.DOCK_STYLE_ICON) {
                val delay = index * 0.12f
                val local = if (raw01 >= 1f) 1f else ((raw01 - delay) / (1f - delay)).coerceIn(0f, 1f)
                val eased = dockCellEase(local)
                dx += dir * iconSize * 0.68f * (1f - eased)
                dy += (-index * step * 0.86f - dp(8f)) * (1f - eased)
                scale *= 0.82f + 0.18f * eased
                alpha *= 0.25f + 0.75f * eased
            } else if (style == BubbleV4Settings.DOCK_STYLE_CAPSULE || style == BubbleV4Settings.DOCK_STYLE_BAR) {
                val startMs = 95f + index * 45f
                val local = ((rawMs - startMs) / 220f).coerceIn(0f, 1f)
                val eased = easePanel(local)
                dx += dir * iconSize * 0.55f * (1f - eased)
                scale *= 0.55f + 0.45f * eased
                alpha *= 0.2f + 0.8f * eased
            }
            if (alpha <= 0.005f) continue
            val isBreathe = src != null && st.breatheKey == src.key && pulse > 0f
            if (isBreathe) dx += inward * dp(10f) * pulse
            canvas.save()
            if (alpha < 0.999f) {
                canvas.saveLayerAlpha(cell.left - dp(24f), cell.top - dp(24f), cell.right + dp(24f), cell.bottom + dp(24f), (alpha * 255).toInt().coerceIn(0, 255))
            }
            if (scale != 1f) {
                canvas.translate(cell.centerX() + dx, cell.centerY() + dy)
                canvas.scale(scale, scale)
                canvas.translate(-cell.centerX(), -cell.centerY())
            } else if (dx != 0f || dy != 0f) {
                canvas.translate(dx, dy)
            }
            if (src == null) {
                painter.drawDockMoreCell(canvas, cell, slice.overflow, st.cfg, onLeft)
            } else {
                painter.drawDockCell(canvas, cell, src, st.cfg, onLeft, index == 0, isBreathe, false)
            }
            canvas.restore()
            if (alpha < 0.999f) canvas.restore()
        }
        if (opacitySave >= 0) canvas.restoreToCount(opacitySave)
        return animating || (st.cfg.motion && st.breatheStartMs > 0L && (now - st.breatheStartMs) < BREATHE_TOTAL_MS && st.breatheKey != null)
    }

    private fun dockCellEase(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        // cubic-bezier(.2,.9,.25,1.05) 的轻量近似：easeOutBack。
        val s = 1.05f
        val u = c - 1f
        return 1f + (s + 1f) * u * u * u + s * u * u
    }

    private fun drawDockGroupBackground(canvas: Canvas, st: BubbleStageState, style: String?, rawMs: Float, alpha: Float) {
        if (alpha <= 0.001f) return
        val rect = dockGroupRect
        val onLeft = st.cfg.dockOnLeft
        val inward = if (onLeft) 1f else -1f
        canvas.save()
        if (alpha < 0.999f) {
            canvas.saveLayerAlpha(rect.left - dp(10f), rect.top - dp(10f), rect.right + dp(10f), rect.bottom + dp(10f), (alpha * 255).toInt().coerceIn(0, 255))
        }
        if (style == BubbleV4Settings.DOCK_STYLE_CAPSULE || style == BubbleV4Settings.DOCK_STYLE_BAR) {
            val e = easePanel((rawMs / 270f).coerceIn(0f, 1f))
            val sx = BubbleV41Math.lerp(0.4f, 1f, e)
            val sy = BubbleV41Math.lerp(0.12f, 1f, e)
            val edgeX = if (onLeft) 0f else st.screenWidth.toFloat()
            val startY = if (st.dockMorphCenterY > 0f) st.dockMorphCenterY else st.dockTopPx + rect.height() / 2f
            val cx = BubbleV41Math.lerp(edgeX, rect.centerX(), e)
            val cy = BubbleV41Math.lerp(startY, rect.centerY(), e)
            canvas.translate(cx, cy)
            canvas.scale(sx, sy)
            canvas.translate(-rect.width() / 2f, -rect.height() / 2f)
            drawDockGroupBox(canvas, RectF(0f, 0f, rect.width(), rect.height()), onLeft)
        } else {
            val e = easePanel((rawMs / 270f).coerceIn(0f, 1f))
            val scale = if (style == BubbleV4Settings.DOCK_STYLE_ICON) BubbleV41Math.lerp(0.86f, 1f, e) else 1f
            val edgeX = if (onLeft) rect.left else rect.right
            val cx = BubbleV41Math.lerp(edgeX, rect.centerX(), e)
            val cy = rect.centerY()
            canvas.translate(cx, cy)
            canvas.scale(scale, scale)
            canvas.translate(-rect.width() / 2f, -rect.height() / 2f)
            drawDockGroupBox(canvas, RectF(0f, 0f, rect.width(), rect.height()), onLeft)
        }
        canvas.restore()
        if (alpha < 0.999f) canvas.restore()
    }

    private fun drawDockGroupBox(canvas: Canvas, rect: RectF, onLeft: Boolean) {
        val radii =
            if (onLeft) {
                floatArrayOf(0f, 0f, dp(24f), dp(24f), dp(24f), dp(24f), 0f, 0f)
            } else {
                floatArrayOf(dp(24f), dp(24f), 0f, 0f, 0f, 0f, dp(24f), dp(24f))
            }
        fillPaint.shader = null
        fillPaint.color = 0x2A0F121C
        tmpRect.set(rect.left, rect.top + dp(8f), rect.right, rect.bottom + dp(8f))
        canvas.drawRoundRect(tmpRect, dp(24f), dp(24f), fillPaint)
        fillPaint.color = 0xF7FBFBFE.toInt()
        path.reset()
        path.addRoundRect(rect, radii, Path.Direction.CW)
        canvas.drawPath(path, fillPaint)
        strokePaint.color = 0xEBFFFFFF.toInt()
        strokePaint.strokeWidth = dp(1f)
        canvas.drawPath(path, strokePaint)
    }

    // ---------------------------------------------------------------- 面板绘制

    private fun drawPanelStage(canvas: Canvas, st: BubbleStageState, now: Long): Boolean {
        val targetLayout = currentLayout() ?: return false
        var keep = false
        val morphing = morphStart > 0L && morphToMode != null && (now - morphStart) < BubbleV41Math.FULL_MORPH_MS
        val displayRect = RectF()
        val radius: Float
        var contentAlphaFrom = 0f
        var focusMode = st.mode
        if (morphing) {
            keep = true
            val raw = ((now - morphStart) / BubbleV41Math.FULL_MORPH_MS.toFloat()).coerceIn(0f, 1f)
            val p = easePanel(raw)
            BubbleV41Math.lerpRect(
                morphFromRect.left, morphFromRect.top, morphFromRect.right, morphFromRect.bottom,
                targetLayout.rect.left, targetLayout.rect.top, targetLayout.rect.right, targetLayout.rect.bottom,
                p,
                LERP_OUT,
            )
            displayRect.set(LERP_OUT[0], LERP_OUT[1], LERP_OUT[2], LERP_OUT[3])
            radius = BubbleV41Math.lerp(dp(BubbleV41Math.DIALOGUE_RADIUS_DP), dp(BubbleV41Math.FULL_RADIUS_DP), p)
            contentAlphaFrom = 1f - p
            val bubbleAlpha = if (st.mode == BubbleStageMode.FULL) 1f - p else p
            if (bubbleAlpha > 0.01f) drawFocusBubbles(canvas, st, st.mode, st.mode == BubbleStageMode.DIALOGUE && p >= 0.5f, bubbleAlpha)
            drawScrim(canvas, st, 0.15f)
            drawPanelBackground(canvas, displayRect, radius)
            val oldMode = morphFromMode
            val oldLayout =
                when (oldMode) {
                    BubbleStageMode.DIALOGUE -> dialogueLayout
                    BubbleStageMode.FULL -> fullLayout
                    else -> null
                }
            if (oldMode != null && oldLayout != null && contentAlphaFrom > 0.01f) {
                drawPanelContentScaled(canvas, oldMode, oldLayout, displayRect, contentAlphaFrom, now)
            }
            drawPanelContentScaled(canvas, st.mode, targetLayout, displayRect, p, now)
        } else {
            if (morphStart > 0L) {
                morphStart = -1L
                morphFromMode = null
                morphToMode = null
            }
            displayRect.set(targetLayout.rect)
            radius = dp(if (st.mode == BubbleStageMode.DIALOGUE) BubbleV41Math.DIALOGUE_RADIUS_DP else BubbleV41Math.FULL_RADIUS_DP)
            if (st.mode != BubbleStageMode.FULL) drawFocusBubbles(canvas, st, st.mode, true, 1f)
            drawScrim(canvas, st, 0.15f)
            drawPanelBackground(canvas, displayRect, radius)
            drawPanelContentScaled(canvas, st.mode, targetLayout, displayRect, 1f, now)
        }
        lastDrawRect.set(displayRect)
        hasLastDrawRect = true
        if (scrollAnimStart > 0L) {
            if (now - scrollAnimStart < BubbleV41Math.DIALOGUE_SCROLL_ANIM_MS) keep = true else scrollAnimStart = -1L
        }
        if (flashStart > 0L && now - flashStart < FLASH_MS) keep = true
        return keep
    }

    private val lerpBuffer = FloatArray(4)
    private val LERP_OUT: FloatArray get() = lerpBuffer

    private fun drawFocusBubbles(canvas: Canvas, st: BubbleStageState, mode: BubbleStageMode, sourceActive: Boolean, alpha: Float = 1f) {
        if (st.bubbleSources.isEmpty() || alpha <= 0.01f) return
        val layer = if (alpha < 0.999f) canvas.saveLayerAlpha(0f, 0f, st.screenWidth.toFloat(), st.screenHeight.toFloat(), (alpha * 255).toInt().coerceIn(0, 255)) else -1
        val geom = painter.stackGeometry(st.cfg, st.bubbleSources.size)
        bubbleBoxes = geom.boxes
        st.bubbleSources.forEachIndexed { index, src ->
            val box = geom.boxes.getOrNull(index) ?: return@forEachIndexed
            val tile = RectF(box.tile)
            tile.offset(st.bubbleOriginX, st.bubbleOriginY)
            val tag = box.tag?.let { RectF(it).apply { offset(st.bubbleOriginX, st.bubbleOriginY) } }
            val isSource = st.panelSource?.key == src.key
            painter.drawBubbleItem(
                canvas,
                tile,
                tag,
                geom.contentWidth,
                src,
                st.cfg,
                BubbleDrawOptions(
                    onLeft = st.cfg.dockOnLeft,
                    isSource = isSource && sourceActive,
                    dimmed = !isSource,
                ),
            )
        }
        if (layer >= 0) canvas.restoreToCount(layer)
    }

    private fun drawPanelBackground(canvas: Canvas, rect: RectF, radius: Float) {
        fillPaint.shader = null
        // 柔和投影（分层叠加，避免依赖 elevation）。
        fillPaint.color = 0x1F0F121C
        tmpRect.set(rect.left - dp(6f), rect.top + dp(10f), rect.right + dp(6f), rect.bottom + dp(18f))
        canvas.drawRoundRect(tmpRect, radius + dp(6f), radius + dp(6f), fillPaint)
        fillPaint.color = 0x140F121C
        tmpRect.set(rect.left - dp(2f), rect.top + dp(5f), rect.right + dp(2f), rect.bottom + dp(10f))
        canvas.drawRoundRect(tmpRect, radius + dp(2f), radius + dp(2f), fillPaint)
        fillPaint.color = 0xFAFBFCFE.toInt()
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        strokePaint.color = 0xEBFFFFFF.toInt()
        strokePaint.strokeWidth = dp(1f)
        canvas.drawRoundRect(rect, radius, radius, strokePaint)
    }

    private fun drawPanelContentScaled(
        canvas: Canvas,
        mode: BubbleStageMode,
        layout: PanelLayout,
        displayRect: RectF,
        alpha: Float,
        now: Long,
    ) {
        if (alpha <= 0.01f || layout.rect.width() <= 0f || layout.rect.height() <= 0f) return
        val save = canvas.save()
        canvas.clipRect(displayRect)
        if (alpha < 0.999f) {
            canvas.saveLayerAlpha(
                displayRect.left,
                displayRect.top,
                displayRect.right,
                displayRect.bottom,
                (alpha * 255).toInt().coerceIn(0, 255),
            )
        }
        canvas.translate(displayRect.left, displayRect.top)
        canvas.scale(displayRect.width() / layout.rect.width(), displayRect.height() / layout.rect.height())
        canvas.translate(-layout.rect.left, -layout.rect.top)
        drawHeader(canvas, layout)
        if (mode == BubbleStageMode.DIALOGUE) drawDialogueRows(canvas, layout, now) else drawFullCards(canvas, layout, now)
        if (alpha < 0.999f) canvas.restore()
        canvas.restoreToCount(save)
    }

    private fun drawHeader(canvas: Canvas, l: PanelLayout) {
        val st = state ?: return
        val src = st.panelSource ?: return
        val cy = l.rect.top + dp(BubbleV41Math.DIALOGUE_HEAD_DP) / 2f
        val iconSize = dp(20f)
        val iconLeft = l.rect.left + dp(11f)
        tmpRect.set(iconLeft, cy - iconSize / 2f, iconLeft + iconSize, cy + iconSize / 2f)
        painter.drawAppIcon(canvas, tmpRect, src.latest.payload, src.appName, dp(6.5f), iconSize * 0.5f)
        val actionsLeft = if (l.mode == BubbleStageMode.DIALOGUE) l.growRect.left else l.shrinkRect.left
        val textLeft = iconLeft + iconSize + dp(6f)
        val textMax = (actionsLeft - dp(5f) - textLeft).coerceAtLeast(dp(30f))
        val name = src.appName.ifBlank { src.packageName }
        val sub =
            if (l.mode == BubbleStageMode.DIALOGUE) BubbleV41Math.dialogueSubtitle(st.dialogueScrollIndex, src.items.size, st.cfg.dialogueVisibleRows) else "展开详情 · ${src.items.size} 条"
        val gap = dp(5f)
        // 先量应用名与副标题自然宽度，再按剩余空间分配；空间紧张时优先完整保留副标题。
        textPaint.apply { textSize = sp(9.5f); isFakeBoldText = false; color = COLOR_SUB }
        val subNatural = textPaint.measureText(sub)
        val subAlloc = min(subNatural, max(textMax * 0.7f, textMax - dp(22f) - gap).coerceAtLeast(dp(20f)))
        val subText = ellipsize(sub, textPaint, subAlloc)
        val subW = min(textPaint.measureText(subText), subAlloc)
        textPaint.apply { textSize = sp(12.5f); isFakeBoldText = true; color = COLOR_TEXT }
        val nameMax = (textMax - subW - gap).coerceAtLeast(dp(16f))
        val nameText = ellipsize(name, textPaint, nameMax)
        val nameW = min(textPaint.measureText(nameText), nameMax)
        val nameBaseline = cy - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(nameText, textLeft, nameBaseline, textPaint)
        val subLeft = textLeft + nameW + gap
        if (subText.isNotEmpty() && subLeft + subW <= actionsLeft - dp(4f)) {
            textPaint.apply { textSize = sp(9.5f); isFakeBoldText = false; color = COLOR_SUB }
            val subBaseline = cy - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(subText, subLeft, subBaseline, textPaint)
        }
        // 右侧操作按钮。
        textPaint.apply { textSize = sp(11f); isFakeBoldText = true }
        when (l.mode) {
            BubbleStageMode.DIALOGUE -> drawPillButton(canvas, l.growRect, "展开", true)
            else -> {
                drawPillButton(canvas, l.shrinkRect, "收起", false)
                drawPillButton(canvas, l.dockRect, "贴边", true)
            }
        }
        drawCloseButton(canvas, l.closeRect)
    }

    private fun drawPillButton(canvas: Canvas, rect: RectF, label: String, primary: Boolean) {
        fillPaint.shader = null
        fillPaint.color = if (primary) 0xF012141C.toInt() else 0x140F121C
        canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, fillPaint)
        chipPaint.textSize = sp(11f)
        chipPaint.color = if (primary) Color.WHITE else 0xFF3C3C46.toInt()
        val baseline = rect.centerY() - (chipPaint.ascent() + chipPaint.descent()) / 2f
        canvas.drawText(label, rect.centerX(), baseline, chipPaint)
    }

    private fun drawCloseButton(canvas: Canvas, rect: RectF) {
        fillPaint.shader = null
        fillPaint.color = 0x120F121C
        canvas.drawCircle(rect.centerX(), rect.centerY(), rect.width() / 2f, fillPaint)
        strokePaint.color = 0xFF6E6E7A.toInt()
        strokePaint.strokeWidth = dp(1.5f)
        val r = rect.width() * 0.2f
        canvas.drawLine(rect.centerX() - r, rect.centerY() - r, rect.centerX() + r, rect.centerY() + r, strokePaint)
        canvas.drawLine(rect.centerX() + r, rect.centerY() - r, rect.centerX() - r, rect.centerY() + r, strokePaint)
    }

    private fun drawDialogueRows(canvas: Canvas, l: PanelLayout, now: Long) {
        val st = state ?: return
        val src = st.panelSource ?: return
        val items = src.items
        val rows = st.cfg.dialogueVisibleRows.coerceIn(1, 2)
        val stride = dp(BubbleV41Math.DIALOGUE_ROW_STRIDE_DP)
        val rowH = dp(BubbleV41Math.DIALOGUE_ROW_DP)
        var scrollPos =
            if (scrollAnimStart > 0L) {
                val raw = ((now - scrollAnimStart) / BubbleV41Math.DIALOGUE_SCROLL_ANIM_MS.toFloat()).coerceIn(0f, 1f)
                BubbleV41Math.lerp(scrollFromIndex, scrollToIndex, panelEase.getInterpolation(raw))
            } else {
                scrollToIndex
            }
        scrollPos = scrollPos.coerceIn(0f, BubbleV41Math.maxDialogueScrollStart(items.size, rows).toFloat())
        val viewport = l.listRect
        val save = canvas.save()
        canvas.clipRect(viewport)
        val rowLeft = viewport.left
        val rowW = viewport.width()
        val flashNow = if (flashKey != null && flashStart > 0L) ((now - flashStart) / FLASH_MS.toFloat()).coerceIn(0f, 1f) else 1f
        items.forEachIndexed { index, item ->
            val top = viewport.top + index * stride - scrollPos * stride
            val bottom = top + rowH
            if (bottom < viewport.top - dp(2f) || top > viewport.bottom + dp(2f)) return@forEachIndexed
            val offset = if (index == swipeIndex) swipeDx.coerceIn(-rowW, 0f) else 0f
            val card = RectF(rowLeft + offset, top, rowLeft + rowW + offset, bottom)
            if (offset < -dp(1f)) {
                fillPaint.shader = null
                fillPaint.color = COLOR_RED
                canvas.drawRoundRect(RectF(rowLeft, top, rowLeft + rowW, bottom), dp(14f), dp(14f), fillPaint)
                textPaint.textSize = sp(10.5f)
                textPaint.isFakeBoldText = true
                textPaint.color = Color.WHITE
                val label = "松手清除"
                val lx = rowLeft + rowW + offset - dp(12f) - textPaint.measureText(label) / 2f
                val by = top + rowH / 2f - (textPaint.ascent() + textPaint.descent()) / 2f
                canvas.drawText(label, lx, by, textPaint)
            }
            drawRowCard(canvas, card, item, st.cfg, if (item.notificationKey == flashKey) 1f - flashNow else 0f)
        }
        canvas.restoreToCount(save)
    }

    private fun drawRowCard(canvas: Canvas, card: RectF, item: BubbleItem, cfg: BubbleV4Settings, flash: Float) {
        fillPaint.shader = null
        fillPaint.color = 0x220F121C
        tmpRect.set(card.left, card.top + dp(2f), card.right, card.bottom + dp(2f))
        canvas.drawRoundRect(tmpRect, dp(14f), dp(14f), fillPaint)
        fillPaint.color =
            if (flash > 0f) {
                painter.blend(0xE6FFFFFF.toInt(), 0xFFDCEBFF.toInt(), flash.coerceIn(0f, 1f))
            } else {
                0xD9FFFFFF.toInt()
            }
        canvas.drawRoundRect(card, dp(14f), dp(14f), fillPaint)
        strokePaint.color = if (flash > 0f) 0x80007BFF.toInt() else 0x1F0F121C
        strokePaint.strokeWidth = dp(1f)
        canvas.drawRoundRect(card, dp(14f), dp(14f), strokePaint)
        val cy = card.centerY()
        val iconSize = dp(24f)
        val iconLeft = card.left + dp(7f)
        tmpRect.set(iconLeft, cy - iconSize / 2f, iconLeft + iconSize, cy + iconSize / 2f)
        painter.drawAppIcon(canvas, tmpRect, item.payload, item.payload.appName.ifBlank { item.packageName }, dp(7.5f), iconSize * 0.48f)
        val textLeft = iconLeft + iconSize + dp(7f)
        val xSize = dp(18f)
        val xLeft = card.right - dp(5f) - xSize
        val xTop = cy - xSize / 2f
        val time = item.payload.time
        textPaint.textSize = sp(8.5f)
        textPaint.isFakeBoldText = false
        textPaint.color = COLOR_META
        val timeW = if (time.isNotBlank()) textPaint.measureText(time) else 0f
        val timeLeft = xLeft - dp(4f) - timeW
        if (time.isNotBlank()) {
            val baseline = cy - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(time, timeLeft, baseline, textPaint)
        }
        val textRight = if (time.isNotBlank()) timeLeft else xLeft
        val textMax = (textRight - dp(6f) - textLeft).coerceAtLeast(dp(20f))
        textPaint.textSize = sp(11.5f)
        textPaint.isFakeBoldText = true
        textPaint.color = COLOR_TEXT
        val title = ellipsize(item.payload.title.ifBlank { item.payload.appName.ifBlank { item.packageName } }, textPaint, textMax)
        val titleBase = cy - dp(1.5f)
        canvas.drawText(title, textLeft, titleBase, textPaint)
        textPaint.textSize = sp(10f)
        textPaint.isFakeBoldText = false
        textPaint.color = COLOR_BODY
        val body = ellipsize(item.payload.body, textPaint, textMax)
        canvas.drawText(body, textLeft, cy + dp(11.5f), textPaint)
        // 行内 × 按钮
        fillPaint.color = 0x0F0F121C
        canvas.drawCircle(xLeft + xSize / 2f, cy, xSize / 2f, fillPaint)
        strokePaint.color = 0xFF7A7A86.toInt()
        strokePaint.strokeWidth = dp(1.3f)
        val r = xSize * 0.18f
        canvas.drawLine(xLeft + xSize / 2f - r, cy - r, xLeft + xSize / 2f + r, cy + r, strokePaint)
        canvas.drawLine(xLeft + xSize / 2f + r, cy - r, xLeft + xSize / 2f - r, cy + r, strokePaint)
    }

    private fun drawFullCards(canvas: Canvas, l: PanelLayout, now: Long) {
        val st = state ?: return
        val viewport = l.listRect
        val maxScroll = max(0f, l.contentHeight - viewport.height())
        scrollY = scrollY.coerceIn(0f, maxScroll)
        val save = canvas.save()
        canvas.clipRect(viewport)
        val flashNow = if (flashKey != null && flashStart > 0L) ((now - flashStart) / FLASH_MS.toFloat()).coerceIn(0f, 1f) else 1f
        l.cards.forEach { card ->
            val y = viewport.top + card.top - scrollY
            if (y + card.height < viewport.top - dp(4f) || y > viewport.bottom + dp(4f)) return@forEach
            val dx = if (swiping && card.item.notificationKey == downItem?.notificationKey) swipeDx.coerceAtMost(0f) else 0f
            drawCard(canvas, card, y, if (card.item.notificationKey == flashKey) 1f - flashNow else 0f, dx)
        }
        canvas.restoreToCount(save)
        if (st.replyItemKey != null && !l.replyBarRect.isEmpty) {
            // 真实输入浮窗会覆盖这里；先画底槽避免出现空白断裂。
            fillPaint.shader = null
            fillPaint.color = 0xE6FFFFFF.toInt()
            canvas.drawRoundRect(l.replyBarRect, dp(13f), dp(13f), fillPaint)
            strokePaint.color = 0x66007BFF.toInt()
            strokePaint.strokeWidth = dp(1f)
            canvas.drawRoundRect(l.replyBarRect, dp(13f), dp(13f), strokePaint)
            textPaint.textSize = sp(11f)
            textPaint.isFakeBoldText = false
            textPaint.color = COLOR_SUB
            val by = l.replyBarRect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText("浮窗回复输入中…", l.replyBarRect.left + dp(12f), by, textPaint)
        }
    }

    private fun drawCard(canvas: Canvas, layout: CardLayout, y: Float, flash: Float, offsetX: Float = 0f) {
        val cardW = fullLayout.rect.width() - dp(24f)
        val left = fullLayout.rect.left + dp(12f) + offsetX
        val rect = RectF(left, y, left + cardW, y + layout.height)
        fillPaint.shader = null
        fillPaint.color = 0x1C0F121C
        tmpRect.set(rect.left, rect.top + dp(3f), rect.right, rect.bottom + dp(3f))
        canvas.drawRoundRect(tmpRect, dp(16f), dp(16f), fillPaint)
        fillPaint.color =
            if (flash > 0f) painter.blend(0xEFFFFFFF.toInt(), 0xFFDCEBFF.toInt(), flash.coerceIn(0f, 1f))
            else 0xEBFFFFFF.toInt()
        canvas.drawRoundRect(rect, dp(16f), dp(16f), fillPaint)
        strokePaint.color = if (flash > 0f) 0x80007BFF.toInt() else 0x1A0F121C
        strokePaint.strokeWidth = dp(1f)
        canvas.drawRoundRect(rect, dp(16f), dp(16f), strokePaint)
        val item = layout.item
        val metaTop = y + dp(10f)
        val avatar = dp(20f)
        val avatarLeft = left + dp(10f)
        tmpRect.set(avatarLeft, metaTop, avatarLeft + avatar, metaTop + avatar)
        val appName = item.payload.sender.ifBlank { item.payload.appName.ifBlank { item.packageName } }
        painter.drawAppIcon(canvas, tmpRect, item.payload, item.payload.appName.ifBlank { item.packageName }, dp(6f), avatar * 0.5f)
        textPaint.textSize = sp(10f)
        textPaint.isFakeBoldText = true
        textPaint.color = COLOR_SUB
        val metaLeft = avatarLeft + avatar + dp(6f)
        val metaMax = (rect.right - dp(10f) - dp(26f) - metaLeft).coerceAtLeast(dp(20f))
        val meta = ellipsize(appName, textPaint, metaMax)
        val metaBase = metaTop + avatar / 2f - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(meta, metaLeft, metaBase, textPaint)
        if (item.payload.time.isNotBlank()) {
            textPaint.isFakeBoldText = false
            textPaint.color = COLOR_META
            canvas.drawText(item.payload.time, metaLeft + textPaint.measureText(meta) + dp(6f), metaBase, textPaint)
        }
        // 标题 + 正文（StaticLayout）
        val titleSave = canvas.save()
        canvas.translate(left + dp(10f), y + layout.titleTop)
        layout.titleLayout?.draw(canvas)
        canvas.restoreToCount(titleSave)
        if (layout.bodyLayout != null) {
            val bodySave = canvas.save()
            canvas.translate(left + dp(10f), y + layout.bodyTop)
            layout.bodyLayout.draw(canvas)
            canvas.restoreToCount(bodySave)
        }
        // 卡片 × 按钮
        val xRect = RectF(layout.xRect)
        xRect.offset(left, y)
        fillPaint.color = 0x0F0F121C
        canvas.drawCircle(xRect.centerX(), xRect.centerY(), xRect.width() / 2f, fillPaint)
        strokePaint.color = 0xFF7A7A86.toInt()
        strokePaint.strokeWidth = dp(1.3f)
        val r = xRect.width() * 0.18f
        canvas.drawLine(xRect.centerX() - r, xRect.centerY() - r, xRect.centerX() + r, xRect.centerY() + r, strokePaint)
        canvas.drawLine(xRect.centerX() + r, xRect.centerY() - r, xRect.centerX() - r, xRect.centerY() + r, strokePaint)
        // 操作条 chips
        layout.chips.forEach { chip ->
            val chipRect = RectF(chip.rect)
            chipRect.offset(left, y)
            drawChip(canvas, chipRect, chip)
        }
    }

    private fun drawChip(canvas: Canvas, rect: RectF, chip: ChipLayout) {
        fillPaint.shader = null
        val (bg, fg) =
            when (chip.kind) {
                ChipKind.REPLY -> COLOR_BLUE to Color.WHITE
                ChipKind.OPEN -> 0xE6EAF4FF.toInt() to COLOR_BLUE
                ChipKind.ACTION -> 0x140F121C to 0xFF383842.toInt()
            }
        fillPaint.color = bg
        canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, fillPaint)
        if (chip.kind == ChipKind.ACTION) {
            strokePaint.color = 0x1F0F121C
            strokePaint.strokeWidth = dp(1f)
            canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, strokePaint)
        }
        chipPaint.textSize = sp(11f)
        chipPaint.color = fg
        val text = ellipsize(chip.label, chipPaint, rect.width() - dp(14f))
        val baseline = rect.centerY() - (chipPaint.ascent() + chipPaint.descent()) / 2f
        canvas.drawText(text, rect.centerX(), baseline, chipPaint)
    }

    private fun ellipsize(text: String, paint: TextPaint, maxWidth: Float): String {
        if (text.isEmpty() || maxWidth <= 0f) return ""
        if (paint.measureText(text) <= maxWidth) return text
        return TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString()
    }

    // ---------------------------------------------------------------- 触摸

    private fun currentScrollPos(now: Long): Float {
        if (scrollAnimStart > 0L && now - scrollAnimStart < BubbleV41Math.DIALOGUE_SCROLL_ANIM_MS) {
            val raw = ((now - scrollAnimStart) / BubbleV41Math.DIALOGUE_SCROLL_ANIM_MS.toFloat()).coerceIn(0f, 1f)
            return BubbleV41Math.lerp(scrollFromIndex, scrollToIndex, panelEase.getInterpolation(raw))
        }
        return scrollToIndex
    }

    private fun dialogueRowAt(y: Float): Int {
        val st = state ?: return -1
        val src = st.panelSource ?: return -1
        val l = dialogueLayout
        if (!l.listRect.contains(downXOr(lastTouchX), y)) return -1
        val stride = dp(BubbleV41Math.DIALOGUE_ROW_STRIDE_DP)
        val scroll = currentScrollPos(SystemClock.uptimeMillis())
        val localY = y - l.listRect.top + scroll * stride
        if (localY < 0f) return -1
        val index = (localY / stride).toInt()
        val within = localY - index * stride
        if (index !in src.items.indices || within > dp(BubbleV41Math.DIALOGUE_ROW_DP)) return -1
        return index
    }

    private var lastTouchX = 0f

    private fun downXOr(x: Float): Float = x

    private fun rowXRect(index: Int, scrollSpec: Float): RectF {
        val l = dialogueLayout
        val stride = dp(BubbleV41Math.DIALOGUE_ROW_STRIDE_DP)
        val rowH = dp(BubbleV41Math.DIALOGUE_ROW_DP)
        val top = l.listRect.top + index * stride - scrollSpec * stride
        val size = dp(18f)
        return RectF(l.listRect.right - dp(5f) - size, top + (rowH - size) / 2f, l.listRect.right - dp(5f), top + (rowH + size) / 2f)
    }

    private fun cardChipHit(l: PanelLayout, x: Float, y: Float): Triple<CardLayout, ChipLayout?, Boolean>? {
        val localY = y - l.listRect.top + scrollY
        val cardRelX = x - (l.rect.left + dp(12f))
        l.cards.forEach { card ->
            if (localY >= card.top && localY <= card.top + card.height) {
                val cardRelY = localY - card.top
                if (card.xRect.contains(cardRelX, cardRelY)) return Triple(card, null, true)
                card.chips.forEach { chip ->
                    if (chip.rect.contains(cardRelX, cardRelY)) return Triple(card, chip, false)
                }
                return Triple(card, null, false)
            }
        }
        return null
    }

    private fun bubbleSourceAt(st: BubbleStageState, x: Float, y: Float): BubbleSource? {
        if (st.bubbleSources.isEmpty()) return null
        val geom = painter.stackGeometry(st.cfg, st.bubbleSources.size)
        val lx = x - st.bubbleOriginX
        val ly = y - st.bubbleOriginY
        val hit = geom.boxes.indexOfFirst { it.tile.contains(lx, ly) || it.tag?.contains(lx, ly) == true }
        return st.bubbleSources.getOrNull(hit)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val st = state ?: return false
        val x = event.x
        val y = event.y
        lastTouchX = x
        val now = SystemClock.uptimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                downY = y
                downAt = now
                lastY = y
                lastTouchX = x
                moved = false
                scrolling = false
                swiping = false
                swipeDx = 0f
                draggingDock = false
                inwardDock = false
                longPressFired = false
                downItem = null
                downChip = null
                downRowIndex = -1
                downKey = null
                target = Target.NONE
                host.onUserInteraction()
                when (st.mode) {
                    BubbleStageMode.DOCK -> {
                        downKeyForDock(st, x, y)
                        if (target == Target.DOCK_ICON) postDelayed(longPressRunnable, LONG_PRESS_MS)
                    }
                    BubbleStageMode.DIALOGUE -> {
                        target = hitHeaderDialogue(st, x, y)
                        if (target == Target.NONE && dialogueLayout.rect.contains(x, y)) {
                            if (dialogueLayout.listRect.contains(x, y)) {
                                val idx = dialogueRowAt(y)
                                if (idx >= 0) {
                                    downRowIndex = idx
                                    downItem = st.panelSource?.items?.getOrNull(idx)
                                    val xr = rowXRect(idx, currentScrollPos(now))
                                    target = if (xr.contains(x, y)) Target.ROW_X else Target.ROW
                                } else {
                                    target = Target.NONE
                                }
                            }
                            dialogueHeld = true
                            host.onDialogueHoldChanged(true)
                        } else if (target == Target.NONE) {
                            val bubble = bubbleSourceAt(st, x, y)
                            if (bubble != null) {
                                target = Target.BUBBLE
                                downKey = bubble.key
                            } else {
                                target = Target.SCRIM
                            }
                        }
                    }
                    BubbleStageMode.FULL -> {
                        target = hitHeaderFull(st, x, y)
                        if (target == Target.NONE && fullLayout.rect.contains(x, y)) {
                            if (!fullLayout.replyBarRect.isEmpty && fullLayout.replyBarRect.contains(x, y)) {
                                target = Target.NONE
                            } else if (fullLayout.listRect.contains(x, y)) {
                                val hit = cardChipHit(fullLayout, x, y)
                                if (hit != null) {
                                    downItem = hit.first.item
                                    downChip = hit.second
                                    target =
                                        when {
                                            hit.third -> Target.CARD_X
                                            hit.second != null -> Target.CHIP
                                            else -> Target.CARD
                                        }
                                } else {
                                    target = Target.CARD
                                    downItem = null
                                }
                                downScrollY = scrollY
                            }
                        } else if (target == Target.NONE) {
                            val bubble = bubbleSourceAt(st, x, y)
                            if (bubble != null) {
                                target = Target.BUBBLE
                                downKey = bubble.key
                            } else {
                                target = Target.SCRIM
                            }
                        }
                    }
                }
                isPressed = true
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = x - downX
                val dy = y - downY
                if (!moved && hypot(dx, dy) > touchSlop) {
                    moved = true
                    when (st.mode) {
                        BubbleStageMode.DOCK -> {
                            if (target == Target.DOCK_ICON || target == Target.DOCK_MORE || target == Target.DOCK_GROUP) {
                                if (abs(dy) > abs(dx) * 1.1f && !inwardDock) {
                                    draggingDock = true
                                    lastY = y
                                    host.onDockDragStart()
                                } else {
                                    val inward = if (st.cfg.dockOnLeft) dx else -dx
                                    inwardDock = inward > 0f || inwardDock
                                }
                            }
                        }
                        BubbleStageMode.DIALOGUE -> {
                            if (target == Target.ROW || target == Target.ROW_X) {
                                if (dx < 0f && abs(dx) > abs(dy)) {
                                    swiping = true
                                    swipeIndex = downRowIndex
                                }
                            }
                        }
                        BubbleStageMode.FULL -> {
                            if (target == Target.CARD || target == Target.CHIP || target == Target.CARD_X) {
                                if (dx < 0f && abs(dx) > abs(dy) && abs(dx) > touchSlop) {
                                    swiping = true
                                } else if (abs(dy) > abs(dx) && abs(dy) > touchSlop) {
                                    scrolling = true
                                    downChip = null
                                    scrollY = (downScrollY - dy).coerceIn(0f, max(0f, fullLayout.contentHeight - fullLayout.listRect.height()))
                                }
                            }
                        }
                    }
                }
                if (draggingDock) {
                    host.onDockDragBy(y - lastY)
                    lastY = y
                } else if (swiping) {
                    swipeDx = min(0f, dx).coerceAtLeast(-dialogueLayout.listRect.width())
                    invalidate()
                } else if (scrolling) {
                    scrollY = (downScrollY - dy).coerceIn(0f, max(0f, fullLayout.contentHeight - fullLayout.listRect.height()))
                    invalidate()
                } else if (moved && target == Target.DOCK_ICON) {
                    removeCallbacks(longPressRunnable)
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                isPressed = false
                removeCallbacks(longPressRunnable)
                if (dialogueHeld) {
                    dialogueHeld = false
                    host.onDialogueHoldChanged(false)
                }
                val dx = x - downX
                if (draggingDock) {
                    draggingDock = false
                    host.onDockDragEnd()
                } else if (swiping) {
                    val threshold = dp(56f)
                    val idx = swipeIndex
                    val item = if (st.mode == BubbleStageMode.FULL) downItem else st.panelSource?.items?.getOrNull(idx)
                    val cleared = swipeDx <= -threshold
                    swiping = false
                    swipeIndex = -1
                    swipeDx = 0f
                    if (cleared && item != null) host.onMessageClear(item)
                    invalidate()
                } else if (scrolling) {
                    scrolling = false
                    invalidate()
                } else if (!moved && !longPressFired && now - downAt <= ViewConfiguration.getLongPressTimeout()) {
                    when (st.mode) {
                        BubbleStageMode.DOCK -> dispatchDockTap(st)
                        BubbleStageMode.DIALOGUE -> dispatchDialogueTap(st)
                        BubbleStageMode.FULL -> dispatchFullTap(st)
                    }
                } else if (inwardDock && st.mode == BubbleStageMode.DOCK) {
                    val inward = if (st.cfg.dockOnLeft) dx else -dx
                    if (inward >= dp(32f)) host.onDockExpandAll() else invalidate()
                }
                draggingDock = false
                inwardDock = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                removeCallbacks(longPressRunnable)
                if (dialogueHeld) {
                    dialogueHeld = false
                    host.onDialogueHoldChanged(false)
                }
                if (draggingDock) host.onDockDragCancel()
                draggingDock = false
                inwardDock = false
                swiping = false
                swipeIndex = -1
                swipeDx = 0f
                scrolling = false
                moved = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun downKeyForDock(st: BubbleStageState, x: Float, y: Float) {
        if (!dockGroupRect.contains(x, y)) {
            target = Target.SCRIM
            return
        }
        dockCellRects.forEachIndexed { index, rect ->
            if (rect.contains(x, y)) {
                if (index < dockSlice.visible.size) {
                    downKey = dockSlice.visible[index].key
                    target = Target.DOCK_ICON
                } else {
                    target = Target.DOCK_MORE
                }
                return
            }
        }
        target = Target.DOCK_GROUP
    }

    private fun dispatchDockTap(st: BubbleStageState) {
        when (target) {
            Target.DOCK_ICON -> downKey?.let { host.onDockIconTap(it) }
            Target.DOCK_MORE -> host.onDockExpandAll()
            Target.DOCK_GROUP, Target.SCRIM -> beginDockCollapse(st)
            else -> Unit
        }
    }

    private fun beginDockCollapse(st: BubbleStageState) {
        if (moved || dockCloseStart >= 0L) return
        dockCloseNotified = false
        if (st.cfg.motion) {
            dockCloseStart = SystemClock.uptimeMillis()
            postInvalidateOnAnimation()
        } else {
            host.onDockCollapse()
        }
    }

    private fun hitHeaderDialogue(st: BubbleStageState, x: Float, y: Float): Target =
        when {
            dialogueLayout.growRect.contains(x, y) -> Target.DIALOGUE_EXPAND
            dialogueLayout.closeRect.contains(x, y) -> Target.DIALOGUE_CLOSE
            !dialogueLayout.rect.contains(x, y) -> Target.NONE
            else -> Target.NONE
        }

    private fun hitHeaderFull(st: BubbleStageState, x: Float, y: Float): Target =
        when {
            fullLayout.shrinkRect.contains(x, y) -> Target.FULL_SHRINK
            fullLayout.dockRect.contains(x, y) -> Target.FULL_DOCK
            fullLayout.closeRect.contains(x, y) -> Target.FULL_CLOSE
            else -> Target.NONE
        }

    private fun dispatchDialogueTap(st: BubbleStageState) {
        when (target) {
            Target.DIALOGUE_EXPAND -> host.onDialogueAll()
            Target.DIALOGUE_CLOSE -> host.onDialogueClose()
            Target.BUBBLE -> downKey?.let { host.onBubbleTap(it) }
            Target.SCRIM -> if (st.cfg.scrimClose) host.onDialogueClose()
            Target.ROW -> downItem?.let { host.onMessageTap(it) }
            Target.ROW_X -> downItem?.let { host.onMessageDismiss(it) }
            else -> Unit
        }
    }

    private fun dispatchFullTap(st: BubbleStageState) {
        when (target) {
            Target.FULL_SHRINK -> host.onFullCollapse()
            Target.FULL_DOCK -> host.onFullDock()
            Target.FULL_CLOSE -> host.onFullClose()
            Target.BUBBLE -> downKey?.let { host.onBubbleTap(it) }
            Target.SCRIM -> if (st.cfg.scrimClose) host.onFullClose()
            Target.CARD -> downItem?.let { host.onMessageTap(it) }
            Target.CARD_X -> downItem?.let { host.onMessageDismiss(it) }
            Target.CHIP -> {
                val item = downItem ?: return
                val chip = downChip ?: return
                when (chip.kind) {
                    ChipKind.REPLY, ChipKind.OPEN -> host.onReplyTap(item)
                    ChipKind.ACTION -> host.onNotificationAction(item, chip.actionIndex)
                }
            }
            else -> Unit
        }
    }

    private companion object {
        const val LONG_PRESS_MS = 420L
        const val DOCK_CLOSE_MS = 240
        const val FLASH_MS = 900f
        const val BREATHE_TOTAL_MS = 900f
        const val COLOR_TEXT = 0xFF1C1C22.toInt()
        const val COLOR_SUB = 0xFF666672.toInt()
        const val COLOR_META = 0xFF858590.toInt()
        const val COLOR_BODY = 0xFF545460.toInt()
        const val COLOR_BLUE = 0xFF007BFF.toInt()
        const val COLOR_RED = 0xFFFF3B30.toInt()
    }
}
