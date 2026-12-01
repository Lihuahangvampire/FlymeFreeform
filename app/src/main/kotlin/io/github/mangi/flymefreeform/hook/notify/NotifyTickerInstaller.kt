package io.github.mangi.flymefreeform.hook.notify

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.mangi.flymefreeform.hook.ProcessConfiguration

/**
 * @author bomo 通知管线的安装器（P3-C1）：只负责挂监听、把事件投到主线程。
 *
 * 挂在 SystemUI 自己的 `NotificationListener` 上，所以能同时拿到「发布」与「移除」两个事件，
 * 不需要模块自己常驻一个 NotificationListenerService（那会多一个前台服务与授权步骤）。
 *
 * 「移除」只用来做一件事：用户点掉/划掉这条通知后，状态栏不该继续滚它的内容。
 */
internal class NotifyTickerInstaller(
    private val module: XposedModule,
    private val configuration: ProcessConfiguration,
    private val context: Context,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var controller: StatusTickerController? = null
    private var hookedListener = 0

    fun install(classLoader: ClassLoader) {
        val ticker = StatusTickerController(context, module, configuration)
        controller = ticker
        runCatching { ticker.install(classLoader) }
            .onFailure { module.log(Log.WARN, TAG, "STATUS_TICKER_CONTROLLER_FAILED", it) }
        runCatching { hookedListener = installPipeline(classLoader, ticker) }
            .onFailure { module.log(Log.WARN, TAG, "STATUS_TICKER_PIPELINE_FAILED", it) }
        configuration.observe { snapshot -> runCatching { ticker.applySettings(snapshot) } }
        module.log(Log.INFO, TAG, "STATUS_TICKER_INSTALLED_n" + hookedListener, null)
    }

    private fun installPipeline(classLoader: ClassLoader, ticker: StatusTickerController): Int {
        for (className in LISTENER_CLASSES) {
            val listenerClass =
                runCatching { Class.forName(className, false, classLoader) }.getOrNull() ?: continue
            val posted = installPosted(listenerClass, ticker)
            if (posted == 0) continue
            installRemoved(listenerClass, ticker)
            installConnected(listenerClass, ticker)
            module.log(Log.INFO, TAG, "STATUS_TICKER_LISTENER_" + listenerClass.simpleName + "_n" + posted, null)
            return posted
        }
        module.log(Log.WARN, TAG, "STATUS_TICKER_LISTENER_MISSING", null)
        return 0
    }

    private fun installPosted(listenerClass: Class<*>, ticker: StatusTickerController): Int {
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
                        }
                    }
                    result
                }
            count++
        }
        return count
    }

    private fun installRemoved(listenerClass: Class<*>, ticker: StatusTickerController) {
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
                    handler.post { runCatching { ticker.stopFor(sbn.key) } }
                }
                result
            }
    }

    private fun installConnected(listenerClass: Class<*>, ticker: StatusTickerController) {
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
                        val active = findMethod(target.javaClass, "getActiveNotifications", 0)
                            ?: return@runCatching
                        active.isAccessible = true
                        val array = active.invoke(target) as? Array<*> ?: return@runCatching
                        array.forEach { item ->
                            (item as? StatusBarNotification)?.let(ticker::onPosted)
                        }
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
