package io.github.mangi.flymefreeform.hook.zoom

/**
 * 浮窗左右边缘可拖带的几何计算。
 *
 * 不绑定某一台设备的固定 dp：
 * - 侧边带宽跟随窗口宽度（4%），并用「物理 8~16dp」按当前缩放折算回窗口本地像素做夹取；
 * - 顶部从系统工具栏实际底部开始，再按应用本地 56dp 预留标题栏，并有窗口高度 12% 的下限；
 * - 底部沿用 ColorOS 各屏幕参数类一致的「余下高度让 20%」规则，并保留本地 64dp 下限。
 *
 * 独立的纯函数便于单测覆盖竖屏、横屏、不同 density 与小窗默认尺寸。
 */
internal object EdgeDragGeometry {
    const val EDGE_WIDTH_RATIO = 0.04f
    const val MIN_EDGE_DP = 8f
    const val MAX_EDGE_DP = 16f
    const val APP_HEADER_DP = 56f
    const val MIN_TOP_RATIO = 0.12f
    const val BOTTOM_INSET_RATIO = 0.20f
    const val MIN_BOTTOM_INSET_DP = 64f
    const val FALLBACK_TOOLBAR_DP = 40f

    data class Metrics(
        val width: Int,
        val height: Int,
        val band: Int,
        val top: Int,
        val bottom: Int,
    )

    /**
     * @param width 窗口本地宽度（px）
     * @param height 窗口本地高度（px）
     * @param scale 当前小窗缩放，<=0 或非法时按 1
     * @param density 当前显示密度
     * @param toolbarBottom 系统工具栏底部（窗口本地 px）；<=0 时退回 40dp 本地
     */
    fun metrics(
        width: Int,
        height: Int,
        scale: Float,
        density: Float,
        toolbarBottom: Int,
    ): Metrics? {
        if (width <= 0 || height <= 0 || density <= 0f || !density.isFinite()) return null
        val safeScale = scale.takeIf { it.isFinite() && it > 0f } ?: 1f

        val minBand = ((MIN_EDGE_DP * density) / safeScale).toInt().coerceAtLeast(1)
        val maxBand = ((MAX_EDGE_DP * density) / safeScale).toInt().coerceAtLeast(minBand)
        val band = (width * EDGE_WIDTH_RATIO).toInt().coerceIn(minBand, maxBand)
        if (band * 2 >= width) return null

        val toolbar = if (toolbarBottom > 0) toolbarBottom else (FALLBACK_TOOLBAR_DP * density).toInt()
        val top =
            maxOf(
                toolbar + (APP_HEADER_DP * density).toInt(),
                (height * MIN_TOP_RATIO).toInt(),
            )
        if (top >= height) return null

        val bottomInset =
            maxOf(
                ((height - top) * BOTTOM_INSET_RATIO).toInt(),
                (MIN_BOTTOM_INSET_DP * density).toInt(),
            )
        val bottom = height - bottomInset
        if (bottom <= top) return null

        return Metrics(width = width, height = height, band = band, top = top, bottom = bottom)
    }
}