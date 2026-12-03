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
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule

internal class ContactBarHook(
    private val module: XposedModule,
    private val controller: ContactBarController,
) {

    private val handler = Handler(Looper.getMainLooper())
    private var attempts = 0
    private var hooked = false
    private var events = 0
    private var noPackage = 0
    private var noBounds = 0
    private var boundsNotes = 0
    private var liveNotes = 0

    fun install(classLoader: ClassLoader) {
        // 新会话进来时让条子自己刷新，不用等用户再动一下小窗。
        runCatching { RecentContactsStore.instance?.onChanged = { controller.refresh() } }
        // 重算时先问一次「现在最前面是谁、是不是小窗」，别拿旧矩形硬撑。
        runCatching { controller.geometry = { resolveLive() } }
        tryLoad(classLoader)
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
            val method = service.javaClass.methods.firstOrNull {
                it.name == "getTasks" && it.parameterTypes.size == 2
            } ?: return@runCatching null
            @Suppress("UNCHECKED_CAST")
            val tasks = method.invoke(service, MAX_TASKS, false) as? List<TaskInfo>
                ?: return@runCatching null
            tasks.firstOrNull(::isVisible)
        }.getOrNull() ?: run {
            if (liveNotes < 4) {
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
            if (liveNotes < 4) {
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
        if (liveNotes < 8) {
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
     * 小窗判据：先看 windowingMode —— 全屏(pinned/split)一律不是小窗，直接否掉。
     *
     * 这里绝不能靠矩形大小兜底：一个任务以前当过小窗，`lastNonFullscreenBounds` 里就一直留着
     * 那个小矩形，全屏之后照样「看起来很小」，条子就会跑到全屏聊天页上。所以矩形兜底只在
     * windowingMode 读不到（0）时才用。
     */
    private fun isFloating(info: TaskInfo, bounds: Rect): Boolean {
        val mode = runCatching { info.javaClass.getField("windowingMode").getInt(info) }.getOrDefault(0)
        if (mode == WINDOWING_FREEFORM || mode == WINDOWING_MULTI) return true
        if (mode != 0) return false
        return bounds.width() < controller.screenWidth() - FLOAT_MARGIN ||
            bounds.height() < controller.screenHeight() - FLOAT_MARGIN
    }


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
        hookAll(target)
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
            val windowConfiguration =
                configuration.javaClass.getMethod("getWindowConfiguration").invoke(configuration)
                    ?: return@runCatching
            val rect = windowConfiguration.javaClass.getMethod("getBounds").invoke(windowConfiguration) as? Rect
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
        val TASK_METHODS = listOf("onTaskAppeared", "onTaskInfoChanged", "onTaskVanished")

        /** 问 ActivityTaskManager 现存任务时取多少条：够翻到聊天小窗即可。 */
        const val MAX_TASKS = 20

        /** WINDOWING_MODE_FREEFORM / WINDOWING_MODE_MULTI_WINDOW。 */
        const val WINDOWING_FREEFORM = 5
        const val WINDOWING_MULTI = 6

        /** 矩形比屏幕小这么多像素就算小窗（兜住 windowingMode 读不到的机型）。 */
        const val FLOAT_MARGIN = 8
    }
}
