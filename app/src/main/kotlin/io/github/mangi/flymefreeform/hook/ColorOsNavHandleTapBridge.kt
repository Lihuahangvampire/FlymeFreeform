package io.github.mangi.flymefreeform.hook

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Process
import android.util.Log
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import io.github.mangi.flymefreeform.config.WindowGestureAction
import io.github.mangi.flymefreeform.config.effectiveWindowGestureHandleDouble
import io.github.mangi.flymefreeform.config.effectiveWindowGestureHandleSingle

/**
 * @author bomo 小白条点击的接收端（2026-12-19）：SystemUI 判出「横条上点了一下 / 两下」之后，
 * 真正动小窗的是这里。
 *
 * 分工与 [io.github.mangi.flymefreeform.platform.coloros.ColorOsSideSwipeBridge] 完全一致：
 * 触摸只存在于 SystemUI 的横条 View 里，而关窗 / 收迷你浮窗 / 收迷你气泡都要动 WMS 里的 Task。
 * 「回桌面」不走这条 —— SystemUI 自己就能起 HOME intent，没必要绕一圈。
 *
 * ## 只认自己人
 *
 * 广播必须带包名（隐式广播到不了 system_server），并且校验发起方 uid：
 * 只接受 SystemUI 与模块自己，否则任何应用都能发一条指令让系统关窗。
 */
internal class ColorOsNavHandleTapBridge(
    private val context: Context,
    handler: Handler,
    private val configuration: ProcessConfiguration,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
    private val execute: (WindowGestureAction) -> Unit,
) {
    private val handler = handler

    /** 被信任的发起方：SystemUI、系统本身、模块前台进程。 */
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
        val filter = IntentFilter(SharedStateProtocol.ACTION_NAV_HANDLE_TAP)
        val ok =
            runCatching {
                // @author bomo 双保险（2026-12-19）：
                // 1) 必须显式导出，否则收不到 SystemUI 发来的广播；
                // 2) 注册时要求发送方持有 STATUS_BAR_SERVICE —— 只有 SystemUI 这类系统应用有，
                //    第三方应用即使知道 action 也发不进来。框架层就挡掉，比事后查 uid 可靠。
                context.registerReceiver(
                    receiver,
                    filter,
                    SENDER_PERMISSION,
                    null,
                    Context.RECEIVER_EXPORTED,
                )
                true
            }.getOrElse {
                logger(Log.WARN, "NAV_TAP_REGISTER_FAILED", it as? Throwable)
                false
            }
        registered = ok
        if (ok) logger(Log.INFO, "NAV_TAP_BRIDGE_READY", null)
    }

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != SharedStateProtocol.ACTION_NAV_HANDLE_TAP) return
                val sender = senderUid()
                // uid 取不到（-1）不算失败：注册时已经用 STATUS_BAR_SERVICE 把发送方卡死了。
                if (sender != UNTRUSTED && sender !in trustedUids) {
                    logger(Log.WARN, "NAV_TAP_UNTRUSTED_UID_$sender", null)
                    return
                }
                val action =
                    intent.getStringExtra(SharedStateProtocol.EXTRA_NAV_HANDLE_ACTION)
                        ?.let { name ->
                            WindowGestureAction.entries.firstOrNull { it.name == name }
                        }
                        ?: return
                // 手势发生到广播到达之间设置可能被改：以此刻快照为准。
                val settings = configuration.snapshot
                val stillBound =
                    settings.effectiveWindowGestureHandleSingle == action ||
                        settings.effectiveWindowGestureHandleDouble == action
                if (!settings.enabled || !stillBound) {
                    logger(Log.INFO, "NAV_TAP_STALE_IGNORED_" + action.name, null)
                    return
                }
                logger(Log.INFO, "NAV_TAP_RECEIVED_" + action.name, null)
                handler.post { execute(action) }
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

        /** 只有状态栏 / 导航栏宿主持有：用它当「这个广播必须来自系统 UI」的门槛。 */
        const val SENDER_PERMISSION = "android.permission.STATUS_BAR_SERVICE"
    }
}
