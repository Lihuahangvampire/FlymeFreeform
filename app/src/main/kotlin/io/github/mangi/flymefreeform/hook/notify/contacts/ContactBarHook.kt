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

    fun install(classLoader: ClassLoader) {
        // 新会话进来时让条子自己刷新，不用等用户再动一下小窗。
        runCatching { RecentContactsStore.instance?.onChanged = { controller.refresh() } }
        tryLoad(classLoader)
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
    }
}
