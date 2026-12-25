/*
 * FlymeFreeform — 通知域：气泡的内容与图标（P3-C5）。
 *
 * 文字直接复用滚动通知那一套（会话标题 > 标题 / 最后一条消息 > bigText > text > subText），
 * 这里只补两件气泡独有的事：应用图标、以及「哪些通知值得冒气泡」之外的取图容错。
 */

package io.github.mangi.flymefreeform.hook.notify.bubble

import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import io.github.mangi.flymefreeform.hook.notify.NotifyPayloadFactory
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class BubblePayloadFactory(
    private val context: Context,
    private val notifyPayloadFactory: NotifyPayloadFactory,
) {
    private val launcherApps: LauncherApps? = context.getSystemService(LauncherApps::class.java)

    /** 图标缓存：同一条通知反复刷新时不必每次都走 PackageManager。 */
    private val iconCache = HashMap<String, Drawable?>()

    fun build(sbn: StatusBarNotification): BubblePayload {
        val text = notifyPayloadFactory.build(sbn)
        return BubblePayload(
            appName = text.appName,
            title = text.title,
            body = text.body,
            icon = iconOf(sbn.packageName.orEmpty(), sbn.user),
            time = runCatching { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(sbn.postTime)) }.getOrDefault(""),
            sender = runCatching { senderOf(sbn) }.getOrDefault(""),
        )
    }

    /**
     * 消息卡头部左侧的发送者：聊天的 MessagingStyle 最后一条发送者优先，
     * 其次 subText，再退到会话标题；全拿不到就留空，由视图回落到应用名。
     */
    private fun senderOf(sbn: StatusBarNotification): String {
        val extras = sbn.notification?.extras ?: return ""
        val messages =
            extras.getParcelableArray("android.messages")
                ?.let { android.app.Notification.MessagingStyle.Message.getMessagesFromBundleArray(it) }
                .orEmpty()
        val person = messages.lastOrNull()?.senderPerson?.name
        if (!person.isNullOrBlank()) return person.toString()
        val subText = extras.getCharSequence(android.app.Notification.EXTRA_SUB_TEXT)
        if (!subText.isNullOrBlank()) return subText.toString()
        val conversation = extras.getCharSequence("android.conversationTitle")
        if (!conversation.isNullOrBlank()) return conversation.toString()
        return ""
    }

    /** 冒气泡前的合格性判定：与滚动通知共用一套排除规则（通话 / 组摘要 / 常驻 / 进度）。 */
    fun isEligible(sbn: StatusBarNotification): Boolean =
        notifyPayloadFactory.isEligible(sbn.notification)

    /**
     * 应用图标。用 LauncherApps 而不是 `notification.smallIcon`：
     * 多数应用的小图标是单色剪影，画在气泡上认不出是谁的消息。
     *
     * 缓存 null 也要存：取不到图标的应用（被冻结、刚卸载）会被反复查询，缓存能省掉整段反射。
     */
    fun iconOf(packageName: String, user: UserHandle): Drawable? {
        val key = packageName + "@" + user.hashCode()
        if (iconCache.containsKey(key)) return iconCache[key]
        val icon =
            runCatching {
                launcherApps?.getApplicationInfo(packageName, 0, user)
                    ?.loadIcon(context.packageManager)
            }.getOrNull()
                ?: runCatching {
                    context.packageManager
                        .getApplicationInfo(packageName, 0)
                        .loadIcon(context.packageManager)
                }.getOrNull()
        iconCache[key] = icon
        return icon
    }

    /** 设置变化 / 应用更新后允许重取一次，避免一直记着旧图标。 */
    fun clearIconCache() = iconCache.clear()
}
