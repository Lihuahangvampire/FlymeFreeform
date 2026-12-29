/*
 * FlymeFreeform — 气泡 v5 的纯几何、缓动与帧插值（不碰 View，可直接 JVM 单测）。
 *
 * 三个视觉形态共用一个容器：
 *  - 消息提示：右侧固定、向左展开的键形长条，到点/右滑收成贴边把手；
 *  - 贴边把手：容器只露 1/3，首个图标只露 1/3，多应用时底部叠影；
 *  - 展开图标组：同一容器右缘固定、下边界不动，上边界向上生长，图标原尺寸按百分比间距排列。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.graphics.Rect
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

internal data class BubbleScreen(
    val width: Int,
    val height: Int,
    val safeTop: Float,
    val safeBottom: Float,
)

internal data class BubbleMetrics(
    val density: Float,
    val iconSize: Float,
    val container: Float,
    val pad: Float,
    val step: Float,
    val barWidth: Float,
    val barHeight: Float,
    val inset: Float,
    val iconRadius: Float,
    val smallIconSize: Float,
    val smallIconRadius: Float,
    val anchorY: Float,
    val onLeft: Boolean,
    val motion: Boolean,
)

internal data class BubbleIconFrame(
    val key: String,
    val left: Float,
    val top: Float,
    val size: Float,
    val radius: Float,
    val alpha: Float,
) {
    val right: Float get() = left + size
    val bottom: Float get() = top + size
    val centerX: Float get() = left + size / 2f
    val centerY: Float get() = top + size / 2f

    fun contains(x: Float, y: Float): Boolean = x >= left && x <= right && y >= top && y <= bottom

    fun lerp(other: BubbleIconFrame, t: Float): BubbleIconFrame =
        BubbleIconFrame(
            key = key,
            left = BubbleOverlayMath.lerp(left, other.left, t),
            top = BubbleOverlayMath.lerp(top, other.top, t),
            size = BubbleOverlayMath.lerp(size, other.size, t),
            radius = BubbleOverlayMath.lerp(radius, other.radius, t),
            alpha = BubbleOverlayMath.lerp(alpha, other.alpha, t),
        )
}

internal data class BubbleFrame(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val radiusTL: Float,
    val radiusTR: Float,
    val radiusBR: Float,
    val radiusBL: Float,
    val icons: Map<String, BubbleIconFrame>,
    val contentAlpha: Float = 0f,
    val containerAlpha: Float = 1f,
    val edgeLayersAlpha: Float = 0f,
    val scale: Float = 1f,
    val pivotX: Float = 0f,
    val pivotY: Float = 0f,
    val translateX: Float = 0f,
    val translateY: Float = 0f,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float): Boolean = x >= left && x <= right && y >= top && y <= bottom

    fun iconAt(x: Float, y: Float): String? =
        icons.entries
            .filter { it.value.alpha > 0.5f && it.value.contains(x, y) }
            .maxByOrNull { it.value.alpha }
            ?.key

    fun transformedBounds(out: RectF): RectF {
        val s = scale.coerceAtLeast(0.01f)
        val x1 = pivotX + (left - pivotX) * s + translateX
        val x2 = pivotX + (right - pivotX) * s + translateX
        val y1 = pivotY + (top - pivotY) * s + translateY
        val y2 = pivotY + (bottom - pivotY) * s + translateY
        out.set(min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2))
        return out
    }
}

internal object BubbleOverlayMath {
    const val CONTAINER_RATIO = 1.2f
    const val BAR_HEIGHT_DP = 64f
    const val BAR_WIDTH_DP = 300f
    const val BAR_MAX_WIDTH_DP = 300f
    const val BAR_MIN_WIDTH_DP = 180f
    const val BAR_INSET_DP = 18f
    const val BAR_RADIUS_DP = 22f
    const val SMALL_ICON_DP = 36f
    const val SMALL_ICON_INSET_DP = 14f
    const val SMALL_ICON_RADIUS_DP = 11f
    const val HINT_ENTER_TRANSLATE_DP = 38f
    const val HINT_ENTER_SCALE = 0.58f
    const val SHADOW_LEFT_DP = 24f
    const val SHADOW_TOP_DP = 20f
    const val SHADOW_BOTTOM_DP = 28f
    const val HINT_ENTER_MS = 420L
    const val HINT_DOCK_MS = 440L
    const val EXPAND_MS = 500L
    const val COLLAPSE_MS = 500L
    const val PULSE_MS = 520L
    const val HIDE_MS = 160L
    const val PULSE_SCALE = 1.075f

    private const val CUBIC_EPS = 1e-5f

    fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t

    /** CSS cubic-bezier(x1,y1,x2,y2) 的数值解，用于和原型保持同一套缓动。 */
    fun cubicBezier(x1: Float, y1: Float, x2: Float, y2: Float, x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        var lo = 0f
        var hi = 1f
        var u = t
        repeat(20) {
            val bx = bezierSample(x1, x2, u)
            if (kotlin.math.abs(bx - t) < CUBIC_EPS) return bezierSample(y1, y2, u)
            if (bx < t) lo = u else hi = u
            u = (lo + hi) / 2f
        }
        return bezierSample(y1, y2, u)
    }

    private fun bezierSample(p1: Float, p2: Float, t: Float): Float {
        val inv = 1f - t
        return 3f * inv * inv * t * p1 + 3f * inv * t * t * p2 + t * t * t
    }

    /** 原型 --grow-ease：cubic-bezier(.2, .86, .24, 1)。 */
    fun easeGrow(t: Float): Float = cubicBezier(0.2f, 0.86f, 0.24f, 1f, t)

    fun easeStandard(t: Float): Float = cubicBezier(0.22f, 0.8f, 0.22f, 1f, t)

    fun smooth(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    fun metrics(
        density: Float,
        iconSizeDp: Int,
        spacingPercent: Int,
        screen: BubbleScreen,
        anchorPercent: Int,
        onLeft: Boolean,
        motion: Boolean,
    ): BubbleMetrics {
        val d = density.coerceAtLeast(0.5f)
        val icon = iconSizeDp * d
        val container = icon * CONTAINER_RATIO
        val pad = (container - icon) / 2f
        val step = icon * (1f + spacingPercent / 100f)
        val barH = BAR_HEIGHT_DP * d
        val maxBar = min(BAR_MAX_WIDTH_DP * d, max(BAR_MIN_WIDTH_DP * d, screen.width - 36f * d))
        val minCenter = screen.safeTop + container / 2f
        val maxCenter = (screen.height - screen.safeBottom - container / 2f).coerceAtLeast(minCenter)
        val anchorY = (screen.height * anchorPercent / 100f).coerceIn(minCenter, maxCenter)
        return BubbleMetrics(
            density = d,
            iconSize = icon,
            container = container,
            pad = pad,
            step = step,
            barWidth = maxBar,
            barHeight = barH,
            inset = BAR_INSET_DP * d,
            iconRadius = icon * 0.245f,
            smallIconSize = SMALL_ICON_DP * d,
            smallIconRadius = SMALL_ICON_RADIUS_DP * d,
            anchorY = anchorY,
            onLeft = onLeft,
            motion = motion,
        )
    }

    fun barFrame(metrics: BubbleMetrics, screen: BubbleScreen, activeKey: String): BubbleFrame {
        val m = metrics
        val left = if (m.onLeft) m.inset else screen.width - m.inset - m.barWidth
        val right = left + m.barWidth
        val top = m.anchorY - m.barHeight / 2f
        val bottom = top + m.barHeight
        val iconLeft =
            if (m.onLeft) {
                left + SMALL_ICON_INSET_DP * m.density
            } else {
                right - SMALL_ICON_INSET_DP * m.density - m.smallIconSize
            }
        val icon =
            BubbleIconFrame(
                key = activeKey,
                left = iconLeft,
                top = top + SMALL_ICON_INSET_DP * m.density,
                size = m.smallIconSize,
                radius = m.smallIconRadius,
                alpha = 1f,
            )
        val r = BAR_RADIUS_DP * m.density
        return BubbleFrame(
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            radiusTL = r,
            radiusTR = r,
            radiusBR = r,
            radiusBL = r,
            icons = linkedMapOf(activeKey to icon),
            contentAlpha = 1f,
            containerAlpha = 1f,
        )
    }

    /** 消息提示入场起点：同一容器缩成右侧小圆气泡，位于最终位置下方 38dp。 */
    fun hintEnterStartFrame(metrics: BubbleMetrics, screen: BubbleScreen, activeKey: String): BubbleFrame {
        val m = metrics
        val size = m.barHeight
        val left = if (m.onLeft) m.inset else screen.width - m.inset - size
        val top = m.anchorY - size / 2f
        val iconLeft =
            if (m.onLeft) {
                left + SMALL_ICON_INSET_DP * m.density
            } else {
                left + size - SMALL_ICON_INSET_DP * m.density - m.smallIconSize
            }
        val icon =
            BubbleIconFrame(
                key = activeKey,
                left = iconLeft,
                top = top + SMALL_ICON_INSET_DP * m.density,
                size = m.smallIconSize,
                radius = m.smallIconRadius,
                alpha = 1f,
            )
        val r = size / 2f
        return BubbleFrame(
            left = left,
            top = top,
            right = left + size,
            bottom = top + size,
            radiusTL = r,
            radiusTR = r,
            radiusBR = r,
            radiusBL = r,
            icons = linkedMapOf(activeKey to icon),
            contentAlpha = 0f,
            containerAlpha = 0f,
            scale = HINT_ENTER_SCALE,
            pivotX = left + size / 2f,
            pivotY = top + size,
            translateY = HINT_ENTER_TRANSLATE_DP * m.density,
        )
    }

    /** 贴边把手：整个容器左移出屏，只露 1/3；其余图标透明度 0，多应用时底部叠影。 */
    fun edgeFrame(metrics: BubbleMetrics, screen: BubbleScreen, sources: List<BubbleSource>): BubbleFrame {
        val m = metrics
        val c = m.container
        val left = if (m.onLeft) c / 3f - c else screen.width - c / 3f
        val right = left + c
        val top = m.anchorY - c / 2f
        val bottom = top + c
        val rounded = c * 0.27f
        val icons = LinkedHashMap<String, BubbleIconFrame>()
        sources.forEachIndexed { index, src ->
            icons[src.key] =
                BubbleIconFrame(
                    key = src.key,
                    left = left + m.pad,
                    top = top + m.pad,
                    size = m.iconSize,
                    radius = m.iconRadius,
                    alpha = if (index == 0) 1f else 0f,
                )
        }
        return BubbleFrame(
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            radiusTL = if (m.onLeft) 0f else rounded,
            radiusTR = if (m.onLeft) rounded else 0f,
            radiusBR = if (m.onLeft) rounded else 0f,
            radiusBL = if (m.onLeft) 0f else rounded,
            icons = icons,
            contentAlpha = 0f,
            containerAlpha = 1f,
            edgeLayersAlpha = if (sources.size > 1) 1f else 0f,
        )
    }

    /** 展开图标组：右缘固定、底边固定，上边界按来源数 × 间距向上生长。 */
    fun expandedFrame(metrics: BubbleMetrics, screen: BubbleScreen, sources: List<BubbleSource>): BubbleFrame {
        val m = metrics
        val c = m.container
        val n = sources.size.coerceAtLeast(1)
        val totalHeight = c + (n - 1) * m.step
        val bottom = m.anchorY + c / 2f
        val top = bottom - totalHeight
        val left = if (m.onLeft) 0f else screen.width - c
        val right = left + c
        val rounded = c * 0.27f
        val icons = LinkedHashMap<String, BubbleIconFrame>()
        sources.forEachIndexed { index, src ->
            icons[src.key] =
                BubbleIconFrame(
                    key = src.key,
                    left = left + m.pad,
                    top = m.anchorY - m.iconSize / 2f - index * m.step,
                    size = m.iconSize,
                    radius = m.iconRadius,
                    alpha = 1f,
                )
        }
        return BubbleFrame(
            left = left,
            top = top,
            right = right,
            bottom = bottom,
            radiusTL = if (m.onLeft) 0f else rounded,
            radiusTR = if (m.onLeft) rounded else 0f,
            radiusBR = if (m.onLeft) rounded else 0f,
            radiusBL = if (m.onLeft) 0f else rounded,
            icons = icons,
            contentAlpha = 0f,
            containerAlpha = 1f,
            edgeLayersAlpha = 0f,
        )
    }

    /**
     * 帧插值：图标按 key 对齐；某一帧缺失的 key 用首图标位置淡入/淡出，
     * 从而「其余图标跟着首个图标一起移动、同时向上依次排开」。
     */
    fun lerpFrame(from: BubbleFrame, to: BubbleFrame, t: Float): BubbleFrame {
        val k = t.coerceIn(0f, 1f)
        val fromFirst = from.icons.values.firstOrNull()
        val toFirst = to.icons.values.firstOrNull()
        val icons = LinkedHashMap<String, BubbleIconFrame>()
        val keys = LinkedHashSet<String>()
        keys.addAll(to.icons.keys)
        keys.addAll(from.icons.keys)
        keys.forEach { key ->
            val a = from.icons[key]
            val b = to.icons[key]
            when {
                a != null && b != null -> icons[key] = a.lerp(b, k)
                a != null && b == null -> icons[key] = a.copy(alpha = a.alpha * (1f - k))
                a == null && b != null -> {
                    val start =
                        fromFirst?.copy(key = key, alpha = 0f)
                            ?: b.copy(alpha = 0f)
                    icons[key] = start.lerp(b, k)
                }
                else -> {
                    val placeholder = (fromFirst ?: toFirst)?.copy(key = key, alpha = 0f) ?: return@forEach
                    icons[key] = placeholder
                }
            }
        }
        return BubbleFrame(
            left = lerp(from.left, to.left, k),
            top = lerp(from.top, to.top, k),
            right = lerp(from.right, to.right, k),
            bottom = lerp(from.bottom, to.bottom, k),
            radiusTL = lerp(from.radiusTL, to.radiusTL, k),
            radiusTR = lerp(from.radiusTR, to.radiusTR, k),
            radiusBR = lerp(from.radiusBR, to.radiusBR, k),
            radiusBL = lerp(from.radiusBL, to.radiusBL, k),
            icons = icons,
            contentAlpha = lerp(from.contentAlpha, to.contentAlpha, k),
            containerAlpha = lerp(from.containerAlpha, to.containerAlpha, k),
            edgeLayersAlpha = lerp(from.edgeLayersAlpha, to.edgeLayersAlpha, k),
            scale = lerp(from.scale, to.scale, k),
            pivotX = lerp(from.pivotX, to.pivotX, k),
            pivotY = lerp(from.pivotY, to.pivotY, k),
            translateX = lerp(from.translateX, to.translateX, k),
            translateY = lerp(from.translateY, to.translateY, k),
        )
    }

    /** 紧凑悬浮窗边界：内容变换后的外接矩形 + 阴影留白，裁到屏幕内（保证不挡无关区域）。 */
    fun windowBounds(frame: BubbleFrame, screen: BubbleScreen, density: Float): Rect {
        val tmp = RectF()
        frame.transformedBounds(tmp)
        val l = tmp.left - SHADOW_LEFT_DP * density
        val r = tmp.right + SHADOW_LEFT_DP * density
        val t = tmp.top - SHADOW_TOP_DP * density
        val b = tmp.bottom + SHADOW_BOTTOM_DP * density
        val w = screen.width.coerceAtLeast(1)
        val h = screen.height.coerceAtLeast(1)
        val left = floor(l.toDouble()).toInt().coerceIn(0, w - 1)
        val top = floor(t.toDouble()).toInt().coerceIn(0, h - 1)
        val right = ceil(r.toDouble()).toInt().coerceIn(left + 1, w)
        val bottom = ceil(b.toDouble()).toInt().coerceIn(top + 1, h)
        return Rect(left, top, right, bottom)
    }

    fun unionBounds(a: Rect, b: Rect): Rect = Rect(a).apply { union(b) }
}