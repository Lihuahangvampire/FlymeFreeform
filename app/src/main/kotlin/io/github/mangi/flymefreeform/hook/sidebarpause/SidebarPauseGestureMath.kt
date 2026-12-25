package io.github.mangi.flymefreeform.hook.sidebarpause

/**
 * SidebarPause 新交互的纯计算部分，便于单测回归。
 *
 * 主链路以系统返回手势的 `gestureState == 2` 为唯一触发条件；这里的距离公式只作为
 * C17 等机型上原生 View / Manager 字段改名时的兜底，数值与 ColorOS 原生
 * `SideGestureConfiguration.getPreBackMinCancelDistance()` 保持一致：
 * `clamp((屏幕宽度dp - 360) / 440, 0f, 1f) * 16 + 54` dp，不写死任何机型像素。
 */
internal object SidebarPauseGestureMath {
    fun fallbackMaxDistancePx(screenWidthPx: Int, density: Float): Float {
        val safeDensity = density.coerceAtLeast(1f)
        val widthDp = screenWidthPx.toFloat() / safeDensity
        val dp = (((widthDp - 360f) / 440f).coerceIn(0f, 1f) * 16f) + 54f
        return dp * safeDensity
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