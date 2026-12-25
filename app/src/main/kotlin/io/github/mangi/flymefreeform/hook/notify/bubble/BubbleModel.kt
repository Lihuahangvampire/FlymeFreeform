/*
 * FlymeFreeform — 气泡 v4 的数据模型：把扁平的 [BubbleQueue] 按来源聚合成独立气泡/贴边图标。
 *
 * 纯数据、不碰 View 与窗口：每个来源（主应用 / 分身按 identityKey 区分）各自维护
 * 气泡态或贴边态（phase），队列仍然保持「全局最新在前」的顺序。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.graphics.drawable.Drawable

/** 单一来源在屏幕上的形态：消息气泡态 / 贴边态。 */
internal enum class BubbleSourcePhase {
    BUBBLE,
    DOCK,
}

/** 一个通知来源（应用）的快照：items 按最新在前排列。 */
internal data class BubbleSource(
    val key: String,
    val packageName: String,
    val userId: Int,
    val appName: String,
    val icon: Drawable?,
    val items: List<BubbleItem>,
) {
    val count: Int get() = items.size
    val latest: BubbleItem get() = items.first()
    val latestKey: String get() = latest.notificationKey
}

/**
 * 按来源聚合：遍历顺序保持「该来源最新一条消息在全局队列里的位置」，
 * 所以越新的来源排得越前（多个气泡时的叠放顺序、贴边图标组里最新在最上层都靠它）。
 */
internal fun groupBubbleSources(items: List<BubbleItem>): List<BubbleSource> {
    if (items.isEmpty()) return emptyList()
    val buckets = LinkedHashMap<String, MutableList<BubbleItem>>()
    items.forEach { item ->
        buckets.getOrPut(item.identityKey) { ArrayList() }.add(item)
    }
    return buckets.map { (key, bucket) ->
        val latest = bucket.first()
        BubbleSource(
            key = key,
            packageName = latest.packageName,
            userId = latest.userId,
            appName = latest.payload.appName.ifBlank { latest.packageName },
            icon = bucket.firstNotNullOfOrNull { it.payload.icon },
            items = bucket.toList(),
        )
    }
}

/** 对应来源的所有通知 key（「此来源移出」只移出气泡，不撤销系统通知）。 */
internal fun BubbleSource.notificationKeys(): List<String> = items.map { it.notificationKey }

/** 贴边图标组的可见单元：≤4 全显，>4 显示前 3 + 「＋N」。 */
internal data class DockGroupSlice(
    val visible: List<BubbleSource>,
    val overflow: Int,
) {
    val cells: Int get() = visible.size + if (overflow > 0) 1 else 0
}

internal fun sliceDockGroup(docked: List<BubbleSource>): DockGroupSlice =
    if (docked.size <= MAX_DOCK_GROUP_VISIBLE) {
        DockGroupSlice(docked, 0)
    } else {
        DockGroupSlice(docked.take(MAX_DOCK_GROUP_VISIBLE - 1), docked.size - (MAX_DOCK_GROUP_VISIBLE - 1))
    }

private const val MAX_DOCK_GROUP_VISIBLE = 4

/** 贴边把手上显示的总角标数。 */
internal fun totalDockCount(docked: List<BubbleSource>): Int = docked.sumOf { it.count }