package io.github.mangi.flymefreeform.hook.notify

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.config.BubblePosition
import io.github.mangi.flymefreeform.config.GameModeSilence
import io.github.mangi.flymefreeform.config.ModuleSettingsSnapshot
import io.github.mangi.flymefreeform.config.SharedSettings
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import io.github.mangi.flymefreeform.hook.GameModeWatcher
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import io.github.mangi.flymefreeform.hook.notify.bubble.BubbleController
import io.github.mangi.flymefreeform.hook.notify.contacts.RecentContactsStore
import io.github.mangi.flymefreeform.hook.notify.suggest.SuggestionCenter

/**
 * @author bomo 通知管线的安装器（P3-C1 / P3-C5）：挂一次监听，分发给两个消费者。
 *
 * 挂在 SystemUI 自己的 `NotificationListener` 上，所以能同时拿到「发布」与「移除」两个事件，
 * 不需要模块自己常驻一个 NotificationListenerService（那会多一个前台服务与授权步骤）。
 *
 * 消费者：状态栏滚动通知（[StatusTickerController]）与气泡通知（[BubbleController]）。
 * 两者共用一个 hook——分别挂会让同一个方法被 hook 两次，异常模式与卸载都更麻烦。
 *
 * 「移除」对滚动是「别继续滚了」，对气泡是「用户清掉了就收掉」（原因码判定在 BubbleRemovalPolicy）。
 */
internal class NotifyTickerInstaller(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val context: Context,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var controller: StatusTickerController? = null
    private var bubble: BubbleController? = null
    private var suggestionCenter: SuggestionCenter? = null

    /** @author bomo 小窗底部联系人条的数据层：和气泡共用一个通知监听点。 */
    private var recentContacts: RecentContactsStore? = null
    private var hookedListener = 0

    fun install(classLoader: ClassLoader) {
        val ticker = StatusTickerController(context, module, configuration)
        controller = ticker
        val contacts = RecentContactsStore(context) { priority, code, throwable ->
            module.log(priority, TAG, code, throwable)
        }
        recentContacts = contacts
        runCatching { contacts.install() }
            .onFailure { module.log(Log.WARN, TAG, "CONTACT_BAR_STORE_FAILED", it) }
        // 应用范围先按当前配置对齐一次；之后配置变化由下面的 observe 继续同步。
        runCatching { contacts.applyPackages(configuration.snapshot.contactBarPackages) }
            .onFailure { module.log(Log.WARN, TAG, "CONTACT_BAR_PACKAGES_FAILED", it) }
        // @author bomo 游戏模式：气泡与即时建议在游戏里一律不出（配置可关），见 GameModeSilence。
        var inGameMode = false
        val silenced = { inGameMode }
        val gameMode = GameModeWatcher(context) { active ->
            inGameMode = active
            if (GameModeSilence.shouldSilence(configuration.snapshot.bubbleSilencedInGameMode, active)) {
                runCatching { bubble?.clearSilently() }
            }
        }
        val bubbleController = BubbleController(context, TAG, silenced = {
            GameModeSilence.shouldSilence(configuration.snapshot.bubbleSilencedInGameMode, silenced())
        }, onPositionChanged = { position ->
            // 真源写 Settings.Global：ColorOS 的 OplusAppStartupManager 会拦下 SystemUI
            // 发往后台/未启动模块 App 的广播（实测 prevent start），只靠广播位置记忆会丢。
            runCatching { SharedSettings.writeBubblePosition(context, position) }
                .onFailure { module.log(Log.WARN, TAG, "BUBBLE_POSITION_WRITE_FAILED", it) }
            // 广播仅作为前台 App 的即时提醒；App 不在时由启动后读 Settings.Global 补齐。
            runCatching {
                context.sendBroadcast(
                    Intent(SharedStateProtocol.ACTION)
                        .setPackage(SharedStateProtocol.MODULE_PACKAGE)
                        .putExtra(SharedStateProtocol.EXTRA_KIND, SharedStateProtocol.KIND_BUBBLE_POSITION)
                        .putExtra(SharedStateProtocol.EXTRA_DOCK_SIDE, position.dockSide)
                        .putExtra(SharedStateProtocol.EXTRA_STACK_Y_PERCENT, position.stackYPercent)
                        .putExtra(SharedStateProtocol.EXTRA_DOCK_ANCHOR_PERCENT, position.dockAnchorPercent),
                )
            }.onFailure { module.log(Log.WARN, TAG, "BUBBLE_POSITION_BROADCAST_FAILED", it) }
        })
        bubble = bubbleController
        // 即时建议借气泡的位置显示，所以它的出口就是气泡控制器。
        val suggestions =
            SuggestionCenter(context, TAG) { suggestion ->
                // 建议借用气泡的位置，所以这一层同时挡掉「游戏里弹建议」。
                if (GameModeSilence.shouldSilence(configuration.snapshot.suggestionSilencedInGameMode, silenced())) {
                    return@SuggestionCenter
                }
                runCatching { bubbleController.onSuggestion(suggestion) }
                    .onFailure { module.log(Log.WARN, TAG, "SUGGESTION_SHOW_FAILED", it) }
            }
        suggestionCenter = suggestions
        runCatching { ticker.install(classLoader) }
            .onFailure { module.log(Log.WARN, TAG, "STATUS_TICKER_CONTROLLER_FAILED", it) }
        runCatching { hookedListener = installPipeline(classLoader, ticker, bubbleController) }
            .onFailure { module.log(Log.WARN, TAG, "STATUS_TICKER_PIPELINE_FAILED", it) }
        runCatching { suggestions.start() }
            .onFailure { module.log(Log.WARN, TAG, "SUGGESTION_START_FAILED", it) }
        runCatching { gameMode.start() }
            .onFailure { module.log(Log.WARN, TAG, "GAME_MODE_WATCH_FAILED", it) }
        configuration.observe { snapshot ->
            runCatching { recentContacts?.applyPackages(snapshot.contactBarPackages) }
                .onFailure { module.log(Log.WARN, TAG, "CONTACT_BAR_PACKAGES_FAILED", it) }
            runCatching { ticker.applySettings(snapshot) }
            runCatching { bubbleController.applySnapshot(snapshot.withSharedBubblePosition(context)) }
                .onFailure { module.log(Log.WARN, TAG, "BUBBLE_SETTINGS_FAILED", it) }
            runCatching { suggestions.applySnapshot(snapshot) }
                .onFailure { module.log(Log.WARN, TAG, "SUGGESTION_SETTINGS_FAILED", it) }
        }
        module.log(Log.INFO, TAG, "STATUS_TICKER_INSTALLED_n" + hookedListener, null)
    }

    private fun installPipeline(
        classLoader: ClassLoader,
        ticker: StatusTickerController,
        bubble: BubbleController,
    ): Int {
        for (className in LISTENER_CLASSES) {
            val listenerClass =
                runCatching { Class.forName(className, false, classLoader) }.getOrNull() ?: continue
            val posted = installPosted(listenerClass, ticker, bubble)
            if (posted == 0) continue
            installRemoved(listenerClass, ticker, bubble)
            installConnected(listenerClass, ticker, bubble)
            module.log(Log.INFO, TAG, "STATUS_TICKER_LISTENER_" + listenerClass.simpleName + "_n" + posted, null)
            return posted
        }
        module.log(Log.WARN, TAG, "STATUS_TICKER_LISTENER_MISSING", null)
        return 0
    }

    private fun installPosted(
        listenerClass: Class<*>,
        ticker: StatusTickerController,
        bubble: BubbleController,
    ): Int {
        var count = 0
        for (method in listenerClass.declaredMethods) {
            if (method.name != "onNotificationPosted") continue
            val parameters = method.parameterTypes
            if (parameters.isEmpty()) continue
            if (!StatusBarNotification::class.java.isAssignableFrom(parameters[0])) continue
            method.isAccessible = true
            module
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.ticker.posted." + method.parameterCount)
                .intercept { chain ->
                    val result = chain.proceed()
                    (chain.args?.firstOrNull() as? StatusBarNotification)?.let { sbn ->
                        handler.post {
                            runCatching { ticker.onPosted(sbn) }
                                .onFailure { module.log(Log.WARN, TAG, "STATUS_TICKER_POSTED_FAILED", it) }
                            runCatching { bubble.onPosted(sbn) }
                                .onFailure { module.log(Log.WARN, TAG, "BUBBLE_POSTED_FAILED", it) }
                            runCatching { recentContacts?.onPosted(sbn) }
                                .onFailure { module.log(Log.WARN, TAG, "CONTACT_BAR_POSTED_FAILED", it) }
                        }
                    }
                    result
                }
            count++
        }
        return count
    }

    private fun installRemoved(
        listenerClass: Class<*>,
        ticker: StatusTickerController,
        bubble: BubbleController,
    ) {
        // ColorOS 会同时声明多个 onNotificationRemoved 重载；取参数最多的那个（reason 在最后）。
        val method =
            listenerClass.declaredMethods
                .filter {
                    it.name == "onNotificationRemoved" &&
                        it.parameterTypes.isNotEmpty() &&
                        StatusBarNotification::class.java.isAssignableFrom(it.parameterTypes[0])
                }.maxByOrNull { it.parameterCount } ?: return
        method.isAccessible = true
        module
            .hook(method)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .setId("flymefreeform.ticker.removed")
            .intercept { chain ->
                val result = chain.proceed()
                (chain.args.firstOrNull() as? StatusBarNotification)?.let { sbn ->
                    // reason 是最后一个 Int 参数；老机型不带 reason 时按「无原因」处理（-1）。
                    val reason =
                        chain.args.lastOrNull { it is Int } as? Int ?: -1
                    handler.post {
                        runCatching { ticker.stopFor(sbn.key) }
                        runCatching { bubble.onRemoved(sbn.key, reason) }
                            .onFailure { module.log(Log.WARN, TAG, "BUBBLE_REMOVED_FAILED", it) }
                    }
                }
                result
            }
    }

    private fun installConnected(
        listenerClass: Class<*>,
        ticker: StatusTickerController,
        bubble: BubbleController,
    ) {
        val method = findMethod(listenerClass, "onListenerConnected", 0) ?: return
        method.isAccessible = true
        module
            .hook(method)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .setId("flymefreeform.ticker.connected")
            .intercept { chain ->
                val result = chain.proceed()
                val listener = chain.thisObject
                // 进程晚于通知到达时补扫一次，避免错过开机后已经挂着的通知。
                handler.post {
                    runCatching {
                        val target = listener ?: return@runCatching
                        // 联系人条点头像时可能要用「现有通知」找回 PendingIntent，先把监听递过去。
                        runCatching { recentContacts?.attachListener(target) }
                        // 气泡左滑清除系统通知也复用同一个监听对象。
                        runCatching { bubble.attachListener(target) }
                        val active = findMethod(target.javaClass, "getActiveNotifications", 0)
                            ?: return@runCatching
                        active.isAccessible = true
                        val array = active.invoke(target) as? Array<*> ?: return@runCatching
                        val alive =
                            array.mapNotNull { it as? StatusBarNotification }
                        alive.forEach { sbn -> runCatching { ticker.onPosted(sbn) } }
                        runCatching { bubble.onConnected(alive) }
                            .onFailure { module.log(Log.WARN, TAG, "BUBBLE_CONNECTED_FAILED", it) }
                        runCatching { recentContacts?.onConnected(alive) }
                            .onFailure { module.log(Log.WARN, TAG, "CONTACT_BAR_CONNECTED_FAILED", it) }
                    }
                }
                result
            }
    }

    private fun findMethod(type: Class<*>, name: String, parameterCount: Int): java.lang.reflect.Method? {
        var current: Class<*>? = type
        while (current != null && current != Any::class.java) {
            current.declaredMethods.firstOrNull {
                it.name == name && it.parameterCount == parameterCount
            }?.let { return it }
            current = current.superclass
        }
        return null
    }

    private companion object {
        const val TAG = "FlymeFreeform"

        val LISTENER_CLASSES =
            listOf(
                "com.android.systemui.statusbar.NotificationListener",
                "com.android.systemui.statusbar.phone.NotificationListenerWithPlugins",
                "com.oplus.systemui.statusbar.NotificationListener",
                "com.oplus.systemui.statusbar.phone.NotificationListenerWithPlugins",
                "com.oplus.systemui.statusbar.notification.NotificationListener",
            )
    }
}

/**
 * Hook 进程读到的远端配置是进程启动时的缓存；气泡拖动位置落在 Settings.Global，
 * 这里把最新位置合并进快照，SystemUI 重启后即使 App 没来得及落盘也能回到拖到的位置。
 */
private fun ModuleSettingsSnapshot.withSharedBubblePosition(context: Context): ModuleSettingsSnapshot {
    val position = SharedSettings.readBubblePosition(context) ?: return this
    val current = bubbleV4
    if (current.dockSide == position.dockSide &&
        current.stackYPercent == position.stackYPercent &&
        current.dockAnchorPercent == position.dockAnchorPercent
    ) {
        return this
    }
    return copy(
        bubbleV4 =
            current
                .copy(
                    dockSide = position.dockSide,
                    stackYPercent = position.stackYPercent,
                    dockAnchorPercent = position.dockAnchorPercent,
                )
                .normalized(),
    )
}
