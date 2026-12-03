/*
 * FlymeFreeform — 通知域：最近会话的采集与落盘（P4-17 第一步，跑在 SystemUI 进程）。
 *
 * 复用通知管线那一个监听（[io.github.mangi.flymefreeform.hook.notify.NotifyTickerInstaller]
 * 里 onNotificationPosted 的分发点），不额外常驻 NotificationListenerService ——
 * 那会多一个前台服务、多一步授权，且拿不到「已经挂着的历史通知」。
 *
 * 只读不写别人的东西：通知内容只用来做「哪个会话最近说了什么」，头像落成本进程私有目录的
 * png，删掉文件等于清空，不影响任何系统数据。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.hook.notify.contacts

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.mangi.flymefreeform.hook.notify.NotifyPayloadFactory
import java.io.File
import java.util.concurrent.Executors

internal class RecentContactsStore(
    private val context: Context,
    private val log: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "flymefreeform-contacts").apply { isDaemon = true }
    }

    private val payloadFactory = NotifyPayloadFactory(context)
    private val avatarDir = File(context.filesDir, "contact_avatars")
    private val storeFile = File(context.filesDir, "recent_contacts_v1.txt")

    /** 只在主线程读；写盘在 executor 上，写完把新列表换进来。 */
    @Volatile
    private var contacts: List<RecentContact> = emptyList()

    private var seenCount = 0
    private var uriSamples = 0

    fun install() {
        contacts = runCatching { RecentContacts.decode(storeFile.takeIf { it.isFile }?.readText()) }
            .getOrElse { emptyList() }
        log(Log.INFO, "CONTACT_BAR_STORE_INSTALLED_n" + contacts.size, null)
    }

    fun snapshot(): List<RecentContact> = contacts

    fun onConnected(alive: List<StatusBarNotification>) {
        // 进程晚于通知到达时才连上：补扫一遍历史，联系人条开机后立刻就有内容。
        alive.forEach(::onPosted)
    }

    fun onPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (!RecentContacts.wanted(pkg)) return
        val notification = sbn.notification ?: return
        runCatching { collect(sbn, pkg, notification, sbn.userId) }
            .onFailure { log(Log.WARN, "CONTACT_BAR_COLLECT_FAILED", it) }
    }

    /** 头像文件；没有就是 null（UI 退化成纯色底 + 名字首字）。 */
    fun avatarFile(contact: RecentContact): File? =
        File(avatarDir, RecentContacts.avatarName(contact)).takeIf { it.isFile }

    private fun collect(
        sbn: StatusBarNotification,
        pkg: String,
        notification: Notification,
        user: Int,
    ) {
        val payload = payloadFactory.build(sbn)
        val title = RecentContacts.sanitize(payload.title, RecentContacts.MAX_NAME_LENGTH)
        val text = RecentContacts.sanitize(payload.body, RecentContacts.MAX_TEXT_LENGTH)
        if (title.isEmpty()) return
        val uri = RecentContacts.chatUriOf(intentOf(notification.contentIntent)?.dataString).orEmpty()
        val chat = RecentContacts.sanitize(title, RecentContacts.MAX_CHAT_LENGTH)
        val contact =
            RecentContact(
                timeMs = System.currentTimeMillis(),
                pkg = pkg,
                user = user,
                chat = chat,
                name = title,
                text = text,
                uri = uri,
            )
        val next = RecentContacts.record(contacts, contact)
        contacts = next
        seenCount++
        if (seenCount <= 10) {
            log(Log.INFO, "CONTACT_BAR_SEEN_n$seenCount" + "_" + pkg, null)
        }
        // uri 有没有拿对是「点头像能不能直接进会话」的关键，先打前 8 条样本便于真机校准。
        if (uriSamples < 8) {
            uriSamples++
            val state = if (uri.isEmpty()) "none" else "ok"
            log(Log.INFO, "CONTACT_BAR_URI_" + state + "_n" + uriSamples, null)
        }
        saveAvatar(contact, notification)
        executor.execute { runCatching { writeNow(next) } }
    }

    private fun saveAvatar(contact: RecentContact, notification: Notification) {
        val icon = runCatching { notification.getLargeIcon() ?: notification.smallIcon }.getOrNull() ?: return
        val bitmap =
            runCatching {
                val size = AVATAR_PX
                val drawable = icon.loadDrawable(context) ?: return@runCatching null
                val square = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(square)
                drawable.setBounds(0, 0, size, size)
                drawable.draw(canvas)
                circle(square)
            }.getOrNull() ?: return
        runCatching {
            if (!avatarDir.isDirectory) avatarDir.mkdirs()
            val file = File(avatarDir, RecentContacts.avatarName(contact))
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }.onFailure { log(Log.WARN, "CONTACT_BAR_AVATAR_FAILED", it) }
    }

    private fun circle(source: Bitmap): Bitmap {
        val size = source.width.coerceAtMost(source.height)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
        val rect = RectF(0f, 0f, size.toFloat(), size.toFloat())
        canvas.drawARGB(0, 0, 0, 0)
        paint.color = -0x1
        canvas.drawOval(rect, paint)
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(source, 0f, 0f, paint)
        paint.xfermode = null
        return output
    }

    private fun writeNow(list: List<RecentContact>) {
        storeFile.writeText(RecentContacts.encode(list))
    }

    /**
     * 拿 contentIntent 里的原始 Intent。
     *
     * PendingIntent 不公开它的 Intent；`mIntent` 字段在「别人创建、我拿到」时为 null，
     * 所以先试隐藏方法 `getIntent()`（SystemUI 是系统应用，不受隐藏 API 限制），
     * 再退到字段。都拿不到就算没有 uri —— 点击退化成启动应用。
     */
    private fun intentOf(pending: PendingIntent?): Intent? {
        if (pending == null) return null
        runCatching {
            val method = PendingIntent::class.java.getDeclaredMethod("getIntent")
            method.isAccessible = true
            (method.invoke(pending) as? Intent)?.let { return it }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return null
        runCatching {
            val field = PendingIntent::class.java.getDeclaredField("mIntent")
            field.isAccessible = true
            return field.get(pending) as? Intent
        }
        return null
    }

    private companion object {
        /** 头像边长：小窗底边挂 6 个也只占一小条，144px 在 3x 屏上足够清。 */
        const val AVATAR_PX = 144
    }
}
