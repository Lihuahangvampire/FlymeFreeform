package io.github.mangi.flymefreeform.hook.sidebarpause

/**
 * SidebarPause 新交互的纯计算部分，便于单测回归。
 *
 * 主链路优先读取原生 `SideGestureConfiguration.mPreBackDropBackDistance`
 * （`getBackDistance() + 65dp`）；这里的距离公式只作为部分机型原生字段不可用时的兜底，
 * 与 ColorOS 原生 `SideGestureConfiguration.getPreBackMinCancelDistance()` 保持一致：
 * `clamp((屏幕宽度dp - 360) / 440, 0f, 1f) * 16 + 54` dp，再加原生回退余量 65dp，不写死机型像素。
 */
internal object SidebarPauseGestureMath {
    const val LONG_SWIPE_EXTRA_DP = 65f

    /** 原生返回手势门槛（state == 2 出现的距离），约 54dp 起。 */
    fun fallbackBackDistancePx(screenWidthPx: Int, density: Float): Float {
        val safeDensity = density.coerceAtLeast(1f)
        val widthDp = screenWidthPx.toFloat() / safeDensity
        val dp = (((widthDp - 360f) / 440f).coerceIn(0f, 1f) * 16f) + 54f
        return dp * safeDensity
    }

    /** 四宫格「更多」触发距离：返回门槛 + 原生 65dp 回退余量，与 mPreBackDropBackDistance 一致。 */
    fun longSwipeDistancePx(screenWidthPx: Int, density: Float): Float {
        val safeDensity = density.coerceAtLeast(1f)
        return fallbackBackDistancePx(screenWidthPx, safeDensity) + LONG_SWIPE_EXTRA_DP * safeDensity
    }

    data class GridCells(
        val inset: Float,
        val gap: Float,
        val cell: Float,
        val radius: Float,
    )

    /** 2×2 四宫格的几何：按原生返回箭头位图边长等比缩放，不依赖固定 dp。 */
    fun gridCells(size: Float): GridCells {
        val safeSize = size.coerceAtLeast(8f)
        val inset = safeSize * 0.14f
        val gap = safeSize * 0.13f
        val cell = ((safeSize - inset * 2f - gap) / 2f).coerceAtLeast(1f)
        val radius = cell * 0.30f
        return GridCells(inset, gap, cell, radius)
    }
}