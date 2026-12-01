package io.github.mangi.flymefreeform.hook.notify

import android.app.Notification
import android.app.Person
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import android.text.TextUtils

/**
 * @author bomo 通知 → 滚动文案的唯一转换点（P3-C1）。
 *
 * 只取三样：应用名、标题、正文。**不取图标** —— Free 的实测结论是 QQ 这类应用给的是满幅
 * 图片，染色后就是一块实心方块；文字本身以应用名开头已经能说明来源。
 *
 * 图标与文本的优先级与系统通知一致：会话标题 > 标题、最后一条消息 > bigText > text > subText。
 * 任何一步失败都退到下一级，绝不把异常抛给通知监听线程。
 */
internal data class NotifyPayload(
    val appName: String,
    val title: String,
    val body: String,
) {
    /** 拼成一行：`应用·标题 正文`。全空时返回空串，调用方据此跳过。 */
    fun line(): String =
        buildString {
            append(appName)
            if (title.isNotEmpty()) {
                if (isNotEmpty()) append('·')
                append(title)
            }
            if (body.isNotEmpty()) {
                if (isNotEmpty()) append(' ')
                append(body)
            }
        }
}

internal class NotifyPayloadFactory(private val context: Context) {

    fun build(sbn: StatusBarNotification): NotifyPayload {
        val packageName = sbn.packageName ?: ""
        val notification = sbn.notification
        val extras = notification?.extras
        var title: String
        var body: String
        if (extras == null) {
            title = ""
            body = ""
        } else {
            val messages =
                runCatching {
                    extras.getParcelableArray(EXTRA_MESSAGES)
                        ?.let { Notification.MessagingStyle.Message.getMessagesFromBundleArray(it) }
                }.getOrNull().orEmpty()
            var resolvedTitle: CharSequence? =
                extras.getCharSequence(EXTRA_CONVERSATION_TITLE)
                    ?: extras.getCharSequence(EXTRA_TITLE)
            var resolvedBody: CharSequence? = null
            val last = messages.lastOrNull()
            if (last != null) {
                resolvedBody = last.text
                if (TextUtils.isEmpty(resolvedTitle)) {
                    resolvedTitle = last.senderPerson?.name ?: personName(extras, notification)
                }
            }
            if (TextUtils.isEmpty(resolvedBody)) resolvedBody = extras.getCharSequence(EXTRA_BIG_TEXT)
            if (TextUtils.isEmpty(resolvedBody)) resolvedBody = extras.getCharSequence(EXTRA_TEXT)
            if (TextUtils.isEmpty(resolvedBody)) resolvedBody = extras.getCharSequence(EXTRA_SUB_TEXT)
            title = resolvedTitle?.toString().orEmpty()
            body = resolvedBody?.toString().orEmpty()
        }
        return NotifyPayload(labelOf(packageName, sbn.user), title, body)
    }

    /**
     * 应用名：优先 LauncherApps（能拿到分身/多开的正确标签），退回 PackageManager，最后用包名。
     */
    fun labelOf(packageName: String, user: UserHandle): String {
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        runCatching {
            launcherApps?.getApplicationInfo(packageName, 0, user)
                ?.loadLabel(context.packageManager)
                ?.toString()
                ?.trim()
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        runCatching {
            context.packageManager
                .getApplicationInfo(packageName, 0)
                .loadLabel(context.packageManager)
                .toString()
                .trim()
        }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        return packageName
    }

    /**
     * 这条通知该不该参与滚动。
     *
     * 四类排除：通话（系统有自己的接听界面）、组摘要（只是「3 条新消息」的壳）、
     * 常驻通知（音乐播放器、充电提示，会一直刷）、以及应用自己发的进度条。
     */
    fun isEligible(notification: Notification?): Boolean {
        if (notification == null) return false
        if (notification.category == Notification.CATEGORY_CALL) return false
        if (notification.category == Notification.CATEGORY_PROGRESS) return false
        val flags = notification.flags
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return false
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return false
        return true
    }

    private fun personName(extras: android.os.Bundle?, notification: Notification?): CharSequence? {
        val people =
            runCatching {
                extras?.getParcelableArrayList(EXTRA_PEOPLE_LIST, Person::class.java)
            }.getOrNull().orEmpty()
        return people.firstOrNull()?.name
    }

    private companion object {
        const val EXTRA_MESSAGES = "android.messages"
        const val EXTRA_CONVERSATION_TITLE = "android.conversationTitle"
        const val EXTRA_TITLE = "android.title"
        const val EXTRA_BIG_TEXT = "android.bigText"
        const val EXTRA_TEXT = "android.text"
        const val EXTRA_SUB_TEXT = "android.subText"
        const val EXTRA_PEOPLE_LIST = "android.people.list"
    }
}

/** 名单键：主用户（userId 0）写 `包名`，分身写 `包名#userId`；与 Free 的键格式一致。 */
internal fun notifyIdentityKey(packageName: String, userId: Int): String =
    if (userId == 0) packageName else packageName + "#" + userId
