/*
 * FlymeFreeform — 小窗域：自动贴边的前台观察 + 调度（移植自 Free 4.1.5 的 AutoDockHook）。
 *
 * 入口是前台观察钩子 `ActivityTaskManagerService#setLastResumedActivityUncheckLocked`：
 * 手势导航下上滑回桌面，最终落成一次「桌面成为前台」，这里只在新前台是桌面、
 * 且上一个前台在名单里时才接管。
 *
 * 更早的入口（startHomeActivity / ActivityStarter 里的 HOME intent）试过：那一刻焦点任务表
 * 已经是 `?|f0v0z0`，找不到要收的任务。不要再加回来。
 */

package io.github.mangi.flymefreeform.hook.zoom

import android.os.Handler
import android.os.Looper
import io.github.mangi.flymefreeform.hook.OemReflect
import io.github.mangi.flymefreeform.hook.ProcessConfiguration
import io.github.mangi.flymefreeform.platform.coloros.ColorOsAutoDock
import java.util.concurrent.atomic.AtomicBoolean

/** @author bomo 「上滑回桌面自动收成贴边浮标」的注册与调度。 */
internal class AutoDockHook(
    private val module: io.github.libxposed.api.XposedModule,
    private val configuration: ProcessConfiguration,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    private var executor: ColorOsAutoDock? = null

    /** 上一个前台包名：判定「从哪个应用回到桌面」。 */
    @Volatile
    private var previousForeground: String? = null

    /** 挂前台观察钩子；类或方法缺失只记一行，不影响其它小窗功能。 */
    fun install(classLoader: ClassLoader) {
        val managerClass =
            runCatching { classLoader.loadClass(ACTIVITY_TASK_MANAGER_CLASS) }.getOrNull()
        if (managerClass == null) {
            logger(android.util.Log.WARN, "AUTO_DOCK_TARGET_MISSING", null)
            return
        }
        val recordClass =
            runCatching { classLoader.loadClass(ACTIVITY_RECORD_CLASS) }.getOrNull()
        val method =
            recordClass?.let { record ->
                runCatching {
                    managerClass.getDeclaredMethod(
                        "setLastResumedActivityUncheckLocked",
                        record,
                        String::class.java,
                    )
                }.getOrNull()
            }
        if (method == null) {
            logger(android.util.Log.WARN, "AUTO_DOCK_METHOD_MISSING", null)
            return
        }
        runCatching {
            method.isAccessible = true
            module
                .hook(method)
                .setExceptionMode(io.github.libxposed.api.XposedInterface.ExceptionMode.PROTECTIVE)
                .setId("flymefreeform.auto_dock.foreground")
                .intercept { chain ->
                    runCatching { onForeground(packageOf(chain.args.firstOrNull())) }
                    chain.proceed()
                }
            logger(android.util.Log.INFO, "AUTO_DOCK_FOREGROUND_INSTALLED", null)
        }.onFailure { logger(android.util.Log.WARN, "AUTO_DOCK_HOOK_FAILED", it) }
    }

    /** 控制器在 `systemReady` 之后才有实例，由 [attach] 回填。 */
    fun attach(controller: Any) {
        if (executor != null) return
        val ready =
            ColorOsAutoDock(controller) { code, error ->
                handler.post { logger(android.util.Log.WARN, code, error) }
            }
        executor = ready
        runCatching { ready.logApiState() }
            .onFailure { logger(android.util.Log.WARN, "AUTO_DOCK_API_CHECK_THROWN", it) }
        startDebugProbe(ready)
    }

    /**
     * 仅 Debug 构建：轮询一次性调试指令，把焦点屏的窗口树打出来。
     *
     *   settings put global flymefreeform_debug_autodock dump
     *
     * `AUTO_DOCK_NO_TASK_*` 出现时先用它确认「任务枚举」断在哪一层，不用重装看日志猜。
     */
    private fun startDebugProbe(ready: ColorOsAutoDock) {
        val context = runCatching { ready.contextOrNull() }.getOrNull()
        val resolver = context?.contentResolver
        // 用模块自己的 ApplicationInfo 判断 Debug 构建：system_server 那个 ApplicationInfo
        // 来自 "android" 包，user 版 ROM 上不带 FLAG_DEBUGGABLE，会误判成非调试。
        val debuggable =
            runCatching {
                val info = context!!.packageManager.getApplicationInfo(MODULE_PACKAGE, 0)
                (info.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
            }.getOrDefault(false)
        logger(
            android.util.Log.INFO,
            "AUTO_DOCK_DEBUG_PROBE_ctx" + (if (context != null) 1 else 0) +
                "_dbg" + (if (debuggable) 1 else 0),
            null,
        )
        if (resolver == null || !debuggable) return
        handler.post(
            object : Runnable {
                override fun run() {
                    runCatching {
                        val command =
                            android.provider.Settings.Global.getString(resolver, DEBUG_DOCK_KEY)
                                .orEmpty()
                        if (command.isNotEmpty()) {
                            android.provider.Settings.Global.putString(resolver, DEBUG_DOCK_KEY, "")
                            logger(android.util.Log.INFO, "AUTO_DOCK_DEBUG_call_$command", null)
                            ready.dumpTree().forEach { line ->
                                logger(android.util.Log.INFO, "AUTO_DOCK_T_$line", null)
                            }
                        }
                    }
                    handler.postDelayed(this, DEBUG_POLL_MS)
                }
            },
        )
    }

    /**
     * 前台切换。
     *
     * @param packageName 新前台包名
     * @return 无意义，调用方照常 proceed
     */
    fun onForeground(packageName: String?) {
        val previous = previousForeground
        previousForeground = packageName
        val settings = configuration.snapshot
        if (!settings.autoDockActive) return
        // 只有回到桌面才接管：切应用、锁屏、跳转第三方的终点都不是桌面。
        if (!AutoDockPolicy.isHome(packageName)) return
        if (!AutoDockPolicy.shouldDock(settings.autoDockActive, settings.autoDockPackages, previous)) return
        val target = previous ?: return
        handler.post {
            val ready = executor
            if (ready == null) {
                if (notReady.compareAndSet(false, true)) {
                    logger(android.util.Log.WARN, "AUTO_DOCK_NOT_READY", null)
                }
                return@post
            }
            runCatching { ready.dockOnReturnHome(target) }
                .onFailure { logger(android.util.Log.WARN, "AUTO_DOCK_THROWN", it) }
        }
    }

    /** 从 ActivityRecord 读包名（优先字段，其次组件）。 */
    fun packageOf(record: Any?): String? {
        if (record == null) return null
        (OemReflect.readField(record, "packageName") as? String)?.let { return it }
        val component =
            OemReflect.readField(record, "mActivityComponent") as? android.content.ComponentName
        return component?.packageName
    }

    private companion object {
        const val ACTIVITY_TASK_MANAGER_CLASS = "com.android.server.wm.ActivityTaskManagerService"
        const val ACTIVITY_RECORD_CLASS = "com.android.server.wm.ActivityRecord"

        /** 「还没就绪」只报一次，避免开机阶段刷屏。 */
        val notReady = AtomicBoolean(false)

        /** 一次性调试指令：写入任意非空值即触发一次任务树诊断。 */
        const val DEBUG_DOCK_KEY = "flymefreeform_debug_autodock"
        const val DEBUG_POLL_MS = 800L
        const val MODULE_PACKAGE = "io.github.mangi.flymefreeform"
    }
}
