/*
 * FlymeFreeform — 通知域：气泡通知的纯数据层（P3-C5）。
 *
 * 队列、移除策略、身份键都不碰 View 与窗口，可以直接单测；
 * 窗口与绘制在 BubbleOverlayView，事件编排在 BubbleController。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.app.PendingIntent
import android.graphics.drawable.Drawable

/** 一条通知在气泡上要显示的内容；由 [BubblePayloadFactory] 一次算好。 */
internal data class BubblePayload(
    val appName: String,
    val title: String,
    val body: String,
    val icon: Drawable?,
    /** 通知时间（HH:mm）；即时建议没有时间，留空即可。 */
    val time: String = "",
    /** 消息卡头部左侧的发送者/副标题；取不到时留空，绘制时回落到应用名。 */
    val sender: String = "",
)

/**
 * 通知 Action 里的 RemoteInput 元数据（纯数据，便于单测）。
 * 真正发送时按 [resultKey] 重建 RemoteInput 把文本写回 fill-in Intent。
 */
internal data class BubbleRemoteInput(
    val resultKey: String,
    val allowFreeFormInput: Boolean,
    val choices: List<String> = emptyList(),
)

/**
 * 通知自带的 Action 快照：展开详情态最多展示 2 个自定义动作，带自由输入的作为「浮窗回复」。
 */
internal data class BubbleAction(
    val label: String,
    val pendingIntent: PendingIntent?,
    val remoteInput: BubbleRemoteInput? = null,
) {
    val isReply: Boolean get() = remoteInput != null && remoteInput.allowFreeFormInput && pendingIntent != null
}

/**
 * 队列条目：身份 + 内容 + 打开入口。
 *
 * @param identityKey 名单键（主应用 `包名`，分身 `包名#userId`），与通知 key 分开：
 *   前者决定「这条通知该不该冒气泡」，后者只用于同一条通知的更新 / 移除定位。
 * @param suggestionId 即时建议的标识（P3-C7）；非空表示这条不是通知，而是建议。
 *   建议没有 notificationKey 可被系统移除，只能靠自己的 id 去重。
 * @param action 建议被点时的动作；通知条目为空，走 contentIntent。
 */
internal data class BubbleItem(
    val identityKey: String,
    val packageName: String,
    val userId: Int,
    val notificationKey: String,
    val payload: BubblePayload,
    val contentIntent: PendingIntent?,
    val suggestionId: String? = null,
    val action: (() -> Unit)? = null,
    /** 通知是否带 FLAG_AUTO_CANCEL：点消息直达来源后需要同步清掉这条系统通知。 */
    val autoCancel: Boolean = true,
    /** 通知自带 actions（展开详情态的操作条与浮窗回复来源）。 */
    val actions: List<BubbleAction> = emptyList(),
) {
    /** 可用于浮窗回复的 Action：含允许自由输入的 RemoteInput 且带 PendingIntent。 */
    val replyAction: BubbleAction? get() = actions.firstOrNull { it.isReply }

    /** 自定义通知动作（排除回复 action），最多 2 个。 */
    val customActions: List<BubbleAction>
        get() = actions.filter { !it.isReply && it.pendingIntent != null && it.label.isNotBlank() }.take(2)
    /** 同一条通知的更新要替换旧条目，而不是叠出第二颗；建议按 suggestionId 去重。 */
    fun sameNotification(other: BubbleItem): Boolean =
        if (suggestionId != null || other.suggestionId != null) {
            suggestionId != null && suggestionId == other.suggestionId
        } else {
            notificationKey == other.notificationKey
        }
}

/**
 * 通知被系统移除时，气泡要不要跟着收掉。
 *
 * 只认「用户主动清除」这一类原因：应用自己 cancel 掉一条刚发出的临时通知（进度、提示）
 * 不代表用户看过了，气泡留着。原因是纯数字，所以这段策略可单测。
 *
 * 取值来自 `NotificationListenerService` 的 REASON_* 常量，外加 ColorOS 的部分变体；
 * 负数来自没有带 reason 的回调（原生流体云那条），按用户清除处理。
 */
internal object BubbleRemovalPolicy {
    private val DROP_REASONS =
        setOf(
            1, // REASON_CLICK
            2, // REASON_CANCEL
            3, // REASON_CANCEL_ALL
            6, // REASON_LISTENER_CANCEL
            7, // REASON_LISTENER_CANCEL_ALL
            10, // REASON_GROUP_SUMMARY_CANCELED
            11, // REASON_USER_STOPPED
            12, // REASON_PACKAGE_BANNED
            15, // REASON_CHANNEL_BANNED
            16, // REASON_SNOOZED
            18, // REASON_TIMEOUT
            19, // REASON_CLEAR_DATA
            20, // REASON_PACKAGE_CHANGED
            21, // REASON_PACKAGE_SUSPENDED
        )

    fun shouldDrop(reason: Int): Boolean = reason < 0 || reason in DROP_REASONS
}

/**
 * 气泡队列：队首就是屏幕上那一颗，其余在后面排队。
 *
 * [add] 先摘掉同 key 的旧条目，所以「同一条通知更新」不会叠出第二颗；
 * 上限 32 条——超出时丢最旧的，气泡本来就是个「最近几条」的临时入口。
 */
internal class BubbleQueue(private val capacity: Int = 32) {
    private val entries = ArrayDeque<BubbleItem>()

    val size: Int get() = entries.size
    val head: BubbleItem? get() = entries.firstOrNull()

    fun snapshot(): List<BubbleItem> = entries.toList()

    /** 展开态最多展示前 [limit] 条，其余继续排队。 */
    fun visible(limit: Int): List<BubbleItem> = entries.take(limit.coerceAtLeast(0))

    fun add(item: BubbleItem) {
        entries.removeAll { it.sameNotification(item) }
        entries.addFirst(item)
        while (entries.size > capacity) entries.removeLast()
    }

    fun removeHead(): BubbleItem? = entries.removeFirstOrNull()

    /** 展开态按行移除：越界返回 null，不抛异常，避免触摸坐标漂移把 SystemUI 带崩。 */
    fun removeAt(index: Int): BubbleItem? {
        if (index !in entries.indices) return null
        return entries.removeAt(index)
    }

    fun remove(notificationKey: String): BubbleItem? {
        val removed = entries.firstOrNull { it.notificationKey == notificationKey } ?: return null
        entries.remove(removed)
        return removed
    }

    fun clear() = entries.clear()

    /** 设置变化后按新白名单剪枝（关掉功能时直接清空）。 */
    fun prune(keep: (BubbleItem) -> Boolean) {
        entries.removeAll { !keep(it) }
    }
}
