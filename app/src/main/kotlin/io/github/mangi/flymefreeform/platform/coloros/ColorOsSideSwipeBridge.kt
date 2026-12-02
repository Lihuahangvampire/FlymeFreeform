package io.github.mangi.flymefreeform.platform.coloros

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Process
import android.util.Log
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import io.github.mangi.flymefreeform.hook.back.SideSwipeAction

/**
 * @author bomo 侧滑扩展的接收端：SystemUI 判出「滑够了、该做什么」之后，真正动手的是这里。
 *
 * 分工的原因：手势只能由 SystemUI 观察到（`wm.shell` 在它进程里），而切窗口形态要动 WMS 里的
 * Task、打开「更多」面板要往 system_server 加窗口。一条广播把两件事接起来，比在 SystemUI 里
 * 反射 WMS 稳得多。
 *
 * ## 只认自己人
 *
 * 广播必须带包名（隐式广播到不了 system_server），并且校验发起方 uid：只接受 SystemUI 与模块
 * 自己 —— 否则任何应用都能发一条指令让系统切窗口。
 */
internal class ColorOsSideSwipeBridge(
    private val context: Context,
    private val handler: Handler,
    private val configuration: ProcessConfiguration,
    controller: Any,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
    private val openPanel: (left: Boolean, x: Float, y: Float) -> Unit,
) {
    private val formSwitch = ColorOsWindowFormSwitch(controller, handler, logger)

    /** 被信任的发起方：SystemUI 自己。模块前台的指令也放行，便于以后从 App 里做「试一试」。 */
    private val trustedUids: Set<Int> by lazy {
        buildSet {
            add(Process.SYSTEM_UID)
            add(uidOf(SYSTEMUI_PACKAGE))
            add(uidOf(SharedStateProtocol.MODULE_PACKAGE))
        }.filter { it >= 0 }.toSet()
    }

    private var registered = false

    fun register() {
        if (registered) return
        val filter = IntentFilter(SharedStateProtocol.ACTION_SIDE_SWIPE)
        val ok =
            runCatching {
                // @author bomo 发广播的是 SystemUI（另一个进程），必须显式导出，否则收不到。
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
                } else {
                    @Suppress("UnspecifiedRegisterReceiverFlag")
                    context.registerReceiver(receiver, filter)
                }
                true
            }.getOrElse {
                logger(Log.WARN, "SIDE_SWIPE_REGISTER_FAILED", it as? Throwable)
                false
            }
        registered = ok
    }

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != SharedStateProtocol.ACTION_SIDE_SWIPE) return
                val sender = senderUid()
                if (sender !in trustedUids) {
                    logger(Log.WARN, "SIDE_SWIPE_UNTRUSTED_UID_$sender", null)
                    return
                }
                val action =
                    intent.getStringExtra(SharedStateProtocol.EXTRA_SIDE_SWIPE_ACTION)
                        ?.let { runCatching { SideSwipeAction.valueOf(it) }.getOrNull() }
                        ?: return
                val left = intent.getBooleanExtra(SharedStateProtocol.EXTRA_GESTURE_LEFT, true)
                val x = intent.getFloatExtra(SharedStateProtocol.EXTRA_GESTURE_X, 0f)
                val y = intent.getFloatExtra(SharedStateProtocol.EXTRA_GESTURE_Y, 0f)
                logger(Log.INFO, "SIDE_SWIPE_RECEIVED_${action.name}", null)
                // 手势期间开关可能被关掉：以此刻的快照为准，不一致就整条丢弃。
                if (!configuration.snapshot.sideSwipeActive) {
                    logger(Log.INFO, "SIDE_SWIPE_INACTIVE_IGNORED", null)
                    return
                }
                handler.post {
                    when (action) {
                        SideSwipeAction.ToggleForm -> formSwitch.toggle()
                        SideSwipeAction.OpenPanel -> openPanel(left, x, y)
                    }
                }
            }
        }

    /** 发起方 uid：API 34 起由框架给出，更低版本当作「不可信」。 */
    private fun senderUid(): Int =
        runCatching {
            BroadcastReceiver::class
                .java
                .getMethod("getSentFromUid")
                .invoke(this) as? Int ?: UNTRUSTED
        }.getOrDefault(UNTRUSTED)

    private fun uidOf(packageName: String): Int =
        runCatching {
            context.packageManager.getApplicationInfo(packageName, 0).uid
        }.getOrDefault(UNTRUSTED)

    private companion object {
        const val SYSTEMUI_PACKAGE = "com.android.systemui"
        const val UNTRUSTED = -1
    }
}
