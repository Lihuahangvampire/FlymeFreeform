/*
 * FlymeFreeform — 气泡 v4 全屏舞台：承载三种需要拦截整屏触摸的状态。
 *
 *  - DOCK（贴边态·重叠图标组）：轻遮罩 + 白色磨砂容器内重叠图标；点/向内拖出单个图标 → 该来源回到气泡；
 *    长按图标 → 该来源弹出并直接进入对话；向内滑整组 → 全部展开为气泡；点空白/遮罩 → 收起回把手。
 *  - DIALOGUE（对话消息态）：来源气泡原位高亮，其余气泡压暗；旁侧贴出该来源的详情气泡列
 *    （头部「应用 · N 条 / 全部消息」、可滚动消息卡、底部「收为贴边 / 收起」）。
 *  - FULL（全量消息态）：单来源完整列表面板（可调最大高度与正文行数）。
 *
 * 消息卡通用语义：点按直达来源；× 仅移出气泡（系统通知保留）；左滑清除系统通知。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.mangi.flymefreeform.config.BubbleV4Settings
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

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
)

@SuppressLint("ViewConstructor")
internal class BubbleStageView(
    context: Context,
    private val host: Host,
) : View(context) {

    interface Host {
        fun onUserInteraction()

        fun onScrimTap()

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

        fun onDialogueDock()

        fun onDialogueClose()

        fun onFullCollapse()

        fun onFullDock()

        fun onSourceRemove()

        fun onMessageTap(item: BubbleItem)

        fun onMessageDismiss(item: BubbleItem)

        fun onMessageClear(item: BubbleItem)
    }

    private enum class Target {
        NONE,
        SCRIM,
        BUBBLE,
        DOCK_ICON,
        DOCK_MORE,
        DOCK_BLANK,
        DIALOGUE_ALL,
        DIALOGUE_DOCK,
        DIALOGUE_CLOSE,
        FULL_COLLAPSE,
        FULL_DOCK,
        FULL_REMOVE,
        CARD,
        CARD_X,
    }

    private class CardLayout(
        val item: BubbleItem,
        val top: Float,
        val height: Float,
        val titleLayout: StaticLayout?,
        val bodyLayout: StaticLayout?,
        val titleHeight: Float,
        val bodyHeight: Float,
        val xRect: RectF,
    )

    private val painter = BubblePainter(context)
    private val density = painter.density
    private val spDensity = painter.scaledDensity

    private fun dp(v: Float): Float = v * density

    private fun sp(v: Float): Float = v * spDensity

    private var state: BubbleStageState? = null
    private var cfg: BubbleV4Settings = BubbleV4Settings()

    // ---------------------------------------------------------------- 几何缓存

    private var bubbleBoxes: List<BubbleBox> = emptyList()
    private var bubbleSourceList: List<BubbleSource> = emptyList()
    private var dockGroupRect = RectF()
    private var dockCellRects: List<RectF> = emptyList()
    private var dockSlice: DockGroupSlice = DockGroupSlice(emptyList(), 0)

    private var threadRect = RectF()
    private var allBtnRect = RectF()
    private var footDockRect = RectF()
    private var footCloseRect = RectF()
    private var dialogueListRect = RectF()
    private var firstDetailCardTop = 0f

    private var panelRect = RectF()
    private var panelListRect = RectF()
    private var fullCollapseRect = RectF()
    private var fullDockRect = RectF()
    private var fullRemoveRect = RectF()

    private var cards: List<CardLayout> = emptyList()
    private var listContentHeight = 0f
    private var scrollY = 0f
    private var maxScroll = 0f
    private var cardWidth = 0f
    private var listLeft = 0f
    private var listTop = 0f
    private var listViewportHeight = 0f
    private var isDialogue: Boolean = false
    private var lastPanelKey: String? = null
    private var lastNewKey: String? = null
    private var flashKey: String? = null
    private var flashStart = -1L

    // ---------------------------------------------------------------- 画笔

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val senderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true; color = 0xFF565662.toInt() }
    private val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF858590.toInt() }
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true; color = 0xFF1C1C22.toInt() }
    private val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF545460.toInt() }
    private val buttonTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { isFakeBoldText = true; textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val tmpRect = RectF()
    private val tmpRect2 = RectF()

    // ---------------------------------------------------------------- 触摸状态

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var target = Target.NONE
    private var downKey: String? = null
    private var downIndex = -1
    private var moved = false
    private var decided = false
    private var scrolling = false
    private var swiping = false
    private var swipeDx = 0f
    private var swipeIndex = -1
    private var draggingDock = false
    private var longPressFired = false

    private val longPressRunnable =
        Runnable {
            if (!moved && !longPressFired && target == Target.DOCK_ICON && downKey != null) {
                longPressFired = true
                val key = downKey!!
                invalidate()
                host.onDockIconLongPress(key)
            }
        }

    // ---------------------------------------------------------------- 数据入口

    fun render(newState: BubbleStageState) {
        state = newState
        cfg = newState.cfg
        val panelKey = newState.panelSource?.key
        if (panelKey != lastPanelKey || newState.mode == BubbleStageMode.DOCK) {
            scrollY = 0f
            swipeDx = 0f
            swipeIndex = -1
        }
        lastPanelKey = panelKey
        if (newState.newItemKey != null) {
            scrollY = 0f
            flashKey = newState.newItemKey
            flashStart = SystemClock.uptimeMillis()
        }
        rebuildGeometry(newState)
        invalidate()
    }

    private fun rebuildGeometry(st: BubbleStageState) {
        cfg = st.cfg
        bubbleSourceList = st.bubbleSources
        val geom = painter.stackGeometry(cfg, st.bubbleSources.size)
        bubbleBoxes =
            geom.boxes.map { item ->
                BubbleBox(
                    tile = BubblePainter.offset(item.tile, st.bubbleOriginX, st.bubbleOriginY),
                    tag = item.tag?.let { BubblePainter.offset(it, st.bubbleOriginX, st.bubbleOriginY) },
                )
            }
        dockCellRects = emptyList()
        cards = emptyList()
        maxScroll = 0f
        when (st.mode) {
            BubbleStageMode.DOCK -> rebuildDockGroup(st)
            BubbleStageMode.DIALOGUE -> rebuildDialogue(st)
            BubbleStageMode.FULL -> rebuildFull(st)
        }
    }

    private fun rebuildDockGroup(st: BubbleStageState) {
        dockSlice = sliceDockGroup(st.dockedSources)
        val (w, h) = painter.dockGroupSize(cfg, st.dockedSources.size)
        val left = if (cfg.dockOnLeft) 0f else st.screenWidth - w
        dockGroupRect.set(left, st.dockTopPx, left + w, st.dockTopPx + h)
        dockCellRects = painter.dockGroupCellRects(cfg, dockGroupRect, st.dockedSources.size)
    }

    private fun rebuildDialogue(st: BubbleStageState) {
        isDialogue = true
        val panel = st.panelSource ?: return
        val sourceIndex = st.bubbleSources.indexOfFirst { it.key == panel.key }
        val tile = bubbleBoxes.getOrNull(sourceIndex)?.tile ?: RectF()
        val sideLeft = cfg.dockOnLeft
        val screenW = st.screenWidth.toFloat()
        val available = if (!sideLeft) tile.left - dp(18f) else screenW - tile.right - dp(18f)
        val width = dp(cfg.dialogueWidthDp.toFloat()).coerceIn(dp(196f), max(dp(196f), available))
        cardWidth = width - dp(11f)
        val built = buildCards(panel.items, cardWidth)
        cards = built
        listContentHeight = contentHeight(cards)
        val listPadL = if (sideLeft) dp(9f) else dp(2f)
        val listPadR = if (sideLeft) dp(2f) else dp(9f)
        listLeft = if (sideLeft) (tile.right + dp(8f)) + listPadL else (tile.left - dp(8f) - width) + listPadL
        val threadLeft = listLeft - listPadL
        val headH = dp(28f)
        val footH = dp(28f)
        val gap = dp(6f)
        val maxThreadH = min(st.screenHeight * 0.72f, (st.screenHeight - st.safeTop - st.safeBottom).toFloat()).coerceAtLeast(dp(160f))
        val desiredThreadH = headH + footH + gap * 2f + max(listContentHeight, dp(56f)) + dp(4f)
        val threadH = min(desiredThreadH, maxThreadH)
        val listH = (threadH - headH - footH - gap * 2f).coerceAtLeast(dp(40f))
        val top = (tile.top - dp(2f)).coerceIn(st.safeTop.toFloat(), max(st.safeTop.toFloat(), st.screenHeight - st.safeBottom - threadH))
        threadRect.set(threadLeft, top, threadLeft + width, top + threadH)
        val listTopY = top + headH + gap
        dialogueListRect.set(listLeft, listTopY, listLeft + cardWidth, listTopY + listH)
        listTop = dialogueListRect.top
        listViewportHeight = dialogueListRect.height()
        maxScroll = max(0f, listContentHeight - listViewportHeight)
        firstDetailCardTop = listTop
        layoutDialogueButtons(st, panel, top, headH, footH, threadLeft, threadLeft + width)
    }

    private fun layoutDialogueButtons(
        st: BubbleStageState,
        panel: BubbleSource,
        top: Float,
        headH: Float,
        footH: Float,
        left: Float,
        right: Float,
    ) {
        val sideLeft = cfg.dockOnLeft
        val titleText = "${panel.appName} · ${panel.count} 条"
        textPaint.textSize = sp(10.5f)
        textPaint.isFakeBoldText = true
        val dotW = dp(6f)
        val titleTextW = textPaint.measureText(titleText)
        val titleW = titleTextW + dotW + dp(5f) + dp(18f)
        val titleH = dp(24f)
        buttonTextPaint.textSize = sp(10f)
        val allW = buttonTextPaint.measureText("全部消息") + dp(18f)
        val btnH = dp(24f)
        val centerY = top + headH / 2f
        if (!sideLeft) {
            allBtnRect.set(right - allW, centerY - btnH / 2f, right, centerY + btnH / 2f)
            tmpRect.set(left, centerY - titleH / 2f, left + titleW, centerY + titleH / 2f)
        } else {
            allBtnRect.set(left, centerY - btnH / 2f, left + allW, centerY + btnH / 2f)
            tmpRect.set(right - titleW, centerY - titleH / 2f, right, centerY + titleH / 2f)
        }
        dialogueTitleRect.set(tmpRect)
        dialogueTitleText = titleText
        dialogueTitleDot = dotW

        val dockW = measurePill("收为贴边", sp(10.5f), dp(10f))
        val closeW = measurePill("收起", sp(10.5f), dp(10f))
        val pillH = dp(26f)
        val footCenterY = threadRect.bottom - footH / 2f
        if (!sideLeft) {
            footCloseRect.set(right - closeW, footCenterY - pillH / 2f, right, footCenterY + pillH / 2f)
            footDockRect.set(footCloseRect.left - dp(6f) - dockW, footCenterY - pillH / 2f, footCloseRect.left - dp(6f), footCenterY + pillH / 2f)
        } else {
            footDockRect.set(left, footCenterY - pillH / 2f, left + dockW, footCenterY + pillH / 2f)
            footCloseRect.set(footDockRect.right + dp(6f), footCenterY - pillH / 2f, footDockRect.right + dp(6f) + closeW, footCenterY + pillH / 2f)
        }
    }

    private var dialogueTitleRect = RectF()
    private var dialogueTitleText: String = ""
    private var dialogueTitleDot: Float = 0f

    private fun rebuildFull(st: BubbleStageState) {
        isDialogue = false
        val panel = st.panelSource ?: return
        val screenW = st.screenWidth.toFloat()
        val panelW = min(dp(338f), screenW - dp(24f))
        cardWidth = panelW - dp(20f)
        cards = buildCards(panel.items, cardWidth)
        listContentHeight = contentHeight(cards)
        val headH = dp(52f)
        val subH = dp(30f)
        val padTop = dp(9f)
        val padBottom = dp(11f)
        val naturalH = headH + subH + padTop + listContentHeight + padBottom
        val maxH = st.screenHeight * (cfg.fullHeightPercent / 100f)
        val panelH = min(naturalH, maxH).coerceAtLeast(dp(132f))
        val left = if (cfg.dockOnLeft) dp(12f) else screenW - dp(12f) - panelW
        val top =
            if (cfg.stackYPercent < 48) {
                (st.safeTop + dp(8f)).toFloat()
            } else {
                (st.screenHeight - st.safeBottom - dp(12f) - panelH).coerceAtLeast(st.safeTop + dp(4f))
            }
        panelRect.set(left, top, left + panelW, top + panelH)
        val listTopY = top + headH + subH
        val listH = (panelH - headH - subH - padTop - padBottom).coerceAtLeast(dp(20f))
        panelListRect.set(left + dp(10f), listTopY + padTop, left + panelW - dp(10f), listTopY + padTop + listH)
        listLeft = panelListRect.left
        listTop = panelListRect.top
        listViewportHeight = panelListRect.height()
        maxScroll = max(0f, listContentHeight - listViewportHeight)

        // 顶部按钮：「收起」「贴边」从右往左排。
        val pillH = dp(26f)
        val centerY = top + dp(13f) + dp(27f) / 2f + dp(2f)
        val dockW = measurePill("贴边", sp(11f), dp(9f))
        val collapseW = measurePill("收起", sp(11f), dp(9f))
        fullDockRect.set(left + panelW - dp(13f) - dockW, centerY - pillH / 2f, left + panelW - dp(13f), centerY + pillH / 2f)
        fullCollapseRect.set(fullDockRect.left - dp(5f) - collapseW, centerY - pillH / 2f, fullDockRect.left - dp(5f), centerY + pillH / 2f)
        textPaint.textSize = sp(10.5f)
        textPaint.isFakeBoldText = true
        val removeW = textPaint.measureText("此来源移出")
        val subCenterY = top + headH + subH / 2f
        fullRemoveRect.set(
            left + panelW - dp(13f) - removeW - dp(8f),
            subCenterY - dp(14f),
            left + panelW - dp(13f) + dp(4f),
            subCenterY + dp(14f),
        )
    }

    private fun measurePill(text: String, textSize: Float, padH: Float): Float {
        buttonTextPaint.textSize = textSize
        return buttonTextPaint.measureText(text) + padH * 2f
    }

    private fun contentHeight(layouts: List<CardLayout>): Float {
        if (layouts.isEmpty()) return 0f
        val gap = dp(8f)
        var total = 0f
        layouts.forEachIndexed { index, card ->
            total += card.height + if (index < layouts.lastIndex) gap else 0f
        }
        return total
    }

    private fun buildCards(items: List<BubbleItem>, width: Float): List<CardLayout> {
        if (items.isEmpty() || width <= 0f) return emptyList()
        val padL = dp(12f)
        val padR = dp(31f)
        val padV = dp(10f)
        val textW = (width - padL - padR).toInt().coerceAtLeast(1)
        val headH = sp(10.5f) * 1.30f
        val gap = dp(8f)
        var y = 0f
        val result = ArrayList<CardLayout>(items.size)
        items.forEach { item ->
            val payload = item.payload
            val titleText = payload.title.ifBlank { payload.appName }
            titlePaint.textSize = sp(13.5f)
            titlePaint.isFakeBoldText = true
            val titleLayout =
                StaticLayout.Builder
                    .obtain(titleText, 0, titleText.length, titlePaint, textW)
                    .setMaxLines(2)
                    .setEllipsize(TextUtils.TruncateAt.END)
                    .setIncludePad(false)
                    .build()
            bodyPaint.textSize = sp(12.3f)
            val bodyText = payload.body
            val bodyLayout =
                if (bodyText.isNotEmpty()) {
                    val maxLines = cfg.fullBodyMaxLines
                    val builder =
                        StaticLayout.Builder
                            .obtain(bodyText, 0, bodyText.length, bodyPaint, textW)
                            .setIncludePad(false)
                            .setLineSpacing(0f, 1.18f)
                    if (maxLines > 0) {
                        builder.setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END)
                    }
                    builder.build()
                } else {
                    null
                }
            val titleH = titleLayout.height.toFloat()
            val bodyH = (bodyLayout?.height ?: 0).toFloat()
            val height = padV + headH + dp(2f) + titleH + if (bodyH > 0f) dp(3f) + bodyH else 0f + padV
            val xRect = RectF(width - dp(7f) - dp(22f), dp(7f), width - dp(7f), dp(7f) + dp(22f))
            result += CardLayout(item, y, height, titleLayout, bodyLayout, titleH, bodyH, xRect)
            y += height + gap
        }
        return result
    }

    // ---------------------------------------------------------------- 绘制

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val st = state ?: return
        when (st.mode) {
            BubbleStageMode.DOCK -> drawDockStage(canvas, st)
            BubbleStageMode.DIALOGUE -> drawDialogueStage(canvas, st)
            BubbleStageMode.FULL -> drawFullStage(canvas, st)
        }
        val now = SystemClock.uptimeMillis()
        val flashing = flashKey != null && flashStart > 0L && now - flashStart < 900L
        val breathing =
            st.mode == BubbleStageMode.DOCK &&
                cfg.motion &&
                st.breatheKey != null &&
                st.breatheStartMs >= 0L &&
                now - st.breatheStartMs < 900L
        if ((flashing || breathing) && cfg.motion) postInvalidateOnAnimation()
    }

    private fun drawScrim(canvas: Canvas, color: Int) {
        fillPaint.shader = null
        fillPaint.color = color
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fillPaint)
    }

    private fun drawDockStage(canvas: Canvas, st: BubbleStageState) {
        drawScrim(canvas, COLOR_SCRIM_DOCK)
        drawBubbles(canvas, sourceKey = null)
        val breatheT = stageBreatheT(st)
        painter.drawDockGroup(
            canvas = canvas,
            rect = dockGroupRect,
            docked = st.dockedSources,
            cfg = cfg,
            onLeft = cfg.dockOnLeft,
            breatheKey = st.breatheKey,
            breatheT = breatheT,
        )
    }

    private fun drawDialogueStage(canvas: Canvas, st: BubbleStageState) {
        drawScrim(canvas, COLOR_SCRIM_DIALOGUE)
        val panel = st.panelSource ?: return
        drawBubbles(canvas, sourceKey = panel.key)
        drawDialogue(canvas, st, panel)
    }

    private fun drawFullStage(canvas: Canvas, st: BubbleStageState) {
        drawScrim(canvas, COLOR_SCRIM_FULL)
        val panel = st.panelSource ?: return
        drawFullPanel(canvas, st, panel)
    }

    private fun drawBubbles(canvas: Canvas, sourceKey: String?) {
        if (bubbleSourceList.isEmpty()) return
        val geom = painter.stackGeometry(cfg, bubbleSourceList.size)
        for (index in bubbleSourceList.indices) {
            val item = bubbleBoxes.getOrNull(index) ?: continue
            val source = bubbleSourceList[index]
            val dimmed = sourceKey != null && source.key != sourceKey
            painter.drawBubbleItem(
                canvas = canvas,
                tile = item.tile,
                tag = item.tag,
                contentWidth = geom.contentWidth,
                source = source,
                cfg = cfg,
                opts =
                    BubbleDrawOptions(
                        onLeft = cfg.dockOnLeft,
                        isSource = sourceKey != null && source.key == sourceKey,
                        dimmed = dimmed,
                    ),
            )
        }
    }

    private fun stageBreatheT(st: BubbleStageState): Float {
        if (!cfg.motion || st.breatheKey == null || st.breatheStartMs < 0L) return -1f
        val t = (SystemClock.uptimeMillis() - st.breatheStartMs) / BREATHE_TOTAL_MS
        return if (t in 0f..0.999f) t else -1f
    }

    private fun drawDialogue(canvas: Canvas, st: BubbleStageState, panel: BubbleSource) {
        val sideLeft = cfg.dockOnLeft
        // 头部：标题胶囊 + 全部消息按钮
        val titleRect = dialogueTitleRect
        drawFrostedPill(canvas, titleRect, 0xD9FAFAFC.toInt(), dp(0.5f))
        textPaint.textSize = sp(10.5f)
        textPaint.isFakeBoldText = true
        textPaint.color = 0xFF3C3C47.toInt()
        val dotR = dialogueTitleDot / 2f
        fillPaint.shader = null
        fillPaint.color = painter.appColor(panel)
        canvas.drawCircle(titleRect.left + dp(9f) + dotR, titleRect.centerY(), dotR, fillPaint)
        val titleBaseline = titleRect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(dialogueTitleText, titleRect.left + dp(9f) + dialogueTitleDot + dp(5f), titleBaseline, textPaint)

        drawDarkPill(canvas, allBtnRect, "全部消息", sp(10f), dp(9f), primary = true)

        // 消息详情气泡列
        val save = canvas.save()
        canvas.clipRect(dialogueListRect)
        drawCards(canvas, sideLeft, firstDetail = true)
        canvas.restoreToCount(save)

        // 首条详情气泡的小尾巴，指向来源气泡。
        if (cards.isNotEmpty() && cards[0].top + dp(10f) >= scrollY - dp(20f)) {
            val cardRight = threadRect.right - dp(9f)
            val cardLeft = threadRect.left + dp(2f)
            val tailY = firstDetailCardTop + dp(15f) - scrollY
            if (tailY > threadRect.top + dp(28f) && tailY < threadRect.bottom - dp(28f)) {
                fillPaint.shader = null
                fillPaint.color = 0xF5FCFCFF.toInt()
                path.reset()
                if (!sideLeft) {
                    path.moveTo(cardRight - dp(2f), tailY - dp(6f))
                    path.lineTo(cardRight - dp(2f), tailY + dp(6f))
                    path.lineTo(cardRight + dp(7f), tailY)
                } else {
                    path.moveTo(cardLeft + dp(2f), tailY - dp(6f))
                    path.lineTo(cardLeft + dp(2f), tailY + dp(6f))
                    path.lineTo(cardLeft - dp(7f), tailY)
                }
                path.close()
                canvas.drawPath(path, fillPaint)
            }
        }

        // 底部按钮
        drawLightPill(canvas, footDockRect, "收为贴边", sp(10.5f), dp(10f))
        drawDarkPill(canvas, footCloseRect, "收起", sp(10.5f), dp(10f), primary = true)
    }

    private fun drawFullPanel(canvas: Canvas, st: BubbleStageState, panel: BubbleSource) {
        val sideLeft = cfg.dockOnLeft
        // 面板阴影 + 背景
        fillPaint.shader = null
        fillPaint.color = 0x330F121C
        tmpRect.set(panelRect.left, panelRect.top + dp(10f), panelRect.right, panelRect.bottom + dp(10f))
        canvas.drawRoundRect(tmpRect, dp(28f), dp(28f), fillPaint)
        fillPaint.color = 0xF5F7F7FA.toInt()
        canvas.drawRoundRect(panelRect, dp(28f), dp(28f), fillPaint)
        strokePaint.color = 0xD1FFFFFF.toInt()
        strokePaint.strokeWidth = dp(1f)
        canvas.drawRoundRect(panelRect, dp(28f), dp(28f), strokePaint)

        // 头部图标 + 标题 + 计数
        val iconSize = dp(27f)
        val iconLeft = panelRect.left + dp(13f)
        val iconTop = panelRect.top + dp(13f)
        tmpRect.set(iconLeft, iconTop, iconLeft + iconSize, iconTop + iconSize)
        painter.drawAppIcon(canvas, tmpRect, panel.latest.payload, panel.appName, dp(9f), iconSize * 0.46f)
        val titleX = iconLeft + iconSize + dp(8f)
        textPaint.isFakeBoldText = true
        textPaint.textSize = sp(14f)
        textPaint.color = 0xFF1C1C22.toInt()
        val titleMax = (fullCollapseRect.left - dp(6f) - titleX).coerceAtLeast(dp(40f))
        val titleText = ellipsize("${panel.appName} · 全部消息", textPaint, titleMax)
        canvas.drawText(titleText, titleX, iconTop + dp(12f), textPaint)
        textPaint.isFakeBoldText = false
        textPaint.textSize = sp(10.5f)
        textPaint.color = 0xFF83838E.toInt()
        canvas.drawText("${panel.count} 条", titleX, iconTop + dp(27f), textPaint)

        drawLightPill(canvas, fullCollapseRect, "收起", sp(11f), dp(9f))
        drawDarkPill(canvas, fullDockRect, "贴边", sp(11f), dp(9f), primary = true)

        // 副标题行 + 分割线
        val subCenterY = panelRect.top + dp(52f) + dp(15f)
        fillPaint.color = 0x0F14141E
        canvas.drawRect(panelRect.left + dp(1f), panelRect.top + dp(82f), panelRect.right - dp(1f), panelRect.top + dp(82f) + max(1f, dp(0.75f)), fillPaint)
        textPaint.textSize = sp(10f)
        textPaint.color = 0xFF8A8A95.toInt()
        val hint = ellipsize("点消息直达来源 · 左滑清除通知 · × 仅移出气泡", textPaint, (fullRemoveRect.left - dp(8f) - (panelRect.left + dp(13f))).coerceAtLeast(dp(20f)))
        val hintBaseline = subCenterY - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(hint, panelRect.left + dp(13f), hintBaseline, textPaint)
        textPaint.isFakeBoldText = true
        textPaint.textSize = sp(10.5f)
        textPaint.color = BubblePainter.COLOR_ACCENT_BLUE_SOFT
        val removeText = "此来源移出"
        val removeX = fullRemoveRect.right - dp(4f) - textPaint.measureText(removeText)
        canvas.drawText(removeText, removeX, hintBaseline, textPaint)

        // 列表
        val save = canvas.save()
        canvas.clipRect(panelListRect)
        if (cards.isEmpty()) {
            textPaint.isFakeBoldText = false
            textPaint.textSize = sp(12f)
            textPaint.color = 0xFF8B8B96.toInt()
            val emptyText = "没有可展示的消息"
            canvas.drawText(emptyText, panelListRect.centerX() - textPaint.measureText(emptyText) / 2f, panelListRect.top + dp(32f), textPaint)
        } else {
            drawCards(canvas, sideLeft, firstDetail = false)
        }
        canvas.restoreToCount(save)
    }

    private fun drawCards(canvas: Canvas, sideLeft: Boolean, firstDetail: Boolean) {
        if (cards.isEmpty()) return
        val drawLeft = listLeft
        val drawTop = listTop - scrollY
        val gap = dp(8f)
        for (index in cards.indices) {
            val card = cards[index]
            val top = drawTop + card.top
            if (top + card.height < listTop - dp(2f) || top > listTop + listViewportHeight + dp(2f)) continue
            val swipe = if (index == swipeIndex) swipeDx else 0f
            drawCard(canvas, card, drawLeft + swipe, top, sideLeft, firstDetail && index == 0, swipe)
        }
    }

    private fun drawCard(
        canvas: Canvas,
        card: CardLayout,
        left: Float,
        top: Float,
        sideLeft: Boolean,
        firstDetail: Boolean,
        swipeDx: Float,
    ) {
        val w = cardWidth
        val h = card.height
        val save = canvas.save()
        canvas.translate(left, top)

        val flashT = if (card.item.notificationKey == flashKey && cfg.motion) {
            val elapsed = SystemClock.uptimeMillis() - flashStart
            if (elapsed in 0L..900L) 1f - elapsed / 900f else 0f
        } else {
            0f
        }
        val swipeProgress = (-swipeDx / dp(96f)).coerceIn(0f, 1f)
        // 阴影
        fillPaint.shader = null
        fillPaint.color = 0x1A0F121C
        canvas.drawRoundRect(RectF(dp(1f), dp(4f), w - dp(1f), h + dp(4f)), dp(15f), dp(15f), fillPaint)

        // 背景：左滑时泛红，新消息时泛蓝。
        var bg = 0xF5FCFCFF.toInt()
        if (swipeProgress > 0f) bg = blendColor(bg, 0xFFFFE4E1.toInt(), swipeProgress * 0.9f)
        if (flashT > 0f) bg = blendColor(bg, 0xFFDCEBFF.toInt(), flashT * 0.75f)
        fillPaint.color = bg
        if (firstDetail) {
            val r = dp(18f)
            val small = dp(6f)
            val radii =
                if (sideLeft) floatArrayOf(small, small, r, r, r, r, r, r) else floatArrayOf(r, r, small, small, r, r, r, r)
            path.reset()
            path.addRoundRect(0f, 0f, w, h, radii, Path.Direction.CW)
            canvas.drawPath(path, fillPaint)
            strokePaint.color = 0xF0FFFFFF.toInt()
            strokePaint.strokeWidth = dp(1f)
            canvas.drawPath(path, strokePaint)
        } else {
            val r = if (isDialogue) dp(18f) else dp(15f)
            canvas.drawRoundRect(0f, 0f, w, h, r, r, fillPaint)
            strokePaint.color = 0xE6FFFFFF.toInt()
            strokePaint.strokeWidth = dp(1f)
            canvas.drawRoundRect(0f, 0f, w, h, r, r, strokePaint)
        }

        // 头部：发送者 + 时间
        val padL = dp(12f)
        val padR = dp(31f)
        val padV = dp(10f)
        senderPaint.textSize = sp(10.5f)
        timePaint.textSize = sp(10.5f)
        val headBaseline = padV - senderPaint.ascent()
        val senderText = ellipsize(card.item.payload.sender.ifBlank { card.item.payload.appName }, senderPaint, w - padL - padR - dp(46f))
        canvas.drawText(senderText, padL, headBaseline, senderPaint)
        val timeText = card.item.payload.time
        if (timeText.isNotEmpty()) {
            canvas.drawText(timeText, w - padR - timePaint.measureText(timeText), headBaseline, timePaint)
        }

        // 标题 / 正文
        var y = padV + (sp(10.5f) * 1.30f) + dp(2f)
        card.titleLayout?.let { layout ->
            val s = canvas.save()
            canvas.translate(padL, y)
            layout.draw(canvas)
            canvas.restoreToCount(s)
        }
        y += card.titleHeight
        card.bodyLayout?.let { layout ->
            y += dp(3f)
            val s = canvas.save()
            canvas.translate(padL, y)
            layout.draw(canvas)
            canvas.restoreToCount(s)
        }

        // × 仅移出气泡
        val xc = card.xRect.centerX()
        val yc = card.xRect.centerY()
        fillPaint.color = 0x0F14141E
        canvas.drawCircle(xc, yc, dp(11f), fillPaint)
        strokePaint.color = 0xFF6F6F7A.toInt()
        strokePaint.strokeWidth = dp(1.4f)
        strokePaint.strokeCap = Paint.Cap.ROUND
        val cross = dp(3.4f)
        canvas.drawLine(xc - cross, yc - cross, xc + cross, yc + cross, strokePaint)
        canvas.drawLine(xc - cross, yc + cross, xc + cross, yc - cross, strokePaint)
        canvas.restoreToCount(save)
    }

    private fun drawFrostedPill(canvas: Canvas, rect: RectF, color: Int, radius: Float) {
        fillPaint.shader = null
        fillPaint.color = 0x1A0F121C
        tmpRect.set(rect.left, rect.top + dp(2f), rect.right, rect.bottom + dp(2f))
        canvas.drawRoundRect(tmpRect, rect.height() / 2f, rect.height() / 2f, fillPaint)
        fillPaint.color = color
        canvas.drawRoundRect(rect, radius.coerceAtLeast(rect.height() / 2f), radius.coerceAtLeast(rect.height() / 2f), fillPaint)
    }

    private fun drawLightPill(canvas: Canvas, rect: RectF, text: String, textSize: Float, padH: Float) {
        drawFrostedPill(canvas, rect, 0xDFFAFAFC.toInt(), rect.height() / 2f)
        buttonTextPaint.textSize = textSize
        buttonTextPaint.color = 0xFF43434E.toInt()
        val baseline = rect.centerY() - (buttonTextPaint.ascent() + buttonTextPaint.descent()) / 2f
        canvas.drawText(text, rect.centerX(), baseline, buttonTextPaint)
    }

    private fun drawDarkPill(canvas: Canvas, rect: RectF, text: String, textSize: Float, padH: Float, primary: Boolean) {
        fillPaint.shader = null
        fillPaint.color = 0x33000000
        tmpRect.set(rect.left, rect.top + dp(2f), rect.right, rect.bottom + dp(2f))
        canvas.drawRoundRect(tmpRect, rect.height() / 2f, rect.height() / 2f, fillPaint)
        fillPaint.color = if (primary) 0xFF1B1B20.toInt() else 0xF0FAFAFC.toInt()
        canvas.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, fillPaint)
        buttonTextPaint.textSize = textSize
        buttonTextPaint.color = if (primary) 0xFFFFFFFF.toInt() else 0xFF43434E.toInt()
        val baseline = rect.centerY() - (buttonTextPaint.ascent() + buttonTextPaint.descent()) / 2f
        canvas.drawText(text, rect.centerX(), baseline, buttonTextPaint)
    }

    private fun ellipsize(text: String, paint: TextPaint, maxWidth: Float): String {
        if (text.isEmpty() || paint.measureText(text) <= maxWidth) return text
        return TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString()
    }

    private fun blendColor(from: Int, to: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val a = (android.graphics.Color.alpha(from) * (1 - t) + android.graphics.Color.alpha(to) * t).toInt()
        val r = (android.graphics.Color.red(from) * (1 - t) + android.graphics.Color.red(to) * t).toInt()
        val g = (android.graphics.Color.green(from) * (1 - t) + android.graphics.Color.green(to) * t).toInt()
        val b = (android.graphics.Color.blue(from) * (1 - t) + android.graphics.Color.blue(to) * t).toInt()
        return android.graphics.Color.argb(a, r, g, b)
    }

    // ---------------------------------------------------------------- 命中测试

    private fun hitBubbleIndex(x: Float, y: Float): Int {
        for (index in bubbleBoxes.indices) {
            val item = bubbleBoxes[index]
            if (item.tile.contains(x, y)) return index
            val tag = item.tag
            if (tag != null && tag.contains(x, y)) return index
        }
        return -1
    }

    private fun hitCardIndex(x: Float, y: Float, list: RectF): Int {
        if (!list.contains(x, y)) return -1
        val localY = y - (listTop - scrollY)
        for (index in cards.indices) {
            val card = cards[index]
            if (localY >= card.top && localY <= card.top + card.height && x >= listLeft && x <= listLeft + cardWidth) return index
        }
        return -1
    }

    private fun hitCardX(index: Int, x: Float, y: Float): Boolean {
        val card = cards.getOrNull(index) ?: return false
        val cardTop = listTop - scrollY + card.top
        val cardLeft = listLeft + (if (index == swipeIndex) swipeDx else 0f)
        val xRect = RectF(cardLeft + card.xRect.left, cardTop + card.xRect.top, cardLeft + card.xRect.right, cardTop + card.xRect.bottom)
        xRect.inset(-dp(5f), -dp(5f))
        return xRect.contains(x, y)
    }

    private fun resolveTarget(st: BubbleStageState, x: Float, y: Float): Target {
        when (st.mode) {
            BubbleStageMode.DOCK -> {
                for (index in dockCellRects.indices) {
                    if (dockCellRects[index].contains(x, y)) {
                        return if (index < dockSlice.visible.size) Target.DOCK_ICON else Target.DOCK_MORE
                    }
                }
                if (dockGroupRect.contains(x, y)) return Target.DOCK_BLANK
                val bubbleIndex = hitBubbleIndex(x, y)
                if (bubbleIndex >= 0) return Target.BUBBLE
                return Target.SCRIM
            }

            BubbleStageMode.DIALOGUE -> {
                if (threadRect.contains(x, y)) {
                    if (allBtnRect.contains(x, y)) return Target.DIALOGUE_ALL
                    if (footDockRect.contains(x, y)) return Target.DIALOGUE_DOCK
                    if (footCloseRect.contains(x, y)) return Target.DIALOGUE_CLOSE
                    val cardIndex = hitCardIndex(x, y, dialogueListRect)
                    if (cardIndex >= 0) {
                        return if (hitCardX(cardIndex, x, y)) Target.CARD_X else Target.CARD
                    }
                    return Target.NONE
                }
                val bubbleIndex = hitBubbleIndex(x, y)
                if (bubbleIndex >= 0) return Target.BUBBLE
                return Target.SCRIM
            }

            BubbleStageMode.FULL -> {
                if (panelRect.contains(x, y)) {
                    if (fullCollapseRect.contains(x, y)) return Target.FULL_COLLAPSE
                    if (fullDockRect.contains(x, y)) return Target.FULL_DOCK
                    if (fullRemoveRect.contains(x, y)) return Target.FULL_REMOVE
                    val cardIndex = hitCardIndex(x, y, panelListRect)
                    if (cardIndex >= 0) {
                        return if (hitCardX(cardIndex, x, y)) Target.CARD_X else Target.CARD
                    }
                    return Target.NONE
                }
                return Target.SCRIM
            }
        }
    }

    // ---------------------------------------------------------------- 触摸

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val st = state ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                host.onUserInteraction()
                downX = event.x
                downY = event.y
                lastY = event.y
                moved = false
                decided = false
                scrolling = false
                swiping = false
                swipeDx = 0f
                swipeIndex = -1
                draggingDock = false
                longPressFired = false
                target = resolveTarget(st, event.x, event.y)
                downKey = null
                downIndex = -1
                when (target) {
                    Target.BUBBLE -> {
                        val index = hitBubbleIndex(event.x, event.y)
                        downKey = bubbleSourceList.getOrNull(index)?.key
                    }
                    Target.DOCK_ICON -> {
                        val index = dockCellRects.indexOfFirst { it.contains(event.x, event.y) }
                        downKey = dockSlice.visible.getOrNull(index)?.key
                    }
                    Target.CARD, Target.CARD_X -> {
                        val list = if (st.mode == BubbleStageMode.DIALOGUE) dialogueListRect else panelListRect
                        downIndex = hitCardIndex(event.x, event.y, list)
                    }
                    else -> Unit
                }
                removeCallbacks(longPressRunnable)
                if (target == Target.DOCK_ICON && downKey != null) postDelayed(longPressRunnable, LONG_PRESS_MS)
                isPressed = true
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - downX
                val dy = event.y - downY
                if (hypot(dx, dy) > touchSlop) {
                    if (!moved) removeCallbacks(longPressRunnable)
                    moved = true
                }
                when (st.mode) {
                    BubbleStageMode.DOCK -> {
                        if (target == Target.DOCK_ICON || target == Target.DOCK_MORE || target == Target.DOCK_BLANK) {
                            if (!decided && moved) {
                                decided = true
                                if (abs(dy) > abs(dx) * 1.1f) {
                                    draggingDock = true
                                    host.onDockDragStart()
                                    lastY = downY
                                }
                            }
                            if (draggingDock) {
                                host.onDockDragBy(event.y - lastY)
                                lastY = event.y
                            }
                        }
                        if (target == Target.CARD_X && moved) target = Target.NONE
                    }

                    BubbleStageMode.DIALOGUE, BubbleStageMode.FULL -> {
                        if (target == Target.CARD && downIndex in cards.indices) {
                            if (!decided && moved) {
                                if (abs(dx) > abs(dy) * 1.2f && dx < 0f) {
                                    swiping = true
                                    swipeIndex = downIndex
                                    decided = true
                                } else if (abs(dy) >= abs(dx)) {
                                    scrolling = true
                                    decided = true
                                    lastY = downY
                                }
                            }
                            if (scrolling) {
                                scrollBy(-(event.y - lastY))
                                lastY = event.y
                            } else if (swiping) {
                                swipeDx = dx.coerceIn(-dp(120f), 0f)
                                invalidate()
                            }
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                isPressed = false
                val dx = event.x - downX
                val dy = event.y - downY
                when (st.mode) {
                    BubbleStageMode.DOCK -> handleDockUp(st, dx, dy)
                    BubbleStageMode.DIALOGUE -> handlePanelUp(st, dx, dy)
                    BubbleStageMode.FULL -> handlePanelUp(st, dx, dy)
                }
                resetTouchAfterUp()
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                isPressed = false
                if (draggingDock) host.onDockDragCancel()
                resetTouchAfterUp()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handleDockUp(st: BubbleStageState, dx: Float, dy: Float) {
        if (longPressFired) return
        val sideLeft = cfg.dockOnLeft
        val inward = if (sideLeft) dx else -dx
        when {
            draggingDock -> host.onDockDragEnd()
            moved -> {
                if (target == Target.DOCK_ICON && inward >= dp(28f)) {
                    downKey?.let(host::onDockIconTap)
                } else if ((target == Target.DOCK_BLANK || target == Target.DOCK_MORE) && inward >= dp(32f)) {
                    host.onDockExpandAll()
                }
            }
            else -> {
                when (target) {
                    Target.DOCK_ICON -> downKey?.let(host::onDockIconTap)
                    Target.DOCK_MORE -> host.onDockExpandAll()
                    Target.DOCK_BLANK -> host.onDockCollapse()
                    Target.BUBBLE -> downKey?.let(host::onBubbleTap)
                    Target.SCRIM -> host.onScrimTap()
                    else -> Unit
                }
            }
        }
    }

    private fun handlePanelUp(st: BubbleStageState, dx: Float, dy: Float) {
        if (swiping) {
            val card = cards.getOrNull(swipeIndex)
            if (card != null && swipeDx <= -dp(64f)) {
                host.onMessageClear(card.item)
            }
            swipeDx = 0f
            return
        }
        if (scrolling || moved) return
        when (target) {
            Target.DIALOGUE_ALL -> host.onDialogueAll()
            Target.DIALOGUE_DOCK -> host.onDialogueDock()
            Target.DIALOGUE_CLOSE -> host.onDialogueClose()
            Target.FULL_COLLAPSE -> host.onFullCollapse()
            Target.FULL_DOCK -> host.onFullDock()
            Target.FULL_REMOVE -> host.onSourceRemove()
            Target.CARD, Target.CARD_X -> {
                val card = cards.getOrNull(downIndex) ?: return
                if (target == Target.CARD_X) host.onMessageDismiss(card.item) else host.onMessageTap(card.item)
            }
            Target.BUBBLE -> downKey?.let(host::onBubbleTap)
            Target.SCRIM -> {
                if (st.mode == BubbleStageMode.FULL) host.onFullCollapse() else if (cfg.scrimClose) host.onDialogueClose()
            }
            else -> Unit
        }
    }

    private fun resetTouchAfterUp() {
        target = Target.NONE
        downKey = null
        downIndex = -1
        moved = false
        decided = false
        scrolling = false
        swiping = false
        draggingDock = false
        longPressFired = false
        swipeIndex = -1
        swipeDx = 0f
    }

    private fun scrollBy(delta: Float) {
        val next = (scrollY + delta).coerceIn(0f, maxScroll)
        if (next != scrollY) {
            scrollY = next
            invalidate()
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private companion object {
        const val LONG_PRESS_MS = 420L
        const val BREATHE_TOTAL_MS = 900f
        const val COLOR_SCRIM_FULL = 0x42150F1C
        const val COLOR_SCRIM_DIALOGUE = 0x2B150F1C
        const val COLOR_SCRIM_DOCK = 0x0A150F1C
    }
}