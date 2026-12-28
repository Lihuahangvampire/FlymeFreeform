/*
 * FlymeFreeform — 气泡 v4.1 的纯几何与轮播索引（不碰 View，可直接 JVM 单测）。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import kotlin.math.max
import kotlin.math.min

internal object BubbleV41Math {
    const val DIALOGUE_HEAD_DP = 38f
    const val DIALOGUE_ROW_DP = 44f
    const val DIALOGUE_ROW_GAP_DP = 4f
    const val DIALOGUE_BOTTOM_PAD_DP = 8f
    const val DIALOGUE_ROW_STRIDE_DP = DIALOGUE_ROW_DP + DIALOGUE_ROW_GAP_DP
    const val DIALOGUE_RADIUS_DP = 22f
    const val FULL_RADIUS_DP = 27f
    const val DIALOGUE_SCROLL_ANIM_MS = 480
    const val FULL_MORPH_MS = 300
    const val DOCK_OPEN_MS = 360

    /** 轻量对话面板高度：38dp 头部 + N×44dp 行 + (N-1)×4dp 行距 + 8dp 底部留白。 */
    fun dialoguePanelHeightDp(rows: Int): Float {
        val n = rows.coerceAtLeast(1)
        return DIALOGUE_HEAD_DP + n * DIALOGUE_ROW_DP + (n - 1) * DIALOGUE_ROW_GAP_DP + DIALOGUE_BOTTOM_PAD_DP
    }

    fun maxDialogueScrollStart(total: Int, visible: Int): Int = max(0, total - visible.coerceAtLeast(1))

    fun clampDialogueScrollIndex(current: Int, total: Int, visible: Int): Int =
        current.coerceIn(0, maxDialogueScrollStart(total, visible))

    /** 轮播下一条：到底后回到顶部，供自动轮播与单测共用。 */
    fun nextDialogueScrollIndex(current: Int, total: Int, visible: Int): Int {
        val maxStart = maxDialogueScrollStart(total, visible)
        if (maxStart <= 0) return 0
        val cur = current.coerceIn(0, maxStart)
        return if (cur >= maxStart) 0 else cur + 1
    }

    /** 头部副标题：多于可见行显示 `对话 · 1-2/3 条`，否则 `对话 · 2 条`。 */
    fun dialogueSubtitle(index: Int, total: Int, visible: Int): String {
        if (total <= 0) return "对话"
        val rows = visible.coerceAtLeast(1)
        if (total <= rows) return "对话 · $total 条"
        val start = clampDialogueScrollIndex(index, total, rows)
        val end = min(total, start + rows)
        return "对话 · ${start + 1}-$end/$total 条"
    }

    fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t.coerceIn(0f, 1f)

    /** 矩形插值：同一面板实例在对话矩形与全量矩形之间生长/收缩。 */
    fun lerpRect(
        fromL: Float,
        fromT: Float,
        fromR: Float,
        fromB: Float,
        toL: Float,
        toT: Float,
        toR: Float,
        toB: Float,
        t: Float,
        out: FloatArray,
    ): FloatArray {
        val k = t.coerceIn(0f, 1f)
        out[0] = lerp(fromL, toL, k)
        out[1] = lerp(fromT, toT, k)
        out[2] = lerp(fromR, toR, k)
        out[3] = lerp(fromB, toB, k)
        return out
    }

    /** 图标组相邻两格的纵向步距 = 图标尺寸 + 间距（不再重叠）。 */
    fun dockCellStepPx(iconSizePx: Float, spacingPx: Float): Float = iconSizePx + spacingPx

    fun dockGroupHeightPx(iconSizePx: Float, spacingPx: Float, cells: Int, verticalPadPx: Float): Float {
        if (cells <= 0) return 0f
        return verticalPadPx + cells * iconSizePx + (cells - 1) * spacingPx
    }
}