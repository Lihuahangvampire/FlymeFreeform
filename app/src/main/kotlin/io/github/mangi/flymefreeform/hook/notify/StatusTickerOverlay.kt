package io.github.mangi.flymefreeform.hook.notify

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.text.TextPaint
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import io.github.mangi.flymefreeform.config.ModulePreferences
import java.util.Locale

/** 滚动条左右两端渐隐的宽度（dp）：窄屏上再按可视宽度的一半收。 */
private const val EDGE_FADE_DP = 10f

/**
 * @author bomo 融入状态栏的滚动通知组件（P3-C1，移植自 Free 的 StatusScrollOverlay）。
 *
 * 不创建独立浮层，而是以子视图插进状态栏通知区、**占用时钟位置**：字体与颜色都从时钟复制，
 * 所以随状态栏着色联动变化；滚动期间把时钟与通知图标淡出，结束后再淡回来。
 *
 * 三个必须保留的细节（都是真机踩出来的）：
 * 1. **自己 drawText，不用 TextView**。TextView 在被父级反复改宽度时会把 Layout 建在旧宽度上，
 *    于是换行、文字被顶到顶部、只显示一截；自绘基线固定垂直居中，几何完全可控。
 * 2. **保活循环**。SystemUI 重建通知图标行时会清空 ViewGroupOverlay，
 *    必须周期性把同一个视图重新 add 回去，否则滚动条会凭空消失。
 * 3. **避让流体云胶囊**。胶囊是独立窗口，先在屏幕坐标算出它的位置再换回宿主坐标；
 *    否则滚动条会被胶囊压住。
 */
internal class StatusTickerOverlay(
    context: Context,
    private val logger: (priority: Int, code: String) -> Unit,
) : LinearLayout(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = TickerView(context)
    private var hasText = false
    private var host: ViewGroup? = null
    private var overlayAttached = false
    private var clockView: TextView? = null
    private var pendingText: String? = null
    private var hasPending = false
    private val hiddenPeers = ArrayList<View>()
    private val hiddenPeerVisibility = ArrayList<Int>()
    private val removeAction = Runnable { removeImmediately() }
    private val scrollFrame = Choreographer.FrameCallback { stepScroll() }
    private val keepAliveAction = Runnable { keepOverlayAlive() }
    private var contentWidth = 0
    private var viewportWidth = 1
    private var viewportHeight = 1
    private var measuredTextWidth = 0f
    private var scrollOffset = 0f
    private var scrollActive = false
    private var scrollPxPerSecond = ModulePreferences.DEFAULT_STATUS_SCROLL_SPEED.toFloat()
    private var positionPercent = ModulePreferences.DEFAULT_STATUS_SCROLL_POSITION
    private var fontSizeDp = ModulePreferences.DEFAULT_STATUS_SCROLL_FONT_DP
    private var lastScrollStepAt = 0L
    private var fullText = ""
    private var shownAt = 0L
    private var displayRounds = 1
    private var completedRounds = 0
    private var finishedAction: (() -> Unit)? = null
    private val fluidCloudBounds = Rect()
    /** 上次记录的颜色，避免 preDraw 每帧刷日志。 */
    private var lastLoggedColor = 0
    private var cachedStatusBarHeight = 0
    private var cachedStatusBarHeightDensity = 0f
    private var cachedStatusBarHeightOrientation = -1

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        // 起点对齐时钟左沿：左侧不留内边距，文字只靠 ticker 自己的 2dp 留白。
        setPadding(0, 0, dp(5f), 0)
        clipToPadding = true
        // 横向滚动靠 translationX 把整条文字移出容器，超出的部分由本容器的内边距裁剪挡住，
        // 避免画到摄像头挖孔与系统图标上。
        clipChildren = true
        setBackgroundColor(Color.TRANSPARENT)
        visibility = VISIBLE
        alpha = 0f

        ticker.paint.textSize =
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
        ticker.paint.color = Color.WHITE
        ticker.setPadding(dp(2f), 0, dp(4f), 0)
        addView(
            ticker,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
    }

    /** 自绘文本行：基线垂直居中，横向位移由 [offsetX] 控制。 */
    private inner class TickerView(context: Context) : View(context) {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        var text: String = ""
            set(value) {
                field = value
                refreshWidth()
                invalidate()
            }
        var textWidth: Float = 0f
            private set
        var offsetX: Float = 0f
            set(value) {
                if (field == value) return
                field = value
                invalidate()
            }

        fun refreshWidth() {
            textWidth = if (text.isEmpty()) 0f else paint.measureText(text)
        }

        private var fadeShader: Shader? = null
        private var fadeShaderViewWidth = -1
        private var fadeShaderLeft = -1f
        private var fadeShaderRight = -1f
        private var fadeShaderColor = 0

        override fun onDraw(canvas: Canvas) {
            if (text.isEmpty()) return
            val metrics = paint.fontMetrics
            // 视图高度现在覆盖整个状态栏：按 0..100 的位置设置把字形放在状态栏底部到顶部之间，
            // 50 仍是旧版「居中偏下 4dp」，默认观感不变。
            val baseline =
                TickerLayout.baselineFor(
                    barHeight = height.toFloat(),
                    ascent = metrics.ascent,
                    descent = metrics.descent,
                    defaultBias = dp(4f).toFloat(),
                    positionPercent = positionPercent,
                )
            canvas.save()
            canvas.clipRect(
                paddingLeft.toFloat(),
                0f,
                (width - paddingRight).toFloat(),
                height.toFloat(),
            )
            val shader = edgeFadeShader()
            if (shader != null) paint.shader = shader
            canvas.drawText(text, paddingLeft + offsetX, baseline, paint)
            if (shader != null) paint.shader = null
            canvas.restore()
        }

        /**
         * 两端渐隐：只在文字真的比可视区宽（也就是要滚）时生效，不滚的短通知保持原样。
         * 用 paint 的 shader 而不是 saveLayer + DST_IN：逐帧滚动是常驻动画，省掉每帧一层离屏。
         */
        private fun edgeFadeShader(): Shader? {
            val left = paddingLeft.toFloat()
            val right = (width - paddingRight).toFloat()
            val clipWidth = right - left
            if (clipWidth <= 0f) return null
            if (!TickerMotion.shouldScroll(textWidth, clipWidth)) return null
            val maxFade = dp(EDGE_FADE_DP).toFloat()
            val leftFade = TickerMotion.leftFadeWidth(offsetX, clipWidth, maxFade)
            val rightFade = TickerMotion.rightFadeWidth(offsetX, clipWidth, textWidth, maxFade)
            if (leftFade <= 0f && rightFade <= 0f) return null
            val color = paint.color
            if (fadeShader != null && fadeShaderViewWidth == width &&
                fadeShaderLeft == leftFade && fadeShaderRight == rightFade &&
                fadeShaderColor == color
            ) {
                return fadeShader
            }
            // 同色透明：渐隐只改透明度，不改文字颜色（时钟颜色变化时会重建）。
            val clear = color and 0x00FFFFFF
            val colors =
                intArrayOf(
                    if (leftFade > 0f) clear else color,
                    color,
                    color,
                    if (rightFade > 0f) clear else color,
                )
            val shader =
                LinearGradient(
                    left,
                    0f,
                    right,
                    0f,
                    colors,
                    TickerMotion.fadeStopOffsets(clipWidth, leftFade, rightFade),
                    Shader.TileMode.CLAMP,
                )
            fadeShader = shader
            fadeShaderViewWidth = width
            fadeShaderLeft = leftFade
            fadeShaderRight = rightFade
            fadeShaderColor = color
            return shader
        }
    }

    /** 把组件插入状态栏容器，定位到状态栏时钟所在位置。 */
    fun attachTo(parent: ViewGroup) {
        var discoveredClock: View? = findClockView(parent)
        if (discoveredClock !is TextView) {
            // 被测量的 status_bar_contents / start-side 宿主可能是时钟的兄弟节点，
            // 需要遍历整个 SystemUI 装饰树才能拿到时钟真实的纵向位置。
            val root = parent.rootView
            if (root is ViewGroup && root !== parent) {
                discoveredClock = findClockView(root)
            }
        }
        val clock = discoveredClock as? TextView
        if (clock != null) clockView = clock

        if (host === parent && overlayAttached) return
        detachOverlay()
        host = parent
        attachClockStyle(parent)
        // 画在时钟与图标子视图之上，但不参与 ColorOS 容器的测量与子视图顺序规则。
        parent.overlay.add(this)
        overlayAttached = true
        relayoutNow()
        visibility = VISIBLE
        if (!hasText) alpha = 0f
        if (hasPending) {
            val text = pendingText ?: ""
            hasPending = false
            pendingText = null
            show(text)
        }
        // SystemUI 可能晚一帧才量完状态栏宿主：那时再布局一次，让文本区用上真实宿主边界。
        post { relayoutOverlay() }
        postDelayed({ relayoutOverlay() }, 90L)
        postDelayed({ relayoutOverlay() }, 260L)
        if (hasText) scheduleKeepAlive()
    }

    private fun scheduleKeepAlive() {
        handler.removeCallbacks(keepAliveAction)
        if (overlayAttached && hasText) handler.postDelayed(keepAliveAction, 180L)
    }

    private fun keepOverlayAlive() {
        val currentHost = host
        if (!overlayAttached || !hasText || currentHost == null) return
        try {
            // SystemUI 重建通知图标行时可能清空 ViewGroupOverlay：把同一个视图重新加回去，
            // 滚动条就不会在正常的超时/移除流程之前凭空消失。
            currentHost.overlay.remove(this)
            currentHost.overlay.add(this)
            // 滚动进行中可能有新的通知图标视图插入；每次保活都把它们隐藏，避免与本条重叠。
            hideStatusBarPeers(currentHost)
            // 滚动期间不周期性重排：每 180ms 触发一次 measure/layout 会让逐帧位移看起来一顿一顿的。
            if (!scrollActive) relayoutOverlay()
        } catch (ignored: Throwable) {
        }
        scheduleKeepAlive()
    }

    /** 按当前宿主与时钟位置重新摆放。 */
    private fun relayoutNow() {
        val currentHost = host ?: return
        var left = clockOffsetInHost()
        // 以整条状态栏为画布：top=0、height=设备状态栏高度，位置微调才能在栏内从底到顶移动。
        val height = statusBarHeight()
        val top = 0
        var right = tickerRightBoundary(currentHost)
        val bounds = resolveFluidCloudAvoidance(currentHost, left, right, top, height)
        left = bounds[0]
        right = bounds[1]
        val width = Math.max(1, right - left)
        val textWidth = Math.max(1, width - paddingLeft - paddingRight)
        contentWidth = Math.max(1, textWidth - ticker.paddingLeft - ticker.paddingRight)
        applyLayout(left, top, width, height)
    }

    private fun relayoutOverlay() {
        if (!overlayAttached) return
        val currentHost = host ?: return
        // 折叠状态下的状态栏层级可能先暴露宿主、后挂上它的时钟子视图：一旦出现就重新绑定。
        val clock = clockView
        if (clock == null || clock.parent == null) {
            val found = findClockView(currentHost)
            if (found is TextView) attachClockStyle(currentHost)
        }
        if (currentHost.measuredWidth <= 0) return
        relayoutNow()
        if (hasText) {
            hideStatusBarPeers(currentHost)
            copyClockStyle()
            // 可视宽度可能变了：按新边界重算文本宽度，并在原进度上继续滚，
            // 避免打字、旋屏、SystemUI 重建之后位移越界或被清零。
            updateScrollMetrics()
            startOrContinueScroll()
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // 宿主 ViewGroupOverlay 的布局坐标可能不同于按时钟计算的位置：此处只同步可视宽度。
        // 不在 onLayout 中调用 layout() 或改 LayoutParams，以免触发宿主重排到 (0,0)。
        val newContentWidth =
            Math.max(1, (r - l) - paddingLeft - paddingRight - ticker.paddingLeft - ticker.paddingRight)
        if (newContentWidth == contentWidth) return
        contentWidth = newContentWidth
        if (!hasText) return
        post {
            updateScrollMetrics()
            startOrContinueScroll()
        }
    }

    private fun applyLayout(left: Int, top: Int, width: Int, height: Int) {
        viewportWidth = Math.max(1, width)
        viewportHeight = Math.max(1, height)
        measure(
            MeasureSpec.makeMeasureSpec(viewportWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(viewportHeight, MeasureSpec.EXACTLY),
        )
        layout(left, top, left + viewportWidth, top + viewportHeight)
    }

    /** 查找状态栏时钟，并让本组件实时跟随其着色变化。 */
    private fun attachClockStyle(root: ViewGroup) {
        val found = findClockView(root)
        if (found !is TextView) return
        clockView = found
        found.viewTreeObserver.addOnPreDrawListener {
            // 状态栏每次重绘（颜色随着色变化）时同步本组件的样式与颜色。
            if (hasText) copyClockStyle()
            true
        }
    }

    /** 滚动期间把时钟与通知图标淡出，给文字腾出整行。 */
    private fun hideStatusBarPeers(parent: ViewGroup) {
        val clock = clockView
        if (clock != null && clock.visibility != GONE && clock !in hiddenPeers) {
            hiddenPeers.add(clock)
            hiddenPeerVisibility.add(clock.visibility)
            animatePeerOut(clock)
        }
        val icons = findNotificationIcons(parent)
        if (icons != null && icons !== this && icons !== clockView && icons !in hiddenPeers &&
            icons.visibility != GONE
        ) {
            hiddenPeers.add(icons)
            hiddenPeerVisibility.add(icons.visibility)
            animatePeerOut(icons)
        }
    }

    private fun animatePeerOut(view: View) {
        val distance = Math.max(statusBarHeight(), height).toFloat()
        view.animate().cancel()
        view.translationY = -distance
        view.animate().alpha(0f).setDuration(150L).withEndAction { view.visibility = GONE }.start()
    }

    private fun restorePeers() {
        for (index in 0 until hiddenPeers.size) {
            val view = hiddenPeers[index]
            val visibility = hiddenPeerVisibility[index]
            view.animate().cancel()
            view.visibility =
                when (visibility) {
                    INVISIBLE -> INVISIBLE
                    GONE -> GONE
                    else -> VISIBLE
                }
            view.translationY = -Math.max(statusBarHeight(), height).toFloat()
            view.alpha = 0f
            view.animate().translationY(0f).alpha(1f).setDuration(160L).start()
        }
        hiddenPeers.clear()
        hiddenPeerVisibility.clear()
    }

    private fun findNotificationIcons(view: View?): View? {
        if (view == null || view === this || view === clockView) return null
        try {
            if (view.id != NO_ID) {
                val idName = view.resources.getResourceEntryName(view.id)
                if (idName == "notificationIcons" || idName.contains("notification_icon_area")) {
                    return view
                }
            }
        } catch (ignored: Throwable) {
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findNotificationIcons(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun clockOffsetInHost(): Int {
        val clock = clockView ?: return 0
        val currentHost = host ?: return 0
        return try {
            val clockLocation = IntArray(2)
            val hostLocation = IntArray(2)
            clock.getLocationInWindow(clockLocation)
            currentHost.getLocationInWindow(hostLocation)
            Math.max(0, clockLocation[0] - hostLocation[0])
        } catch (ignored: Throwable) {
            clock.left
        }
    }

    private fun findRightSystemBoundary(parent: ViewGroup): Int {
        val fallback = parent.measuredWidth
        val boundary = findRightSystemView(parent) ?: return fallback
        return try {
            val child = IntArray(2)
            val root = IntArray(2)
            boundary.getLocationInWindow(child)
            parent.getLocationInWindow(root)
            Math.max(0, child[0] - root[0])
        } catch (ignored: Throwable) {
            boundary.left
        }
    }

    /** 右界：挖孔挡路才让路，否则用系统图标区左沿（裁决在 [TickerBounds]）。 */
    private fun tickerRightBoundary(parent: ViewGroup): Int {
        val camera = cameraBoundsInHost(parent)
        val system = findRightSystemBoundary(parent)
        return TickerBounds.rightBoundary(
            left = clockOffsetInHost(),
            cameraLeft = camera?.get(0),
            cameraRight = camera?.get(1),
            systemLeft = system,
            edgeInset = dp(2f),
            systemInset = dp(24f),
            minUsableWidth = TickerBounds.MIN_USABLE_CHARS * ticker.paint.textSize,
        )
    }

    /**
     * 挖孔在宿主坐标里的横向范围 [左沿, 右沿]；没有挖孔或取不到返回 null。
     * 两个沿一起返回：居中挖孔右侧仍可能有可用空间，仅按左沿截断会错误缩短可视区间。
     */
    private fun cameraBoundsInHost(parent: ViewGroup): IntArray? {
        val cutout = runCatching { rootWindowInsets?.displayCutout }.getOrNull() ?: return null
        val rects = cutout.boundingRects
        if (rects.isEmpty()) return null
        val hostLocation = IntArray(2)
        runCatching { parent.getLocationOnScreen(hostLocation) }.getOrNull() ?: return null
        var leftmost = Int.MAX_VALUE
        var rightmost = Int.MIN_VALUE
        for (rect in rects) {
            if (rect == null || rect.isEmpty) continue
            // boundingRects 用窗口坐标；状态栏窗口贴着屏幕左上角，换算到宿主本地坐标即可。
            val inHostLeft = rect.left - hostLocation[0]
            val inHostRight = rect.right - hostLocation[0]
            if (inHostLeft in 1 until Math.max(1, parent.measuredWidth)) {
                leftmost = Math.min(leftmost, inHostLeft)
                rightmost = Math.max(rightmost, inHostRight)
            }
        }
        if (leftmost == Int.MAX_VALUE || rightmost == Int.MIN_VALUE) return null
        return intArrayOf(leftmost, rightmost)
    }

    /** 让滚动条落在状态栏里没有被可见流体云胶囊占据的那一段。 */
    private fun resolveFluidCloudAvoidance(
        parent: ViewGroup?,
        left: Int,
        right: Int,
        top: Int,
        height: Int,
    ): IntArray {
        if (parent == null || right <= left) return intArrayOf(left, right)
        val cloud = findFluidCloudBounds() ?: return intArrayOf(left, right)
        return try {
            val hostLocation = IntArray(2)
            parent.getLocationOnScreen(hostLocation)
            val row =
                Rect(
                    hostLocation[0] + left,
                    hostLocation[1] + top,
                    hostLocation[0] + right,
                    hostLocation[1] + top + height,
                )
            if (!Rect.intersects(row, cloud)) return intArrayOf(left, right)
            val gap = dp(6f)
            val cloudLeft = cloud.left - hostLocation[0]
            val cloudRight = cloud.right - hostLocation[0]
            val leftWidth = Math.max(0, Math.min(right, cloudLeft - gap) - left)
            val rightWidth = Math.max(0, right - Math.max(left, cloudRight + gap))
            if (rightWidth > leftWidth) {
                return intArrayOf(Math.min(right, cloudRight + gap), right)
            }
            intArrayOf(left, Math.max(left, cloudLeft - gap))
        } catch (ignored: Throwable) {
            intArrayOf(left, right)
        }
    }

    private fun findFluidCloudBounds(): Rect? {
        fluidCloudBounds.setEmpty()
        try {
            val globalClass = Class.forName("android.view.WindowManagerGlobal")
            val global = globalClass.getMethod("getInstance").invoke(null)
            val roots = globalClass.getMethod("getWindowViews").invoke(global)
            if (roots !is List<*>) return null
            for (root in roots) {
                if (root !is View) continue
                val found = findFluidCloudInView(root) ?: continue
                if (fluidCloudBounds.isEmpty() ||
                    found.width() * found.height() > fluidCloudBounds.width() * fluidCloudBounds.height()
                ) {
                    fluidCloudBounds.set(found)
                }
            }
        } catch (ignored: Throwable) {
        }
        return if (fluidCloudBounds.isEmpty()) null else Rect(fluidCloudBounds)
    }

    private fun findFluidCloudInView(view: View?): Rect? {
        if (view == null) return null
        if (view === this || view.visibility != VISIBLE || view.alpha < 0.05f ||
            view.width <= 0 || view.height <= 0
        ) {
            return null
        }
        var identity = view.javaClass.name.lowercase(Locale.ROOT)
        try {
            val id = view.id
            if (id != NO_ID && id != 0) {
                view.resources.getResourceEntryName(id)?.let { identity += " " + it.lowercase(Locale.ROOT) }
            }
        } catch (ignored: Throwable) {
        }
        view.tag?.let { identity += " " + it.toString().lowercase(Locale.ROOT) }
        val capsule =
            identity.contains("fluid") || identity.contains("capsule") ||
                identity.contains("seedling") || identity.contains("mini_capsule") ||
                identity.contains("smartcapsule") || identity.contains("smart_capsule") ||
                identity.contains("fluid_cloud") || identity.contains("fluidcloud") ||
                identity.contains("floating_cloud") || identity.contains("notificationcapsule") ||
                identity.contains("statusbarcapsule") || identity.contains("dynamicisland")
        var own: Rect? = null
        if (capsule && view.height <= dp(180f) && view.width >= dp(24f) &&
            view.width <= Math.round(resources.displayMetrics.widthPixels * 0.82f) &&
            view.height >= dp(18f)
        ) {
            val location = IntArray(2)
            view.getLocationOnScreen(location)
            own =
                Rect(
                    location[0],
                    location[1],
                    location[0] + view.width,
                    location[1] + view.height,
                )
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val child = findFluidCloudInView(view.getChildAt(index))
                val current = own
                if (child != null &&
                    (current == null || child.width() * child.height() > current.width() * current.height())
                ) {
                    own = child
                }
            }
        }
        return own
    }

    private fun findRightSystemView(view: View): View? {
        if (view === this) return null
        var idName = ""
        try {
            if (view.id != NO_ID) idName = view.resources.getResourceEntryName(view.id)
        } catch (ignored: Throwable) {
        }
        if (idName.contains("end_side") || idName.contains("system_icon_area") ||
            idName.contains("status_bar_end")
        ) {
            return view
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findRightSystemView(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    /** 从状态栏时钟复制字体与颜色；找不到时钟时退回状态栏前景色。 */
    private fun copyClockStyle() {
        var color = statusForeground()
        val clock = clockView
        if (clock != null) {
            // ColorOS 的时钟是自绘控件：白色由它自己的 paint 给，
            // currentTextColor 往往只是主题里的中间灰（#A4A7B4 一类）。
            // 直接照抄会得到一条发灰的字，所以只在时钟给出的颜色确实接近纯黑/纯白时采信。
            color = readableClockColor(clock.currentTextColor) ?: statusForeground()
            ticker.paint.typeface = clock.typeface
        }
        ticker.paint.textSize =
            TickerLayout.fontSizePx(
                configuredDp = fontSizeDp,
                density = resources.displayMetrics.density,
                statusBarHeightPx = statusBarHeight(),
            )
        if (Color.alpha(color) == 0) color = statusForeground()
        // ColorOS 折叠状态下的时钟是 80% 透明的白（#CCFFFFFF），照抄会得到一条发灰的字；
        // 滚动条要盖住图标区，统一提成不透明，只保留色相。
        color = color or 0xFF000000.toInt()
        ticker.paint.color = color
        if (color != lastLoggedColor) {
            lastLoggedColor = color
            logger(
                android.util.Log.INFO,
                "STATUS_TICKER_COLOR_" + Integer.toHexString(color) + "_clock" +
                    Integer.toHexString(clock?.currentTextColor ?: -1) + "_fg" +
                    Integer.toHexString(statusForeground()),
            )
        }
        // 字号/字体变了，文本宽度要重新量。
        ticker.refreshWidth()
    }

    /** 配置里的位置 / 字号微调实时应用到已挂载视图，不打断正在滚动的通知。 */
    fun applyTuning(positionPercent: Int, fontSizeDp: Int) {
        val nextPosition = ModulePreferences.coerceStatusScrollPosition(positionPercent)
        val nextFontDp = ModulePreferences.coerceStatusScrollFontDp(fontSizeDp)
        if (nextPosition == this.positionPercent && nextFontDp == this.fontSizeDp) return
        this.positionPercent = nextPosition
        this.fontSizeDp = nextFontDp
        copyClockStyle()
        if (host != null) relayoutNow()
        ticker.invalidate()
        if (hasText) {
            updateScrollMetrics()
            startOrContinueScroll()
        }
    }

    /** 只接受接近纯黑或纯白的时钟颜色；中间灰返回 null，交给 [statusForeground]。 */
    private fun readableClockColor(color: Int): Int? {
        if (Color.alpha(color) < 0x80) return null
        val luminance =
            (0.2126f * Color.red(color) + 0.7152f * Color.green(color) + 0.0722f * Color.blue(color)) /
                255f
        return if (luminance >= 0.82f || luminance <= 0.18f) color else null
    }

    fun show(
        text: String,
        rounds: Int = 1,
        speedPxPerSecond: Int = ModulePreferences.DEFAULT_STATUS_SCROLL_SPEED,
    ) {
        val currentHost = host
        if (currentHost == null) {
            pendingText = text
            hasPending = true
            return
        }
        if (!overlayAttached) attachTo(currentHost)
        visibility = VISIBLE
        animate().cancel()
        alpha = 1f
        shownAt = SystemClock.uptimeMillis()
        displayRounds = ModulePreferences.coerceStatusScrollRounds(rounds)
        scrollPxPerSecond = ModulePreferences.coerceStatusScrollSpeed(speedPxPerSecond).toFloat()
        completedRounds = 0
        hideStatusBarPeers(currentHost)
        copyClockStyle()
        fullText = text
        stopScroll()
        ticker.text = text
        hasText = true
        updateScrollMetrics()
        // 一进场就铺满可见：位移从 0 开始，不做「从右缘滑入」，否则开头会留一片空白。
        ticker.offsetX = 0f
        scrollOffset = 0f
        // 不要给 ticker 做 alpha 入场动画：保活循环每 180ms 会把它从 overlay 上摘下再加回去，
        // 这会把 ViewPropertyAnimator 打断在半途，文字长期停在 60~80% 不透明度上。
        ticker.animate().cancel()
        ticker.alpha = 1f
        startOrContinueScroll()
        handler.removeCallbacks(removeAction)
        if (!scrollActive) {
            // 短通知没有滚动结束回调，需要单独安排可见时长和移除。
            handler.postDelayed(removeAction, 2_400L)
        }
        scheduleKeepAlive()
    }

    fun setFinishedAction(action: (() -> Unit)?) {
        finishedAction = action
    }

    fun isShowing(): Boolean = hasText

    /** 当前这一轮尽快收尾（有新通知排队时让路）。 */
    fun finishCurrentRoundSoon() {
        if (!hasText) return
        displayRounds = Math.min(displayRounds, completedRounds + 1)
    }

    fun removeImmediately() {
        val elapsed = SystemClock.uptimeMillis() - shownAt
        if (hasText && elapsed in 0L until 1_500L && isScreenInteractive()) {
            // 防止首帧遇到 SystemUI/状态栏重建误走清理：真正息屏时的清理仍会执行。
            handler.removeCallbacks(removeAction)
            handler.postDelayed(removeAction, 1_500L - elapsed)
            scheduleKeepAlive()
            return
        }
        handler.removeCallbacks(removeAction)
        handler.removeCallbacks(keepAliveAction)
        hasText = false
        completedRounds = 0
        restorePeers()
        stopScroll()
        ticker.offsetX = 0f
        animate().cancel()
        alpha = 0f
        ticker.alpha = 0f
        ticker.text = ""
        fullText = ""
        measuredTextWidth = 0f
        scrollOffset = 0f
        shownAt = 0L
        // 保持透明宿主挂载：否则 ColorOS 会重建左侧状态栏分组，
        // 让时钟与图标的显隐和这里抢时序。
        finishedAction?.let { callback -> handler.post { callback() } }
    }

    private fun isScreenInteractive(): Boolean =
        try {
            val power = context.getSystemService(PowerManager::class.java)
            power == null || power.isInteractive
        } catch (ignored: Throwable) {
            true
        }

    /** 按当前可视宽度重算整条文本的宽度，并把已有位移夹回合法区间。 */
    private fun updateScrollMetrics() {
        if (!hasText || fullText.isEmpty()) return
        // 文本宽度以 paint 的测量值为准，并带上 ticker 自身的左右留白：
        // 这个值同时是「滚动距离」和「ticker 的布局宽度」，两者必须一致，
        // 否则要么末尾断字，要么滚过头留白。
        measuredTextWidth =
            if (contentWidth <= 0) {
                0f
            } else {
                ticker.textWidth + ticker.paddingLeft + ticker.paddingRight
            }
        if (scrollActive) {
            scrollOffset = TickerMotion.clampOffset(scrollOffset, measuredTextWidth)
            ticker.offsetX = scrollOffset
        }
    }

    /** 文本超出可视宽度才滚；短文本保持左对齐静态显示。 */
    private fun startOrContinueScroll() {
        if (!hasText || fullText.isEmpty()) {
            stopScroll()
            return
        }
        if (!TickerMotion.shouldScroll(measuredTextWidth, contentWidth.toFloat())) {
            stopScroll()
            ticker.offsetX = 0f
            return
        }
        if (!scrollActive) {
            scrollActive = true
            logger(
                android.util.Log.INFO,
                "STATUS_TICKER_SCROLL_START_w" + measuredTextWidth.toInt() + "_cw" + contentWidth +
                    "_pxs" + scrollPxPerSecond.toInt() + "_r" + displayRounds,
            )
            // 进场即滚：停留会看起来像掉了一帧。
            scrollOffset = TickerMotion.clampOffset(ticker.offsetX, measuredTextWidth)
            lastScrollStepAt = SystemClock.uptimeMillis()
        }
        scrollOffset = TickerMotion.clampOffset(scrollOffset, measuredTextWidth)
        ticker.offsetX = scrollOffset
        scheduleScrollStep(0L)
    }

    private fun stopScroll() {
        scrollActive = false
        Choreographer.getInstance().removeFrameCallback(scrollFrame)
    }

    /** 逐帧回调对齐 vsync：比 postDelayed(16) 少一次唤醒抖动。 */
    private fun scheduleScrollStep(delayMs: Long) {
        val choreographer = Choreographer.getInstance()
        choreographer.removeFrameCallback(scrollFrame)
        if (!scrollActive) return
        if (delayMs > 0L) {
            handler.postDelayed({ if (scrollActive) choreographer.postFrameCallback(scrollFrame) }, delayMs)
        } else {
            choreographer.postFrameCallback(scrollFrame)
        }
    }

    private fun stepScroll() {
        if (!hasText || !scrollActive) return
        val now = SystemClock.uptimeMillis()
        // 用真实时间差算位移：任一步被 SystemUI 主线程拖慢时，下一拍用累计时长补回来，
        // 速度仍是恒定像素/秒。
        val elapsed = Math.max(1L, now - lastScrollStepAt)
        lastScrollStepAt = now
        scrollOffset =
            TickerMotion.advanceOffset(
                offset = scrollOffset,
                elapsedMs = elapsed,
                pxPerSecond = scrollPxPerSecond,
                textWidth = measuredTextWidth,
            )
        if (scrollOffset <= -measuredTextWidth) {
            // 一整遍滚完：这里才是「完成一轮」。
            completedRounds++
            if (TickerMotion.isFinished(completedRounds, displayRounds)) {
                removeImmediately()
                return
            }
            scrollOffset = 0f
        }
        ticker.offsetX = scrollOffset
        scheduleScrollStep(0L)
    }

    private fun detachOverlay() {
        handler.removeCallbacks(keepAliveAction)
        restorePeers()
        val currentHost = host
        if (currentHost != null && overlayAttached) {
            try {
                currentHost.overlay.remove(this)
            } catch (ignored: Throwable) {
            }
        }
        overlayAttached = false
    }

    private fun statusForeground(): Int {
        val dark =
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        return if (dark) Color.WHITE else Color.BLACK
    }

    private fun findClockView(root: ViewGroup): View? {
        // 优先按 id 查找状态栏时钟
        var clockId = resources.getIdentifier("status_bar_clock", "id", "android")
        if (clockId == 0) clockId = resources.getIdentifier("clock", "id", "com.android.systemui")
        if (clockId == 0) {
            clockId = resources.getIdentifier("status_bar_clock", "id", "com.android.systemui")
        }
        if (clockId == 0) clockId = resources.getIdentifier("status_bar_elapsed_time", "id", "android")
        if (clockId != 0) {
            val match = root.findViewById<View>(clockId)
            if (match is TextView) return match
        }
        return findClockByClass(root) ?: findClockByResourceName(root)
    }

    private fun findClockByClass(view: View): View? {
        if (view is TextView) {
            val name = view.javaClass.name
            if (name.endsWith("Clock") || name.contains(".ClockController")) return view
        }
        if (view !is ViewGroup) return null
        for (index in 0 until view.childCount) {
            findClockByClass(view.getChildAt(index))?.let { return it }
        }
        return null
    }

    private fun findClockByResourceName(view: View?): View? {
        if (view == null) return null
        try {
            if (view.id != NO_ID) {
                val name = view.resources.getResourceEntryName(view.id)
                if (name.lowercase(Locale.ROOT).contains("clock") && view is TextView) return view
            }
        } catch (ignored: Throwable) {
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findClockByResourceName(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun dp(value: Float): Int = Math.round(value * resources.displayMetrics.density)

    private fun statusBarHeight(): Int {
        val density = resources.displayMetrics.density
        val orientation = resources.configuration.orientation
        if (cachedStatusBarHeight <= 0 || cachedStatusBarHeightDensity != density ||
            cachedStatusBarHeightOrientation != orientation
        ) {
            val id = resources.getIdentifier("status_bar_height", "dimen", "android")
            cachedStatusBarHeight =
                if (id == 0) {
                    dp(24f)
                } else {
                    resources.getDimensionPixelSize(id)
                }
            cachedStatusBarHeightDensity = density
            cachedStatusBarHeightOrientation = orientation
        }
        return cachedStatusBarHeight
    }
}
