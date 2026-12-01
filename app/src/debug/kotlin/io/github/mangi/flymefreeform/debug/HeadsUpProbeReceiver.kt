package io.github.mangi.flymefreeform.debug

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

/**
 * @author bomo 仅 Debug：发一条「重要级别 4」的通知，用来验证悬浮通知屏蔽。
 *
 * 用法：
 * ```
 * adb shell am broadcast -a io.github.mangi.flymefreeform.debug.HEADSUP_PROBE \
 *     -f 32 -p io.github.mangi.flymefreeform
 * ```
 *
 * 为什么不用 `cmd notification post`：它固定走 `shell_cmd` 通道（重要级别 3），
 * 这个级别本来就不会弹横幅，测不出屏蔽是否生效。
 *
 * 通道 id 带时间戳后缀没意义（系统按 id 复用），这里固定 `probe_high`，
 * 首次创建时就是 IMPORTANCE_HIGH，之后一直沿用。
 */
class HeadsUpProbeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "悬浮通知探针"
        val text = intent.getStringExtra(EXTRA_TEXT) ?: "看到这条横幅说明屏蔽没生效"
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(manager)
        val notification =
            Notification.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .build()
        runCatching {
            manager.notify(System.currentTimeMillis().toInt(), notification)
        }.onFailure {
            Log.w(TAG, "probe post failed", it)
        }
    }

    private fun ensureChannel(manager: NotificationManager) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            manager.getNotificationChannel(CHANNEL_ID) == null
        ) {
            val channel =
                NotificationChannel(CHANNEL_ID, "悬浮通知探针", NotificationManager.IMPORTANCE_HIGH)
                    .apply {
                        description = "仅 Debug 构建用于验证横幅屏蔽"
                        enableVibration(true)
                    }
            manager.createNotificationChannel(channel)
        }
    }

    private companion object {
        const val TAG = "FlymeFreeformProbe"
        const val CHANNEL_ID = "probe_high"
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
    }
}
