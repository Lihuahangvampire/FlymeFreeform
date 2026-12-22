package io.github.mangi.flymefreeform.hook.notify

import io.github.mangi.flymefreeform.config.ModulePreferences

/**
 * @author bomo 状态栏滚动条的纯数值逻辑（P3-C1）。
 *
 * 这里刻意不碰 `android.graphics.*` 与任何 View，只吃浮点数、吐浮点数：
 * 速度换算、边界夹取、两端渐隐宽度、右界裁决都能单独推理，
 * 真正的绘制与动画留在 [StatusTickerOverlay]。
 *
 * 坐标约定：位移 `0` 表示文本左缘贴着可视区左沿（一进场就铺满可见），
 * 向左滚动时位移为负，`-textWidth` 表示文本右缘刚好滑出可视区左沿。
 */
internal object TickerMotion {

    /** 只有文本真的比可视区宽才滚；等宽或更短时保持静态左对齐。 */
    fun shouldScroll(textWidth: Float, contentWidth: Float): Boolean {
        if (contentWidth <= 0f || textWidth <= 0f) return false
        return textWidth > contentWidth
    }

    /** 一帧推进的位移：从 0 向 `-textWidth` 推进，速度恒定，与文本长度无关。 */
    fun advanceOffset(offset: Float, elapsedMs: Long, pxPerSecond: Float, textWidth: Float): Float {
        val end = -Math.max(0f, textWidth)
        val step = if (elapsedMs <= 0L) 0f else pxPerSecond * (elapsedMs / 1000f)
        val next = offset - step
        if (next <= end) return end
        return Math.min(0f, next)
    }

    /** 把位移夹在「起点 0」与「终点 `-textWidth`」之间。 */
    fun clampOffset(offset: Float, textWidth: Float): Float {
        if (textWidth <= 0f) return 0f
        return Math.max(-textWidth, Math.min(0f, offset))
    }

    fun isFinished(completedRounds: Int, displayRounds: Int): Boolean =
        completedRounds >= displayRounds

    /** 两端渐隐的最大宽度：不超过可视宽度的 1/2，窄屏上也不会整条发虚。 */
    fun maxEdgeFade(contentWidth: Float, requested: Float): Float {
        if (contentWidth <= 0f || requested <= 0f) return 0f
        return Math.min(requested, contentWidth / 2f)
    }

    /**
     * 左端渐隐宽度：文本已经滚出去多少（`-offset`），最多 [maxFade]。
     * 起点为 0 —— 第一个字不该一出现就发虚。
     */
    fun leftFadeWidth(offset: Float, contentWidth: Float, maxFade: Float): Float {
        val cap = maxEdgeFade(contentWidth, maxFade)
        if (cap <= 0f) return 0f
        return Math.min(cap, Math.max(0f, -offset))
    }

    /** 右端渐隐宽度：还有多少文本伸出可视区右侧；滚到末尾自然收窄到 0。 */
    fun rightFadeWidth(offset: Float, contentWidth: Float, textWidth: Float, maxFade: Float): Float {
        val cap = maxEdgeFade(contentWidth, maxFade)
        if (cap <= 0f) return 0f
        val beyond = textWidth + offset - contentWidth
        return Math.min(cap, Math.max(0f, beyond))
    }

    /**
     * 渐隐遮罩的四个颜色位置（0..1，相对可视宽度）。
     *
     * 依次是：左沿、左端渐隐结束、右端渐隐开始、右沿。两段重叠时各让一半，
     * 保证位置单调递增 —— LinearGradient 不接受乱序 stop。
     */
    fun fadeStopOffsets(contentWidth: Float, leftFade: Float, rightFade: Float): FloatArray {
        if (contentWidth <= 0f) return floatArrayOf(0f, 0f, 1f, 1f)
        val left = (leftFade / contentWidth).coerceIn(0f, 0.5f)
        val right = (1f - rightFade / contentWidth).coerceIn(0.5f, 1f)
        return floatArrayOf(0f, left, right, 1f)
    }
}

/** 状态栏文本行在状态栏高度内的垂直位置 / 字号换算（纯数值，便于跨分辨率单测）。 */
internal object TickerLayout {

    /**
     * 把 0..100 的垂直位置换算成文字绘制基线 y。
     *
     * 0 = 文字字形底部贴状态栏底边，100 = 文字字形顶部贴状态栏顶边；
     * 50 = 保留旧版默认位置（行中心下偏 [defaultBias]）。
     * 这样老用户不改设置时视觉不变，同时滑条两端能真正覆盖状态栏的整个高度。
     * 字号大到放不进状态栏时返回顶边基线，避免基线跑到状态栏外。
     */
    fun baselineFor(
        barHeight: Float,
        ascent: Float,
        descent: Float,
        defaultBias: Float,
        positionPercent: Int,
    ): Float {
        if (barHeight <= 0f) return 0f
        val topLimit = -ascent
        val bottomLimit = barHeight - descent
        if (bottomLimit <= topLimit) return topLimit
        val anchor = ((topLimit + bottomLimit) / 2f + defaultBias).coerceIn(topLimit, bottomLimit)
        val t = positionPercent.coerceIn(0, 100) / 100f
        return if (t <= 0.5f) {
            bottomLimit + (anchor - bottomLimit) * (t / 0.5f)
        } else {
            anchor + (topLimit - anchor) * ((t - 0.5f) / 0.5f)
        }
    }

    /**
     * 字号换算成 px，并按目标设备状态栏高度封顶：
     * 无论设置里写多大，真正绘制出的字号都不会超过状态栏高度，避免高字号在矮状态栏上被截断。
     */
    fun fontSizePx(configuredDp: Int, density: Float, statusBarHeightPx: Int): Float {
        val safeDensity = density.coerceAtLeast(0.01f)
        val maxPx = statusBarHeightPx.coerceAtLeast(1).toFloat()
        val lower = (ModulePreferences.MIN_STATUS_SCROLL_FONT_DP * safeDensity).coerceAtMost(maxPx)
        return (configuredDp * safeDensity).coerceIn(lower, maxPx)
    }

    /** 设置页字号滑条上限：按本机状态栏高度换算成 dp（四舍五入，至少 1dp）。 */
    fun maxFontDp(statusBarHeightPx: Int, density: Float): Int {
        if (density <= 0f) return ModulePreferences.MIN_STATUS_SCROLL_FONT_DP
        return Math.round(statusBarHeightPx / density).coerceAtLeast(1)
    }
}

/**
 * @author bomo 滚动条右侧可用边界的裁决。
 *
 * 旧思路是「有挖孔就顶到挖孔左沿」，它默认挖孔总在屏幕右侧。挖孔居中时（本机 1440 宽、
 * 挖孔大致居中）左沿会把可视区砍到一半，用户看到的就是「滚动长度被砍一半」。
 * 挖孔两侧本来是空的，真正该避开的只有挖孔本身，所以按「挖孔是否真的挡在文字路径上」决定：
 *
 * - 挖孔整段落在图标区左沿之外：根本挡不住，直接用图标区左沿；
 * - 挡路且停在挖孔左边后仍够宽：维持「文字不碰挖孔」；
 * - 挡路但压得太窄：退到图标区左沿，宁可文字从挖孔下方掠过，也不砍掉一半。
 */
internal object TickerBounds {

    /** 「够用」的参考下限（px，640dpi/4x 上约 10 个 11sp 汉字）；运行时优先用实际文字宽度。 */
    const val MIN_USABLE_WIDTH_PX = 400f

    /** 至少能放下这么多个 11sp 汉字才算没被挖孔压扁。 */
    const val MIN_USABLE_CHARS = 10f

    fun rightBoundary(
        left: Int,
        cameraLeft: Int?,
        cameraRight: Int?,
        systemLeft: Int,
        edgeInset: Int,
        systemInset: Int,
        minUsableWidth: Float = MIN_USABLE_WIDTH_PX,
    ): Int {
        val systemCandidate = Math.max(0, systemLeft - systemInset)
        if (cameraLeft == null) return systemCandidate
        val cutoutCandidate = Math.max(0, cameraLeft - edgeInset)
        val cutoutBeyondRow = cameraRight != null && cameraRight <= systemCandidate
        if (cutoutBeyondRow) return Math.max(cutoutCandidate, systemCandidate)
        if (cutoutCandidate - left >= minUsableWidth) return cutoutCandidate
        return Math.max(cutoutCandidate, systemCandidate)
    }
}
