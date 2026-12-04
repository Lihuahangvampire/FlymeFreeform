package io.github.mangi.flymefreeform.platform.coloros

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.util.Log
import io.github.mangi.flymefreeform.config.SharedStateProtocol

/**
 * 「迷你窗被点了一下」的跨进程信号：system_server → SystemUI。
 *
 * 为什么必须由这个进程发：ColorOS 的「迷你窗 → 小窗」恢复动画期间 `zoomRect` 一动不动
 * （实测抬手到终态 862ms），SystemUI 侧再怎么高频采样也拿不到中间帧；而本进程的手势
 * monitor 在抬手时就已知落点在迷你窗矩形内，比终态早约 860ms。
 *
 * 显式 `setPackage` 发给 SystemUI：这是隐式广播最容易在后台被拦的地方。
 */
internal object MiniRestoreSender {

    /** 联系人条气泡在 SystemUI 进程。 */
    const val SYSTEMUI_PACKAGE = "com.android.systemui"

    fun send(
        context: Context,
        rect: Rect,
        log: (priority: Int, code: String, throwable: Throwable?) -> Unit,
    ) {
        try {
            val intent =
                Intent(SharedStateProtocol.ACTION_MINI_RESTORE)
                    .setPackage(SYSTEMUI_PACKAGE)
                    .putExtra(SharedStateProtocol.EXTRA_MINI_RECT, rect.flattenToString())
            context.sendBroadcast(intent)
            log(Log.INFO, "MINI_RESTORE_TAP_SENT_r" + rect.flattenToString(), null)
        } catch (error: RuntimeException) {
            log(Log.WARN, "MINI_RESTORE_TAP_FAILED", error)
        }
    }
}
