/*
 * FlymeFreeform — 气泡 v5 的单容器悬浮层。
 *
 * 一个 View 负责三种形态的绘制、手势与过渡动画：
 *  - 消息提示（键形长条，从锚点下方向上弹出，4 秒进度条 / 右滑收成把手）；
 *  - 贴边把手（只露容器与首图标 1/3，多应用时底部叠影，竖向拖动改锚点）；
 *  - 展开图标组（同一容器右缘固定、上边界向上生长，点图标打开应用、向内滑 / 点空白收回）。
 *
 * 与原型一致：提示收成把手、把手展开、图标组收回都由同一个 frame 插值完成；
 * 交接时只改窗口边界，不改容器几何，避免“收成把手后又二次刷新一次”的重影。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@SuppressLint("ViewConstructor")
internal class BubbleOverlayView(
    context: Context,
    private val host: Host,
) : View(context) {

    interface Host {
        fun onHintEnterEnd()

        fun onHintTimeout()

        fun onHintTap()

        fun onHintSwipeDock()

        fun onHintDragCancel()

        fun onEdgeTap()

        fun onEdgeDragBy(dy: Float)

        fun onEdgeDragEnd(dy: Float)

        fun onEdgeDragCancel()

        fun onIconTap(key: String)

        fun onExpandedTapEmpty()

        fun onExpandedCollapseSwipe()

        fun onDockAnimEnd(pulse: Boolean)

        fun onExpandAnimEnd()

        fun onCollapseAnimEnd(pulse: Boolean)

        fun onHideAnimEnd()
    }

    enum class State {
        IDLE,
        HINT_ENTER,
        HINT_BAR,
        DOCKING,
        EDGE,
        EXPANDING,
        EXPANDED,
        COLLAPSING,
        HIDING,
    }

    var state: State = State.IDLE
        private set

    private var screen = BubbleScreen(1080, 2400, 0f, 0f)
    private var metrics: BubbleMetrics? = null
    private var sources: List<BubbleSource> = emptyList()
    private var sourcesByKey: Map<String, BubbleSource> = emptyMap()
    private var activeHintKey: String? = null
    private var hintDurationMs: Long = 4000L
    private var frame: BubbleFrame? = null
    private var hintProgress = 1f
    private var pulseScale = 1f
    private var originX = 0f
    private var originY = 0f
    private var firstFrameReported = false
    var onFirstFrame: (() -> Unit)? = null

    private var geometryAnimator: ValueAnimator? = null
    private var progressAnimator: ValueAnimator? = null
    private var pulseAnimator: ValueAnimator? = null
    private var hideAnimator: ValueAnimator? = null
    private var geometryToken = 0
    private var progressToken = 0
    private var pulseToken = 0
    private var hideToken = 0

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var touching = false
    private var moved = false
    private var draggingHint = false
    private var draggingEdge = false
    private var edgeIgnored = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var downIconKey: String? = null
    private var dragTx = 0f
    private var dragTy = 0f

    // 绘制缓存
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val iconPath = Path()
    private val shadowPath = Path()
    private val rect = RectF()
    private val namePaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            color = Color.rgb(38, 52, 81)
        }
    private val metaPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(124, 136, 161)
        }
    private val msgPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(29, 41, 62)
        }

    fun setViewport(x: Int, y: Int) {
        if (originX == x.toFloat() && originY == y.toFloat()) return
        originX = x.toFloat()
        originY = y.toFloat()
        invalidate()
    }

    fun setSourcesOnly(newSources: List<BubbleSource>, activeKey: String?) {
        sources = newSources
        sourcesByKey = newSources.associateBy { it.key }
        if (activeKey != null) activeHintKey = activeKey
        invalidate()
    }

    // ================================================================ 动画入口

    fun enterHint(
        newMetrics: BubbleMetrics,
        newScreen: BubbleScreen,
        newSources: List<BubbleSource>,
        activeKey: String,
        durationMs: Long,
    ) {
        cancelAllAnimations()
        resetTouch()
        metrics = newMetrics
        screen = newScreen
        sources = newSources
        sourcesByKey = newSources.associateBy { it.key }
        activeHintKey = activeKey
        hintDurationMs = durationMs.coerceAtLeast(300L)
        state = State.HINT_ENTER
        pulseScale = 1f
        hintProgress = 1f
        dragTx = 0f
        dragTy = 0f

        val target = BubbleOverlayMath.barFrame(newMetrics, newScreen, activeKey)
        val start = BubbleOverlayMath.hintEnterStartFrame(newMetrics, newScreen, activeKey)
        // transform-origin 始终是容器底边中心，随宽度向左生长一起左移。
        val targetLerp =
            target.copy(
                pivotX = target.centerX,
                pivotY = target.bottom,
                containerAlpha = 1f,
            )
        frame = start
        invalidate()
        startHintProgress(durationMs)
        val duration = if (newMetrics.motion) BubbleOverlayMath.HINT_ENTER_MS else 1L
        startGeometryAnim(
            durationMs = duration,
            sample = { raw ->
                val eased = BubbleOverlayMath.easeGrow(raw)
                val f = BubbleOverlayMath.lerpFrame(start, targetLerp, eased)
                val content = BubbleOverlayMath.smooth(((raw - 0.28f) / 0.72f).coerceIn(0f, 1f))
                frame =
                    f.copy(
                        contentAlpha = content * target.contentAlpha,
                        containerAlpha = BubbleOverlayMath.smooth((raw * 1.7f).coerceIn(0f, 1f)),
                    )
                invalidate()
            },
            onFinished = {
                frame = target
                state = State.HINT_BAR
                invalidate()
                host.onHintEnterEnd()
            },
        )
    }

    /**
     * 入场动画结束后把窗口收紧到长条包围盒时，用新窗口接着画同一条形，
     * 沿用当前进度继续倒计时，避免窗口尺寸变化让旧画面被缩放一帧。
     */
    fun showHintBar(
        newMetrics: BubbleMetrics,
        newScreen: BubbleScreen,
        newSources: List<BubbleSource>,
        activeKey: String,
        durationMs: Long,
        progress: Float,
    ) {
        if (newSources.none { it.key == activeKey }) return
        cancelAllAnimations()
        resetTouch()
        metrics = newMetrics
        screen = newScreen
        sources = newSources
        sourcesByKey = newSources.associateBy { it.key }
        activeHintKey = activeKey
        hintDurationMs = durationMs.coerceAtLeast(300L)
        pulseScale = 1f
        dragTx = 0f
        dragTy = 0f
        state = State.HINT_BAR
        frame = BubbleOverlayMath.barFrame(newMetrics, newScreen, activeKey)
        hintProgress = progress.coerceIn(0.001f, 1f)
        startHintProgress(hintDurationMs, hintProgress)
        invalidate()
    }

    fun currentHintProgress(): Float = hintProgress.coerceIn(0f, 1f)

    /** 提示到点 / 右滑 / 点提示打开后，同一容器收成同高贴边把手。remaining 为仍保留的来源。 */
    fun dockFromHint(
        newMetrics: BubbleMetrics,
        newScreen: BubbleScreen,
        remaining: List<BubbleSource>,
        pulse: Boolean,
    ) {
        if (remaining.isEmpty()) return
        val m = newMetrics
        cancelProgress()
        cancelGeometry()
        cancelPulse()
        state = State.DOCKING
        metrics = m
        screen = newScreen
        sources = remaining
        sourcesByKey = remaining.associateBy { it.key }
        activeHintKey = null
        val from = (frame ?: BubbleOverlayMath.barFrame(m, newScreen, remaining.first().key))
            .copy(
                translateX = (frame?.translateX ?: 0f) + dragTx,
                translateY = (frame?.translateY ?: 0f) + dragTy,
            )
        dragTx = 0f
        dragTy = 0f
        val target = BubbleOverlayMath.edgeFrame(m, newScreen, remaining)
        val duration = if (m.motion) BubbleOverlayMath.HINT_DOCK_MS else 1L
        startGeometryAnim(
            durationMs = duration,
            sample = { raw ->
                val eased = BubbleOverlayMath.easeGrow(raw)
                val f = BubbleOverlayMath.lerpFrame(from, target, eased)
                frame = f.copy(contentAlpha = 0f)
                invalidate()
            },
            onFinished = {
                frame = target
                state = State.IDLE
                invalidate()
                host.onDockAnimEnd(pulse)
            },
        )
    }

    fun showEdge(
        newMetrics: BubbleMetrics,
        newScreen: BubbleScreen,
        newSources: List<BubbleSource>,
        pulse: Boolean,
    ) {
        if (newSources.isEmpty()) return
        cancelGeometry()
        cancelProgress()
        cancelPulse()
        resetTouch()
        metrics = newMetrics
        screen = newScreen
        sources = newSources
        sourcesByKey = newSources.associateBy { it.key }
        activeHintKey = null
        dragTx = 0f
        dragTy = 0f
        pulseScale = 1f
        frame = BubbleOverlayMath.edgeFrame(newMetrics, newScreen, newSources)
        state = State.EDGE
        invalidate()
        if (pulse) startPulse(newMetrics.motion)
    }

    fun startExpand(
        newMetrics: BubbleMetrics,
        newScreen: BubbleScreen,
        newSources: List<BubbleSource>,
    ) {
        if (newSources.isEmpty()) return
        val m = newMetrics
        cancelGeometry()
        cancelProgress()
        cancelPulse()
        resetTouch()
        metrics = m
        screen = newScreen
        sources = newSources
        sourcesByKey = newSources.associateBy { it.key }
        activeHintKey = null
        dragTx = 0f
        dragTy = 0f
        state = State.EXPANDING
        val from = frame ?: BubbleOverlayMath.edgeFrame(m, newScreen, newSources)
        val target = BubbleOverlayMath.expandedFrame(m, newScreen, newSources)
        val duration = if (m.motion) BubbleOverlayMath.EXPAND_MS else 1L
        startGeometryAnim(
            durationMs = duration,
            sample = { raw ->
                frame = BubbleOverlayMath.lerpFrame(from, target, BubbleOverlayMath.easeGrow(raw))
                invalidate()
            },
            onFinished = {
                frame = target
                state = State.EXPANDED
                invalidate()
                host.onExpandAnimEnd()
            },
        )
    }

    fun showExpanded(
        newMetrics: BubbleMetrics,
        newScreen: BubbleScreen,
        newSources: List<BubbleSource>,
    ) {
        if (newSources.isEmpty()) return
        cancelGeometry()
        cancelProgress()
        cancelPulse()
        resetTouch()
        metrics = newMetrics
        screen = newScreen
        sources = newSources
        sourcesByKey = newSources.associateBy { it.key }
        activeHintKey = null
        dragTx = 0f
        dragTy = 0f
        frame = BubbleOverlayMath.expandedFrame(newMetrics, newScreen, newSources)
        state = State.EXPANDED
        invalidate()
    }

    /** 从展开图标组收回贴边把手（含点图标打开应用后移除该应用）。remaining 不能为空。 */
    fun collapseToEdge(
        newMetrics: BubbleMetrics,
        newScreen: BubbleScreen,
        remaining: List<BubbleSource>,
        pulse: Boolean,
    ) {
        if (remaining.isEmpty()) return
        val m = newMetrics
        val bakedTx = dragTx
        val bakedTy = dragTy
        cancelGeometry()
        cancelProgress()
        cancelPulse()
        resetTouch()
        metrics = m
        screen = newScreen
        sources = remaining
        sourcesByKey = remaining.associateBy { it.key }
        activeHintKey = null
        val base = frame ?: BubbleOverlayMath.expandedFrame(m, newScreen, remaining)
        val from =
            base.copy(
                translateX = base.translateX + bakedTx,
                translateY = base.translateY + bakedTy,
            )
        val target = BubbleOverlayMath.edgeFrame(m, newScreen, remaining)
        state = State.COLLAPSING
        val duration = if (m.motion) BubbleOverlayMath.COLLAPSE_MS else 1L
        startGeometryAnim(
            durationMs = duration,
            sample = { raw ->
                frame = BubbleOverlayMath.lerpFrame(from, target, BubbleOverlayMath.easeGrow(raw))
                invalidate()
            },
            onFinished = {
                frame = target
                state = State.IDLE
                invalidate()
                host.onCollapseAnimEnd(pulse)
            },
        )
    }

    /** 全部来源已处理：容器短淡出后由 Controller 移除窗口。 */
    fun fadeOutAndHide() {
        val base = frame
        if (base == null) {
            host.onHideAnimEnd()
            return
        }
        cancelGeometry()
        cancelProgress()
        cancelPulse()
        resetTouch()
        state = State.HIDING
        val token = ++hideToken
        val duration = if (metrics?.motion == true) BubbleOverlayMath.HIDE_MS else 1L
        hideAnimator?.cancel()
        val anim = ValueAnimator.ofFloat(0f, 1f)
        anim.duration = duration
        anim.interpolator = LinearInterpolator()
        anim.addUpdateListener { va ->
            if (token != hideToken) return@addUpdateListener
            val t = va.animatedValue as Float
            frame = base.copy(containerAlpha = base.containerAlpha * (1f - t))
            invalidate()
        }
        anim.addListener(
            object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled || token != hideToken) return
                    state = State.IDLE
                    frame = null
                    invalidate()
                    host.onHideAnimEnd()
                }
            },
        )
        hideAnimator = anim
        anim.start()
    }

    fun cancelAllAnimations() {
        geometryToken++
        progressToken++
        pulseToken++
        hideToken++
        geometryAnimator?.cancel()
        progressAnimator?.cancel()
        pulseAnimator?.cancel()
        hideAnimator?.cancel()
        geometryAnimator = null
        progressAnimator = null
        pulseAnimator = null
        hideAnimator = null
    }

    fun pauseHintProgress() {
        if (state == State.HINT_BAR || state == State.HINT_ENTER) progressAnimator?.pause()
    }

    fun restartHintProgress() {
        if (state == State.HINT_BAR || state == State.HINT_ENTER) startHintProgress(hintDurationMs)
    }

    private fun startHintProgress(durationMs: Long, from: Float = 1f) {
        cancelProgress()
        val start = from.coerceIn(0f, 1f)
        hintProgress = start
        val token = ++progressToken
        val fullDuration = durationMs.coerceAtLeast(300L)
        val remaining = (fullDuration * start).toLong()
        if (remaining <= 0L) {
            hintProgress = 0f
            invalidate()
            if (state == State.HINT_BAR || state == State.HINT_ENTER) host.onHintTimeout()
            return
        }
        val anim = ValueAnimator.ofFloat(start, 0f)
        anim.duration = remaining
        anim.interpolator = LinearInterpolator()
        anim.addUpdateListener { va ->
            if (token != progressToken) return@addUpdateListener
            hintProgress = va.animatedValue as Float
            invalidate()
        }
        anim.addListener(
            object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled || token != progressToken) return
                    hintProgress = 0f
                    if (state == State.HINT_BAR || state == State.HINT_ENTER) host.onHintTimeout()
                }
            },
        )
        progressAnimator = anim
        anim.start()
    }

    private fun cancelProgress() {
        progressToken++
        progressAnimator?.cancel()
        progressAnimator = null
    }

    private fun startPulse(motion: Boolean) {
        cancelPulse()
        if (!motion) {
            pulseScale = 1f
            return
        }
        val token = ++pulseToken
        val anim = ValueAnimator.ofFloat(0f, 1f)
        anim.duration = BubbleOverlayMath.PULSE_MS
        anim.interpolator = LinearInterpolator()
        anim.addUpdateListener { va ->
            if (token != pulseToken) return@addUpdateListener
            val t = (va.animatedValue as Float).coerceIn(0f, 1f)
            val bump =
                if (t < 0.38f) {
                    BubbleOverlayMath.easeGrow(t / 0.38f)
                } else {
                    1f - BubbleOverlayMath.easeGrow((t - 0.38f) / 0.62f)
                }
            pulseScale = 1f + (BubbleOverlayMath.PULSE_SCALE - 1f) * bump
            invalidate()
        }
        anim.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (token == pulseToken) {
                        pulseScale = 1f
                        invalidate()
                    }
                }
            },
        )
        pulseAnimator = anim
        anim.start()
    }

    private fun cancelPulse() {
        pulseToken++
        pulseAnimator?.cancel()
        pulseAnimator = null
        pulseScale = 1f
    }

    private fun startGeometryAnim(
        durationMs: Long,
        sample: (Float) -> Unit,
        onFinished: () -> Unit,
    ) {
        val token = ++geometryToken
        if (durationMs <= 1L) {
            sample(1f)
            onFinished()
            return
        }
        val anim = ValueAnimator.ofFloat(0f, 1f)
        anim.duration = durationMs
        anim.interpolator = LinearInterpolator()
        anim.addUpdateListener { va ->
            if (token != geometryToken) return@addUpdateListener
            sample(va.animatedValue as Float)
        }
        anim.addListener(
            object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled || token != geometryToken) return
                    onFinished()
                }
            },
        )
        geometryAnimator = anim
        anim.start()
    }

    private fun cancelGeometry() {
        geometryToken++
        geometryAnimator?.cancel()
        geometryAnimator = null
    }

    private fun resetTouch() {
        touching = false
        moved = false
        draggingHint = false
        draggingEdge = false
        edgeIgnored = false
        downIconKey = null
        dragTx = 0f
        dragTy = 0f
    }

    // ================================================================ 手势

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        // 展开态监听窗口外触摸：点空白任意处只收起图标组，不拦截原触摸（FLAG_WATCH_OUTSIDE_TOUCH）。
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            if (state == State.EXPANDED) host.onExpandedTapEmpty()
            return false
        }
        val f = frame ?: return false
        when (state) {
            State.HINT_BAR -> return handleHintTouch(event, f)
            State.EDGE -> return handleEdgeTouch(event, f)
            State.EXPANDED -> return handleExpandedTouch(event, f)
            else -> return false
        }
    }

    private fun handleHintTouch(event: MotionEvent, f: BubbleFrame): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!f.copy(translateX = f.translateX + dragTx, translateY = f.translateY + dragTy).contains(event.rawX, event.rawY)) {
                    return false
                }
                touching = true
                moved = false
                draggingHint = false
                downRawX = event.rawX
                downRawY = event.rawY
                dragTx = 0f
                dragTy = 0f
                pauseHintProgress()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!touching) return false
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!moved && hypot(dx, dy) > dp(7f)) moved = true
                if (moved) {
                    draggingHint = true
                    val d = dp(1f)
                    dragTx = clampInwardDx(dx, d)
                    dragTy = dy.coerceIn(-14f * d, 14f * d)
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (!touching) return false
                val dx = event.rawX - downRawX
                touching = false
                if (!moved) {
                    dragTx = 0f
                    dragTy = 0f
                    invalidate()
                    performClick()
                    host.onHintTap()
                    return true
                }
                if (inwardDx(dx) >= dp(46f)) {
                    host.onHintSwipeDock()
                } else {
                    dragTx = 0f
                    dragTy = 0f
                    invalidate()
                    host.onHintDragCancel()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (!touching) return false
                touching = false
                dragTx = 0f
                dragTy = 0f
                invalidate()
                host.onHintDragCancel()
                return true
            }
        }
        return false
    }

    private fun handleEdgeTouch(event: MotionEvent, f: BubbleFrame): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!insideVisibleEdge(f, event.rawX, event.rawY)) return false
                touching = true
                moved = false
                draggingEdge = false
                edgeIgnored = false
                downRawX = event.rawX
                downRawY = event.rawY
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!touching) return false
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!moved && hypot(dx, dy) > touchSlop.toFloat().coerceAtLeast(dp(8f))) moved = true
                if (!moved) return true
                if (!draggingEdge && !edgeIgnored) {
                    if (abs(dy) > abs(dx) * 1.05f) draggingEdge = true else edgeIgnored = true
                }
                if (draggingEdge) host.onEdgeDragBy(dy)
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (!touching) return false
                val dy = event.rawY - downRawY
                touching = false
                when {
                    draggingEdge -> host.onEdgeDragEnd(dy)
                    edgeIgnored -> Unit
                    !moved -> {
                        performClick()
                        host.onEdgeTap()
                    }
                }
                draggingEdge = false
                edgeIgnored = false
                moved = false
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (!touching) return false
                touching = false
                if (draggingEdge) host.onEdgeDragCancel()
                draggingEdge = false
                edgeIgnored = false
                moved = false
                return true
            }
        }
        return false
    }

    private fun handleExpandedTouch(event: MotionEvent, f: BubbleFrame): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val dragFrame = f.copy(translateX = f.translateX + dragTx, translateY = f.translateY + dragTy)
                if (!dragFrame.contains(event.rawX, event.rawY)) {
                    // 展开窗口带阴影留白：点到容器外的留白也算点空白收起。
                    host.onExpandedTapEmpty()
                    return true
                }
                touching = true
                moved = false
                downRawX = event.rawX
                downRawY = event.rawY
                downIconKey = f.iconAt(event.rawX, event.rawY)
                dragTx = 0f
                dragTy = 0f
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!touching) return false
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!moved && hypot(dx, dy) > touchSlop.toFloat().coerceAtLeast(dp(8f))) moved = true
                if (moved) {
                    val d = dp(1f)
                    dragTx = clampInwardDx(dx, d)
                    dragTy = dy.coerceIn(-24f * d, 24f * d)
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (!touching) return false
                val dx = event.rawX - downRawX
                val icon = downIconKey
                touching = false
                if (!moved) {
                    dragTx = 0f
                    dragTy = 0f
                    invalidate()
                    performClick()
                    if (icon != null) host.onIconTap(icon) else host.onExpandedTapEmpty()
                    return true
                }
                if (inwardDx(dx) >= dp(42f)) {
                    host.onExpandedCollapseSwipe()
                } else {
                    dragTx = 0f
                    dragTy = 0f
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                if (!touching) return false
                touching = false
                dragTx = 0f
                dragTy = 0f
                invalidate()
                return true
            }
        }
        return false
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun insideVisibleEdge(f: BubbleFrame, rawX: Float, rawY: Float): Boolean {
        val hit = RectF(f.left, f.top, f.right, f.bottom)
        val ok = hit.intersect(0f, 0f, screen.width.toFloat(), screen.height.toFloat())
        if (!ok) return false
        // 可见 1/3 外再加一点点阴影区，便于从边缘够到。
        val pad = dp(4f)
        return rawX >= hit.left - pad && rawX <= hit.right + pad && rawY >= hit.top - pad && rawY <= hit.bottom + pad
    }

    /** 向屏幕内侧拖动为正：右贴边时向左滑，左贴边时向右滑。 */
    private fun inwardDx(dx: Float): Float = if (metrics?.onLeft == true) dx else -dx

    private fun clampInwardDx(dx: Float, d: Float): Float =
        if (metrics?.onLeft == true) dx.coerceIn(-24f * d, 60f * d) else dx.coerceIn(-60f * d, 24f * d)

    private fun dp(v: Float): Float = v * (metrics?.density ?: resources.displayMetrics.density)

    // ================================================================ 绘制

    private fun notifyFirstFrame() {
        if (firstFrameReported) return
        firstFrameReported = true
        val callback = onFirstFrame
        onFirstFrame = null
        if (callback != null) post(callback)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val f = frame
        val m = metrics
        if (f == null || m == null || f.containerAlpha <= 0.005f) {
            notifyFirstFrame()
            return
        }
        notifyFirstFrame()
        val alpha = f.containerAlpha.coerceIn(0f, 1f)
        val d = m.density
        val left = f.left
        val top = f.top
        val right = f.right
        val bottom = f.bottom
        val radii =
            floatArrayOf(
                f.radiusTL, f.radiusTL,
                f.radiusTR, f.radiusTR,
                f.radiusBR, f.radiusBR,
                f.radiusBL, f.radiusBL,
            )
        canvas.save()
        canvas.translate(-originX, -originY)
        canvas.translate(f.translateX + dragTx, f.translateY + dragTy)
        if (f.scale != 1f) {
            val s = f.scale.coerceAtLeast(0.05f)
            canvas.scale(s, s, f.pivotX, f.pivotY)
        }
        if (pulseScale != 1f) {
            canvas.scale(pulseScale, pulseScale, f.centerX, f.centerY)
        }

        // 容器阴影：多层低透明度圆角矩形近似原型的大范围柔影。
        val shadowDx = if (m.onLeft) 8f * d else -8f * d
        val shadowDy = 10f * d
        for (i in 5 downTo 0) {
            val grow = i * 3.0f * d
            rect.set(left + shadowDx - grow, top + shadowDy - grow, right + shadowDx + grow, bottom + shadowDy + grow)
            paint.color = Color.argb((255f * 0.052f * alpha).roundToInt().coerceIn(0, 255), 5, 10, 28)
            paint.style = Paint.Style.FILL
            canvas.drawRoundRect(rect, radii[0] + grow, radii[1] + grow, paint)
        }

        // 多应用底部叠影：只暗示下面还有应用，不露出具体图标。
        if (f.edgeLayersAlpha > 0.01f) {
            val layerAlpha = f.edgeLayersAlpha * alpha
            for (i in 2 downTo 1) {
                val inset = i * 2.0f * d
                val extend = i * 6.0f * d
                rect.set(left + inset, top + extend, right - inset, bottom + extend)
                paint.color =
                    Color.argb(
                        (255f * (if (i == 1) 0.42f else 0.24f) * layerAlpha).roundToInt().coerceIn(0, 255),
                        255,
                        255,
                        255,
                    )
                paint.style = Paint.Style.FILL
                canvas.drawRoundRect(rect, radii[0] + inset, radii[1] + inset, paint)
            }
        }

        // 容器本体：白到淡蓝渐变 + 内高光描边。
        path.reset()
        path.addRoundRect(left, top, right, bottom, radii, Path.Direction.CW)
        paint.style = Paint.Style.FILL
        paint.shader =
            LinearGradient(
                left,
                top,
                right,
                bottom,
                Color.argb(250, 255, 255, 255),
                Color.argb(232, 232, 239, 252),
                Shader.TileMode.CLAMP,
            )
        paint.alpha = (255f * alpha).roundToInt().coerceIn(0, 255)
        canvas.drawPath(path, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(1f, 1f * d)
        paint.color = Color.argb((255f * 0.78f * alpha).roundToInt().coerceIn(0, 255), 255, 255, 255)
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL

        // 容器内内容裁剪。
        canvas.save()
        canvas.clipPath(path)
        drawIcons(canvas, f, alpha, d)
        if (f.contentAlpha > 0.01f) drawHintContent(canvas, f, alpha, d)
        canvas.restore()
        canvas.restore()
    }

    private fun drawIcons(canvas: Canvas, f: BubbleFrame, alpha: Float, d: Float) {
        f.icons.values.forEach { icon ->
            val a = icon.alpha * alpha
            if (a <= 0.01f) return@forEach
            val l = icon.left
            val t = icon.top
            val r = icon.right
            val b = icon.bottom
            // 图标小阴影
            rect.set(l - 1f * d, t + 2f * d, r + 1f * d, b + 4f * d)
            paint.color = Color.argb((255f * 0.20f * a).roundToInt().coerceIn(0, 255), 5, 10, 28)
            canvas.drawRoundRect(rect, icon.radius, icon.radius, paint)
            iconPath.reset()
            iconPath.addRoundRect(l, t, r, b, icon.radius, icon.radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(iconPath)
            val src = sourcesByKey[icon.key]
            val drawable = src?.icon
            if (drawable != null) {
                drawDrawable(canvas, drawable, l.roundToInt(), t.roundToInt(), r.roundToInt(), b.roundToInt(), a)
            } else {
                drawFallbackIcon(canvas, src, l, t, r, b, a)
            }
            canvas.restore()
        }
    }

    private fun drawDrawable(canvas: Canvas, drawable: Drawable, l: Int, t: Int, r: Int, b: Int, alpha: Float) {
        val save = canvas.saveLayerAlpha(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat(), (255f * alpha).roundToInt())
        drawable.setBounds(l, t, r, b)
        drawable.draw(canvas)
        canvas.restoreToCount(save)
    }

    private fun drawFallbackIcon(canvas: Canvas, src: BubbleSource?, l: Float, t: Float, r: Float, b: Float, alpha: Float) {
        val palette =
            intArrayOf(
                Color.rgb(64, 148, 255),
                Color.rgb(255, 138, 76),
                Color.rgb(145, 116, 255),
                Color.rgb(46, 180, 132),
                Color.rgb(236, 100, 140),
            )
        val color = palette[abs(src?.packageName?.hashCode() ?: 0) % palette.size]
        paint.color = Color.argb((255f * alpha).roundToInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
        rect.set(l, t, r, b)
        canvas.drawRect(rect, paint)
        val letter = src?.appName?.trim()?.firstOrNull()?.toString() ?: "A"
        namePaint.textSize = (b - t) * 0.44f
        namePaint.textAlign = Paint.Align.CENTER
        namePaint.alpha = (255f * alpha).roundToInt().coerceIn(0, 255)
        val baseline = t + (b - t) / 2f - (namePaint.descent() + namePaint.ascent()) / 2f
        canvas.drawText(letter, l + (r - l) / 2f, baseline, namePaint)
        namePaint.textAlign = Paint.Align.LEFT
    }

    private fun drawHintContent(canvas: Canvas, f: BubbleFrame, alpha: Float, d: Float) {
        val key = activeHintKey ?: return
        val src = sourcesByKey[key] ?: return
        val payload = src.latest.payload
        val ca = f.contentAlpha * alpha
        if (ca <= 0.01f || f.width <= 0f) return
        val contentLeft: Float
        val contentRight: Float
        if (metrics?.onLeft == true) {
            contentLeft = f.left + 64f * d
            contentRight = f.right - 18f * d
        } else {
            contentLeft = f.left + 18f * d
            contentRight = f.right - 64f * d
        }
        val width = contentRight - contentLeft
        if (width <= 1f) return
        val scaled = resources.displayMetrics.scaledDensity
        val appSize = 11f * scaled
        val timeSize = 10f * scaled
        val msgSize = 13f * scaled
        namePaint.textSize = appSize
        namePaint.alpha = (255f * ca).roundToInt().coerceIn(0, 255)
        metaPaint.textSize = timeSize
        metaPaint.alpha = (255f * ca).roundToInt().coerceIn(0, 255)
        msgPaint.textSize = msgSize
        msgPaint.alpha = (255f * ca).roundToInt().coerceIn(0, 255)

        val metaBaseline = f.top + 22f * d
        val time = payload.time
        val timeText = if (time.isBlank()) "" else TextUtils.ellipsize(time, metaPaint, width * 0.38f, TextUtils.TruncateAt.END).toString()
        val timeW = if (timeText.isEmpty()) 0f else metaPaint.measureText(timeText)
        val appMax = (width - timeW - if (timeW > 0f) 8f * d else 0f).coerceAtLeast(0f)
        val appText =
            TextUtils.ellipsize(
                src.appName.ifBlank { payload.appName.ifBlank { src.packageName } },
                namePaint,
                appMax,
                TextUtils.TruncateAt.END,
            ).toString()
        canvas.drawText(appText, contentLeft, metaBaseline, namePaint)
        if (timeW > 0f) canvas.drawText(timeText, contentRight - timeW, metaBaseline, metaPaint)

        val rawMsg =
            when {
                payload.title.isNotBlank() && payload.body.isNotBlank() -> payload.title + "：" + payload.body
                payload.body.isNotBlank() -> payload.body
                payload.title.isNotBlank() -> payload.title
                else -> payload.sender
            }
        val msgText = TextUtils.ellipsize(rawMsg, msgPaint, width, TextUtils.TruncateAt.END).toString()
        canvas.drawText(msgText, contentLeft, f.top + 40f * d, msgPaint)

        val trackW = min(200f * d, width)
        val trackH = max(2f * d, 3f * d)
        val trackTop = f.top + 47f * d
        rect.set(contentLeft, trackTop, contentLeft + trackW, trackTop + trackH)
        paint.color = Color.argb((255f * 0.09f * ca).roundToInt().coerceIn(0, 255), 23, 32, 51)
        canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, paint)
        val remain = hintProgress.coerceIn(0f, 1f)
        if (remain > 0.001f) {
            rect.set(contentLeft, trackTop, contentLeft + trackW * remain, trackTop + trackH)
            paint.shader =
                LinearGradient(
                    contentLeft,
                    trackTop,
                    contentLeft + trackW,
                    trackTop,
                    Color.rgb(93, 155, 255),
                    Color.rgb(47, 107, 255),
                    Shader.TileMode.CLAMP,
                )
            paint.alpha = (255f * ca).roundToInt().coerceIn(0, 255)
            canvas.drawRoundRect(rect, trackH / 2f, trackH / 2f, paint)
            paint.shader = null
        }
    }
}