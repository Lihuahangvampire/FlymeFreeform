/*
 * FlymeFreeform — 小窗底部联系人条的几何来源（P4-17，跑在 SystemUI 进程）。
 *
 * Oupao 那版挂的是 android.view.FlexibleTaskExtraViewManager，C17 的 framework.jar 与
 * services.jar 里都已经没有这个类了（逐 dex 扫过），所以改挂 17 自己的任务调度入口：
 * com.oplus.flexibletask.FlexibleController 的 onTaskAppeared / onTaskInfoChanged /
 * onTaskVanished —— 真机探针（ContactBarProbe）确认这三个方法存在，且回调参数是 TaskInfo，
 * 一次性给出「哪个应用 + 窗口矩形」。
 *
 * FlexibleController 是 shell 起来后才加载的，SystemUI Application.onCreate 时还 loadClass
 * 不到，所以这里用主线程重试，加载到就挂、挂完就停；一直加载不到就安静放弃（联系人条不出现，
 * 但绝不拖累 SystemUI）。
 *
 * @author bomo
 */

package io.github.mangi.flymefreeform.hook.notify.contacts

import android.app.TaskInfo
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.mangi.flymefreeform.config.SharedStateProtocol
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule

internal class ContactBarHook(
    private val module: XposedModule,
    private val controller: ContactBarController,
    private val context: Context,
) {

    private val handler = Handler(Looper.getMainLooper())
    private var attempts = 0
    private var hooked = false
    private var events = 0
    private var clickProbed = false
    private var clickNotes = 0
    private var noPackage = 0
    private var noBounds = 0
    private var boundsNotes = 0
    private var liveNotes = 0

    fun install(classLoader: ClassLoader) {
        // 新会话进来时让条子自己刷新，不用等用户再动一下小窗。
        runCatching { RecentContactsStore.instance?.onChanged = { controller.refresh() } }
        registerMiniRestoreReceiver()
        // 重算时先问一次「现在最前面是谁、是不是小窗」，别拿旧矩形硬撑。
        // ActivityTaskManager.getTasks 在 C17 的 SystemUI 里始终返回空列表（四种布尔组合都试过，
        // 无异常、无数据），这条路走不通，不能拿它当「小窗还在不在」的判据 —— 20:40 那轮就是它
        // 一直返回 LIVE_none 把条子按死的。几何一律以 FlexibleController 回调为准。
        runCatching { controller.showAggregated() }
        // 装完自己先算一次：只看通知的话，小窗先开、消息后到中间那段就一直是空的。
        handler.postDelayed({ runCatching { controller.refresh() } }, FIRST_REFRESH_MS)
        tryLoad(classLoader)
    }

    /**
     * 接 system_server 发来的「迷你窗被点了一下」。
     *
     * 迷你窗 → 小窗是 ColorOS 自己的一次性恢复动画，`zoomRect` 全程不动（实测抬手到终态
     * 862ms），气泡要提前起补间就只能靠这个抬手信号。载荷只用来核对，判断「现在是不是迷你
     * 尺度」由控制器自己按当前变换算——伪造这条广播最多让气泡补间一次，不动任何数据。
     */
    private fun registerMiniRestoreReceiver() {
        try {
            context.registerReceiver(
                object : android.content.BroadcastReceiver() {
                    override fun onReceive(receiverContext: Context?, intent: android.content.Intent?) {
                        if (intent?.action != SharedStateProtocol.ACTION_MINI_RESTORE) return
                        log(Log.INFO, "CONTACT_BAR_TWEEN_SIGNAL", null)
                        controller.onMiniRestoreTap()
                    }
                },
                android.content.IntentFilter(SharedStateProtocol.ACTION_MINI_RESTORE),
                Context.RECEIVER_EXPORTED,
            )
        } catch (error: RuntimeException) {
            log(Log.WARN, "CONTACT_BAR_TWEEN_LISTEN_FAILED", error)
        }
    }

    private fun log(priority: Int, code: String, throwable: Throwable?) {
        runCatching { module.log(priority, TAG, code, throwable) }
    }

    /**
     * 现去问 ActivityTaskManager：最前面那个任务是谁、它还是不是小窗。
     *
     * FlexibleController 的回调只在任务变化时来一次，小窗关掉 / 进全屏会话 / 回桌面都可能漏；
     * 只靠旧矩形就会出现「桌面正中间挂着一排头像」这种假象。这里每次重算都重新取一次真身：
     * 最前面那个任务不是小窗（或不是聊天应用）就返回 null，条子随之收掉。
     */
    private fun resolveLive(): ContactBarLiveTask? {
        val live = runCatching {
            val service = Class.forName("android.app.ActivityTaskManager")
                .getMethod("getService")
                .invoke(null) ?: return@runCatching null
            // getTasks 的签名各版本不一样（(int) / (int,boolean) / (int,boolean,int)），
            // 逐个按参数类型造实参试一遍，哪个能调出非空列表就用哪个。
            val list = service.javaClass.methods
                .filter { it.name == "getTasks" }
                .onEach { if (liveNotes < 60) module.log(Log.INFO, TAG, "CONTACT_BAR_LIVE_sig_" + it.parameterTypes.joinToString(",") { p -> p.simpleName }, null) }
                .asSequence()
                .mapNotNull { method ->
                    // 布尔位各版本含义不同（filterOnlyVisible / filterOnlyVisibleRecents / keepIntentExtra），
                    // 两种取值都试一遍，谁先返回非空列表用谁。
                    BOOL_COMBOS.asSequence().mapNotNull { combo ->
                        runCatching {
                            var flagIndex = 0
                            val args =
                                Array<Any?>(method.parameterTypes.size) { index ->
                                    when (method.parameterTypes[index]) {
                                        java.lang.Boolean.TYPE -> combo[flagIndex++ % combo.size]
                                        java.lang.Integer.TYPE -> if (index == 0) MAX_TASKS else 0
                                        else -> null
                                    }
                                }
                            @Suppress("UNCHECKED_CAST")
                            method.invoke(service, *args) as? List<TaskInfo>
                        }.onFailure { error ->
                            if (liveNotes < 60) {
                                liveNotes++
                                module.log(Log.WARN, TAG, "CONTACT_BAR_LIVE_call_fail_" + error.javaClass.simpleName + "_" + error.message, null)
                            }
                        }.getOrNull()?.takeIf { it.isNotEmpty() }
                    }.firstOrNull()
                }
                .firstOrNull() ?: return@runCatching null
            list.firstOrNull(::isVisible)
        }.onFailure { error ->
            if (liveNotes < 60) {
                liveNotes++
                module.log(
                    Log.WARN,
                    TAG,
                    "CONTACT_BAR_LIVE_FAIL_" + error.javaClass.simpleName + "_" + error.message,
                    null,
                )
            }
        }.getOrNull() ?: run {
            if (liveNotes < 60) {
                liveNotes++
                module.log(Log.INFO, TAG, "CONTACT_BAR_LIVE_none", null)
            }
            return null
        }
        val pkg =
            live.topActivity?.packageName
                ?: live.baseActivity?.packageName
                ?: live.baseIntent?.component?.packageName
                ?: return null
        val bounds = boundsOf(live) ?: return null
        if (!isFloating(live, bounds)) {
            if (liveNotes < 60) {
                liveNotes++
                module.log(
                    Log.INFO,
                    TAG,
                    "CONTACT_BAR_LIVE_not_float_" + pkg + "_" + bounds.toShortString(),
                    null,
                )
            }
            return null
        }
        if (liveNotes < 60) {
            liveNotes++
            module.log(
                Log.INFO,
                TAG,
                "CONTACT_BAR_LIVE_top_" + pkg + "_" + bounds.toShortString(),
                null,
            )
        }
        return ContactBarLiveTask(live.taskId, pkg, bounds)
    }

    private fun isVisible(info: TaskInfo): Boolean =
        runCatching { info.javaClass.getField("isVisible").getBoolean(info) }.getOrDefault(true)

    /**
     * 小窗判据：ColorOS 的柔性窗在 TaskInfo 里常常仍报 FULLSCREEN(1)，
     * 只认 windowingMode 会把真正的小窗漏掉，所以「矩形明显小于屏幕」也认作小窗；
     * 但分屏(3)/固定(4)排除。矩形来源必须是当前 configuration（全屏任务给的是满屏），
     * 不能是 lastNonFullscreenBounds —— 那是历史小窗留下的残影。
     */
    private fun isFloating(info: TaskInfo, bounds: Rect): Boolean {
        val mode = runCatching { info.javaClass.getField("windowingMode").getInt(info) }.getOrDefault(0)
        if (mode == WINDOWING_SPLIT || mode == WINDOWING_PINNED) return false
        if (mode == WINDOWING_FREEFORM || mode == WINDOWING_MULTI) return true
        val margin = floatMargin()
        return bounds.width() < controller.screenWidth() - margin ||
            bounds.height() < controller.screenHeight() - margin
    }

    private fun floatMargin(): Int =
        maxOf(1, (FLOAT_MARGIN_DP * context.resources.displayMetrics.density).toInt())


    private fun tryLoad(classLoader: ClassLoader) {
        val target =
            runCatching { classLoader.loadClass(CONTROLLER_CLASS) }.getOrNull()
        if (target == null) {
            if (++attempts <= MAX_ATTEMPTS) {
                handler.postDelayed({ tryLoad(classLoader) }, RETRY_MS)
            } else {
                module.log(Log.WARN, TAG, "CONTACT_BAR_NO_CONTROLLER_n$attempts", null)
            }
            return
        }
        val probe = MiniTaskProbe.install(classLoader)
        module.log(Log.INFO, TAG, "CONTACT_BAR_MINI_PROBE_" + probe + "_focus" + (MiniTaskProbe.focusBounds()?.toShortString() ?: "none") + "_min" + MiniTaskProbe.minimizedTaskId() + "_" + MiniTaskProbe.flags(), null)
        dumpMethods(target)
        // 顺手 dump 两个可能带「启动/收纳小窗」能力的宿主类，找直达会话 + 小窗的入口。
        listOf("com.oplus.flexiblewindow.FlexibleWindowManager", "com.oplus.flexibletask.FlexibleTaskManager")
            .forEach { name ->
                runCatching { classLoader.loadClass(name) }.getOrNull()?.let { dumpMethods(it) }
            }
        probeClickEffect(classLoader)
        hookAll(target)
    }

    /**
     * 探针：把 FlexibleController 的公开方法列出来。
     *
     * 目的是找「按包名 + Intent 起一个小窗」的宿主入口 —— 有了它就能绕过 launch intent
     * 的分身选择器，还能把会话直接开成小窗。
     */
    private fun dumpMethods(target: Class<*>) {
        runCatching {
            val names =
                target.methods
                    .filter { it.declaringClass == target }
                    .take(60)
                    .map { method -> method.name + "(" + method.parameterTypes.joinToString(",") { p -> p.simpleName ?: "?" } + ")" }
            val text = names.joinToString(" ; ")
            text.chunked(320).forEachIndexed { index, part ->
                module.log(Log.INFO, TAG, "CONTACT_BAR_FCM_" + target.simpleName + "_" + index + "_" + part, null)
            }
        }
    }

    /**
     * 探针：hook ColorOS 的通知点击效果控制器，抓「浮窗回复」实际带出去的参数。
     *
     * 目的是拿到系统自己启动小窗时用的 Intent / Bundle（里面有 KEY_NEW_FLEXIBLE_TASK 之类
     * 的小窗参数），照着套到我们点气泡的动作上，就能和系统走同一条路。
     */
    private fun probeClickEffect(classLoader: ClassLoader) {
        if (clickProbed) return
        clickProbed = true
        val targets =
            listOf(
                "com.oplus.systemui.notification.row.click.NotificationClickEffectControllerImpl",
                "com.oplus.systemui.notification.row.OplusNotificationClickEffectImpl",
                "com.android.systemui.statusbar.NotificationRemoteInputManager",
                "com.android.systemui.statusbar.NotificationRemoteInputManagerEx",
                "com.android.systemui.statusbar.NotificationClicker",
                "com.android.systemui.statusbar.phone.StatusBarRemoteInputCallback",
                "com.android.systemui.statusbar.phone.StatusBarRemoteInputCallbackEx",
            )
        targets.forEach { name ->
            val clazz = runCatching { classLoader.loadClass(name) }.getOrNull() ?: return@forEach
            clazz.declaredMethods.take(40).forEach { method ->
                runCatching {
                    module
                        .hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .setId("flymefreeform.clickprobe.$name.${method.name}")
                        .intercept { chain ->
                            runCatching {
                                if (clickNotes < 80) {
                                    clickNotes++
                                    val args =
                                        chain.args.joinToString(" ; ") { arg ->
                                            when (arg) {
                                                null -> "null"
                                                is android.content.Intent ->
                                                    "Intent(" + arg + "|extras=" + arg.extras + ")"
                                                is android.os.Bundle -> "Bundle(" + arg + ")"
                                                is android.app.RemoteInput -> "RemoteInput(" + arg.resultKey + ")"
                                                is CharSequence -> "Text(" + arg.toString().take(40) + ")"
                                                else -> arg.toString().take(60)
                                            }
                                        }
                                    module.log(
                                        Log.INFO,
                                        TAG,
                                        "CONTACT_BAR_CLK_" + method.name + "_" + args,
                                        null,
                                    )
                                }
                            }
                            chain.proceed()
                        }
                }
            }
        }
    }

    private fun hookAll(target: Class<*>) {
        if (hooked) return
        hooked = true
        var count = 0
        TASK_METHODS.forEach { name ->
            val methods =
                runCatching {
                    target.declaredMethods.filter { method ->
                        method.name == name && method.parameterTypes.firstOrNull()
                            ?.let { TaskInfo::class.java.isAssignableFrom(it) } == true
                    }
                }.getOrDefault(emptyList())
            methods.forEach { method ->
                runCatching {
                    module
                        .hook(method)
                        .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                        .setId("flymefreeform.contactbar.$name.${method.parameterTypes.firstOrNull()?.name}")
                        .intercept { chain ->
                            val argument = chain.args.firstOrNull()
                            val result = chain.proceed()
                            runCatching { onTask(name, argument) }
                            result
                        }
                    count++
                    module.log(
                        Log.INFO,
                        TAG,
                        "CONTACT_BAR_HOOKED_" + name + "_p" + method.parameterTypes.size,
                        null,
                    )
                }.onFailure { module.log(Log.WARN, TAG, "CONTACT_BAR_HOOK_FAILED_" + name, it) }
            }
        }
        module.log(Log.INFO, TAG, "CONTACT_BAR_HOOK_INSTALLED_n$count", null)
    }

    private fun onTask(name: String, argument: Any?) {
        val info = argument as? TaskInfo ?: return
        val taskId = info.taskId
        if (name == "onTaskVanished") {
            controller.onTaskGone(taskId)
            return
        }
        val pkg =
            info.topActivity?.packageName
                ?: info.baseActivity?.packageName
                ?: info.baseIntent?.component?.packageName
                ?: run {
                    if (noPackage < 5) {
                        noPackage++
                        module.log(Log.WARN, TAG, "CONTACT_BAR_NO_PKG_" + name, null)
                    }
                    return
                }
        val bounds =
            boundsOf(info) ?: run {
                if (noBounds < 5) {
                    noBounds++
                    module.log(Log.WARN, TAG, "CONTACT_BAR_NO_BOUNDS_" + name, null)
                }
                return
            }
        if (events < 20) {
            events++
            module.log(Log.INFO, TAG, "CONTACT_BAR_EVT_" + name + "_" + pkg + "_" + bounds.toShortString(), null)
        }
        // 回调也要过一遍「还是不是小窗」：全屏了就把条子收掉，别让旧矩形冒充小窗。
        if (!isFloating(info, bounds)) {
            controller.onTaskGone(taskId)
            return
        }
        controller.onTask(taskId, pkg, bounds)
    }

    /**
     * 取任务的窗口矩形（屏幕坐标）。
     *
     * 两个来源依次试：TaskInfo#configuration 里的 windowConfiguration.bounds 是当前的窗口矩形；
     * lastNonFullscreenBounds 是小窗/分屏退出全屏时记住的矩形。前者读不到时用后者兜底。
     */
    private fun boundsOf(info: TaskInfo): Rect? {
        runCatching {
            val configuration = info.javaClass.getField("configuration").get(info) ?: return@runCatching
            // getWindowConfiguration() 在部分 TaskInfo 上并不存在（真机 NoSuchMethodException），
            // 所以方法取不到就直接读同名的 windowConfiguration 字段。
            val windowConfiguration =
                runCatching {
                    configuration.javaClass.getMethod("getWindowConfiguration").invoke(configuration)
                }.getOrNull()
                    ?: runCatching {
                        configuration.javaClass.getField("windowConfiguration").get(configuration)
                    }.getOrNull()
                    ?: return@runCatching
            val rect =
                runCatching {
                    windowConfiguration.javaClass.getMethod("getBounds").invoke(windowConfiguration) as? Rect
                }.getOrNull()
                    ?: runCatching {
                        windowConfiguration.javaClass.getField("bounds").get(windowConfiguration) as? Rect
                    }.getOrNull()
                    ?: return@runCatching
            if (rect.width() > 0 && rect.height() > 0) {
                note("cfg", rect)
                return Rect(rect)
            }
        }.onFailure { noteFailure("cfg", it) }
        runCatching {
            val rect = info.javaClass.getField("lastNonFullscreenBounds").get(info) as? Rect
                ?: return@runCatching
            if (rect.width() > 0 && rect.height() > 0) {
                note("last", rect)
                return Rect(rect)
            }
        }.onFailure { noteFailure("last", it) }
        return null
    }

    private fun note(source: String, rect: Rect) {
        if (boundsNotes >= 5) return
        boundsNotes++
        module.log(Log.INFO, TAG, "CONTACT_BAR_BOUNDS_" + source + "_" + rect.toShortString(), null)
    }

    private fun noteFailure(source: String, throwable: Throwable) {
        if (boundsNotes >= 5) return
        boundsNotes++
        module.log(Log.WARN, TAG, "CONTACT_BAR_BOUNDS_FAIL_" + source + "_" + throwable.javaClass.simpleName + "_" + throwable.message, null)
    }

    private companion object {
        const val TAG = "FlymeFreeform"
        const val CONTROLLER_CLASS = "com.oplus.flexibletask.FlexibleController"

        /** shell 起来前会一直 loadClass 失败；30 秒内每秒试一次足够。 */
        const val MAX_ATTEMPTS = 30
        const val RETRY_MS = 1000L

        /** 装好之后先自己算一次条子的延时。 */
        const val FIRST_REFRESH_MS = 2000L
        val TASK_METHODS = listOf("onTaskAppeared", "onTaskInfoChanged", "onTaskVanished")

        /** 问 ActivityTaskManager 现存任务时取多少条：够翻到聊天小窗即可。 */
        const val MAX_TASKS = 20

        /** WINDOWING_MODE_FREEFORM / WINDOWING_MODE_MULTI_WINDOW。 */
        const val WINDOWING_FREEFORM = 5
        const val WINDOWING_MULTI = 6

        /** WINDOWING_MODE_SPLIT_SCREEN / WINDOWING_MODE_PINNED：明确不是小窗。 */
        const val WINDOWING_SPLIT = 3
        const val WINDOWING_PINNED = 4

        /** getTasks 的布尔位取值组合，四种都试一遍。 */
        val BOOL_COMBOS =
            listOf(
                booleanArrayOf(false, false),
                booleanArrayOf(true, false),
                booleanArrayOf(false, true),
                booleanArrayOf(true, true),
            )

        /** 矩形比屏幕小这么多 dp 就算小窗（兜住 windowingMode 读不到的机型，参考机 4x 为 8px）。 */
        const val FLOAT_MARGIN_DP = 2f
    }
}
