package io.github.mangi.flymefreeform.hook

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import io.github.mangi.flymefreeform.config.BubblePosition
import io.github.mangi.flymefreeform.config.ConfigSnapshotCodec
import io.github.mangi.flymefreeform.config.SharedSettings
import io.github.mangi.flymefreeform.config.SharedStateProtocol

/**
 * @author bomo 配置推送的**接收端**：让 App 改完设置立刻作用到本 Hook 进程。
 *
 * 背景：`RemotePreferences` 在 Hook 进程是只读 + 进程内缓存，`OnSharedPreferenceChangeListener`
 * 也不跨进程回调（见 [ProcessConfiguration.refreshNow] 注释）。所以 App 落盘后必须把整份配置
 * 推过来，接收方解码后走 [ProcessConfiguration.applyExternal] —— 这条链早在 0.2.x 就写了发送端
 * （`FrameworkConnectionRepository.pushConfigToHooks`），**但一直没人接收**，于是所有「改完不生效、
 * 重启才好」的反馈（最新一例：屏蔽悬浮通知改回关闭，横幅还在压）都是同一个洞。
 *
 * 每个装了钩子的进程各注册一份：SystemUI（横幅、联系人条、侧滑）与 system_server（窗口、贴边）。
 */
internal object ConfigPushReceiver {

    private var installed = false

    /** @return 是否已注册成功；失败时调用方可以稍后再试（system_server 极早期 AMS 还没起来）。 */
    fun install(
        context: Context,
        configuration: ProcessConfiguration,
        log: (priority: Int, code: String, throwable: Throwable?) -> Unit,
    ): Boolean {
        if (installed) return true
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(receiverContext: Context?, intent: Intent?) {
                    if (intent?.action != SharedStateProtocol.ACTION_CONFIG_CHANGED) return
                    val payload = intent.getStringExtra(SharedStateProtocol.EXTRA_CONFIG)
                    val next = ConfigSnapshotCodec.decode(payload)
                    if (next == null) {
                        log(Log.WARN, "CONFIG_PUSH_PAYLOAD_REJECTED", null)
                        return
                    }
                    // 位置字段以 Settings.Global 为跨进程真源：App 推送新配置（尤其是「恢复默认位置」）时，
                    // 先把 Global 镜像到同一份位置，再通知监听者，避免 Hook 侧合并到旧位置。
                    receiverContext?.let { ctx ->
                        val bubble = next.bubbleV4
                        runCatching {
                            SharedSettings.writeBubblePosition(
                                ctx,
                                BubblePosition(
                                    dockSide = bubble.dockSide,
                                    stackYPercent = bubble.stackYPercent,
                                    dockAnchorPercent = bubble.dockAnchorPercent,
                                ),
                            )
                        }
                    }
                    // 未变化时 applyExternal 自己会短路，这里只负责记一行「确实收到了」。
                    val changed = configuration.applyExternal(next)
                    log(Log.INFO, if (changed) "CONFIG_PUSH_APPLIED" else "CONFIG_PUSH_UNCHANGED", null)
                }
            }
        runCatching {
            context.registerReceiver(
                receiver,
                IntentFilter(SharedStateProtocol.ACTION_CONFIG_CHANGED),
                Context.RECEIVER_EXPORTED,
            )
        }.onSuccess {
            installed = true
            log(Log.INFO, "CONFIG_PUSH_RECEIVER_INSTALLED", null)
        }.onFailure { log(Log.WARN, "CONFIG_PUSH_RECEIVER_FAILED", it) }
        return installed
    }
}

/**
 * system_server 没有现成 Context，`ActivityThread#getSystemContext` 是稳定来源。
 *
 * 早期（钩子刚装好）拿不到就返回 null，交由调用方在下一个可用的时机再试一次。
 */
internal fun systemProcessContext(): Context? =
    runCatching {
        val threadClass = Class.forName("android.app.ActivityThread")
        val thread = threadClass.getDeclaredMethod("currentActivityThread").invoke(null) ?: return null
        threadClass.getDeclaredMethod("getSystemContext").invoke(thread) as? Context
    }.getOrNull()
