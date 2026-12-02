package io.github.mangi.flymefreeform.hook.notify

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.mangi.flymefreeform.config.NotifBox
import io.github.mangi.flymefreeform.config.SharedSettings
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * @author bomo 通知收纳箱的记录器（P4-D，跑在 SystemUI 进程）。
 *
 * 只在 [HeadsUpSilenceHook] 真的把一条横幅换成「不弹」之后调用 —— 记的就是「本来会弹、
 * 被我们按掉了」的那批，不掺系统免打扰、不掺通知栏本身的行为。
 *
 * 三条设计约束：
 * 1. **不占裁决线程**：读写 Settings.Global 是跨进程 binder 调用，落在单线程 executor 上，
 *    横幅裁决该多快还多快；
 * 2. **读-改-写串行**：同一个 executor 里排队，天然不会出现两条通知同时读到旧值互相覆盖；
 * 3. **清空也走这一侧**：模块 App 没有 `WRITE_SECURE_SETTINGS`，清空只能发广播请 SystemUI 代写。
 */
internal class NotifBoxRecorder(
    private val context: Context,
    private val log: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "flymefreeform-notif-box").apply { isDaemon = true }
    }

    private val recordedCount = AtomicInteger()

    fun install() {
        runCatching {
            val filter = IntentFilter(SharedStateProtocol.ACTION_NOTIFICATION_BOX_CLEAR)
            context.registerReceiver(clearReceiver, filter, Context.RECEIVER_EXPORTED)
        }.onFailure { error ->
            log(Log.WARN, "NOTIF_BOX_RECEIVER_FAILED", error)
        }
        log(Log.INFO, "NOTIF_BOX_INSTALLED", null)
    }

    /** 收到一条被按掉的横幅：抓标题正文、入箱、落盘。 */
    fun record(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == MODULE_PACKAGE) return
        val notification = sbn.notification ?: return
        val entry =
            NotifBox.entry(
                timeMs = System.currentTimeMillis(),
                pkg = pkg,
                title = firstCharSequence(notification, Notification.EXTRA_TITLE),
                text = firstCharSequence(notification, Notification.EXTRA_TEXT)
                    ?: notification.tickerText?.toString(),
            )
        if (entry.pkg.isEmpty()) return
        val index = recordedCount.incrementAndGet()
        if (index <= 3 || index % 20 == 0) {
            log(Log.INFO, "NOTIF_BOX_COLLECTED_n$index" + "_" + entry.pkg, null)
        }
        executor.execute {
            runCatching {
                val current = SharedSettings.readNotificationBox(context)
                val next = NotifBox.record(current, entry)
                SharedSettings.writeNotificationBox(context, next)
            }.onFailure { error -> log(Log.WARN, "NOTIF_BOX_WRITE_FAILED", error) }
        }
    }

    /** 清空：同样是排队执行，避免和正在写入的一条交错。 */
    private fun clear() {
        executor.execute {
            runCatching {
                SharedSettings.writeNotificationBox(context, emptyList())
                log(Log.INFO, "NOTIF_BOX_CLEARED", null)
            }.onFailure { error -> log(Log.WARN, "NOTIF_BOX_CLEAR_FAILED", error) }
        }
    }

    private val clearReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (intent?.action != SharedStateProtocol.ACTION_NOTIFICATION_BOX_CLEAR) return
                clear()
            }
        }

    /** 通知里的标题/正文可能是 `Spanned`，也可能是 String —— 统一成纯文本。 */
    private fun firstCharSequence(notification: Notification, key: String): String? =
        runCatching {
            val extras = notification.extras ?: return null
            val raw = extras.getCharSequence(key) ?: return null
            raw.toString().takeIf { it.isNotBlank() }
        }.getOrNull()

    private companion object {
        const val MODULE_PACKAGE = "io.github.mangi.flymefreeform"
    }
}
