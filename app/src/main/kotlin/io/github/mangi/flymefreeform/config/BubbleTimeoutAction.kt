/*
 * FlymeFreeform — 气泡到点三态的常量（P3-C6）。
 *
 * 存成 Int 而不是布尔：两态（变暗 / 消失）之外还有第三种「贴边收起」，
 * 布尔一旦要扩第三个值就得再补一个「互斥」键，读的地方到处判组合，最容易出现
 * 「两个都 true 时到底听谁」的争议。
 */

package io.github.mangi.flymefreeform.config

internal object BubbleTimeoutAction {
    /** 原地变暗：还在原位，仍可点、可拖、可划，只是不抢注意力。 */
    const val DIM = 0

    /** 贴边收起：缩到就近边缘成一条小半圆，点一下才回到完整气泡。 */
    const val DOCK = 1

    /** 直接消失：气泡移出队列，通知本体留在通知栏。 */
    const val DISMISS = 2

    val entries = listOf(DIM, DOCK, DISMISS)

    fun coerce(value: Int): Int = if (value in entries) value else ModulePreferences.DEFAULT_BUBBLE_TIMEOUT_ACTION
}
